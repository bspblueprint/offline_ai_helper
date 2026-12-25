package com.bspblueprint.aihelper.web

import java.util.Locale

/** Weights as people say them for gold: "1 gram", "8g", "half a kilo", "2 sovereigns", "one pavan". */
object Weight {
    private val units = listOf(
        "kilograms?|kilos?|kgs?" to 1000.0, "milligrams?|mg" to 0.001, "grams?|gms?|gm|g" to 1.0,
        // what jewellers in Tamil Nadu count in
        "sovereigns?|savarans?|pavans?|pavuns?|pawns?" to 8.0, "tolas?" to 11.6638,
    )
    private val said = listOf("half" to 0.5, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0, "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0,
        "twelve" to 12.0, "fifteen" to 15.0, "sixteen" to 16.0, "twenty" to 20.0, "fifty" to 50.0, "hundred" to 100.0, "a" to 1.0, "an" to 1.0, "per" to 1.0, "each" to 1.0)
    private val unit = units.joinToString("|") { "(${it.first})" }
    private val weight = Regex("(?:(?<![\\p{L}\\p{N}.,])([0-9][0-9,]*(?:\\.[0-9]+)?|\\.[0-9]+)[ -]?|\\b(${said.joinToString("|") { it.first }})(?: an?| of a)?[ -]+)(?:$unit)\\b", RegexOption.IGNORE_CASE)
    /** "Gold gram rate" means one. */
    private val bare = Regex("\\b(?:gram|sovereign|savaran|pavan|pavun|tola)\\b", RegexOption.IGNORE_CASE)

    /** Every weight in [text], in grams. */
    fun all(text: String): List<Double> = weight.findAll(text).mapNotNull { m ->
        val g = m.groupValues
        val n = if (g[1].isNotEmpty()) g[1].replace(",", "").toDoubleOrNull() else said.first { it.first == g[2].lowercase() }.second
        val u = units[(3 until 3 + units.size).first { g[it].isNotEmpty() } - 3].second
        n?.let { it * u }?.takeIf { it > 0 && it <= 1e7 }
    }.distinct().take(5).toList().ifEmpty { listOfNotNull(bare.find(text)?.let { b -> units.first { Regex(it.first, RegexOption.IGNORE_CASE).matches(b.value) }.second }) }

    /** [text] without its weights. */
    fun without(text: String) = text.replace(weight, " ").replace(bare, " ")

    /** 8.0 as "8 grams, 1 sovereign". */
    fun name(grams: Double, gold: Boolean): String {
        fun n(v: Double) = String.format(Locale.ENGLISH, "%.3f", v).trimEnd('0').trimEnd('.')
        if (grams >= 1000) return "${n(grams / 1000)} kg"
        val s = "${n(grams)} gram${if (grams == 1.0) "" else "s"}"
        val sovereigns = grams / 8
        return if (gold && sovereigns >= 1 && sovereigns % 1.0 == 0.0) "$s, ${n(sovereigns)} sovereign${if (sovereigns == 1.0) "" else "s"}" else s
    }
}
