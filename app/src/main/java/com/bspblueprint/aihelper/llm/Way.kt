package com.bspblueprint.aihelper.llm

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * One way to make an answer on this phone: which engine, on what, and how. [id] is written down, so it must not change its meaning.
 * [LLAMA] runs Gemma 4 with llama.cpp on the processor, [LITE] with Google's LiteRT-LM.
 */
data class Way(
    val engine: String, val gpu: Boolean = false, val draft: Boolean = false, val team: Team = Team(4), val boost: Boolean = false,
    /** Another processor part of llama.cpp than the app's own choice. Only for comparing. */
    val build: String = "",
) {
    val id get() = listOf(engine, if (gpu) "gpu" else "cpu", if (draft) "draft" else "plain", team.count, team.cores, if (boost) "boost" else "usual", build).joinToString(":")

    val name: String get() = if (engine == PROBE) "The phone itself" else if (engine == LITE) "Gemma 4, " + (if (gpu) "graphics chip" else "processor") + (if (draft) " + guessing ahead" else "") + (when (build) { PHOTO_GPU -> ", photo on the graphics chip"; PHOTO_CPU -> ", photo on the processor"; else -> "" })
        else "Gemma 4 with llama.cpp, ${team.count} threads" + (if (team.cores != 0L) " on cores ${coreNames(team.cores)}" else "") + (if (boost) ", full clock asked" else "") + (when { "sve" in build || "9.0" in build -> ", SVE2 code"; "8.2" in build -> ", without i8mm"; else -> "" })

    companion object {
        /** Was "llama" as long as Qwen3.5 was run with it: what was measured then says nothing about Gemma. */
        const val LLAMA = "gemma-llama"
        const val LITE = "lite"
        /** Not a way to answer: looks at the cores, their clocks and the memory. */
        const val PROBE = "probe"
        /** Where the part that looks at photos works, for trying that. A failure with a photo is written down with [PHOTO_CPU]. */
        const val PHOTO_GPU = "photo-gpu"
        const val PHOTO_CPU = "photo-cpu"
        fun of(id: String): Way? = runCatching { val v = id.split(':'); require(v[0] in setOf(LLAMA, LITE, PROBE)); Way(v[0], v[1] == "gpu", v[2] == "draft", Team(v[3].toInt(), v[4].toLong()), v[5] == "boost", v.getOrElse(6) { "" }) }.getOrNull()
        fun coreNames(mask: Long): String { val on = (0 until 63).filter { mask shr it and 1L == 1L }; return if (on.size > 2 && on.last() - on.first() == on.size - 1) "${on.first()}-${on.last()}" else on.joinToString("+") }
    }
}

/** What the phone did while a way was tried. The text parts are for the result screen. */
data class Hardware(val cores: String = "", val clocks: String = "", val limit: String = "", val heat: String = "", val power: String = "", val memory: String = "")

/** What trying one [way] gave. [first] is the seconds to the first word of a short question, [words] the words a second after that. */
data class Tried(
    val way: Way, val first: Double = 0.0, val words: Double = 0.0, val read: Double = 0.0, val write: Double = 0.0, val loadSeconds: Double = 0.0,
    /** The checks that were answered right, by number, and how many there were. */
    val right: List<Int> = emptyList(), val asked: Int = 0,
    val problem: String = "", val hardware: Hardware = Hardware(), val answer: String = "", val wrong: String = "",
) {
    /** What someone waits for a usual answer of 60 words. */
    val seconds: Double get() = if (words > 0) first + 60 / words else Double.MAX_VALUE

    fun toJson(): JSONObject = JSONObject().put("way", way.id).put("first", first).put("words", words).put("read", read).put("write", write).put("load", loadSeconds)
        .put("right", JSONArray(right)).put("asked", asked).put("problem", problem).put("answer", answer).put("wrong", wrong)
        .put("hw", JSONArray(listOf(hardware.cores, hardware.clocks, hardware.limit, hardware.heat, hardware.power, hardware.memory)))

    companion object {
        fun of(o: JSONObject): Tried? = runCatching {
            val h = o.getJSONArray("hw"); val r = o.getJSONArray("right")
            Tried(Way.of(o.getString("way"))!!, o.getDouble("first"), o.getDouble("words"), o.getDouble("read"), o.getDouble("write"), o.getDouble("load"),
                (0 until r.length()).map { r.getInt(it) }, o.getInt("asked"), o.getString("problem"),
                Hardware(h.getString(0), h.getString(1), h.getString(2), h.getString(3), h.getString(4), h.getString(5)), o.getString("answer"), o.getString("wrong"))
        }.getOrNull()

        fun listOf(s: String?): List<Tried> = runCatching { val a = JSONArray(s!!); (0 until a.length()).mapNotNull { of(a.getJSONObject(it)) } }.getOrDefault(emptyList())
        fun text(l: List<Tried>): String = JSONArray().apply { l.forEach { put(it.toJson()) } }.toString()
    }
}

