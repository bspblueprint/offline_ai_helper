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
        Phone("(my|this|which|what) (phone|mobile|device|handset)|phone (model|name)|android version|version of android|(which|what) android"),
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

    /** The whole answer to a question about the phone, without the model. For questions the router is sure about. */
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
        val more = about(question).map { say(now, it) }
        val all = listOfNotNull(if (needsTime.containsMatchIn(question)) "it is ${time(now)} on ${date(now)}, ${zone(now)}." else null) + more
        return if (all.isEmpty()) "" else "\n\n(From my phone, right now: ${all.joinToString(" ")})"
    }

    private fun gb(bytes: Long) = String.format(Locale.ENGLISH, "%.1f GB", bytes / 1e9)
}
