package com.bspblueprint.aihelper

import android.app.DownloadManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.delay
import java.io.File

/** Where a download stands. [failed] holds why it stopped, if it did. */
data class Fetching(
    val done: Long, val total: Long, val finished: Boolean, val failed: String?, val paused: Boolean,
    /** For a download in parts: bytes a second, the parts, and whether the whole file is being checked. */
    val speed: Long = 0, val parts: List<PartShare> = emptyList(), val checking: Boolean = false,
) {
    val percent get() = if (total > 0) (done * 100 / total).toInt() else 0
}

/**
 * Downloads the voices with Android's own download service, so a download goes on in the background and after a network drop.
 * The models are much bigger and come in parts, see [SplitDownload].
 * Files go in the app's own folder, which needs no storage permission and is removed with the app.
 */
class Fetcher(private val context: Context) {
    private val dm = context.getSystemService(DownloadManager::class.java)

    val dir: File get() = (context.getExternalFilesDir("models") ?: File(context.filesDir, "models")).apply { mkdirs() }

    fun start(url: String, fileName: String, title: String, wifiOnly: Boolean = false): Long {
        File(dir, fileName).delete()
        val req = DownloadManager.Request(Uri.parse(url))
            .setTitle(title)
            .setDescription("For offline use")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, "models", fileName)
            .setAllowedOverMetered(!wifiOnly)
            .setAllowedOverRoaming(false)
        return dm.enqueue(req)
    }

    /** Comes back when the phone has internet that isn't roaming. */
    suspend fun awaitNetwork() {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        while (true) {
            val can = cm.getNetworkCapabilities(cm.activeNetwork)
            if (can != null && can.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && (Build.VERSION.SDK_INT < 28 || can.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING))) return
            delay(1500)
        }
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
        /** True if the file starts like a model in the form that its name promises. */
        fun looksLikeModel(f: File, name: String): Boolean {
            val mark = if (name.endsWith(".litertlm")) "LITERTLM" else "GGUF"
            return f.isFile && f.length() > 1_000_000 && f.inputStream().use { s -> val b = ByteArray(mark.length); s.read(b) == b.size && String(b, Charsets.US_ASCII) == mark }
        }
    }
}
