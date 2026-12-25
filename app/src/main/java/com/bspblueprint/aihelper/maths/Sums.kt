package com.bspblueprint.aihelper.maths

import com.bspblueprint.aihelper.web.WebQuestion
import java.util.Locale
import kotlin.math.abs

/**
 * Percentages, totals, differences and averages. A small model gets these wrong, so it never does the sum: when the numbers are in the question the
 * code finds them itself, and when they are in a text the model only copies them into a calculation, which is checked and worked out here.
 */
object Sums {
    enum class Kind { Percent, Total, Difference, Average }

    private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    private const val N = "[₹$€£]?\\s?(-?[0-9][0-9,]*(?:\\.[0-9]+)?)"
    private const val PERCENT = "(?:%|percent(?:age)?|per ?cent)"

    private val kinds = listOf(
        Kind.Percent to r("\\bpercent(?:age)?s?\\b|\\bper ?cent\\b|%"), Kind.Average to r("\\baverage\\b|\\bthe mean\\b"),
        Kind.Difference to r("\\bdifference\\b|\\bhow (?:many|much) (?:more|fewer|less)\\b"), Kind.Total to r("\\btotal\\b|\\bsum\\b|\\baltogether\\b|\\bin all\\b"),
    )
    /** These ask how it is done, or about something else that has a total. */
    private val notASum = r("\\bhow (?:do|to|can|does)\\b|\\b(?:formula|explain|why|function|code|script|command|program|linux|kernel)\\b")

    fun kind(question: String): Kind? = if (notASum.containsMatchIn(question)) null else kinds.firstOrNull { it.second.containsMatchIn(question) }?.first

    // ---------- all numbers are in the question ----------

    private const val START = "^(?:(?:please|can you|could you|tell me|calculate|compute|find|work out|what is|what's|whats|what are|how much is|give me|and|the|value of)[ ,]+)*"
    private const val END = "(?:\\s+(?:rupees|rs|please|now|in total|altogether))*[?.!=\\s]*$"
    private const val LIST = "((?:[₹$]?\\s?-?[0-9][0-9,]*(?:\\.[0-9]+)?(?:\\s*(?:, and|,|and|&|\\+)\\s*|\\s+(?=[0-9])))+[₹$]?\\s?-?[0-9][0-9,]*(?:\\.[0-9]+)?)"
    private val percentOf = r("$START$N\\s*$PERCENT\\s+(?:of|on)\\s+$N$END")
    private val whatPercent = listOf(
        // whole first, then part
        r("$START(?:what|which|how many)?\\s*$PERCENT\\s+of\\s+$N\\s+(?:is|are|was|were)\\s+$N$END") to true,
        r("${START}(?:what|which|how many)?\\s*$PERCENT\\s+(?:is|are|was)\\s+$N\\s+(?:out of|of|from|in)\\s+$N$END") to false,
        r("$START$N\\s+(?:is|are|was)\\s+(?:what|which|how many)\\s*$PERCENT\\s+of\\s+$N$END") to false,
        r("$START$N\\s+(?:out of|of|from|in|/)\\s*$N\\s+(?:in|as|to)\\s+(?:a |an )?$PERCENT$END") to false,
        r("${START}$PERCENT\\s+(?:of|for)\\s+$N\\s+(?:out of|in|from)\\s+$N$END") to false,
    )
    private val change = r("$START$PERCENT\\s+(?:increase|decrease|change|rise|fall|growth|difference|drop)\\s+(?:from|between)\\s+$N\\s+(?:to|and)\\s+$N$END")
    private val total = r("$START(?:total|sum)\\s+(?:of\\s+|for\\s+)?$LIST$END")
    private val average = r("$START(?:average|mean)\\s+(?:of\\s+|for\\s+)?$LIST$END")
    private val difference = r("$START(?:difference)\\s+(?:between|of)\\s+$N\\s+(?:and|to|,)\\s+$N$END")
    private val plain = r("$START([0-9(][0-9.,()\\s+*/x×÷-]*[0-9)])$END")

    private fun num(s: String) = s.replace(",", "").trim().toDouble()
    private fun numbers(s: String) = Regex("-?[0-9][0-9,]*(?:\\.[0-9]+)?").findAll(s).map { it.value.trimEnd(',') }.toList()

