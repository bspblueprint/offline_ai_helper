package com.bspblueprint.aihelper.voice

import java.io.InputStream
import java.util.zip.GZIPInputStream

/** A sorted word list, "word<TAB>sounds" on each line. Kept as bytes, because 190,000 words as strings would take 30 MB of memory. */
class Words(packed: InputStream) {
    private val data = GZIPInputStream(packed, 1 shl 16).use { it.readBytes() }

    /** How [word] sounds, or null when the list doesn't have it. Upper and lower case are different words. */
    operator fun get(word: String): String? {
        val key = word.toByteArray(Charsets.UTF_8)
        var lo = 0
        var hi = data.size // the line that starts at lo is the first one that can match, the one at hi can't
        while (lo < hi) {
            var start = (lo + hi) ushr 1
            while (start > lo && data[start - 1] != NEWLINE) start--
            var end = start
            while (end < data.size && data[end] != NEWLINE) end++
            val c = compare(key, start)
            if (c == 0) return String(data, start + key.size + 1, end - start - key.size - 1, Charsets.UTF_8)
            if (c < 0) hi = start else lo = end + 1
        }
        return null
    }

    private fun compare(key: ByteArray, start: Int): Int {
        for (i in key.indices) {
            val d = (key[i].toInt() and 0xff) - (data[start + i].toInt() and 0xff)
            if (d != 0) return d
        }
        return TAB - data[start + key.size]
    }

    private companion object {
        const val NEWLINE = '\n'.code.toByte()
        const val TAB = '\t'.code.toByte()
    }
}

/**
 * Turns an English sentence into the sounds Piper's voices are made from. No word is ever left out: a word the list doesn't
 * have is built from its parts (devices = device + s, bootloader = boot + loader), spelled out, or read by simple rules.
 * Kept free of Android so it can be tested on a computer.
 */
class Phonemes(private val american: Boolean = false, private val words: (String) -> String?) {
    constructor(list: Words, american: Boolean = false) : this(american, list::get)

    private class Said(val sounds: String, val endsInR: Boolean, val pause: String = "")

    /** The sounds of [text], with a space between words and its punctuation kept for the rhythm. Empty when there is nothing to say. */
    fun sentence(text: String): String {
        val said = mutableListOf<Said>()
        for (token in text.replace('’', '\'').split(Regex("\\s+"))) {
            val core = token.trim { !it.isLetterOrDigit() }
            if (core.isEmpty()) continue
            val parts = parts(core)
            val pause = token.substringAfterLast(core).filter { it in ".,!?;:" }.take(1)
            parts.forEachIndexed { i, p -> said += Said(p.first, p.second, if (i == parts.lastIndex) pause else "") }
        }
        val out = StringBuilder()
        said.forEachIndexed { i, w ->
            val next = said.getOrNull(i + 1)
            val beforeVowel = w.pause.isEmpty() && next != null && next.sounds.trimStart('ˈ', 'ˌ').firstOrNull()?.let { it in VOWELS } == true
            out.append(when {
                w.sounds == THE && beforeVowel -> "ðɪ"
                // British voices say the r at the end of a word only before a vowel: "for a"
                w.endsInR && beforeVowel && w.sounds.last() in "əː" -> w.sounds + "ɹ"
                else -> w.sounds
            }).append(w.pause)
            if (next != null) out.append(' ')
        }
        return if (american) fromBritish(out.toString()) else out.toString()
    }

    /** The rules and the small words below are British. An American voice never learned these sounds, and says "lick" for "log" with them. */
    private fun fromBritish(s: String) = s.replace("əʊ", "oʊ").replace("ɒ", "ɑː").replace("eə", "ɛɹ").replace("ɪə", "ɪɹ").replace(BRITISH_A, "æ")

    /** One written word as one or more spoken ones: its sounds, and whether it is written with an r at the end. */
    private fun parts(core: String): List<Pair<String, Boolean>> {
        whole(core)?.let { return listOf(it to endsInR(core)) }
        return Regex("[iI][23][cCsS]|[0-9]+\\.[0-9]+|[0-9]+|[A-Za-z]+(?:'[a-z]+)?").findAll(core).map { it.value }.toList().flatMap { p ->
            when {
                p[0].isDigit() -> number(p)
                p.length == 1 -> listOf(spell(p) to false) // the A of A53
                else -> whole(p)?.let { listOf(it to endsInR(p)) } ?: camel(p)
            }
        }
    }

    private fun endsInR(word: String) = word.lowercase().let { it.endsWith("r") || it.endsWith("re") }

    /** 48, 3.3 or 115200, in words. */
    private fun number(n: String): List<Pair<String, Boolean>> {
        val (whole, point) = n.substringBefore('.') to n.substringAfter('.', "")
        val text = (if (whole.length <= 4 && (whole == "0" || !whole.startsWith("0"))) SpokenText.number(whole.toInt()) else digits(whole)) +
            if (point.isEmpty()) "" else " point " + digits(point)
        return text.split(' ').map { (listed(it) ?: guess(it)) to endsInR(it) }
    }

