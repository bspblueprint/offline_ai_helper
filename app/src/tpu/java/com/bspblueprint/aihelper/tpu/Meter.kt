package com.bspblueprint.aihelper.tpu

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import com.bspblueprint.aihelper.Watch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.abs

/** What the phone used while something worked. [watts] is 0 while it is being charged: Android then only tells what the charger gives. */
data class Used(val watts: Double, val seconds: Double, val warmer: Double, val battery: Double, val heatFrom: Float, val heatTo: Float, val charging: Boolean, val leastFreeMb: Long) {
    val joules get() = watts * seconds
}

/** Watches the whole phone, not one process: with the TPU, most of the work and some of the memory are in Google's service. */
class Meter(private val context: Context) {
    private val battery = context.getSystemService(BatteryManager::class.java); private val power = context.getSystemService(PowerManager::class.java)
    private val over = AtomicBoolean(false); private val watts = mutableListOf<Double>()
    @Volatile private var least = Long.MAX_VALUE
    private var began = 0L; private var warm = 0.0; private var heat = Float.NaN; private var worker: Thread? = null

    private fun now() = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    private fun Intent?.degrees() = (this?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
    private fun Intent?.charging() = (this?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

    fun start(): Meter {
        began = SystemClock.elapsedRealtime(); warm = now().degrees(); heat = Watch.heat(power)
        worker = thread(name = "meter") {
            while (!over.get()) {
                runCatching {
                    val i = now(); val amps = battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW); val volts = i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
                    if (!i.charging() && amps != Long.MIN_VALUE && amps != 0L && volts > 0) synchronized(watts) { watts += abs(amps / 1e6 * volts / 1000.0) }
                    least = minOf(least, freeMb())
                }
                Thread.sleep(500)
            }
        }
        return this
    }

    fun end(): Used {
        over.set(true); worker?.join(); val i = now(); val w = synchronized(watts) { if (watts.isEmpty() || i.charging()) 0.0 else watts.average() }
        return Used(w, (SystemClock.elapsedRealtime() - began) / 1000.0, i.degrees() - warm, i.degrees(), heat, Watch.heat(power), i.charging(), least)
    }

    companion object {
        /** The memory that Android could still give to apps. */
        fun freeMb() = runCatching { File("/proc/meminfo").readLines().first { it.startsWith("MemAvailable:") }.filter { it.isDigit() }.toLong() / 1000 }.getOrDefault(0)
        /** The memory of one of the app's own processes that isn't just a file in the page cache. */
        fun ofProcess(pid: Int) = runCatching { File("/proc/$pid/status").readLines().filter { it.startsWith("RssAnon:") || it.startsWith("RssShmem:") || it.startsWith("VmSwap:") }.sumOf { l -> l.filter { it.isDigit() }.toLong() } / 1000 }.getOrDefault(0)
    }
}