    /** The answer to a question that holds all its numbers, like "15% of 3,400", or null. No model is needed for it. */
    fun direct(question: String): String? {
        val q = question.trim()
        if (q.length > 160 || '\n' in q) return null
        percentOf.find(q)?.let { return result(null, "${it.groupValues[1]} / 100 * ${it.groupValues[2]}", q) }
        for ((p, wholeFirst) in whatPercent) p.find(q)?.let { m ->
            val (a, b) = m.groupValues.let { it[1] to it[2] }
            return result(Kind.Percent, if (wholeFirst) "$b / $a * 100" else "$a / $b * 100", q)
        }
        change.find(q)?.let { val (a, b) = it.groupValues[1] to it.groupValues[2]; return result(Kind.Percent, "($b - $a) / $a * 100", q) }
        total.find(q)?.let { return result(Kind.Total, spread(it.groupValues[1]).joinToString(" + "), q) }
        average.find(q)?.let { val l = spread(it.groupValues[1]); return result(Kind.Average, "(${l.joinToString(" + ")}) / ${l.size}", q) }
        difference.find(q)?.let { m -> val l = listOf(m.groupValues[1], m.groupValues[2]).sortedByDescending(::num); return result(Kind.Difference, "${l[0]} - ${l[1]}", q) }
        // 2026-12-25, 24/7 and 1.2.3 are no sums; signs with spaces, or a times sign, are
        plain.find(q)?.groupValues?.get(1)?.takeIf { Regex("[0-9)]\\s+[-+*/x×÷]\\s+[0-9(]|[0-9)][*×÷+][0-9(]").containsMatchIn(it) }?.let { return result(null, it, q) }
        return null
    }

    /** "12, 15 and 18", also with 1,250 in it: a comma belongs to the number when three digits follow and no space. */
    private fun spread(s: String) = Regex("-?[0-9]{1,3}(?:,[0-9]{2,3})*,[0-9]{3}(?![0-9])(?:\\.[0-9]+)?|-?[0-9]+(?:\\.[0-9]+)?").findAll(s).map { it.value }.toList()

    // ---------- the numbers are in a text ----------

