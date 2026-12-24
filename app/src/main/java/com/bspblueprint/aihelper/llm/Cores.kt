package com.bspblueprint.aihelper.llm

import java.io.File

/**
 * How many processor cores should write an answer. Phones have fast cores and slow ones, and every step of the model waits for its
 * slowest core, so the slow ones are better left out: a Realme X has 2 fast and 6 slow, a Pixel 9a has 4 fast and 4 slow.
 */
object Cores {
    /** [topSpeeds] holds the highest speed of each core. The cores faster than the slowest kind count, from 2 to 4. */
    fun count(topSpeeds: List<Long>): Int {
        if (topSpeeds.isEmpty()) return 4
        val slowest = topSpeeds.min()
        val fast = topSpeeds.count { it > slowest }.takeIf { it > 0 } ?: topSpeeds.size
        return fast.coerceIn(2, 4)
    }

    /** The count for this phone, or 4 when Android doesn't tell the speeds. */
    fun fast(): Int = count((0 until Runtime.getRuntime().availableProcessors()).mapNotNull {
        runCatching { File("/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
    })
}