    private fun digits(s: String) = s.map { SpokenText.number(it - '0') }.joinToString(" ")

    /** A run of letters that isn't a word: "ArmBoard" is two words, "DTS" is spelled, "Yavin" is read as it is written. */
    private fun camel(p: String): List<Pair<String, Boolean>> {
        val pieces = Regex("[A-Z]+(?![a-z])|[A-Z]?[a-z']+|[A-Z]").findAll(p).map { it.value }.toList()
        if (pieces.size > 1 && !Regex("[A-Z]{2,}s").matches(p)) return pieces.map { (whole(it) ?: unknown(it)) to endsInR(it) }
        return listOf(unknown(p) to endsInR(p))
    }

    private fun unknown(p: String): String {
        val low = p.lowercase()
        if (Regex("[A-Z]{2,}s").matches(p)) return spell(p.dropLast(1)) + "z"
        val spelled = (p.length <= 5 && p.all { it.isUpperCase() }) || low.length <= 3 || (low.length <= 6 && low.none { it in "aeiouy" })
        return if (spelled) spell(low) else guess(low)
    }

    /** From the list, or built from words that are in it. */
    private fun whole(w: String): String? = listed(w) ?: w.lowercase().let { low ->
        if (w.length > 1 && w.all { it.isUpperCase() } && w.length <= 3) null else ending(low) ?: beginning(low) ?: joined(low)
    }

    private fun listed(w: String): String? = when {
        w.length == 1 && w != "a" && w != "A" -> LETTERS[w.lowercase()[0]]?.let { stress(it, 'ˈ') }
        else -> SHORT[w.lowercase()]?.takeIf { w.length == 1 || !w.all(Char::isUpperCase) } ?: words(w) ?: words(w.lowercase())
    }

    private fun ending(w: String): String? {
        fun stem(cut: Int, add: String = "") = if (w.length - cut < 2) null else words(w.dropLast(cut) + add)
        fun undoubled(cut: Int): String? { val s = w.dropLast(cut); return if (s.length > 3 && s.last() == s[s.length - 2]) words(s.dropLast(1)) else null }
        fun linked(s: String, cut: Int) = if (s.last() in "əː" && w.dropLast(cut).trimEnd('e').endsWith("r")) s + "ɹ" else s
        fun plural(s: String) = s + when { s.last() in "szʃʒ" -> "ɪz"; s.last() in "ptkfθ" -> "s"; else -> "z" }
        fun past(s: String) = s + when { s.last() in "td" -> "ɪd"; s.last() in "pkfθsʃ" -> "t"; else -> "d" }
        return when {
            w.endsWith("'s") -> (words(w.dropLast(2)) ?: ending(w.dropLast(2)))?.let(::plural)
            w.endsWith("ies") -> stem(3, "y")?.let(::plural)
            w.endsWith("s") && !w.endsWith("ss") -> (stem(1) ?: (if (w.endsWith("es")) stem(2) else null))?.let(::plural)
            w.endsWith("ied") -> stem(3, "y")?.let(::past)
            w.endsWith("ed") -> (stem(1) ?: stem(2) ?: undoubled(2))?.let(::past)
            w.endsWith("ing") -> (stem(3, "e") ?: stem(3) ?: undoubled(3))?.let { linked(it, 3) + "ɪŋ" }
            w.endsWith("ers") -> (stem(2) ?: stem(3) ?: undoubled(3))?.let { linked(it, 3) + "əz" }
            w.endsWith("er") -> (stem(1) ?: stem(2) ?: undoubled(2))?.let { linked(it, 2) + "ə" }
            w.endsWith("able") -> (stem(4) ?: stem(4, "e") ?: undoubled(4))?.let { linked(it, 4) + "əbəl" }
            w.endsWith("ly") -> stem(2)?.let { it + "li" }
            w.endsWith("ness") -> stem(4)?.let { it + "nəs" }
            w.endsWith("less") -> stem(4)?.let { it + "ləs" }
            else -> null
        }
    }

    private fun beginning(w: String): String? = BEGINNINGS.firstNotNullOfOrNull { (written, sounds) ->
        if (w.length < written.length + 3 || !w.startsWith(written)) null
        else w.substring(written.length).let { words(it) ?: ending(it) }?.let { sounds + it }
    }

    /** Two words written as one, with the longest first word that works. The second one is said more lightly. */
    private fun joined(w: String): String? {
        for (i in w.length - 3 downTo 3) {
            val a = words(w.substring(0, i)) ?: continue
            val b = w.substring(i).let { words(it) ?: ending(it) } ?: continue
            return a + b.replace('ˈ', 'ˌ')
        }
        return null
    }

    private fun spell(w: String): String = w.lowercase().mapNotNull { LETTERS[it] }.let { l ->
        l.mapIndexed { i, s -> stress(s, if (i == l.lastIndex) 'ˈ' else 'ˌ') }.joinToString("")
    }

