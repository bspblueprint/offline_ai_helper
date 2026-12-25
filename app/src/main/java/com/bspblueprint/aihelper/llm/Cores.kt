package com.bspblueprint.aihelper.llm

import java.io.File

/** Threads that work together: how many, and the cores they may use, one bit each. 0 leaves that to Android. */
data class Team(val count: Int, val cores: Long = 0) {
    override fun toString() = if (cores == 0L) "$count" else "$count on the fast cores"
}

/** Reading the question and writing the answer are different work: a slow core that helps with one can hold up the other. */
data class Threads(val write: Team, val read: Team)

/** Tokens a second. */
data class Speed(val read: Double, val write: Double)

/** What measuring on this phone gave: the picked [threads], and the speed with the usual ones and with these, measured in turns. */
data class Measured(val threads: Threads, val before: Speed, val now: Speed) {
    override fun toString() = listOf(threads.write.count, threads.write.cores, threads.read.count, threads.read.cores, before.read, before.write, now.read, now.write).joinToString(" ")

    companion object {
        fun of(s: String?): Measured? = runCatching {
            val v = s!!.split(' ')
            Measured(Threads(Team(v[0].toInt(), v[1].toLong()), Team(v[2].toInt(), v[3].toLong())), Speed(v[4].toDouble(), v[5].toDouble()), Speed(v[6].toDouble(), v[7].toDouble()))
        }.getOrNull()
    }
}

/**
 * Which processor cores should do the work. Phones have fast cores and slow ones, and every step of the model waits for its
 * slowest core, so the slow ones are mostly better left out: a Realme X has 2 fast and 6 slow, a Pixel 9a has 4 fast and 4 slow.
 */
class Cores(private val topSpeeds: List<Long>) {
    val speeds get() = topSpeeds
    private val slowest = topSpeeds.minOrNull() ?: 0
    private val fast = topSpeeds.indices.filter { topSpeeds[it] > slowest }

    /** The cores faster than the slowest kind count, from 2 to 4. 4 when Android doesn't tell the speeds. */
    val count: Int = if (topSpeeds.isEmpty()) 4 else (fast.size.takeIf { it > 0 } ?: topSpeeds.size).coerceIn(2, 4)

    /** What the app used before it measured: as many threads as fast cores, on whatever cores Android picks. */
    val usual = Team(count)

    /** What is worth measuring on this phone. [usual] comes first. */
    val teams: List<Team> = buildList {
        add(usual)
        if (fast.size in 2..topSpeeds.size - 1 && fast.size <= 62) {
            val mask = fast.fold(0L) { m, i -> m or (1L shl i) }
            add(Team(minOf(fast.size, 4), mask))
            if (fast.size >= 4) add(Team(3, mask))
        }
        // some slow cores as well: that can help with reading
        val all = topSpeeds.size
        if (count + 2 <= all) add(Team(count + 2))
        if (all in count + 3..8) add(Team(all))
    }

    companion object {
        fun ofThisPhone() = Cores((0 until Runtime.getRuntime().availableProcessors()).map {
            runCatching { File("/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull() ?: return Cores(emptyList())
        })

        /** Another team than [usual] is taken only when it was clearly faster: a few percent come and go with every measurement. */
        const val CLEARLY = 1.05

        /** The best team for writing and for reading. [measured] holds the best speed of each team. */
        fun best(usual: Team, measured: Map<Team, Speed>): Threads {
            val now = measured[usual] ?: return Threads(usual, usual)
            fun pick(of: (Speed) -> Double) = measured.entries.maxBy { of(it.value) }.let { if (of(it.value) >= of(now) * CLEARLY) it.key else usual }
            return Threads(pick { it.write }, pick { it.read })
        }
    }
}
