package com.bspblueprint.aihelper.route

/**
 * Which model answers. The small one may only correct or reword one short sentence. A plain rule looks first whether a request can be that at
 * all; everything else goes to the big model at once. For the rest the small model says SIMPLE or COMPLEX, and only a clear SIMPLE counts.
 *
 * The rule is there because the small model alone isn't able to do this: asked for a label, it says SIMPLE to nearly everything.
 */
object Route {
    private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    /** The only words that a request to correct or reword may consist of. "Fix the boot problem" and "which tense is it" have others. */
    private val asking = (
        "please pls kindly just once can could will you hi hello correct correction fix check proofread reword rephrase rewrite paraphrase shorten make say " +
            "is are this it that the a an my me for in of to or and any one with if there same following below given short small shorter simpler simple clearer better nicer another other " +
            "right wrong ok okay correctly properly sentence line grammar grammer grammatically spelling spellings punctuation tense english mistake mistakes error errors way word words"
        ).split(' ').toSet()
    private val fixes = r("\\b(?:correct|correction|fix|check|proofread|reword|rephrase|rewrite|paraphrase|shorten|shorter|simpler|clearer|better|nicer|say|spelling|grammar|grammer|tense|right|wrong|ok|okay|mistakes?)\\b")
    /** What is to be corrected must be named, when nothing sets the sentence apart. "Fix the ..." and "correct me if ..." don't. */
    private val names = r("\\b(?:this|sentence|grammar|grammer|english|spelling|(?:way|words?) to say)\\b")
    private val thisOne = r("\\b(?:this|(?:way|words?) to say)\\b")
    private val aboutWords = r("\\b(?:sentence|grammar|grammer|grammatically|english|spelling|punctuation|tense)\\b")
    private val isIt = r("^(?:please )?(?:is|are)\\b|\\b(?:right|wrong|ok|okay)\\b")
    private val someone = r("\\b(?:i|we|you|he|she|they|my|our|your|his|her|their|me|us|him|them|myself)\\b")
    private val code = Regex("[{}<>;=|\\\\\\[\\]`$]|\\b0x|\\w\\(|/\\w+/")
    private val word = Regex("[A-Za-z0-9'’-]+")

    /**
     * Whether [question] can be a request to correct or reword one short sentence: it begins with nothing but words that ask for that, and
     * then comes an ordinary sentence. In doubt it isn't: the big model can do this too, the small one can do nothing else.
     */
    fun maybeSimple(question: String): Boolean {
        val q = question.trim()
        if (q.length > 220 || '\n' in q) return false
        val words = word.findAll(q).toList()
        val run = words.takeWhile { it.value.lowercase() in asking }
        if (run.isEmpty()) return false
        // the request ends at the first mark after its words, or where other words begin
        val mark = Regex("[:,?\"“]| [-–] ").find(q)?.range?.first?.takeIf { it > 2 && it <= run.last().range.last + 3 }
        // other words before a colon ask for something else: "say this professionally: ..."
        if (mark == null && q.indexOf(':') in 0..60) return false
        val end = mark ?: (run.last().range.last + 1)
        val request = q.take(end); val sentence = q.drop(end).trim(':', ',', '?', '"', '“', '”', ' ', '-', '–')
        if (!fixes.containsMatchIn(request) || mark == null && !thisOne.containsMatchIn(request) || mark != null && q[mark] == ',' && !names.containsMatchIn(request)) return false
        if (code.containsMatchIn(sentence)) return false
        // "is this right: a mutex can sleep" may ask about the fact, not the words
        if (isIt.containsMatchIn(request) && !aboutWords.containsMatchIn(request) && !someone.containsMatchIn(sentence)) return false
        if (word.findAll(sentence).count() < 3) return false
        // more than two sentences are a text
        return sentence.split(Regex("[.!?]+\\s+")).count { it.isNotBlank() } <= 2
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
