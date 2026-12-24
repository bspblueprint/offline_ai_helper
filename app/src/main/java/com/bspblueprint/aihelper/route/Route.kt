package com.bspblueprint.aihelper.route

/**
 * Which model answers. The small one may only correct or reword one short sentence. A plain rule looks first whether a request can be that at
 * all; everything else goes to the big model at once. For the rest the small model says SIMPLE or COMPLEX, and only a clear SIMPLE counts.
 *
 * The rule is there because the small model alone isn't able to do this: asked for a label, it says SIMPLE to nearly everything.
 */
object Route {
    private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private val asksToFix = r(
        "\\b(?:correct|correction|fix|grammar|grammer|spelling|punctuation|tense|re-?word|re-?phrase|re-?write|paraphrase|shorten|shorter|simpler|say (?:this|it)|another (?:way|word)|other word|" +
            "is (?:this|it|the sentence)(?: sentence)? (?:right|correct|ok|okay)|right or wrong|mistakes? in|proof-?read)\\b|^is .{2,60} (?:right|correct)$",
    )
    private val needsMore = r(
        "\\b(?:professional(?:ly)?|formal(?:ly)?|business|corporate|official|polite(?:ly)?|e-?mails?|mail|letter|reply|message to|manager|boss|client|customer|linkedin|resume|report|status update|statement|" +
            "explain|explanation|why|how|teach|rules?|difference|examples?|lesson|practice|exercise|reasons?|" +
            "code|script|function|program|command|error|bug|kernel|driver|linux|makefile|python|java|bash|shell|regex|paragraph|essay|article|story|translate|in tamil|in hindi)\\b",
    )

    /** Whether [question] can be a request to correct or reword one short sentence. What stands after a colon or in quotes is that sentence, and may be about anything. */
    fun maybeSimple(question: String): Boolean {
        val q = question.trim()
        if (q.length > 220 || '\n' in q || "`" in q) return false
        val colon = q.indexOf(':').takeIf { it in 3..60 } ?: q.indexOf(',').takeIf { it in 3..40 && asksToFix.containsMatchIn(q.take(it)) }
        val quoted = Regex("[\"“”][^\"“”]{2,}[\"“”]").find(q)
        val asking = when { colon != null -> q.take(colon); quoted != null -> q.removeRange(quoted.range); else -> q }
        val sentence = when { colon != null -> q.substring(colon + 1); quoted != null -> quoted.value; else -> q }
        if (!asksToFix.containsMatchIn(asking.trim().trimEnd('?', '.', ' ')) || needsMore.containsMatchIn(asking)) return false
        // "make this shorter" is about something said before, which only the big model has read
        if (sentence.trim().split(Regex("\\s+")).size < if (colon != null || quoted != null) 1 else 5) return false
        // more than two sentences are a text
        return sentence.trim().split(Regex("[.!?]+\\s+")).count { it.isNotBlank() } <= 2
    }

    private fun ask(q: String) = "Request: $q\nReply SIMPLE or COMPLEX."

    /**
     * What the small model has read before a question comes. Of eight wordings, measured on 95 requests, this one kept all 40 simple ones
     * SIMPLE. It also says SIMPLE to 53 of 55 hard ones, which is why [maybeSimple] comes first.
     */
    val START: List<Pair<String, String>> = listOf(
        "system" to "Decide who should handle the request. Reply SIMPLE for fixing or rewording one short sentence. Reply COMPLEX for questions, code, Linux, explanations and professional writing.",
    ) + listOf(
        "Correct this: he go to school" to "SIMPLE", "How do I check disk space in Linux?" to "COMPLEX",
        "Fix the grammar: we was happy" to "SIMPLE", "Make this professional: give me the file now" to "COMPLEX",
        "Reword this: I am hungry" to "SIMPLE", "Explain what a pointer is" to "COMPLEX",
        "Is this correct: she have a car" to "SIMPLE", "Write a formal mail about a delay" to "COMPLEX",
    ).flatMap { (q, a) -> listOf("user" to ask(q), "assistant" to a) }

    fun question(q: String): List<Pair<String, String>> = START + ("user" to ask(q))

    /** True only for a clear SIMPLE. */
    fun isSimple(reply: String): Boolean = Regex("^\\W*SIMPLE\\b", RegexOption.IGNORE_CASE).containsMatchIn(reply) && !reply.contains("COMPLEX", true)
}
