package com.bspblueprint.aihelper.voice

/** The languages that answers are read in. */
enum class Tongue(val code: String, val code3: String, val title: String) {
    English("en", "eng", "English"), Tamil("ta", "tam", "Tamil");

    companion object {
        /** The language of a sentence: Tamil as soon as it has a Tamil letter, because the Tamil voice also reads English words, and not the other way round. Null when it has no letters. */
        fun of(sentence: String): Tongue? = when { sentence.any { it in '\u0B80'..'\u0BFF' } -> Tamil; sentence.any(Char::isLetter) -> English; else -> null }
    }
}

/** Turns a written answer into sentences a voice can say. No word is ever left out, in any language. Kept free of Android so it can be tested on a computer. */
object SpokenText {
    private val units = mapOf(
        "V" to "volts", "mV" to "millivolts", "mA" to "milliamps", "µA" to "microamps", "A" to "amps", "mW" to "milliwatts", "W" to "watts",
        "Hz" to "hertz", "kHz" to "kilohertz", "MHz" to "megahertz", "GHz" to "gigahertz", "KB" to "kilobytes", "kB" to "kilobytes", "MB" to "megabytes", "GB" to "gigabytes", "TB" to "terabytes",
        "Mbps" to "megabits per second", "Gbps" to "gigabits per second", "MB/s" to "megabytes per second", "GB/s" to "gigabytes per second",
        "ns" to "nanoseconds", "us" to "microseconds", "µs" to "microseconds", "ms" to "milliseconds", "°C" to "degrees Celsius", "kΩ" to "kilo ohms", "Ω" to "ohms",
    )
    /** The unit after a number. The single letters and "us" count only right after it, or they could be words. */
    private val afterNumber = Regex("(?<![\\p{L}\\p{N}])([0-9]+(?:[.,][0-9]+)*)(?:[ -]?(mV|mA|µA|mW|kHz|MHz|GHz|Hz|KB|kB|MB/s|GB/s|MB|GB|TB|Mbps|Gbps|ns|µs|ms|°C|kΩ|Ω)|(us|V|A|W))(?![\\p{L}\\p{N}])")
    /** The units that are nothing else, also without a number: "the clock in MHz". */
    private val alone = Regex("(?<![\\p{L}\\p{N}/_-])(mV|mA|µA|mW|kHz|MHz|GHz|Hz|Mbps|Gbps|µs|ms)(?![\\p{L}\\p{N}/_-])")
    /** Names that a voice would try to read as one word. */
    private val names = listOf(Regex("\\beMMC\\b") to "E M M C", Regex("\\b[uU]-[bB]oot\\b") to "U Boot", Regex("\\bP/([EB])\\b") to "P $1")

    /** How variables are written in U-Boot and the shell: "${loadaddr}", "$(nproc)" and "$loadaddr". The voice gets the name alone; "$500" stays a price. */
    private val variables = listOf(Regex("\\$\\{([^{}\\n]*)\\}"), Regex("\\$\\(([^()\\n]*)\\)"), Regex("\\$(?=[A-Za-z_])"))
    /** The end of names such as "loadaddr" and "kernel_addr_r", once "_" is a space. */
    private val addresses = Regex("(?<![\\p{L}\\p{N}])([A-Za-z]*?)addr(?![\\p{L}\\p{N}])")
    /** The dash of an option is said: "i2cdetect l" would be another command than "i2cdetect -l". */
    private val options = Regex("(?<=[\\s\"'(\u201c])--?(?=[A-Za-z])|^--(?=[A-Za-z])|^-(?=[A-Za-z](?![\\p{L}\\p{N}]))")

    /** A number at the start of a line, as in a list: its dot doesn't end a sentence. */
    private const val NOT_IN_A_LIST = "(?<!(?:^|\\n)[ \\t]{0,8}\\d{1,3})"
    private val ends = Regex("(?:(?<=[!?:])|(?<=\\.)(?<!(?:^|\\n)[ \\t]{0,8}\\d{1,3}\\.))\\s+|\\n+")
    /** Where a text that is still being written can be cut. */
    internal val cuts = Regex("(?:$NOT_IN_A_LIST\\.|[!?:])\\s|\\n")

    /** Spaces that are only for the look, as between a number and its unit, and the two signs for micro. */
    private fun plain(s: String) = s.replace(Regex("[\\u00A0\\u2000-\\u200A\\u202F\\u205F\\u3000]"), " ").replace(Regex("[\\u200B\\uFEFF\\u00AD]"), "").replace('\u03BC', 'µ').replace('\u2126', 'Ω').replace("℃", "°C")

