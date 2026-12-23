package com.bspblueprint.aihelper.notes

import kotlin.math.ln

/** Plain text helpers for notes, kept free of Android so they can be tested on a computer. */
object Chunks {
    /** Splits text into pieces of about [size] characters, cut at paragraph or line ends where it can, overlapping by [overlap]. */
    fun split(text: String, size: Int = 900, overlap: Int = 150): List<String> {
        val clean = text.replace("\r\n", "\n").replace('\u0000', ' ').replace(Regex("[ \t]+\n"), "\n").replace(Regex("\n{3,}"), "\n\n").trim()
        if (clean.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        var start = 0
        while (start < clean.length) {
            var end = minOf(clean.length, start + size)
            if (end < clean.length) {
                val window = clean.substring(start, end)
                val cut = listOf(window.lastIndexOf("\n\n"), window.lastIndexOf('\n'), window.lastIndexOf(". "), window.lastIndexOf(' '))
                    .firstOrNull { it > size / 2 }
                if (cut != null) end = start + cut + 1
            }
            out += clean.substring(start, end).trim()
            if (end >= clean.length) break
            start = maxOf(end - overlap, start + 1)
            // start the overlap at a word
            while (start < end && start > 0 && !clean[start - 1].isWhitespace()) start++
        }
        return out.filter { it.isNotBlank() }
    }

    private val stop = setOf(
        "the", "a", "an", "is", "are", "was", "were", "be", "to", "of", "and", "or", "in", "on", "at", "for", "with", "how",
        "what", "why", "when", "where", "which", "who", "do", "does", "did", "i", "my", "me", "you", "your", "it", "its", "this",
        "that", "these", "those", "can", "could", "should", "would", "will", "please", "tell", "about", "from", "by", "as", "if",
        "not", "no", "yes", "so", "but", "we", "our", "us", "give", "get", "show", "use", "using", "need", "want", "any", "all",
    )

    /** The words of a question worth searching for, split the way the notes index splits words. */
    fun terms(question: String): List<String> =
        Regex("[a-z0-9]+").findAll(question.lowercase()).map { it.value }.filter { (it.length >= 2 || it.any(Char::isDigit)) && it !in stop }.distinct().take(12).toList()

    /** Scores a piece of text for the terms: words that are rare across the notes count more. */
    fun score(text: String, terms: List<String>, docFreq: Map<String, Int>, totalChunks: Int, avgLen: Double): Double {
        val words = Regex("[a-z0-9]+").findAll(text.lowercase()).map { it.value }.toList()
        if (words.isEmpty()) return 0.0
        val counts = words.groupingBy { it }.eachCount()
        val k1 = 1.2; val b = 0.75
        return terms.sumOf { t ->
            val tf = counts[t] ?: 0
            if (tf == 0) 0.0 else {
                val df = (docFreq[t] ?: 1).coerceAtLeast(1)
                val idf = ln(1.0 + (totalChunks - df + 0.5) / (df + 0.5))
                idf * tf * (k1 + 1) / (tf + k1 * (1 - b + b * words.size / avgLen.coerceAtLeast(1.0)))
            }
        }
    }
}