    /** The mark for a stressed sound goes right before its vowel. */
    private fun stress(s: String, mark: Char): String = s.indexOfFirst { it in VOWELS }.let { s.substring(0, it) + mark + s.substring(it) }

    /** Reads an unknown word, like a name, by common spelling rules. */
    private fun guess(w: String): String {
        val out = StringBuilder()
        var i = 0
        var stressed = false
        val s = w.filter { it in 'a'..'z' }
        while (i < s.length) {
            val r = RULES.first { (written, _) -> s.startsWith(written, i) }
            val silentE = r.first == "e" && i == s.lastIndex && i > 1
            val sound = if (silentE) "" else r.second
            if (!stressed && sound.isNotEmpty() && sound[0] in VOWELS) { out.append('ˈ'); stressed = true }
            out.append(sound)
            i += r.first.length
            // a doubled letter is said once
            while (i < s.length && r.first.length == 1 && s[i] == s[i - 1] && s[i] !in "aeiou") i++
        }
        return out.toString()
    }

    private companion object {
        const val THE = "ðə"
        const val VOWELS = "aeiouæɐɑɒɔəɛɜɪʊʌ"

        /** Little words as they sound inside a sentence. */
        val SHORT = mapOf(
            "the" to THE, "a" to "ɐ", "an" to "ɐn", "to" to "tə", "for" to "fə", "and" to "and", "of" to "ɒv", "on" to "ˌɒn", "i" to "aɪ",
            "i'm" to "aɪm", "i'll" to "aɪl", "i've" to "aɪv", "your" to "jɔː", "you're" to "jɔː", "or" to "ɔː",
        )
        val BRITISH_A = Regex("a(?![ɪʊ])")
        val LETTERS = mapOf(
            'a' to "eɪ", 'b' to "biː", 'c' to "siː", 'd' to "diː", 'e' to "iː", 'f' to "ɛf", 'g' to "dʒiː", 'h' to "eɪtʃ", 'i' to "aɪ", 'j' to "dʒeɪ",
            'k' to "keɪ", 'l' to "ɛl", 'm' to "ɛm", 'n' to "ɛn", 'o' to "əʊ", 'p' to "piː", 'q' to "kjuː", 'r' to "ɑː", 's' to "ɛs", 't' to "tiː",
            'u' to "juː", 'v' to "viː", 'w' to "dʌbəljuː", 'x' to "ɛks", 'y' to "waɪ", 'z' to "zɛd",
        )
        val BEGINNINGS = listOf(
            "un" to "ʌn", "re" to "ɹiː", "non" to "nɒn", "sub" to "sʌb", "pre" to "pɹiː", "mis" to "mɪs", "over" to "ˌəʊvə", "under" to "ˌʌndə",
            "multi" to "mˌʌlti", "micro" to "mˌaɪkɹəʊ", "auto" to "ˌɔːtəʊ", "de" to "diː", "anti" to "ˌanti", "inter" to "ˌɪntə",
        )
        /** Spelling to sound, the longest spelling first. */
        val RULES: List<Pair<String, String>> = listOf(
            "tion" to "ʃən", "sion" to "ʒən", "ough" to "ɔː", "augh" to "ɔː", "eigh" to "eɪ", "igh" to "aɪ", "tch" to "tʃ", "sch" to "ʃ", "dge" to "dʒ",
            "ear" to "ɪə", "air" to "eə", "oor" to "ɔː", "our" to "aʊə",
            "ch" to "tʃ", "sh" to "ʃ", "th" to "θ", "ph" to "f", "wh" to "w", "ck" to "k", "ng" to "ŋ", "qu" to "kw", "gh" to "ɡ", "kn" to "n", "wr" to "ɹ", "zh" to "ʒ",
            "ee" to "iː", "ea" to "iː", "oo" to "uː", "oa" to "əʊ", "ou" to "aʊ", "ow" to "əʊ", "oi" to "ɔɪ", "oy" to "ɔɪ", "ai" to "eɪ", "ay" to "eɪ", "au" to "ɔː", "aw" to "ɔː",
            "ei" to "eɪ", "ey" to "eɪ", "ie" to "iː", "ew" to "juː", "ue" to "uː", "aa" to "ɑː", "ar" to "ɑː", "er" to "ə", "ir" to "ɜː", "or" to "ɔː", "ur" to "ɜː",
            "ce" to "s", "ci" to "sɪ", "cy" to "si", "ge" to "dʒ",
            "a" to "a", "b" to "b", "c" to "k", "d" to "d", "e" to "ɛ", "f" to "f", "g" to "ɡ", "h" to "h", "i" to "ɪ", "j" to "dʒ", "k" to "k", "l" to "l", "m" to "m",
            "n" to "n", "o" to "ɒ", "p" to "p", "q" to "k", "r" to "ɹ", "s" to "s", "t" to "t", "u" to "ʌ", "v" to "v", "w" to "w", "x" to "ks", "y" to "i", "z" to "z",
        )
    }
}
