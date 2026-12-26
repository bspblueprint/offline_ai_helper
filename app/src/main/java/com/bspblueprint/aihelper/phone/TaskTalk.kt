package com.bspblueprint.aihelper.phone

import com.bspblueprint.aihelper.phone.ClockTalk.Kind
import com.bspblueprint.aihelper.phone.ClockTalk.POLITE
import com.bspblueprint.aihelper.phone.ClockTalk.Wish
import com.bspblueprint.aihelper.phone.Times.B
import com.bspblueprint.aihelper.phone.Times.E

/** Finds a task in "remind me to call the bank tomorrow at 5 PM" and "add buy milk to my to-do list", in English and Tamil. The rest is as in [ClockTalk]. */
object TaskTalk {
    private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    private const val W = "[\\p{L}\\p{M}]*"
    private const val NOUN = "(?:tasks?|to-?dos?|to do|reminders?|டாஸ்க்|டாஸ்க|டாஸ்கை|ரிமைண்டர்|ரிமைன்டர்|நினைவூட்டல்)"
    private const val LIST = "(?:(?:to-?dos?|to do|tasks?|reminders?)(?: (?:list|app))?|calendar|to-?do list|டூடூ லிஸ்ட்)"
    private val any = r("$B(?:$NOUN$E|remind me|remind பண்|calendar$E|note down|நினைவூட்|நினைவுபடுத்|நினைவு படுத்|ஞாபகப்படுத்|ஞாபகம் ?படுத்|ஞாபகப் ?படுத்|ரிமைண்ட்|டூடூ)")

    /** "Add a task: ..." What follows the noun must lead to the task, or it is a task of FreeRTOS or Yocto. */
    private val noun = r("^$POLITE(?:set(?: up)?|add|create|make|put|new|note(?: down)?|write down|schedule|keep|save|give|i need|i want|need)(?: me| up)?(?: an?| the| one| another| my| this| new| quick)* $NOUN(?: item| on (?:my|the|this) phone| in (?:my|the|this) phone| for me)*(?=\\s*(?:$|[:,-]|(?:to|for|called|named|saying|that|about|of|on|at|by|tomorrow|today|tonight|this|next|every|in \\w+ (?:minute|hour|day|week)s?)$E))(.*)$")
    /** "Add a task buy milk" */
    private val short = r("^$POLITE(?:add|set)(?: an?| the| one| another| my| new)* task (?!(?:in|with|using|list|manager|queue|switch|stack|priority|group|handler|runner|state|affinity|delay|id)$E)(.+)$")
    private val bare = r("^(?:new )?$NOUN ?[:-] ?(.+)$")
    /** "Put the meeting on my calendar" */
    private val listed = r("^$POLITE(?:add|put|write|note|save|create|make|schedule|set)(?: down)? (.+?),? (?:to|in|into|on|as) (?:a |my |the |google |phone )*$LIST$E(.*)$")
    private val remind = r("^$POLITE(?:remind me|give me a reminder)(?: again)?$E(?!\\s*(?:how|what|which|why|where|who|whether|if|when)$E)(.*)$")

    private const val PUT = "(?:சேர்|சேர்க்க$W|சேர்த்து$W|வை|வைங்க|வையுங்கள்|வைக்கவும்|போடு|போடுங்க|உருவாக்கு$W|(?:add|ஆட்|set|செட்|create) ?(?:பண்|செய்)$W|add pannu|vai|podu|pannu)"
    private val tamilRemind = r("^(.*?)$B(?:என்று |னு |ன்னு )?(?:எனக்கு |என்னை )?(?:நினைவூட்$W|நினைவு ?படுத்$W|ஞாபகப் ?படுத்$W|ஞாபகம் ?படுத்$W|(?:remind|ரிமைண்ட்|ரிமைன்ட்) ?பண்$W)(?: ?(?:விடு|விடுங்க|விடுங்கள்|வேண்டும்|வேணும்))?$E(.*)$")
    private val tamilNoun = r("^(.*?)$B(?:ஒரு |புதிய |என் |என்னோட )*(?:$NOUN|டூடூ|to-?do|(?:google )?(?:calendar|காலண்டர்|காலெண்டர்))(?: ?லிஸ்ட்| list)?(?: ?(?:ல|இல்|ஆக|ஆ|ஐ|ல்ல))?$E(.*?)$B$PUT$E(.*)$")

