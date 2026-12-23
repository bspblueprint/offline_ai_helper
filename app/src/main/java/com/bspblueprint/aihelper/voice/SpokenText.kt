package com.bspblueprint.aihelper.voice

/** Turns a written answer into words Kokoro can say. Kept free of Android so it can be tested on a computer. */
object SpokenText {
    private val ones = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")

    /** Sentences to speak, in order. Code is not read out; [known] says which words Kokoro's dictionary has. */
    fun sentences(answer: String, known: (String) -> Boolean): List<String> {
        var codeSaid = false
        val parts = mutableListOf<String>()
        val blocks = answer.split("```")
        blocks.forEachIndexed { i, block ->
            if (i % 2 == 1) {
                if (!codeSaid) { parts += "I've put the command on the screen."; codeSaid = true }
            } else parts += block
        }
        val text = parts.joinToString(" ")
            .replace(Regex("`([^`]*)`")) { it.groupValues[1] }
            .replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1")
            .replace(Regex("(?m)^\\s*#+\\s*"), "")
            .replace(Regex("(?m)^\\s*[-*•]\\s+"), "")
            .replace(Regex("(?m)^\\s*(\\d+)[.)]\\s+"), "$1. ")
            .replace(Regex("[*_~|>]+"), " ")
            .replace(Regex("https?://\\S+"), "the link on the screen")
        return Regex("(?<=[.!?:])\\s+|\\n+").split(text)
            .map { s -> s.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ") { word(it, known) }.trim() }
            .filter { s -> s.any { it.isLetterOrDigit() } }
    }

    /** One written word as spoken words, keeping its punctuation. */
    fun word(w: String, known: (String) -> Boolean): String {
        val lead = w.takeWhile { !it.isLetterOrDigit() }
        val trail = w.takeLastWhile { !it.isLetterOrDigit() }
        if (lead.length == w.length) return ""
        val core = w.substring(lead.length, w.length - trail.length)
        val tail = trail.filter { it in ".,!?:;" }
        if (known(core.lowercase())) return core + tail
        // split things like i2cdetect, /dev/i2c-1 or 0x48 into parts it can say
        val pieces = Regex("[A-Za-z]+|[0-9]+").findAll(core).map { it.value }.toList()
        val said = pieces.joinToString(" ") { p ->
            when {
                p.all(Char::isDigit) -> if (p.length <= 4 && !p.startsWith("0")) number(p.toInt()) else p.map { ones[it - '0'] }.joinToString(" ")
                known(p.lowercase()) -> p
                p.length <= 5 || p.all(Char::isUpperCase) -> p.uppercase().toList().joinToString(" ")
                else -> p
            }
        }
        return said + tail
    }

    private val teens = listOf("ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    private val tens = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

    fun number(n: Int): String = when {
        n < 10 -> ones[n]
        n < 20 -> teens[n - 10]
        n < 100 -> tens[n / 10] + if (n % 10 != 0) " " + ones[n % 10] else ""
        n < 1000 -> ones[n / 100] + " hundred" + if (n % 100 != 0) " " + number(n % 100) else ""
        else -> number(n / 1000) + " thousand" + if (n % 1000 != 0) " " + number(n % 1000) else ""
    }
}
