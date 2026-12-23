package com.bspblueprint.aihelper.llm

import java.util.Locale

/** One timed run of the speed test. [code] is 0 when it finished; [same] is how many word pieces it picked like the run before it. */
data class Run(val code: Int, val read: Int, val readMs: Long, val written: Int, val writeMs: Long, val same: Int) {
    val readPerSecond get() = if (readMs > 0) read * 1000.0 / readMs else 0.0
    val writePerSecond get() = if (writeMs > 0) written * 1000.0 / writeMs else 0.0
}

/** The processor (CPU) and the graphics chip (GPU) doing the same work with the same model. */
data class Speed(val model: String, val cpu: Run, val gpu: Run) {
    enum class Verdict { Faster, Same, Slower, TooSlow, Wrong }

    /** Seconds for a usual turn: reading a new question, then writing an answer. */
    private fun turn(r: Run) = 60 / r.readPerSecond + 150 / r.writePerSecond

    /** How many times faster the GPU is for a usual turn; below 1 it is slower. */
    val times: Double get() = if (gpu.written == 0 || cpu.written == 0) 0.0 else turn(cpu) / turn(gpu)

    val verdict: Verdict get() = when {
        gpu.written == 0 -> Verdict.TooSlow
        // both wrote the same text, so nearly every pick should agree; small rounding differences are normal
        gpu.same * 10 < gpu.written * 7 -> Verdict.Wrong
        times >= 1.15 -> Verdict.Faster
        times <= 0.87 -> Verdict.Slower
        else -> Verdict.Same
    }

    fun advice(): String = when (verdict) {
        Verdict.Faster -> "The GPU is ${n(times)} times faster on this phone. Turn it on."
        Verdict.Same -> "They are about the same on this phone. Keep the GPU off: the CPU is the safer choice."
        Verdict.Slower -> "The CPU is ${n(1 / times)} times faster on this phone. Keep the GPU off."
        Verdict.TooSlow -> "The GPU was too slow to finish the test. Keep it off."
        Verdict.Wrong -> "The GPU wrote wrong words on this phone. Keep it off."
    }

    /** One line for each, in words, because a word is about 1.3 word pieces. */
    fun lines(): List<String> = listOf("CPU" to cpu, "GPU" to gpu).map { (name, r) ->
        "$name: writes ${n(r.writePerSecond * 0.75)} words/s, reads ${n(r.readPerSecond * 0.75)} words/s"
    }

    fun save(): String = (listOf(model) + listOf(cpu, gpu).flatMap { listOf(it.code, it.read, it.readMs, it.written, it.writeMs, it.same) }).joinToString("|")

    companion object {
        private fun n(x: Double) = String.format(Locale.US, "%.1f", x)

        fun parse(s: String?): Speed? = runCatching {
            val p = s!!.split("|")
            fun run(i: Int) = Run(p[i].toInt(), p[i + 1].toInt(), p[i + 2].toLong(), p[i + 3].toInt(), p[i + 4].toLong(), p[i + 5].toInt())
            Speed(p[0], run(1), run(7))
        }.getOrNull()
    }
}
