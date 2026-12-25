package com.bspblueprint.aihelper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log

/**
 * Keeps the models in memory while another app is in front. It does nothing itself, and the models take no battery while they wait.
 * Without it Android ends the app soon after someone leaves it, because the models are big, and the next question waits for loading.
 */
class ReadyService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == FREE) { (application as AiApp).hub.rest(); stopSelf(); return START_NOT_STICKY }
        try { startForeground(ID, note()) } catch (e: Exception) { Log.w("AiHelper", "ready notice", e); stopSelf() }
        return START_NOT_STICKY
    }

    /** Swiped away from the list of open apps: that means close it. */
    override fun onTaskRemoved(rootIntent: Intent?) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }

    private fun note(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Ready to answer", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val free = PendingIntent.getService(this, 1, Intent(this, ReadyService::class.java).setAction(FREE), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_chip)
            .setContentTitle("Thunai is ready")
            .setContentText("The models stay loaded, so answers start at once.")
            .setOngoing(true).setShowWhen(false).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Free the memory", free).build())
            .build()
    }

    companion object {
        const val ID = 2
        private const val CHANNEL = "ready"
        private const val FREE = "free"

        /** Android allows this only while the app is on the screen. */
        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, ReadyService::class.java)) }.onFailure { Log.w("AiHelper", "ready service", it) }
        }

        fun stop(context: Context) { context.stopService(Intent(context, ReadyService::class.java)) }
    }
}
