package com.bspblueprint.aihelper

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.security.MessageDigest

/** The download can't go on, with the reason in words for the screen. */
class DownloadStopped(message: String) : IOException(message)

/** One part of a file on the screen, as shares of the whole file: where it begins, how long it is, and how much of it has come. */
data class PartShare(val start: Float, val length: Float, val done: Float)

data class SplitProgress(val done: Long, val total: Long, val speed: Long, val parts: List<PartShare>, val waiting: Boolean, val checking: Boolean)

/**
 * Downloads one file over several connections at once, the way the Shardly app does. The file is cut into parts; each
 * connection asks for the bytes of its part and writes them to their own place in the file. A connection that is done takes
 * over the back half of the biggest part that is left, so all of them stay busy to the end.
 *
 * What has come is kept in a small file next to it, so the download goes on where it was after a lost network or a closed app.
 * The site's checksum of the whole file, if it gives one (Hugging Face does), is compared at the end.
 */
class SplitDownload(
    private val url: String,
    private val file: File,
    private val wanted: Int,
    /** Comes back when the phone has a network the download may use. */
    private val awaitNetwork: suspend () -> Unit = {},
    /** Gives up when not one byte has come for this long, although there is a network. */
    private val giveUpAfter: Long = 120_000,
    private val firstWait: Long = 1000,
    private val onProgress: (SplitProgress) -> Unit = {},
) {
    /** Bytes [start] to [end]; [pos] is the next one to fetch. */
    private class Seg(val start: Long, var pos: Long, var end: Long) {
        var taken = false
        val done get() = pos > end
    }

    private class About(val size: Long, val ranges: Boolean, val sha256: String?)
    private class RangesRefused : IOException("the site sent the whole file instead of a part")

    private val lock = Any()
    private val segs = mutableListOf<Seg>()
    private val notes = notesOf(file)
    private var about = About(0, false, null)
    @Volatile private var lastByte = Long.MIN_VALUE
    @Volatile private var waiting = 0

    /** Comes back when [file] is complete and checked. */
    suspend fun run() = withContext(Dispatchers.IO) {
        about = patiently { probe() }
        if (about.size <= 0) throw DownloadStopped("The download site didn't tell the size of the file. Try again later.")
        file.parentFile?.mkdirs()
        if (!restore()) plan(if (about.ranges) wanted else 1)
        val space = (file.parentFile?.usableSpace ?: Long.MAX_VALUE) - if (sparse()) left() else about.size - file.length()
        if (space < SPARE) throw DownloadStopped("The phone is short of space. Free about ${(SPARE - space) / 1_000_000 + 1} MB, then download again.")
        try { fetchAll() } catch (e: RangesRefused) {
            // it can't send parts after all: once more from the start, over one connection
            about = About(about.size, false, about.sha256)
            plan(1)
            fetchAll()
        }
        check()
        notes.delete()
    }

    private fun left() = synchronized(lock) { segs.sumOf { it.end - it.pos + 1 } }
    /** The file has its full length from the start, but takes only the room of what has been written. */
    private fun sparse() = file.length() == about.size

    private fun plan(n: Int) {
        val count = n.coerceIn(1, MAX_PARTS).coerceAtMost((about.size / MIN_PART).toInt().coerceAtLeast(1))
        val each = about.size / count
        synchronized(lock) {
            segs.clear()
            repeat(count) { i -> segs += Seg(i * each, i * each, if (i == count - 1) about.size - 1 else (i + 1) * each - 1) }
        }
        RandomAccessFile(file, "rw").use { it.setLength(0); it.setLength(about.size) }
        save(null)
    }

    // ---------- the network ----------

    private fun open(address: String, range: String, follow: Boolean) = (URL(address).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = follow
        connectTimeout = 15_000; readTimeout = 20_000
        setRequestProperty("User-Agent", "AiHelper-app")
        setRequestProperty("Accept-Encoding", "identity")
        setRequestProperty("Range", range)
    }

    /** Asks for the first byte only: that tells the size, whether the site can send parts, and the checksum. */
    private fun probe(): About {
        var address = url
        var sha: String? = null
        repeat(8) {
            val c = open(address, "bytes=0-0", follow = false)
            try {
                val code = c.responseCode
                c.getHeaderField("X-Linked-ETag")?.trim()?.removePrefix("W/")?.trim('"')?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }?.let { sha = it }
                when (code) {
                    206 -> return About(c.getHeaderField("Content-Range")?.substringAfter('/')?.trim()?.toLongOrNull() ?: -1, true, sha)
                    200 -> return About(c.contentLengthLong, false, sha)
                    301, 302, 303, 307, 308 -> address = URL(URL(address), c.getHeaderField("Location") ?: throw IOException("a redirect without an address")).toString()
                    else -> throw answered(code)
                }
            } finally { c.disconnect() }
        }
        throw IOException("too many redirects")
    }

    private fun answered(code: Int): IOException =
        if (code == 404 || code == 410) DownloadStopped("The file isn't on the download site any more ($code).") else IOException("the download site answered $code")

    /** Runs [block] again after a network problem, a little later each time, for as long as bytes still come now and then. */
    private suspend fun <T> patiently(block: suspend () -> T): T {
        var wait = firstWait
        lastByte = maxOf(lastByte, now())
        while (true) {
            val before = lastByte
            try {
                waiting++
                val asked = now()
                try { awaitNetwork() } finally { waiting-- }
                // time without a network doesn't count
                if (now() - asked > 1000) lastByte = now()
                return block()
            } catch (e: CancellationException) { throw e } catch (e: DownloadStopped) { throw e } catch (e: RangesRefused) { throw e } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if ((file.parentFile?.usableSpace ?: Long.MAX_VALUE) < 1_000_000) throw DownloadStopped("The phone is out of space. Free some, then download again; what has come is kept.")
                if (now() - lastByte > giveUpAfter) throw DownloadStopped("The connection broke (${e.message ?: "no answer"}). Download again to go on where it stopped.")
                if (lastByte > before) wait = firstWait
                delay(wait)
                wait = minOf(wait * 2, 15_000)
            }
        }
    }

    private suspend fun fetchAll() = coroutineScope {
        RandomAccessFile(file, "rw").use { out ->
            val clock = launch { report(out) }
            try {
                coroutineScope {
                    List(if (about.ranges) wanted.coerceIn(1, MAX_PARTS) else 1) {
                        launch {
                            while (true) {
                                val seg = next() ?: break
                                patiently { fetch(seg, out) }
                            }
                        }
                    }.joinAll()
                }
            } finally {
                clock.cancel()
                save(out)
            }
        }
    }

    /** Work for a connection: a part nobody has begun, or else the back half of the biggest part that is left. */
    private fun next(): Seg? = synchronized(lock) {
        segs.firstOrNull { !it.done && !it.taken }?.let { it.taken = true; return it }
        if (!about.ranges) return null
        val slow = segs.filter { !it.done }.maxByOrNull { it.end - it.pos } ?: return null
        val left = slow.end - slow.pos + 1
        if (left < MIN_SPLIT) return null
        val middle = slow.pos + left / 2
        Seg(middle, middle, slow.end).also { it.taken = true; slow.end = middle - 1; segs += it }
    }

    private suspend fun fetch(seg: Seg, out: RandomAccessFile) = coroutineScope {
        val (from, to) = synchronized(lock) {
            if (seg.done) return@coroutineScope
            // without parts, a broken download begins again
            if (!about.ranges) seg.pos = seg.start
            seg.pos to seg.end
        }
        val c = open(url, "bytes=$from-$to", follow = true)
        // stops a connection at once that is waiting for bytes, when the download is cancelled
        val watcher = launch(Dispatchers.Default) { try { awaitCancellation() } finally { runCatching { c.disconnect() } } }
        try {
            when (val code = c.responseCode) {
                206 -> {
                    val said = c.getHeaderField("Content-Range").orEmpty()
                    if (said.substringAfter("bytes").trim().substringBefore('-').toLongOrNull() != from || said.substringAfter('/').trim().toLongOrNull() != about.size) throw RangesRefused()
                }
                200 -> if (about.ranges) throw RangesRefused()
                else -> throw answered(code)
            }
            c.inputStream.use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    ensureActive()
                    // the end can come closer while this runs, when another connection takes the back half
                    val room = synchronized(lock) { minOf(buffer.size.toLong(), seg.end - seg.pos + 1).toInt() }
                    if (room <= 0) break
                    val n = input.read(buffer, 0, room)
                    if (n < 0) throw IOException("it closed early")
                    val bytes = ByteBuffer.wrap(buffer, 0, n)
                    var at = seg.pos
                    while (bytes.hasRemaining()) at += out.channel.write(bytes, at)
                    synchronized(lock) { seg.pos = at }
                    lastByte = now()
                }
            }
        } finally { watcher.cancel() }
    }

    // ---------- what the screen shows, and what is kept ----------

    private suspend fun report(out: RandomAccessFile) {
        val seen = ArrayDeque<Pair<Long, Long>>()
        var saved = now()
        while (true) {
            val done = about.size - left()
            seen.addLast(now() to done)
            if (seen.size > 11) seen.removeFirst()
            val time = seen.last().first - seen.first().first
            val speed = if (time > 0) ((done - seen.first().second) * 1000 / time).coerceAtLeast(0) else 0
            onProgress(SplitProgress(done, about.size, speed, shares(), waiting > 0, false))
            if (now() - saved > 3000) { save(out); saved = now() }
            delay(500)
        }
    }

    private fun shares(): List<PartShare> {
        val size = about.size.toFloat()
        return synchronized(lock) { segs.sortedBy { it.start }.map { PartShare(it.start / size, (it.end - it.start + 1) / size, (it.pos - it.start) / size) } }
    }

    /** Notes down what has come. The bytes go to the phone's storage first, so the notes never promise more than there is. */
    private fun save(out: RandomAccessFile?) {
        val lines = synchronized(lock) { segs.map { "${it.start} ${it.pos} ${it.end}" } }
        runCatching { out?.channel?.force(false) }.onFailure { return }
        runCatching {
            val new = File(notes.path + ".new")
            new.writeText((listOf("1 ${about.size} ${about.sha256 ?: "-"}") + lines).joinToString("\n"))
            if (!new.renameTo(notes)) { notes.delete(); new.renameTo(notes) }
        }
    }

    /** Goes on with an earlier download, if it is of the same file. */
    private fun restore(): Boolean = runCatching {
        val lines = notes.readLines()
        if (!about.ranges || file.length() != about.size || lines[0] != "1 ${about.size} ${about.sha256 ?: "-"}") return false
        val old = lines.drop(1).map { l -> l.split(' ').map { it.toLong() }.let { (a, b, c) -> Seg(a, b, c) } }.sortedBy { it.start }
        var at = 0L
        for (s in old) { if (s.start != at || s.pos < s.start || s.pos > s.end + 1) return false; at = s.end + 1 }
        if (at != about.size) return false
        synchronized(lock) { segs.clear(); segs += old }
        true
    }.getOrDefault(false)

    private suspend fun check() {
        val sha = about.sha256 ?: return
        onProgress(SplitProgress(about.size, about.size, 0, shares(), false, true))
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                hash.update(buffer, 0, n)
            }
        }
        if (hash.digest().joinToString("") { "%02x".format(it) } != sha) {
            delete(file)
            throw DownloadStopped("The downloaded file was damaged on the way. Download it again.")
        }
    }

    companion object {
        const val MAX_PARTS = 16
        /** The smallest part worth a connection of its own. */
        private const val MIN_PART = 512L * 1024
        /** A part is halved for an idle connection only if this much of it is left. */
        private const val MIN_SPLIT = 2L * 1024 * 1024
        private const val SPARE = 100_000_000L

        private fun now() = System.nanoTime() / 1_000_000
        private fun notesOf(file: File) = File(file.path + ".parts")
        /** True if a download of [file] was begun and can go on. */
        fun begun(file: File) = notesOf(file).isFile
        fun delete(file: File) { file.delete(); notesOf(file).delete(); File(notesOf(file).path + ".new").delete() }
    }
}