    private val notThis = r("$B(?:correct|grammar|rephrase|translate|translation|sentence|don'?t|do not|never|எப்படி|ஏன்|வேண்டாம்)$E")
    private val work = r("$B(?:freertos|zephyr|rtos|scheduler|yocto|bitbake|recipe|threads?|struct|c\\+\\+|python|kotlin|java|code|function|app in|asyncio|celery|cron|systemd)$E")

    fun mayBe(q: String) = any.containsMatchIn(q)

    /** Whether it is asked for at the start, also when the rest isn't understood. */
    fun wants(q: String) = q.trim().let { t -> r("^$POLITE(?:set|add|create|make|put|new|schedule|remind me|save)$E").containsMatchIn(t) || tamilRemind.matches(t) || tamilNoun.matches(t) }

    private val others = r("^$POLITE(?:show(?: me)?|list|read(?: out)?|tell me|what(?: are|'s| is)|which are|do i have(?: any)?|check|delete|remove|cancel|complete|finish|change|clear)(?: me| all| of| about| my| the| next| any)* (?:my |next )?(?:tasks|reminders?|to-?do list|to-?dos)(?: (?:for|do i have|today|tomorrow|this|week|now|please|on|my|phone|list|app|pending|left))*$")

    /** Asked to show or to delete tasks, which a model would make up. */
    fun beyond(q: String) = others.matches(q) && r("$B(?:my|reminders?|i)$E").containsMatchIn(q)

    fun wish(q: String, now: PhoneNow): Wish? {
        if (!mayBe(q)) return null
        val tamil = q.any { it in '\u0B80'..'\u0BFF' }
        var reminds = false; var titled = true
        val said = remind.find(q)?.let { reminds = true; it.groupValues[1] }
            ?: listed.find(q)?.let { it.groupValues[1].replace(r("^(?:an? |one |the |new )*$NOUN ?(?=$|to |for |:)"), "") + " " + it.groupValues[2] }
            ?: noun.find(q)?.let { reminds = r("$B(?:reminders?)$E").containsMatchIn(q.substring(0, it.groups[1]!!.range.first)); it.groupValues[1] }
            ?: short.find(q)?.groupValues?.get(1)
            ?: bare.find(q)?.groupValues?.get(1)
            ?: (if (tamil) tamilRemind.find(q)?.let { reminds = true; it.groupValues[1] + " " + it.groupValues[2] } ?: tamilNoun.find(q)?.let { m -> m.groupValues.drop(1).joinToString(" ") } else null)
            ?: return null
        if (notThis.containsMatchIn(q)) return null
        // "create a task for the scheduler in FreeRTOS"
        if (work.containsMatchIn(q) && !r("^\\s*(?:to|:)$E").containsMatchIn(said) && !reminds) return null
        val heard = Times.find(said, now.clock24, title = true)
        val title = title(heard.rest, tamil)
        return Wish(Kind.Task, heard.copy(rest = ""), title, tamil, reminds)
    }

    private val lead = r("^(?:(?:to|for|about|of|that|called|named|saying|titled|which says|i (?:have|need) to|i should|me|and|please|also|a|an|the|my|on|at|by|in|with)$E[ ,:]*|[:,. -]+)+")
    private val tail = r("(?:[ ,]+(?:please|to|for|on|at|by|in|and|da|pa|the|for me|thanks|thank you|with|on my phone|on the phone|in my phone|as well|also|என்று|னு|எனக்கு|என்னை|ஒரு|க்கு)|[ ,:.-]+)+$")

    /** The task in as few words as it was said. */
    internal fun title(rest: String, tamil: Boolean = false): String {
        var t = rest.replace(lead, "").replace(tail, "").trim(' ', '"', '\u201c', '\u201d', '\'')
        if (tamil) t = t.replace(r("^(?:எனக்கு|என்னை|ஒரு)$E ?"), "").replace(r("(?<=ம்)னு$|(?<=ும்)ன்னு$| என$| பற்றி$| பத்தி$"), "").trim()
        return t.replaceFirstChar { it.uppercase() }.take(100)
    }
}
