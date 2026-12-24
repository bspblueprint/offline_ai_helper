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

    // measured with the model itself: with this wording it said SIMPLE to all of 40 simple requests. A shorter one lost half of them.
    const val LABEL = "Reply with one word, SIMPLE or COMPLEX.\nSIMPLE: correct the grammar or spelling of a short sentence, or reword a short sentence.\n" +
        "COMPLEX: everything else: Linux, code, how or why questions, explanations, professional or formal writing."

    /** True only for a clear SIMPLE. */
    fun isSimple(reply: String): Boolean = Regex("^\\W*SIMPLE\\b", RegexOption.IGNORE_CASE).containsMatchIn(reply) && !reply.contains("COMPLEX", true)
}
