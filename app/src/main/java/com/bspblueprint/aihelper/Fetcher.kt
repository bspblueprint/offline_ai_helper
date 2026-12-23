package com.bspblueprint.aihelper

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException

/** Where a download stands. [failed] holds why it stopped, if it did. */
data class Fetching(val done: Long, val total: Long, val finished: Boolean, val failed: String?, val paused: Boolean) {
    val percent get() = if (total > 0) (done * 100 / total).toInt() else 0
}

/**
 * Downloads big files with Android's own download service, so a download goes on in the background and after a network drop.
 * Files go in the app's own folder, which needs no storage permission and is removed with the app.
 */
class Fetcher(private val context: Context) {
    private val dm = context.getSystemService(DownloadManager::class.java)

    val dir: File get() = (context.getExternalFilesDir("models") ?: File(context.filesDir, "models")).apply { mkdirs() }

    fun start(url: String, fileName: String, title: String): Long {
        File(dir, fileName).delete()
        val req = DownloadManager.Request(Uri.parse(url))
            .setTitle(title)
            .setDescription("For offline use")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, "models", fileName)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
        return dm.enqueue(req)
    }

    fun cancel(id: Long) { if (id >= 0) dm.remove(id) }

    /** Null when Android no longer knows the download. */
    fun state(id: Long): Fetching? {
        if (id < 0) return null
        dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
            if (!c.moveToFirst()) return null
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            return when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> Fetching(total, total, true, null, false)
                DownloadManager.STATUS_FAILED -> Fetching(done, total, true, whyFailed(reason), false)
                DownloadManager.STATUS_PAUSED -> Fetching(done, total, false, null, true)
                else -> Fetching(done, total, false, null, false)
            }
        }
        return null
    }

    private fun whyFailed(reason: Int) = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "The phone is out of space."
        DownloadManager.ERROR_HTTP_DATA_ERROR, DownloadManager.ERROR_CANNOT_RESUME -> "The connection broke. Try again."
        in 400..599 -> "The download site answered $reason. Try again later."
        else -> "The download stopped ($reason). Try again."
    }

    companion object {
        /** Unpacks a .tar.bz2 into [into], keeping only the files [keep] accepts. Returns the files written. */
        fun untarBz2(archive: File, into: File, keep: (String) -> Boolean, progress: (String) -> Unit = {}): List<File> {
            val out = mutableListOf<File>()
            val root = into.canonicalFile
            TarArchiveInputStream(BZip2CompressorInputStream(archive.inputStream().buffered(1 shl 16))).use { tar ->
                while (true) {
                    val e = tar.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name.substringAfterLast('/')
                    if (!keep(e.name)) continue
                    val f = File(root, name).canonicalFile
                    if (f.parentFile != root) throw IOException("unexpected path ${e.name}")
                    progress(name)
                    f.outputStream().buffered(1 shl 16).use { tar.copyTo(it) }
                    out += f
                }
            }
            return out
        }

        /** True if the file starts like a GGUF model. */
        fun looksLikeGguf(f: File): Boolean = f.isFile && f.length() > 1_000_000 && f.inputStream().use { s ->
            val b = ByteArray(4); s.read(b) == 4 && String(b, Charsets.US_ASCII) == "GGUF"
        }
    }
}
