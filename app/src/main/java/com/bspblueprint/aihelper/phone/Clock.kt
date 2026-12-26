package com.bspblueprint.aihelper.phone

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.Settings
import android.util.Log
import com.bspblueprint.aihelper.phone.ClockTalk.Act
import com.bspblueprint.aihelper.phone.ClockTalk.Result
import kotlinx.coroutines.delay

/** Sets alarms and timers in the phone's own Clock app, which rings them. Thunai itself keeps none. */
class Clock(private val context: Context) {
    private var lastAt = -APART_MS

    /** [onScreen]: Android lets an app open another one only then, or when it may draw over other apps. It says nothing when it doesn't. */
    suspend fun set(act: Act, onScreen: Boolean): Result {
        if (!onScreen && !Settings.canDrawOverlays(context)) return Result.Behind
        val before = next()
        val intent = when (act) {
            is Act.Alarm -> Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, act.hour).putExtra(AlarmClock.EXTRA_MINUTES, act.minute)
                .apply { if (act.days.isNotEmpty()) putExtra(AlarmClock.EXTRA_DAYS, ArrayList(act.days.sorted())); if (act.label.isNotEmpty()) putExtra(AlarmClock.EXTRA_MESSAGE, act.label) }
            is Act.Timer -> Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, act.seconds).apply { if (act.label.isNotEmpty()) putExtra(AlarmClock.EXTRA_MESSAGE, act.label) }
            else -> return Result.NoApp
        }.putExtra(AlarmClock.EXTRA_SKIP_UI, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        intent.setPackage(app(intent) ?: return Result.NoApp)
        // Google's Clock app loses a second request that comes while the first one is still being taken, as seen on Android 15
        while (SystemClock.elapsedRealtime() - lastAt < APART_MS) delay(50)
        lastAt = SystemClock.elapsedRealtime()
        try { context.startActivity(intent) } catch (e: Exception) { Log.w("AiHelper", "the clock refused", e); return Result.Refused }
        if (act !is Act.Alarm) return Result.Taken
        // the Clock app doesn't answer, but Android tells when the next alarm rings, and only that
        if (before != null && before / 60_000 < act.at / 60_000) return Result.Hidden
        val end = SystemClock.elapsedRealtime() + WAIT_MS
        while (true) {
            val at = next()
            if (at != null && at / 60_000 == act.at / 60_000) return Result.Set
            if (SystemClock.elapsedRealtime() > end) return Result.Missing
            delay(100)
        }
    }

    private fun next(): Long? = runCatching { context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime }.getOrNull()

    /** The Clock app. With several on the phone Android would ask which one each time, so the one that came with the phone is taken. */
    private fun app(intent: Intent): String? {
        val pm = context.packageManager
        val found: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= 33) pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())) else pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        val apps = found.mapNotNull { it.activityInfo?.applicationInfo }.distinctBy { it.packageName }
        // the one that was picked as "Always"
        val usual = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        return (apps.find { it.packageName == usual } ?: apps.find { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 } ?: apps.firstOrNull())?.packageName
    }

    private companion object { const val WAIT_MS = 3000L; const val APART_MS = 2000L }
}
