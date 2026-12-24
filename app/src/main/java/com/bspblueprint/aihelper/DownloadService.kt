package com.bspblueprint.aihelper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the app going while models download, also with the screen off or another app in front, and shows how far they are. */
class DownloadService : Service() {
    private val scope = MainScope()
    private var showing = false
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val hub = (application as AiApp).hub
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, note(hub), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, note(hub))
        } catch (e: Exception) {
            // Android doesn't allow it just now; the download goes on for as long as the app is open
            Log.w("AiHelper", "download notice", e); stopSelf(); return START_NOT_STICKY
        }
        if (!showing) {
            showing = true
            awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "thunai:download").apply { setReferenceCounted(false) }
            scope.launch {
                val notices = getSystemService(NotificationManager::class.java)
                while (hub.splitting) {
                    // a few minutes at a time, so that it can never be forgotten
                    awake?.acquire(5 * 60_000L)
                    notices.notify(ID, note(hub))
                    delay(1000)
                }
                end()
            }
        }
        return START_STICKY
    }

    private fun end() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Android 15 lets this run for 6 hours a day. What has come is kept, and goes on when the app is opened. */
    override fun onTimeout(startId: Int, fgsType: Int) = end()

    override fun onDestroy() {
        scope.cancel()
        awake?.release()
        super.onDestroy()
    }

    private fun note(hub: Hub): Notification {
        val all = hub.downloads.values
        val total = all.sumOf { it.total }.coerceAtLeast(1)
        val percent = (all.sumOf { it.done } * 100 / total).toInt()
        val speed = all.sumOf { it.speed }
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading Thunai’s models: $percent%")
            .setContentText(if (all.isNotEmpty() && all.all { it.paused }) "Waiting for the network" else if (all.any { it.checking }) "Checking the files" else if (speed > 0) speedText(speed) else "Starting")
            .setProgress(100, percent, false)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .build()
    }

    companion object {
        private const val ID = 1
        private const val CHANNEL = "downloads"

        /** Android allows this only while the app is on the screen. */
        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, DownloadService::class.java)) }.onFailure { Log.w("AiHelper", "download service", it) }
        }
    }
}

/** "8.2 MB/s" */
fun speedText(bytes: Long) = if (bytes >= 1_000_000) "%.1f MB/s".format(bytes / 1e6) else "${bytes / 1000} kB/s"

/** "about 3 min left", or nothing when there is no telling. */
fun timeText(left: Long, speed: Long): String {
    if (speed < 10_000 || left <= 0) return ""
    val s = left / speed
    return when { s < 60 -> "less than a minute left"; s < 3600 -> "about ${(s + 30) / 60} min left"; else -> "about ${s / 3600} h ${s % 3600 / 60} min left" }
}
