package com.bspblueprint.aihelper

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random

/** Real downloads in parts, from a small web server on this computer. */
class SplitDownloadTest {
    private val body = Random(7).nextBytes(6 * 1024 * 1024 + 321)
    private val asked = Collections.synchronizedList(mutableListOf<LongRange>())
    private val open = AtomicInteger(); private val mostOpen = AtomicInteger()
    private var ranges = true
    private var sha: String? = MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }
    /** Bytes a second, by where the asked part begins. */
    @Volatile private var speed: (Long) -> Int = { Int.MAX_VALUE }
    /** So many answers break off halfway. */
    private val breaks = AtomicInteger()
    /** So many answers are "busy". */
    private val busy = AtomicInteger()
    private var missing = false

    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val dir = File(System.getProperty("java.io.tmpdir"), "split${System.nanoTime()}").apply { mkdirs() }
    private val file = File(dir, "model.split")
    private val url = "http://127.0.0.1:${server.localPort}/start"

    init { thread(isDaemon = true) { while (!server.isClosed) { val s = runCatching { server.accept() }.getOrNull() ?: break; thread(isDaemon = true) { runCatching { s.use(::answer) } } } } }

    private fun answer(s: java.net.Socket) {
        val lines = generateSequence { s.getInputStream().line() }.takeWhile { it.isNotEmpty() }.toList()
        val out = s.getOutputStream()
        fun head(code: String, vararg h: String) = out.write(("HTTP/1.1 $code\r\n" + h.joinToString("") { "$it\r\n" } + "Connection: close\r\n\r\n").toByteArray())
        if (missing) return head("404 Not Found", "Content-Length: 0")
        // like Hugging Face: the address leads on to another one, and tells the checksum
        if (lines[0].contains("/start")) return head("302 Found", "Location: /file", "Content-Length: 0", "X-Linked-ETag: \"${sha ?: "abc"}\"")
        val (a, b) = lines.first { it.startsWith("Range:", true) }.substringAfter("bytes=").split('-').map { it.trim().toLong() }
        val probe = b == 0L
        if (!ranges) { head("200 OK", "Content-Length: ${body.size}"); if (!probe) out.write(body) else runCatching { out.write(body, 0, 1000) }; return }
        if (!probe) {
            asked += a..b
            if (busy.getAndUpdate { maxOf(0, it - 1) } > 0) return head("503 Busy", "Content-Length: 0")
        }
        head("206 Partial Content", "Content-Range: bytes $a-$b/${body.size}", "Content-Length: ${b - a + 1}")
        val stopAt = if (!probe && breaks.getAndUpdate { maxOf(0, it - 1) } > 0) a + (b - a) / 2 else b + 1
        open.incrementAndGet().let { n -> mostOpen.updateAndGet { maxOf(it, n) } }
        try {
            var at = a
            while (at < stopAt) {
                val rate = speed(a)
                val n = minOf(if (rate == Int.MAX_VALUE) 65536L else maxOf(1L, rate / 50L), stopAt - at).toInt()
                out.write(body, at.toInt(), n); out.flush(); at += n
                if (rate != Int.MAX_VALUE) Thread.sleep(20)
            }
        } finally { open.decrementAndGet() }
    }

    private fun java.io.InputStream.line(): String? {
        val b = StringBuilder()
        while (true) { val c = read(); if (c < 0) return null; if (c == '\n'.code) return b.toString().trimEnd('\r'); b.append(c.toChar()) }
    }

    @After fun close() { server.close(); dir.deleteRecursively() }

    private fun load(parts: Int = 8, giveUp: Long = 5000, wait: suspend () -> Unit = {}, show: (SplitProgress) -> Unit = {}) = SplitDownload(url, file, parts, wait, giveUp, firstWait = 20, onProgress = show)

    @Test fun theFileComesInPartsAndIsWhole() = runBlocking {
        speed = { 1_500_000 }
        val seen = Collections.synchronizedList(mutableListOf<SplitProgress>())
        load { seen += it }.run()
        assertArrayEquals(body, file.readBytes())
        assertEquals("connections at the same time", 8, mostOpen.get())
        assertFalse("the notes are gone at the end", SplitDownload.begun(file))
        assertTrue(seen.all { it.total == body.size.toLong() && it.done <= it.total })
        assertTrue(seen.any { it.parts.size >= 8 })
        assertEquals(1f, seen.first().parts.map { it.length }.sum(), 0.001f)
        assertTrue(seen.last().checking)
    }

    @Test fun aSiteWithoutPartsGetsOneConnection() = runBlocking {
        ranges = false
        load().run()
        assertArrayEquals(body, file.readBytes())
    }

    @Test fun brokenAndBusyAnswersAreTriedAgain() = runBlocking {
        breaks.set(5); busy.set(4)
        load().run()
        assertArrayEquals(body, file.readBytes())
        assertTrue("a broken part goes on in the middle", asked.any { r -> asked.any { it.last == r.last && it.first < r.first } })
    }

    @Test fun anIdleConnectionTakesHalfOfTheSlowPart() = runBlocking {
        speed = { from -> if (from == 0L) 400_000 else Int.MAX_VALUE }
        load(parts = 2).run()
        assertArrayEquals(body, file.readBytes())
        assertTrue("$asked", asked.size > 2)
    }

    @Test fun goesOnWhereItStopped() = runBlocking {
        speed = { 1_000_000 }
        val job = launch(Dispatchers.Default) { load(parts = 4).run() }
        delay(900)
        val before = System.nanoTime()
        job.cancelAndJoin()
        assertTrue("stops at once", (System.nanoTime() - before) / 1_000_000 < 1500)
        assertTrue(SplitDownload.begun(file))
        val had = asked.toList()
        asked.clear(); speed = { Int.MAX_VALUE }
        load(parts = 4).run()
        assertArrayEquals(body, file.readBytes())
        val again = asked.sumOf { it.last - it.first + 1 }
        assertTrue("asked for $again of ${body.size} bytes after $had", again < body.size * 9L / 10)
    }

    @Test fun anotherFileOnTheSiteStartsAgain() = runBlocking {
        speed = { 1_000_000 }
        val job = launch(Dispatchers.Default) { load(parts = 4).run() }
        delay(700); job.cancelAndJoin()
        // what is there is of a file with another checksum
        val notes = File(file.path + ".parts")
        notes.writeText(notes.readText().replace(sha!!, "0".repeat(64)))
        asked.clear(); speed = { Int.MAX_VALUE }
        load(parts = 4).run()
        assertArrayEquals(body, file.readBytes())
        assertTrue(asked.sumOf { it.last - it.first + 1 } >= body.size)
    }

    @Test fun aDamagedFileIsNotKept() = runBlocking {
        sha = "1".repeat(64)
        try { load().run(); fail("it should notice") } catch (e: DownloadStopped) { assertTrue(e.message!!.contains("damaged")) }
        assertFalse(file.exists() || SplitDownload.begun(file))
    }

    @Test fun withoutAChecksumTheSizeHasToDo() = runBlocking { sha = null; load().run(); assertArrayEquals(body, file.readBytes()) }

    @Test fun aMissingFileIsToldAtOnce() = runBlocking {
        missing = true
        try { load(giveUp = 60_000).run(); fail() } catch (e: DownloadStopped) { assertTrue(e.message!!.contains("404")) }
    }

    @Test fun givesUpButKeepsWhatHasCome() = runBlocking {
        speed = { 1_000_000 }
        val job = launch(Dispatchers.Default) { runCatching { load(parts = 4, giveUp = 300).run() }.exceptionOrNull().let { assertTrue("$it", it is DownloadStopped && it.message!!.contains("go on")) } }
        delay(600); server.close(); speed = { throw IOException("the site is gone") }
        job.join()
        assertTrue(SplitDownload.begun(file))
    }

    @Test fun waitsForTheNetwork() = runBlocking {
        var online = false
        val job = launch(Dispatchers.Default) { load(giveUp = 200, wait = { while (!online) delay(20) }).run() }
        delay(1300)
        assertTrue("still waiting, and hasn't given up", job.isActive && asked.isEmpty())
        online = true
        job.join()
        assertArrayEquals(body, file.readBytes())
    }

    @Test fun wordsForSpeedAndTime() {
        assertEquals("8.2 MB/s", speedText(8_200_000)); assertEquals("640 kB/s", speedText(640_000))
        assertEquals("about 3 min left", timeText(1_400_000_000, 8_000_000)); assertEquals("", timeText(100, 0))
        assertEquals("about 1 h 6 min left", timeText(4_000_000_000, 1_000_000))
    }
}