    /** What to work out for [question] from the numbers in it, or in the texts that were [given] before. Null when it isn't a sum, or there are no numbers for one. */
    fun needed(question: String, given: List<String>): Kind? {
        if (WebQuestion.isWriting(question)) return null
        // in a pasted text with the question at its end, only the question tells what to do
        val asked = asked(question)
        val k = kind(asked) ?: return null
        val own = numbers(question).size >= 2
        if (!own && given.sumOf { numbers(it).size } < 2) return null
        // "the difference between insmod and modprobe" isn't about the numbers of a text
        if (k == Kind.Difference || k == Kind.Total) {
            val text = (if (own) question.removeSuffix(asked) + " " + numbers(asked).joinToString(" ") else "") + given.joinToString(" ")
            val has = words(text)
            if (numbers(asked).size < 2 && words(asked).none { it in has }) return null
        }
        return k
    }
    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}]+")).filter { it.length > 3 && it !in setOf("what", "difference", "between", "total", "many", "much", "were", "with", "from", "that", "this", "there") }.map { it.take(5) }.toSet()
    private fun asked(q: String): String = q.trim().split(Regex("(?<=[.!?])\\s+|\\n+")).filter { it.isNotBlank() }.let { l -> if (l.size < 2) q else l.lastOrNull { it.trim().endsWith("?") } ?: l.last() }

    private val examples = mapOf(
        Kind.Percent to listOf("What percent leaked?" to "5 / 40 * 100", "What percent did not leak?" to "(40 - 5) / 40 * 100"),
        Kind.Total to listOf("What is the total of blue and red pens?" to "25 + 15"),
        Kind.Difference to listOf("What is the difference between blue and red pens?" to "25 - 15"),
        Kind.Average to listOf("What is the average of blue and red pens?" to "(25 + 15) / 2"),
    )

    /**
     * Asks the model for the calculation, not for its result. It gets only the text and the question, without the rest of the chat, and the examples as if they
     * had been said before: measured on 15 questions about four texts, Qwen3.5 and Gemma 4 then wrote 15 right ones. With the same examples inside the
     * question, at the end of the chat, Qwen3.5 wrote 9.
     */
    fun chat(question: String, kind: Kind, given: List<String>): List<Pair<String, String>> {
        val asked = asked(question)
        val text = (given + question.trim().removeSuffix(asked)).filter { it.isNotBlank() }.joinToString("\n").takeLast(5000).ifEmpty { question }
        val example = "There are 40 pens, 25 blue and 15 red. 5 pens leaked."
        return listOf("system" to "Turn the question into one calculation with numbers from the text. Do not solve it. Write only the calculation. Write NONE if the text lacks a number.") +
            examples.getValue(kind).flatMap { (q, a) -> listOf("user" to "Text: $example\nQuestion: $q", "assistant" to a) } + ("user" to "Text: $text\nQuestion: ${asked.trim()}")
    }

    private val calculation = Regex("[-(\\s]*[₹$]?[0-9][0-9.,()\\s+*/x×÷₹$%-]*")

    /** The answer from what the model has [written], or null when that can't be trusted: every number must be in the [source]. */
    fun answer(kind: Kind, written: String, source: String): String? {
        val line = written.lines().map { it.substringBefore('=').replace("**", "").replace("`", "").replace(Regex("(?:[\\p{L}&&[^x]]|x(?=\\p{L}))\\p{L}*"), " ") }.firstNotNullOfOrNull { l ->
            calculation.findAll(l).map { it.value.trim() }.firstOrNull { Regex("[0-9)]\\s*[-+*/x×÷]\\s*[₹$(]*[0-9]").containsMatchIn(it) }
        } ?: return null
        var e = line.replace(Regex("[₹$%]"), "").trim().trimEnd('.', ',', '-', '+', '*', '/', ' ')
        while (e.count { it == '(' } < e.count { it == ')' } && e.endsWith(")")) e = e.dropLast(1).trim()
        if (kind == Kind.Percent && !Regex("[*x×]\\s*100(?![0-9.])|(?<![0-9.])100\\s*[*x×]").containsMatchIn(e)) e = if (Regex("[-+]").containsMatchIn(e.replace(Regex("\\([^)]*\\)"), ""))) "($e) * 100" else "$e * 100"
        val has = numbers(source).map(::num).toSet() + said(source)
        val used = numbers(e.replace(Regex("(?<=[0-9)])\\s*-"), " - ")).map { abs(num(it)) }
        val count = used.size - 1.0
        if (!used.all { it in has || kind == Kind.Percent && it == 100.0 || kind == Kind.Average && it == count }) return null
        if (used.count { it in has } < 2) return null
        return result(kind, e, source)
    }

    /** Numbers that a text has as words. */
    private fun said(text: String): Set<Double> {
        val l = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty".split(' ')
        val tens = "thirty forty fifty sixty seventy eighty ninety hundred".split(' ')
        val w = text.lowercase().split(Regex("[^a-z]+"))
        return w.mapNotNull { x -> l.indexOf(x).takeIf { it >= 0 }?.toDouble() ?: tens.indexOf(x).takeIf { it >= 0 }?.let { (it + 3) * 10.0 } }.toSet()
    }

    // ---------- the sum ----------

    private fun result(kind: Kind?, calculation: String, source: String): String? {
        val v = evaluate(calculation) ?: return null
        val indian = Regex("₹|\\b(?:rs|rupees?|inr|lakhs?|crores?)\\b|\\d,\\d\\d,\\d{3}", RegexOption.IGNORE_CASE).containsMatchIn(source)
        val shown = show(v, indian)
        val exact = abs(num(shown) - v) < 1e-9
        val sum = calculation.replace(Regex("\\s*([+*/x×÷]|(?<=[0-9)\\s])-)\\s*")) { m -> " " + when (m.groupValues[1]) { "*", "x" -> "×"; "/" -> "÷"; else -> m.groupValues[1] } + " " }.replace(Regex("\\s+"), " ").trim()
        return (if (exact) "" else "About ") + shown + (if (kind == Kind.Percent) "%" else "") + ". That is $sum."
    }

    /** 6.0 as 6, 33.3333 as 33.33, 1234567 as 1,234,567, or as 12,34,567 where rupees are counted. */
    fun show(v: Double, indian: Boolean = false): String {
        val s = String.format(Locale.ENGLISH, if (abs(v) in 1e-9..0.01) "%.6f" else "%.2f", abs(v)).trimEnd('0').trimEnd('.')
        val whole = s.substringBefore('.'); val rest = s.substringAfter('.', "").let { if (it.isEmpty()) "" else ".$it" }
        val grouped = if (whole.length <= 3) whole else (if (indian) whole.dropLast(3).reversed().chunked(2) else whole.dropLast(3).reversed().chunked(3)).joinToString(",").reversed() + "," + whole.takeLast(3)
        return (if (v < 0 && s != "0") "-" else "") + grouped + rest
    }

    /** Works out + - * / and brackets. Null when [text] isn't a calculation. */
    fun evaluate(text: String): Double? {
        val s = text.replace(Regex("(?<=[0-9]),(?=[0-9])"), "").replace('×', '*').replace('x', '*').replace('÷', '/').filterNot { it.isWhitespace() }
        var at = 0; var bad = s.isEmpty()
        fun sum(): Double {
            fun one(): Double {
                if (at < s.length && s[at] == '-') { at++; return -one() }
                if (at < s.length && s[at] == '(') { at++; val v = sum(); if (at < s.length && s[at] == ')') at++ else bad = true; return v }
                val from = at
                while (at < s.length && (s[at].isDigit() || s[at] == '.')) at++
                return s.substring(from, at).toDoubleOrNull() ?: run { bad = true; 0.0 }
            }
            fun product(): Double { var v = one(); while (!bad && at < s.length && s[at] in "*/") { val c = s[at++]; val w = one(); v = if (c == '*') v * w else v / w }; return v }
            var v = product()
            while (!bad && at < s.length && s[at] in "+-") { val c = s[at++]; val w = product(); v = if (c == '+') v + w else v - w }
            return v
        }
        val v = sum()
        return v.takeIf { !bad && at == s.length && it.isFinite() }
    }
}
