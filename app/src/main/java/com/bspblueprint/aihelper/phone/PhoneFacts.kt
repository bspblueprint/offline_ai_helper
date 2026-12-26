package com.bspblueprint.aihelper.phone

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** What the phone knows about itself at one moment. Null where it doesn't say. */
data class PhoneNow(
    val time: Long, val zone: TimeZone, val clock24: Boolean,
    val battery: Int? = null, val charging: Boolean = false,
    val freeStorage: Long? = null, val storage: Long? = null, val freeMemory: Long? = null, val memory: Long? = null,
    /** "Wi-Fi", "mobile data", "another network", or null when there is no internet. */
    val network: String? = null,
    val model: String = "", val android: String = "", val language: String = "", val alarm: Long? = null,
)

/**
 * Puts what the phone knows next to a question, because the model itself has no clock and would make a time up.
 * Each fact goes only with a question that can need it, because every extra word costs a slow phone reading time before each answer.
 */
object PhoneFacts {
    enum class About(words: String) {
        Battery("battery|charg(e|ed|ing|er)|power left"),
        Storage("storage|disk space|free space|space left|(phone|internal) memory|how much space"),
        Memory("ram|free memory|memory (is )?(free|left|used|available)"),
        Network("internet|online|offline|wi-?fi|mobile data|network|connected"),
        Phone("(my|this|which|what) (phone|mobile|device|handset)|phone (model|name|details)|android version|version of android|(which|what) android"),
        Language("(phone|system|my) language"),
        Alarm("alarm|wake me|wake up"),
    ;
        val asked = Regex("\\b($words)\\b", RegexOption.IGNORE_CASE)
    }

    fun about(question: String): Set<About> = About.entries.filter { it.asked.containsMatchIn(question) }.toSet()

    private fun format(now: PhoneNow, pattern: String, at: Long = now.time) = SimpleDateFormat(pattern, Locale.ENGLISH).apply { timeZone = now.zone }.format(Date(at))

    fun time(now: PhoneNow, at: Long = now.time) = format(now, if (now.clock24) "HH:mm" else "h:mm a", at).uppercase()
    fun date(now: PhoneNow, at: Long = now.time) = format(now, "EEEE, d MMMM yyyy", at)
    fun zone(now: PhoneNow): String = now.zone.getDisplayName(now.zone.inDaylightTime(Date(now.time)), TimeZone.LONG, Locale.ENGLISH)

    fun say(now: PhoneNow, a: About): String = when (a) {
        About.Battery -> now.battery?.let { "The battery is at $it%" + if (now.charging) " and charging." else ", not charging." } ?: "The phone doesn't tell its battery level."
        About.Storage -> if (now.freeStorage == null || now.storage == null) "The phone doesn't tell its free storage." else "Free storage: ${gb(now.freeStorage)} of ${gb(now.storage)}."
        About.Memory -> if (now.freeMemory == null || now.memory == null) "The phone doesn't tell its free memory." else "Free memory (RAM): ${gb(now.freeMemory)} of ${gb(now.memory)}."
        About.Network -> if (now.network == null) "The phone has no internet now." else "The phone is online over ${now.network}."
        About.Phone -> "This phone is a ${now.model} with Android ${now.android}."
        About.Language -> "The phone's language is ${now.language}."
        About.Alarm -> now.alarm?.let { "The next alarm is at ${time(now, it)} on ${date(now, it)}." } ?: "No alarm is set."
    }

    private val clock = Regex("\\b(?:time|clock|o'?clock)\\b", RegexOption.IGNORE_CASE)
    private val calendar = Regex("\\b(?:date|day|today|month|year|week ?day|tomorrow|yesterday)\\b", RegexOption.IGNORE_CASE)
    private val otherDay = Regex("\\b(tomorrow|yesterday)\\b", RegexOption.IGNORE_CASE)

