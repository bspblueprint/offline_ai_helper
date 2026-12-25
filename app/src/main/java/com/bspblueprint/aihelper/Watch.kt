package com.bspblueprint.aihelper

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.bspblueprint.aihelper.llm.Hardware
import com.bspblueprint.aihelper.llm.Way
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.abs

/** Watches what the phone does while a model works: on which cores its threads really run, at which clock, and what holds them back. */
class Watch(private val context: Context) {
    private val top = topSpeeds()
    private val busy = LongArray(top.size)
    private val clock = LongArray(top.size); private val ticks = IntArray(top.size)
    private val limit = LongArray(top.size) { Long.MAX_VALUE }
    private val last = HashMap<String, Long>()
    private val over = AtomicBoolean(false)
    private var worker: Thread? = null
    private val power = context.getSystemService(PowerManager::class.java)
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val watts = mutableListOf<Double>()
    private var faults = 0L
    private var heatBefore = Float.NaN

    fun start() {
        faults = majorFaults(); heatBefore = heat(power)
        worker = thread(name = "watch") {
            var n = 0
            look()
            busy.fill(0)
            while (!over.get()) { Thread.sleep(100); runCatching { look() }; if (n++ % 5 == 0) runCatching { watt() } }
        }
    }

    private fun look() {
        val works = BooleanArray(top.size)
        File("/proc/self/task").list().orEmpty().forEach { t ->
            val f = read("/proc/self/task/$t/stat")?.substringAfterLast(')')?.trim()?.split(' ') ?: return@forEach
            val used = f[11].toLong() + f[12].toLong(); val core = f[36].toInt()
            val more = used - (last.put(t, used) ?: used)
            if (more > 0 && core in busy.indices) { busy[core] += more; if (more >= 5) works[core] = true }
        }
        for (i in top.indices) {
            // the clock counts only while the model's threads are on that core
            if (works[i]) read("${cpu(i)}/scaling_cur_freq")?.toLongOrNull()?.let { clock[i] += it; ticks[i]++ }
            read("${cpu(i)}/scaling_max_freq")?.toLongOrNull()?.let { if (it < limit[i]) limit[i] = it }
        }
    }

    private fun watt() {
        val now = battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val volt = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        if (now != Long.MIN_VALUE && volt > 0) watts += abs(now / 1e6 * volt / 1000.0)
    }

    fun end(boost: String): Hardware {
        over.set(true); worker?.join()
        val all = busy.sum().coerceAtLeast(1)
        val kinds = top.indices.groupBy { top[it] }.toSortedMap()
        val used = kinds.values.mapNotNull { cores -> (cores.sumOf { busy[it] } * 100 / all).takeIf { it > 0 }?.let { "$it% on ${names(cores)}" } }
        val clocks = kinds.mapNotNull { (max, cores) ->
            val n = cores.sumOf { ticks[it] }
            if (n < 3) null else "%.1f of %.1f GHz on ${names(cores)}".format(cores.sumOf { clock[it] } / n / 1e6, max / 1e6)
        }
        val held = kinds.mapNotNull { (max, cores) -> cores.minOf { limit[it] }.takeIf { it < max * 0.97 }?.let { "${names(cores)} held to %.1f GHz".format(it / 1e6) } }
        val warm = heat(power); val status = if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else 0
        val mem = read("/proc/self/status").orEmpty().lines()
        fun mb(key: String) = mem.firstOrNull { it.startsWith("$key:") }?.filter { it.isDigit() }?.toLongOrNull()?.div(1000) ?: 0
        val free = read("/proc/meminfo").orEmpty().lines().firstOrNull { it.startsWith("MemAvailable:") }?.filter { it.isDigit() }?.toLongOrNull()?.div(1000) ?: 0
        return Hardware(
            cores = used.joinToString(", "), clocks = clocks.joinToString(", ").ifEmpty { "Android doesn't tell" }, limit = held.joinToString(", "),
            heat = (if (status > 0) "Android slows the phone (level $status)" else "") + (if (!warm.isNaN()) (if (status > 0) ", " else "") + "%.0f%% to %.0f%% of the limit".format(heatBefore * 100, warm * 100) else ""),
            power = listOfNotNull(watts.takeIf { it.isNotEmpty() }?.let { "%.1f W".format(it.average()) }, if (power.isPowerSaveMode) "battery saver is ON" else null, boost.ifEmpty { null }).joinToString(", "),
            memory = "${mb("VmRSS")} MB used, ${mb("VmSwap")} MB swapped out, ${majorFaults() - faults} waits for storage, $free MB free",
        )
    }

    private fun names(cores: List<Int>) = "cores ${Way.coreNames(cores.fold(0L) { m, i -> m or (1L shl i) })}"

    companion object {
        private fun read(path: String) = runCatching { File(path).readText().trim() }.getOrNull()
        private fun cpu(i: Int) = "/sys/devices/system/cpu/cpu$i/cpufreq"
        private fun majorFaults() = read("/proc/self/stat")?.substringAfterLast(')')?.trim()?.split(' ')?.getOrNull(9)?.toLongOrNull() ?: 0

        /** The highest clock of each core in kHz, or 0 when Android doesn't tell. */
        fun topSpeeds(): List<Long> = (0 until Runtime.getRuntime().availableProcessors()).map { read("${cpu(it)}/cpuinfo_max_freq")?.toLongOrNull() ?: 0 }

        /** How close the phone is to being slowed down for its heat: 1 is there. */
        fun heat(power: PowerManager): Float = if (Build.VERSION.SDK_INT >= 30) runCatching { power.getThermalHeadroom(0) }.getOrDefault(Float.NaN) else Float.NaN

        /** The cores that Android lets this process use, and the group it is in. */
        fun allowed(): String = (read("/proc/self/status").orEmpty().lines().firstOrNull { it.startsWith("Cpus_allowed_list:") }?.substringAfter(':')?.trim() ?: "?") + (read("/proc/self/cpuset")?.let { " ($it)" } ?: "")

        /** Which of the instructions that matter for models the processor has. */
        fun features(): String {
            val has = read("/proc/cpuinfo").orEmpty().lines().filter { it.startsWith("Features") }.map { it.substringAfter(':').trim().split(' ').toSet() }.reduceOrNull { a, b -> a intersect b }.orEmpty()
            return listOf("asimddp" to "dotprod", "i8mm" to "i8mm", "sve2" to "SVE2", "sme" to "SME").joinToString(", ") { (k, n) -> "$n ${if (k in has) "yes" else "no"}" }
        }
    }
}
