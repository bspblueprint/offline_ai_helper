package com.bspblueprint.aihelper.phone

import android.app.ActivityManager
import android.app.AlarmManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.text.format.DateFormat
import java.util.Locale
import java.util.TimeZone

/** Reads the phone's own facts. None of them needs a permission that Android asks about, and none leaves the phone. */
class Phone(private val context: Context) {
    fun now(): PhoneNow {
        val battery = context.getSystemService(BatteryManager::class.java)
        val disk = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val memory = memory()
        return PhoneNow(
            time = System.currentTimeMillis(), zone = TimeZone.getDefault(), clock24 = DateFormat.is24HourFormat(context),
            battery = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }, charging = battery?.isCharging == true,
            freeStorage = disk?.availableBytes, storage = disk?.totalBytes, freeMemory = memory.availMem, memory = memory.totalMem,
            network = network(),
            model = if (Build.MODEL.startsWith(Build.MANUFACTURER, true)) Build.MODEL else "${Build.MANUFACTURER} ${Build.MODEL}",
            android = Build.VERSION.RELEASE, language = Locale.getDefault().getDisplayName(Locale.ENGLISH),
            alarm = runCatching { context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime }.getOrNull(),
        )
    }

    /** True in Android's battery saver, which slows the processor. */
    fun savesPower(): Boolean = context.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode

    /** True during a phone call, and while another app plays a video, music or a game that the microphone hears too. With headphones it doesn't. */
    fun othersAreHeard(): Boolean {
        val audio = context.getSystemService(AudioManager::class.java)
        if (audio.mode != AudioManager.MODE_NORMAL) return true
        return audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA || it.audioAttributes.usage == AudioAttributes.USAGE_GAME } &&
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none { it.type in HEADPHONES }
    }

    private companion object {
        // Bluetooth doesn't tell headphones from a loudspeaker; most are headphones
        val HEADPHONES = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET)
    }

    fun memory() = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }

    /** The network that reaches the internet, or null when none does. */
    fun network(): String? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val can = cm.getNetworkCapabilities(cm.activeNetwork) ?: return null
        when {
            !can.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) || !can.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> null
            can.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            can.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
            else -> "another network"
        }
    }.getOrNull()
}