    private const val TALK = "(?:(?:please|can you|could you|tell me|tell|show me|show|say|give me|check|what is|what's|what are|whats|do you know|hey|ok|okay|and|the|my|current|exact|right now|kindly)\\s+)*"
    private const val AFTER = "(?:\\s+(?:now|right now|please|today|is it|it is|here|da|pa|once|again|exactly|in india|in|on|my|this|the|phone|mobile|enna|aachu|and|date|day|time|month|year|of))*"
    private val simple = listOf(
        Regex("^${TALK}(?:time|today'?s date|todays? date|date|day|month|year|today)$AFTER$", RegexOption.IGNORE_CASE),
        Regex("^${TALK}(?:what|which) (?:time|date|day|month|year|week ?day) (?:is|will)(?: (?:it|this|today|now|be|tomorrow|day|the|right|here|please|day after|da|pa))*$", RegexOption.IGNORE_CASE),
        Regex("^${TALK}(?:today|tomorrow|yesterday)(?:'s| is| was)?(?: (?:what|which))?(?: (?:date|day))?(?: (?:today|please|it is|is it))*$", RegexOption.IGNORE_CASE),
        Regex("^${TALK}(?:date|day) (?:tomorrow|yesterday|today)$", RegexOption.IGNORE_CASE),
    )
    private val aboutPhone = Regex(
        "^(?:$TALK(?:battery|charge|storage|free storage|free space|ram|free ram|free memory|android version|phone (?:model|details|name|storage|battery)|next alarm)\\b.{0,40}|(?:how much|how many|is|am|are|do|does|which|what|when|at what|have)\\b.*)$", RegexOption.IGNORE_CASE,
    )
    /** These make it a question about how something works. */
    private val notFacts = Regex("\\b(?:how do|how to|how can|how does|why|command|linux|kernel|driver|code|script|function|program|board|best|should|explain|save|saving|improve|last longer|drain|difference|mean)\\b", RegexOption.IGNORE_CASE)

    /** Whether [question] only asks for the time, the date or another fact that the phone knows. A plain rule: no model is needed for it. */
    fun asks(question: String): Boolean {
        val q = question.trim().trimEnd('?', '.', '!', ' ').replace(Regex("[,’]"), " ").replace(Regex("\\s+"), " ")
        if (q.length > 70 || notFacts.containsMatchIn(q)) return false
        if (simple.any { it.matches(q) }) return true
        return about(q).any { it != About.Phone || Regex("\\b(?:version|model|details|name|which|what)\\b", RegexOption.IGNORE_CASE).containsMatchIn(q) } && aboutPhone.matches(q)
    }

    /** The whole answer to a question about the phone, without the model, for questions that [asks] knows. */
    fun answer(question: String, now: PhoneNow): String {
        // "the battery of my phone" and "the time on my phone" aren't about which phone it is
        val facts = about(question).let { f -> if (f.size > 1 || clock.containsMatchIn(question) || calendar.containsMatchIn(question)) f - About.Phone else f }
        val other = otherDay.find(question)?.value?.lowercase()
        // an alarm "for tomorrow" is about the alarm
        if (facts.isNotEmpty()) return (listOfNotNull(if (clock.containsMatchIn(question) && About.Alarm !in facts) "It is ${time(now)}." else null) + facts.map { say(now, it) }).joinToString(" ")
        if (other != null) {
            val at = java.util.Calendar.getInstance(now.zone).apply { timeInMillis = now.time; add(java.util.Calendar.DAY_OF_MONTH, if (other == "tomorrow") 1 else -1) }.timeInMillis
            return if (other == "tomorrow") "Tomorrow is ${date(now, at)}." else "Yesterday was ${date(now, at)}."
        }
        val asksTime = clock.containsMatchIn(question); val asksDate = calendar.containsMatchIn(question)
        return when {
            asksTime && !asksDate -> "It is ${time(now)}."
            asksDate && !asksTime -> "Today is ${date(now)}."
            // a misheard word ("what is the dime") gets both
            else -> "It is ${time(now)} on ${date(now)}."
        }
    }

    private val needsTime = Regex(
        "\\b(?:times?|clock|dates?|days?|today|tonight|tomorrow|yesterday|now|currently|current|latest|recent|weeks?|weekend|months?|years?|hours?|minutes?|morning|afternoon|evening|night|when|old|age|ago|since|until|till|born|" +
            "birthday|anniversary|deadline|schedule|calendar|plan|next|last|season|festival|monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b", RegexOption.IGNORE_CASE,
    )

    /** The lines that go after a question, as the model reads them. Empty when the question needs nothing from the phone. */
    fun forQuestion(question: String, now: PhoneNow): String {
        // asked for in a way the app didn't understand: a model would say that it did it
        val more = about(question).map { say(now, it) } + if (ClockTalk.wants(question)) listOf("No alarm, timer or task was set for this request. Don't say that you set one.") else emptyList()
        val all = listOfNotNull(if (needsTime.containsMatchIn(question)) "it is ${time(now)} on ${date(now)}, ${zone(now)}." else null) + more
        return if (all.isEmpty()) "" else "\n\n(From my phone, right now: ${all.joinToString(" ")})"
    }

    private fun gb(bytes: Long) = String.format(Locale.ENGLISH, "%.1f GB", bytes / 1e9)
}
