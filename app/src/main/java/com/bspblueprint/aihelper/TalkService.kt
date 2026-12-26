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
import com.bspblueprint.aihelper.ui.Bubble
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Lets the live chat go on while another app is in front. It runs from the live chat's beginning to its end and never else: Android gives an app
 * that isn't on the screen no sound from the microphone, unless a service like this one began while the app still was, with a notification.
 * Behind another app it shows the [Bubble].
 */
class TalkService : Service() {
    private val hub get() = (application as AiApp).hub
    private val scope = MainScope()
    private var looking: Job? = null
    private var bubble: Bubble? = null
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == END) hub.endCall()
        if (!hub.callOn) { end(); return START_NOT_STICKY }
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(ID, note())
        } catch (e: Exception) {
            // the live chat then works as it did before: only while the app is on the screen
            Log.w("AiHelper", "live chat notice", e); end(); return START_NOT_STICKY
        }
        now = this
        // with the screen off the processor would go to sleep in the middle of an answer
        if (awake == null) awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "thunai:talk").apply { setReferenceCounted(false); acquire() }
        behind(!hub.onScreen)
        return START_NOT_STICKY
    }

    /** Another app came to the front, or Thunai came back. */
    fun behind(yes: Boolean) {
        looking?.cancel()
        if (!yes) { bubble?.remove(); bubble = null; return }
        looking = scope.launch {
            // it may be allowed only now, on Android's own page for that
            while (!Bubble.allowed(this@TalkService)) delay(1000)
            if (bubble == null) bubble = Bubble(this@TalkService, hub).takeIf { it.show() }
        }
    }

    /** Swiped away from the list of open apps: that means close it. */
    override fun onTaskRemoved(rootIntent: Intent?) { hub.endCall(); end() }

    override fun onDestroy() { end(); scope.cancel(); super.onDestroy() }

    private fun end() {
        if (now === this) now = null
        behind(false)
        awake?.release(); awake = null
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    private fun note(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Live chat", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val end = PendingIntent.getService(this, 1, Intent(this, TalkService::class.java).setAction(END), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Live chat is on")
            .setContentText("Thunai hears you. Tap to go back to it.")
            .setOngoing(true).setShowWhen(false)
            .setContentIntent(PendingIntent.getActivity(this, 0, back(this), PendingIntent.FLAG_IMMUTABLE))
            .addAction(Notification.Action.Builder(null, "End", end).build())
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }

    companion object {
        const val ID = 3
        private const val CHANNEL = "talk"
        private const val END = "end"

        /** The service while it runs, or null. The live chat hears behind another app only while there is one. */
        var now: TalkService? = null; private set

        /** Brings Thunai back to the front, as it was. */
        fun back(context: Context): Intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Android gives the microphone only to a service that begins while the app is on the screen. */
        fun start(context: Context) {
            // not startForegroundService: a live chat that ends at once would end the app with that
            runCatching { context.startService(Intent(context, TalkService::class.java)) }.onFailure { Log.w("AiHelper", "live chat service", it) }
        }

        fun stop() { now?.end() }
    }
}
