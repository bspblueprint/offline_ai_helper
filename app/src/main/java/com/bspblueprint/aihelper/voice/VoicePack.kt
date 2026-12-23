package com.bspblueprint.aihelper.voice

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream

/** The downloaded pack can't be read, so it has to be downloaded again. Anything else that goes wrong keeps the download. */
class DamagedPack(why: String, cause: Throwable? = null) : IOException(why, cause)

/**
 * One voice download, a .tar.bz2 of [bytes] bytes. The app needs only [files] (name to size) of it.
 * [readTo] is about how many bytes of the pack must be read to reach the last of them.
 */
class VoicePack(val key: String, val title: String, val url: String, val bytes: Long, val readTo: Long, val files: Map<String, Long>) {
    val archiveName = "$key.tar.bz2"

    /** The files that are missing from [dir], or were cut short when the app was closed while unpacking. */
    fun missing(dir: File): Set<String> = files.filter { (name, size) -> File(dir, name).length() != size }.keys

    fun ready(dir: File) = missing(dir).isEmpty()

    /**
     * Unpacks the missing files into [into], and stops at the last one: a pack can hold hundreds of MB more that the app
     * doesn't need, and a phone takes minutes to read through those. [progress] gets 0 to 1 all the way, and may throw to stop.
     */
    fun unpack(archive: File, into: File, progress: (Float) -> Unit = {}) {
        val left = missing(into).toMutableSet()
        if (left.isEmpty()) return
        val raw = FileInputStream(archive)
        val buf = ByteArray(1 shl 16)
        raw.use {
            val tar = reading { TarArchiveInputStream(BZip2CompressorInputStream(raw.buffered(1 shl 16))) }
            while (left.isNotEmpty()) {
                val e = reading { tar.nextEntry } ?: throw DamagedPack("${left.first()} isn't in the pack")
                val name = e.name.substringAfterLast('/')
                val wanted = !e.isDirectory && name in left
                val out: OutputStream? = if (wanted) File(into, name).outputStream() else null
                // files that aren't needed are read here too, so that progress doesn't stand still
                out.use {
                    while (true) {
                        val n = reading { tar.read(buf) }
                        if (n < 0) break
                        out?.write(buf, 0, n)
                        progress((raw.channel.position().toFloat() / readTo).coerceAtMost(1f))
                    }
                }
                if (!wanted) continue
                if (File(into, name).length() != files[name]) throw DamagedPack("$name has the wrong size")
                left -= name
            }
        }
    }

    private inline fun <T> reading(block: () -> T): T =
        try { block() } catch (e: Exception) { throw DamagedPack(e.message ?: "unreadable", e) }
}