/** Which way answers. */
object Ways {
    /**
     * How Google's engine answers on a Pixel 9, best first. Fixed, and not looked for on each phone: on a Pixel 9a the graphics chip with guessing ahead
     * wrote 18.7 words a second with all numbers right, and the processor 11.2 and 8.8. When the chip fails, the processor takes over at once.
     */
    val LITE = listOf(Way(Way.LITE, gpu = true, draft = true, boost = true), Way(Way.LITE, draft = true, boost = true), Way(Way.LITE, boost = true))

    /** The best of [LITE] that hasn't failed here, by what is in [all]. Without [chip] only the processor. With [photo] also none that failed with a photo. Null when none is left. */
    fun next(all: List<Tried>, chip: Boolean, photo: Boolean = false): Way? =
        LITE.firstOrNull { w -> (chip || !w.gpu) && all.none { it.way == w && !right(it, all) || photo && it.way == w.copy(build = Way.PHOTO_CPU) && it.problem.isNotEmpty() } }

    /**
     * True when [t] can be trusted. The graphics chip of the Pixel 9 phones is known to change numbers now and then with some engines, mostly in long
     * texts. So each way must answer right whatever the same model answers right on the processor.
     */
    fun right(t: Tried, all: List<Tried>): Boolean {
        if (t.problem.isNotEmpty() || t.words <= 0) return false
        if (t.asked == 0) return t.way.engine == Way.LLAMA && !t.way.gpu
        val by = all.firstOrNull { it.way.engine == t.way.engine && !it.way.gpu && !it.way.draft && it.problem.isEmpty() && it.asked == t.asked } ?: return false
        return by.right.size * 2 > by.asked && t.right.containsAll(by.right)
    }

    /** The ways that can be used, the fastest first. */
    fun usable(all: List<Tried>, engine: String? = null): List<Tried> =
        all.filter { it.way.build.isEmpty() && (engine == null || it.way.engine == engine) && right(it, all) }.sortedBy { it.seconds }

}

/** Questions with one right answer, that show whether a way of working gets its numbers right. */
object Checks {
    /** A list as in a datasheet, about 2,500 tokens long: faults show in long texts first. The same every time. */
    val table: String by lazy {
        val blocks = listOf("UART", "SPI", "I2C", "PWM", "TIMER", "GPIO", "DMA", "MMC")
        (0 until 15).flatMap { n -> blocks.mapIndexed { b, name -> "$name$n base 0x%08X irq %d".format(Locale.ROOT, 0xFE000000L + (b * 15 + n) * 0x11340L + n * 0x0C40L, 32 + (b * 37 + n * 13) % 180) } }.joinToString("\n")
    }
    private fun line(name: String) = table.lines().first { it.startsWith("$name ") }
    private fun base(name: String) = line(name).split(' ')[2].removePrefix("0x")

    /** The question, and what the answer must hold. */
    val short: List<Pair<String, String>> = listOf(
        "Repeat this line exactly, and nothing else: i2cset -y 1 0x50 0x1A 0x3F 115200 2048" to "i2cset -y 1 0x50 0x1A 0x3F 115200 2048",
        "What is 17 + 26? Reply with the number only." to "43",
    )
    val long: List<Pair<String, String>> = listOf("UART7", "I2C11", "MMC3").map { "In the list, what is the base address of $it? Reply with the address only." to base(it) }
    val all get() = short + long

    fun right(answer: String, must: String) = answer.replace(Regex("[`*]"), "").replace(Regex("\\s+"), " ").contains(must, ignoreCase = true)

    /** The question whose speed is measured. */
    const val SPEED = "What is the difference between a mutex and a spinlock?"
}