    /** Sentences to speak, in order. Code is not read out. */
    fun sentences(answer: String): List<String> {
        var codeSaid = false
        val parts = mutableListOf<String>()
        plain(answer).split("```").forEachIndexed { i, block ->
            if (i % 2 == 1) {
                if (!codeSaid) { parts += ON_SCREEN; codeSaid = true }
            } else parts += block
        }
        val text = variables.fold(parts.joinToString("\n")) { s, v -> s.replace(v) { it.groupValues.getOrElse(1) { "" } } }
            .replace(Regex("`([^`]*)`")) { it.groupValues[1] }
            .replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1")
            .replace(Regex("(?m)^\\s*#+\\s*"), "")
            .replace(Regex("(?m)^\\s*[-*•]\\s+"), "")
            .replace(Regex("(?m)^\\s*(\\d+)[.)]\\s+"), "$1. ")
            .replace(Regex("(?<=[0-9)])\\s*[×*]\\s*(?=[0-9(])"), " times ").replace(Regex("\\s*÷\\s*|(?<=[0-9)]) / (?=[0-9(])"), " divided by ")
            .replace(Regex("(?<=[0-9)]) - (?=[0-9(])"), " minus ")
            // what stands in brackets is said between two pauses; the brackets of a calculation have no words in them
            .replace(Regex("[ \\t]*\\(([^()\\n]*\\p{L}[^()\\n]*)\\)")) { "\u0001 " + it.groupValues[1].trim() + "\u0001" }
            .replace(Regex("(?m)^\u0001 |\u0001(?=\\s*(?:[.,!?;:\u0001\\n]|$))|(?<=[.,!?;:])\u0001"), "").replace('\u0001', ',')
            .replace(Regex("(?<=[0-9)%])\\s*=\\s*(?=[0-9₹$])"), " equals ")
            .replace(Regex("[*_~|>]+"), " ").replace(Regex("[ \\t]+(?=[.,!?;:](?:\\s|$))"), "")
            .replace(Regex("https?://\\S+"), "the link on the screen")
            .replace(Regex("\\be\\.g\\.,?"), "for example").replace(Regex("\\bi\\.e\\.,?"), "that is")
        return ends.split(text).map(::say).filter { s -> s.any { it.isLetterOrDigit() } }
    }

    /** One sentence, with its units and names as words. */
    private fun say(sentence: String): String {
        var s = sentence.replace(afterNumber) { it.groupValues[1] + " " + units.getValue(it.groupValues[2] + it.groupValues[3]) }.replace(alone) { units.getValue(it.value) }
        // the Tamil voice has its own word for %
        if (Tongue.of(s) != Tongue.Tamil) s = s.replace(Regex("(?<=[0-9])\\s?%"), " percent")
        s = s.replace(addresses) { (if (it.groupValues[1] == "ip") "IP" else it.groupValues[1]).let { of -> if (of.isEmpty()) "address" else "$of address" } }
        s = s.replace(options) { if (it.value == "--") "dash dash " else "dash " }
        names.forEach { (written, said) -> s = s.replace(written, said) }
        return s.split(Regex("\\s+")).map(::word).filter { it.isNotEmpty() }.joinToString(" ").trim()
    }

    /** One written word without the signs around it, whole, and with the punctuation that gives the rhythm. Signs that are a part of the word stay: "₹500", "-5", "C++", and the vowel at the end of a Tamil word. */
    private fun word(w: String): String {
        if (w.none { it.isLetterOrDigit() }) return if (w in listOf("+", "&")) w else if (w == "=") "equals" else ""
        fun part(c: Char) = c.isLetterOrDigit() || c.category in MARKS || c in "₹$€£%+°#"
        val lead = w.takeWhile { !part(it) }
        val rest = w.drop(lead.length)
        val trail = rest.takeLastWhile { !part(it) }
        // "/dev/i2c-1" is another place than "dev/i2c-1"
        return (if (lead.endsWith("-") && rest[0].isDigit()) "-" else if (lead.endsWith("/")) "/" else "") + rest.dropLast(trail.length) + trail.filter { it in ".,!?:;" }.take(1)
    }

    private val MARKS = setOf(CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK)
    internal const val ON_SCREEN = "I've put the command on the screen."
}

/**
 * Turns an answer that is still being written into sentences to say, as soon as each one is whole, so the voice can start
 * before the model has finished. The very first words don't wait for a whole sentence: a few words up to a comma are enough,
 * because that is what someone waiting in silence hears first. Code is not read out.
 */
class SpeechFeed {
    private val pending = StringBuilder()
    private var inCode = false
    private var codeSaid = false
    private var started = false

    fun feed(piece: String): List<String> { pending.append(piece); return take(false) }
    fun finish(): List<String> = take(true)

    private fun take(all: Boolean): List<String> {
        val out = mutableListOf<String>()
        while (true) {
            val s = pending.toString()
            val fence = s.indexOf("```")
            if (inCode) {
                if (fence < 0) { if (all) pending.setLength(0); break }
                pending.delete(0, fence + 3); inCode = false; continue
            }
            if (fence >= 0) {
                if (fence > 0) out += SpokenText.sentences(s.substring(0, fence))
                if (!codeSaid) { out += SpokenText.ON_SCREEN; codeSaid = true }
                pending.delete(0, fence + 3); inCode = true; continue
            }
            val cut = if (all) s.length else (SpokenText.cuts.findAll(s).lastOrNull()?.range?.last?.plus(1) ?: if (started) 0 else firstWords(s))
            if (cut > 0) { out += SpokenText.sentences(s.substring(0, cut)); pending.delete(0, cut) }
            break
        }
        if (out.isNotEmpty()) started = true
        return out
    }

    /** Where the first few words can end: at a comma after three words, or before a joining word once there are six. */
    private fun firstWords(s: String): Int {
        if (s.count { it == '`' } % 2 == 1) return 0
        fun words(end: Int) = s.substring(0, end).split(Regex("\\s+")).count { it.isNotEmpty() }
        Regex("[,;]\\s").findAll(s).firstOrNull { words(it.range.first) >= 3 }?.let { return it.range.last + 1 }
        return Regex("\\s(?=(and|or|but|because|which|that|so|to|with|if|when)\\s)").findAll(s).firstOrNull { words(it.range.first) >= 6 }?.let { it.range.last + 1 } ?: 0
    }
}
