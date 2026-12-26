package com.bspblueprint.aihelper.voice

import kotlin.math.cos

enum class Sex { Female, Male }

/** One Tamil voice of the phone's speech engine. [sex] is null when nothing tells it. [here] is false for one that must be downloaded first. */
data class TamilVoice(val name: String, val sex: Sex?, val quality: Int = 0, val online: Boolean = false, val here: Boolean = true)

/** Which Tamil voice speaks, and what the voices are called in the app. Kept free of Android so it can be tested on a computer. */
object TamilVoices {
    // Android doesn't tell who is speaking. In the names of Google's voices the letters after "-x-" stand for the speaker:
    // tac and tad are listed at github.com/readium/speech, taf (208 Hz) and tag (153 Hz) were measured on a test phone.
    private val women = setOf("tac", "taf")
    private val men = setOf("tad", "tag")

    /** The letters for the speaker in a name like ta-in-x-tac-local, or the whole name. The same speaker can have an offline and an online voice. */
    private fun speaker(name: String) = name.lowercase().let { it.substringAfter("-x-", it).substringBefore('-') }

    fun sexByName(name: String): Sex? = when {
        speaker(name) in women || "female" in name.lowercase() -> Sex.Female
        speaker(name) in men || Regex("(^|[^a-z])male").containsMatchIn(name.lowercase()) -> Sex.Male
        else -> null
    }

    /** Women speak at about 165 to 255 Hz, men at about 85 to 155. */
    fun sexByTone(hz: Float?): Sex? = hz?.let { if (it >= 162) Sex.Female else Sex.Male }

    /** Google also lists "ta-IN-language", which is one of the others once more. It is left out when there are others. */
    fun worthListing(names: List<String>): List<String> = names.filterNot { it.endsWith("-language", ignoreCase = true) }.ifEmpty { names }

    /** What is shown: on the phone first, then those to download, then those that need the internet; women before men. */
    fun sorted(all: List<TamilVoice>): List<TamilVoice> = all.sortedWith(compareBy({ it.online }, { !it.here }, { it.sex?.ordinal ?: 9 }, { -it.quality }, { it.name }))

    /** The one that reads without the internet: [chosen] if it can, else a woman's, else the best there is. */
    fun offline(all: List<TamilVoice>, chosen: String?): TamilVoice? = sorted(all).filter { !it.online && it.here }.let { l -> l.firstOrNull { it.name == chosen } ?: l.firstOrNull() }

    /** The chosen voice if it is one that needs the internet. */
    fun online(all: List<TamilVoice>, chosen: String?): TamilVoice? = all.firstOrNull { it.name == chosen && it.online }

    /** The one that is marked in the list. */
    fun inUse(all: List<TamilVoice>, chosen: String?): TamilVoice? = online(all, chosen) ?: offline(all, chosen)

    /** "Female voice", numbered where there are several speakers. One speaker's offline and online voices have the same number, and it stays the same after a download. */
    fun titles(all: List<TamilVoice>): Map<String, String> = all.groupBy { it.sex }.flatMap { (sex, same) ->
        val speakers = same.map { speaker(it.name) }.distinct().sorted()
        same.map { v -> v.name to (sex?.let { "${it.name} voice" } ?: "Voice") + if (speakers.size > 1) " ${speakers.indexOf(speaker(v.name)) + 1}" else "" }
    }.toMap()
}

/** How high a voice speaks. */
object Tone {
    private const val RATE = 16_000

    /** The middle tone of [speech] (16,000 samples a second) in Hz, or null when too little of it is a clear tone. */
    fun of(speech: FloatArray): Float? {
        val loudest = speech.maxOfOrNull { if (it < 0) -it else it } ?: return null
        val size = 640
        val window = FloatArray(size) { (0.5 - 0.5 * cos(2 * Math.PI * it / size)).toFloat() }
        val tones = mutableListOf<Float>()
        for (from in 0..speech.size - size step 320) {
            var power = 0f
            for (i in 0 until size) power += speech[from + i] * speech[from + i]
            if (power / size <= loudest * loudest * 0.01f) continue
            val part = FloatArray(size) { speech[from + it] * window[it] }
            // each shift is compared with what the window alone would give, so that long shifts aren't at a disadvantage
            fun alike(a: FloatArray, by: Int): Float { var s = 0f; for (i in 0 until size - by) s += a[i] * a[i + by]; return s }
            val whole = alike(part, 0); val bare = alike(window, 0)
            val scores = FloatArray(RATE / 70 + 1) { by -> if (by < RATE / 400) 0f else alike(part, by) / whole / (alike(window, by) / bare) }
            val best = scores.max()
            if (best < 0.6f) continue
            // the shortest shift that is nearly as good: twice the shift fits a tone just as well
            var by = scores.indexOfFirst { it >= best * 0.9f }
            while (by + 1 < scores.size && scores[by + 1] > scores[by]) by++
            tones += RATE.toFloat() / by
        }
        return if (tones.size < 8) null else tones.sorted()[tones.size / 2]
    }
}
