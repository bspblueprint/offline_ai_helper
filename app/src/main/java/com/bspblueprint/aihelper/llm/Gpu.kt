package com.bspblueprint.aihelper.llm

/** One way to share a model between the processor and the graphics chip, as it was tried on this phone. [layers] is what the chip gets. */
data class GpuTry(val layers: Int, val speed: Speed?, val same: Double, val problem: String = "") {
    override fun toString() = listOf(layers, speed?.read ?: 0.0, speed?.write ?: 0.0, same, problem.replace(Regex("[ \\n]+"), "_")).joinToString(" ")

    companion object {
        fun of(s: String): GpuTry? = runCatching {
            val v = s.trim().split(' ')
            GpuTry(v[0].toInt(), Speed(v[1].toDouble(), v[2].toDouble()).takeIf { it.write > 0 && it.read > 0 }, v[3].toDouble(), v.getOrElse(4) { "" }.replace('_', ' '))
        }.getOrNull()
    }
}

/** What trying the graphics chip gave: the processor's speed in the same minutes, the chip's [name], and each try. [careful] is without a shortcut that some chips get wrong. */
data class GpuResult(val name: String, val cpu: Speed?, val tries: List<GpuTry>, val problem: String = "", val careful: Boolean = false) {
    /** The way to use it, or null for the processor alone. */
    val best: GpuTry? get() = cpu?.let { c -> tries.filter { right(it) && it.speed != null && seconds(it.speed) * CLEARLY <= seconds(c) }.minByOrNull { seconds(it.speed!!) } }

    /** True when it did its sums, but gave other words than the processor. */
    val wrong get() = best == null && tries.any { it.problem.isEmpty() && it.same < SAME }

    override fun toString() = (listOf(name.replace("\n", " "), "${cpu?.read ?: 0.0} ${cpu?.write ?: 0.0} ${if (careful) 1.0 else 0.0}", problem.replace("\n", " ")) + tries).joinToString("\n")

    companion object {
        /** The share of words that must be the ones the processor finds. Rounding alone changes a word now and then; a broken driver changes most. */
        const val SAME = 0.95
        /** Less than this isn't worth the trouble a driver can make. */
        const val CLEARLY = 1.10
        fun right(t: GpuTry) = t.same >= SAME && t.problem.isEmpty()
        /** What someone waits for: a question of 40 tokens read, and an answer of 80 written. */
        fun seconds(s: Speed) = 40 / s.read + 80 / s.write

        fun of(s: String?): GpuResult? = runCatching {
            val l = s!!.split('\n'); val c = l[1].split(' ').map { it.toDouble() }
            GpuResult(l[0], Speed(c[0], c[1]).takeIf { it.write > 0 }, l.drop(3).mapNotNull { GpuTry.of(it) }, l[2], c[2] == 1.0)
        }.getOrNull()

        /** How many of the words are the same. */
        fun same(a: IntArray, b: IntArray): Double = if (a.isEmpty() || a.size != b.size) 0.0 else a.indices.count { a[it] == b[it] }.toDouble() / a.size
    }
}
