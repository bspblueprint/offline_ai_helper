package com.bspblueprint.aihelper.phone

import com.bspblueprint.aihelper.phone.Times.B
import com.bspblueprint.aihelper.phone.Times.CUT_FREE
import com.bspblueprint.aihelper.phone.Times.Day
import com.bspblueprint.aihelper.phone.Times.E
import com.bspblueprint.aihelper.phone.Times.Half
import com.bspblueprint.aihelper.phone.Times.Heard
import java.util.Calendar

/**
 * Understands "set an alarm for 6 AM", "set a timer for 10 minutes" and "remind me to call the bank tomorrow at 5 PM", and says what was set. A wrong time is worse than no alarm, so
 * anything that isn't clear is asked about. The Clock app itself is in [Clock], the calendar in [TaskCalendar]. A plain rule, free of Android, in English and Tamil.
 */
object ClockTalk {
    /** What the Clock app is told. */
    sealed interface Act {
        /** [at] is when it rings first. [days] as in [Calendar], empty for once. */
        data class Alarm(val at: Long, val hour: Int, val minute: Int, val days: Set<Int> = emptySet(), val label: String = "") : Act
        data class Timer(val seconds: Int, val label: String = "") : Act
        /** [at] is the time, or midnight at the beginning of the day when it is only for a day. */
        data class Task(val title: String, val at: Long, val timed: Boolean, val days: Set<Int> = emptySet()) : Act
    }

    /** Android's page where the sync of the Google calendar is turned on. */
    data object SyncPage : Act
    /** The Google Calendar app, whose own switch lets other apps see the calendar. */
    data object CalendarApp : Act

    enum class Kind { Alarm, Timer, Task }

    enum class Result {
        /** Android shows the alarm as its next one, or the task is in the calendar. */ Set,
        /** The Clock app took it, but an earlier alarm hides it from Thunai. */ Hidden,
        /** The Clock app took it, but Android doesn't show it. */ Missing,
        /** A timer, which Android tells nothing about. */ Taken,
        /** The task is in the Google calendar of a phone that doesn't sync it. */ NotSynced,
        /** No Clock app, or no Google calendar on the phone. */ NoApp,
        Refused,
        /** The calendar wasn't allowed. */ NotAllowed,
        /** Thunai isn't on the screen, and Android opens nothing then. */ Behind,
    }

    /** What is wanted, as far as it was said. */
    data class Wish(val kind: Kind, val heard: Heard, val label: String, val tamil: Boolean, /** "Remind me" needs a time, a task only a day. */ val reminds: Boolean = false) { val timer get() = kind == Kind.Timer }
    /** After a question. [yes] is what a plain "yes" would mean. [asked] is the question, by which one knows whether it was the last thing said. */
    data class Pending(val wish: Wish, val asked: String, val yes: Wish? = null, /** Then "yes" opens this. */ val opens: Act? = null)

    sealed interface Step {
        data class Do(val act: Act, val tamil: Boolean) : Step
        data class Ask(val text: String, val next: Pending) : Step
        data class Say(val text: String) : Step
    }

    private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    internal const val POLITE = "(?:(?:hey|hi|ok|okay|please|kindly|just|now|so|and|also|then|thunai|துணை|can you|could you|will you|would you|i want you to|i want to|i need to|i'd like to|help me|let us|let's|you|to)[ ,]+)*"
    private const val ALARM = "(?:alarms?(?: ?clock)?|அலாரம்|அலாரத்தை|அலார்ம்|அலாரம|அலாரமை|ஆலாரம்|அலரம்)"
    private const val TIMER = "(?:timers?|டைமர்|டைமரை|டைமர|டைம்மர்)"
    private const val VERB = "(?:set(?: up)?|put|keep|create|add|make|schedule|fix|start|give|turn on|switch on|i need|i want|need|want|get|run|செட்|வை)"
    private val any = r("$B(?:$ALARM|$TIMER|wake me|wake up|count ?down|எழுப்[\\p{L}\\p{M}]*)")
    private val starts = r("^$POLITE$VERB(?: me| up| for me)*(?: an?| the| one| 1| my| another| new)* ")
    private val wake = r("^${POLITE}(?:wake me(?: up)?|wake up me|get me up)$E")
    /** Only with a time: "I have to wake up at 5 AM". */
    private val wakesUp = r("^$POLITE(?:i (?:have|need|want|must|got|should) (?:to )?)?(?:wake up|get up)$E")
    private val tamilWake = r("$B(?:என்னை |என்ன |எங்களை )?எழுப்பி? ?(?:விடு[\\p{L}\\p{M}]*|விடவும்|[\\p{L}\\p{M}]*)$E")
    /** What the Tamil verbs look like, in both scripts. */
    private const val PUT = "(?:set |செட் |வச்சு |வைத்து )?(?:வை|வைங்க|வைங்க|வையுங்கள்|வைக்கவும்|வைக்கணும்|வைக்கனும்|வைக்க வேண்டும்|வச்சிடு|வச்சிடுங்க|வச்சுடு|வைத்துவிடு|வைத்து விடு|வைத்துவிடுங்கள்|செட் ?பண்ணு[\\p{L}\\p{M}]*|set ?பண்ணு[\\p{L}\\p{M}]*|பண்ணு|பண்ணுங்க|பண்ணுங்கள்|பண்ணவும்|பண்ணனும்|வைக்க முடியுமா|பண்ண முடியுமா|வைப்பாயா|வைப்பீங்களா|வைப்பீர்களா|செய்|செய்யவும்|செய்யுங்கள்|போடு|போடுங்க|போடுங்கள்|வேண்டும்|வேணும்|" +
        "vai|vainga|vaiyunga|vechidu|vachidu|vechudu|podu|podunga|pannu|pannunga|pannungal|pannidu|venum)"
    private val put = r("$B$PUT$E")

    /** Then the text is about wording, or a question, or somebody's program. */
    private val notThis = r("$B(?:how|why|what|which|when|where|who|does|did|explain|correct|grammar|rephrase|translate|translation|sentence|don'?t|do not|never|எப்படி|என்ன|ஏன்|எப்போது|எப்போ|எத்தனை|எந்த|யார்|வைக்காதே|வேண்டாம்|epdi|eppadi|enna|venam|vendam)$E")
    private val work = r("$B(?:code|linux|kernel|driver|register|interrupts?|irq|rtc|rtcwake|stm32|mcu|board|chip|timerfd|function|api|program|script|commands?|k?hz|mhz|ms|us|ns|µs|microseconds?|milliseconds?|nanoseconds?|python|java|javascript|kotlin|c|bash|cron|systemd|u-?boot|zephyr|freertos|hrtimer|watchdog|threads?|callback|prescaler|counter|pwm|gpio|peripheral|hardware|device tree|dts|app|excel|bootdelay|bootcmd|variable)$E")
    private val undo = r("^${POLITE}(?:cancel|delete|remove|stop|turn off|switch off|disable|dismiss|snooze|change|clear|off|edit|move)$E.{0,40}$B(?:$ALARM|$TIMER)$E.{0,30}$|$B(?:$ALARM|$TIMER)$E.{0,20}$B(?:cancel|off|stop|delete|ரத்து|நீக்[\\p{L}\\p{M}]*|நிறுத்[\\p{L}\\p{M}]*|கேன்சல்|ஆஃப்|ஆப்|அணை[\\p{L}\\p{M}]*|எடுத்[\\p{L}\\p{M}]*|மாத்[\\p{L}\\p{M}]*|மாற்[\\p{L}\\p{M}]*)$E.{0,15}$")
    private val yes = r("^(?:yes|yeah|yep|ya|yup|ok|okay|sure|correct|right|do it|please do|set it|ஆமா|ஆமாம்|ஆம்|சரி|ஓகே|aama|ama|seri|sari|haan)(?:[ ,]+(?:please|do it|do that|set it|sure|வை|பண்ணு|vai|pannu|பண்ணுங்க|வைங்க))*$")
    private val no = r("^(?:no|nope|nah|cancel|stop|leave it|never ?mind|forget it|not now|don'?t|don'?t set it|no need|வேண்டாம்|இல்லை|இல்ல|விடு|venam|vendam|illa)(?:[ ,]+(?:thanks|thank you|cancel|leave it|it|வேண்டாம்|விடு))*$")

    private fun isTamil(q: String) = q.any { it in '\u0B80'..'\u0BFF' }

    /** Whether [question] has a word for it at all. Cheap, for every question. */
    fun mayBe(question: String) = question.length <= 160 && '\n' !in question && (any.containsMatchIn(question) || TaskTalk.mayBe(question))

    /** What to do about [question], or null when it isn't for the clock. [before] is what was asked about last. */
    fun step(question: String, now: PhoneNow, before: Pending? = null): Step? {
        val q = question.trim().trimEnd('.', '!', '?', ' ').replace(Regex("\\s+"), " ")
        if (before != null) answered(q, before, now)?.let { return it }
        if (!mayBe(q)) return null
        if (undo.containsMatchIn(q) && !work.containsMatchIn(q) && !notThis.containsMatchIn(q)) return Step.Say(
            if (isTamil(q)) "அலாரத்தையும் டைமரையும் என்னால் வைக்க மட்டுமே முடியும். மாற்றவோ நிறுத்தவோ Clock app ஐ திறக்கவும்." else "I can set alarms and timers, but not change or stop them. Say \u201copen Clock\u201d to do that there.",
        )
        if (TaskTalk.beyond(q)) return Step.Say("I can add tasks and reminders to your calendar, but not show, change or delete them. Say \u201copen Calendar\u201d to see them there.")
        return anyWish(q, now)?.let { go(it, now) }
    }

    private fun anyWish(q: String, now: PhoneNow) = (if (any.containsMatchIn(q)) wish(q, now) else null) ?: TaskTalk.wish(q, now)

    /** Whether [question] asks to set something. The model is told then that it can't have done it. */
    fun wants(question: String) = mayBe(question) && (starts.containsMatchIn(question.trim()) || wake.containsMatchIn(question.trim()) || put.containsMatchIn(question) || TaskTalk.mayBe(question) && TaskTalk.wants(question))

    private fun wish(q: String, now: PhoneNow): Wish? {
        val maybe = !wake.containsMatchIn(q) && wakesUp.containsMatchIn(q)
        val wakes = maybe || wake.containsMatchIn(q) || tamilWake.containsMatchIn(q)
        val timer = !wakes && r("$B$TIMER$E|count ?down").containsMatchIn(q) && !r("$B$ALARM$E").containsMatchIn(q)
        val begun = starts.find(q)
        var s = (if (maybe) q.replace(wakesUp, "wake me up") else q).replace(r("^$POLITE"), "")
        // only the frame of the request is taken away; what is left must be a time or what it is for
        s = when {
            wakes -> s.replace(r("^(?:wake me(?: up)?|wake up me|get me up)$E"), "$CUT_FREE").replace(tamilWake, "$CUT_FREE")
            begun != null -> q.substring(begun.range.last + 1)
            else -> s
        }
        val noun = r("$B(?:${if (timer) "(?:count ?down )?$TIMER|count ?down" else ALARM})$E(?: ?clock)?")
        val hasNoun = noun.containsMatchIn(s)
        if (!wakes && !hasNoun) return null
        val framed = wakes || begun != null || put.containsMatchIn(s)
        val lead = noun.find(s)?.let { s.substring(0, it.range.first) }.orEmpty()
        s = noun.replaceFirst(s, if (begun != null && lead.isBlank()) "alarm" else " alarm ").replace(r("$B(?:எனக்கு|என்னை|எனக்காக|தயவு செய்து|தயவுசெய்து|ப்ளீஸ்|enakku|ennai|for me|for myself)$E"), " ")
        s = put.replace(s, " ").replace(Regex("\\s+"), " ").trim()
        val heard = Times.find(s, now.clock24, timer = timer)
        val (label, known) = label(heard.rest, wakes)
        val many = heard.several || r("$B(?:two|three|four|five|both|few|[2-9]|இரண்டு|ரெண்டு|மூன்று) (?:$ALARM|$TIMER)$E").containsMatchIn(q)
        // "for 6 to 7" and "10 minutes before 6"
        val unclear = heard.unclear || label.isNotEmpty() && label.none { it.isLetter() }
        val timed = heard.clock != null || heard.seconds != null
        val strange = notThis.containsMatchIn(q.replace(label.ifEmpty { "\u0001" }, ""))
        if (strange) return null
        if (work.containsMatchIn(if (known && timed) q.replace(label.ifEmpty { "\u0001" }, "") else q)) return null
        // "alarm 6 AM" and "10 minute timer" have no verb: then nothing else may be there
        if (!framed && (!timed && heard.day == null || heard.rest != "alarm")) return null
        if (!known && !timed) return null
        // "wake me up when it is ready"
        if (wakes && !timed && (label.isNotEmpty() || maybe)) return null
        return Wish(if (timer) Kind.Timer else Kind.Alarm, heard.copy(rest = "", several = many, unclear = unclear), if (many || unclear) "" else label, isTamil(q))
    }

    private val around = r("^(?:(?:alarm|please|now|for me|on my phone|on the phone|in my phone|on this phone|my phone|quickly|da|pa|ok|okay|itself|only|once|one|an?|the|new|my|another|that|is|at|for|ஒரு|ஒன்று|ஓர்|மட்டும்|போன்ல|போனில்|phone ல|oru|early|again|and|so|it|clock|time|me)(?:[ ,]+|$))+|(?:(?:^|[ ,]+)(?:alarm|please|now|for me|on my phone|on the phone|in my phone|on this phone|da|pa|ok|okay|itself|only|once|thanks|thank you|and|at|for|ஒரு|மட்டும்|time|as|to|sharp|on|in|by))+$")
    private val named = r("^(?:alarm )?(?:to|for|called|named|label(?:l?ed)?|saying|titled|that says|and remind me (?:to|about|of)|with (?:the |a )?(?:label|name|title)(?: of)?|as|because of|because i have|since i have)\\s+(.+)$")

    /** What it is for, and whether that was said in a way that leaves no doubt. */
    private fun label(rest: String, wakes: Boolean): Pair<String, Boolean> {
        val s = rest.replace(r("^(?:alarm[ ,]*)+"), "").trim()
        named.find(s)?.let { m -> return name(m.groupValues[1]) to true }
        named.find(rest.trim())?.let { m -> return name(m.groupValues[1]) to true }
        val bare = s.replace(around, "").trim(' ', ',')
        if (bare.isEmpty() || bare.equals("alarm", true)) return "" to true
        return (if (wakes && !isTamil(bare)) "" else name(bare.replace(r("$B(?:alarm)$E"), " "))) to false
    }
    private fun name(s: String) = s.replace(r("^(?:and )?(?:to )?(?:remind|tell) me (?:to|about|of) "), "").replace(r("(?:[ ,]+(?:please|now|alarm|at|for|on|and|da|pa))+$"), "").replace(r("^(?:the|my) "), "").replace(Regex("\\s+"), " ").trim(' ', ',', '"', '\u201c', '\u201d', '\'').take(60)

    /** What [q] means after a question of the app's own. Null when it is about something else. */
    private fun answered(q: String, p: Pending, now: PhoneNow): Step? {
        val w = p.wish
        if (no.matches(q)) return Step.Say(if (w.tamil || isTamil(q)) "சரி, எதுவும் வைக்கவில்லை." else if (w.kind == Kind.Task) "Okay, I haven't added anything." else "Okay, I haven't set anything.")
        if (p.opens != null) return if (yes.matches(q) || r("^(?:please )?open (?:it|them|the (?:sync )?settings|sync settings|(?:google |the )*calendar(?: app)?)(?: please)?$").matches(q)) Step.Do(p.opens, w.tamil) else null
        if (yes.matches(q)) return p.yes?.let { go(it, now) }
        if (q.length > 60) return null
        // a whole new request
        if (mayBe(q)) anyWish(q, now)?.let { n -> if (n.heard.clock != null || n.heard.seconds != null || n.kind == Kind.Task) return go(n, now) }
        // "what is the task?"
        if (w.kind == Kind.Task && w.label.isEmpty()) return if (r("^(?:how|what|why|which|who|where|when|open|is|are|do|does)$E").containsMatchIn(q)) null else Times.find(q, now.clock24, title = true).let { h ->
            val old = w.heard
            go(w.copy(label = TaskTalk.title(h.rest, isTamil(q)), heard = old.copy(clock = h.clock ?: old.clock, day = h.day ?: old.day, seconds = h.seconds ?: old.seconds, unclear = h.unclear, several = h.several, part = h.part ?: old.part)), now)
        }
        val bare = q.replace(r("^(?:(?:at|for|in|on|it's|it is|i mean|make it|set it (?:at|for|to)|please|ok|okay|the|no|um|uh)[ ,]+)+"), "").replace(put, " ").trim()
        // only "AM" or "PM"
        w.heard.clock?.takeIf { it.half == null }?.let { c -> r("^([ap])\\.? ?m\\.?$").find(bare)?.let { m -> val pm = m.groupValues[1].equals("p", true); return go(w.copy(heard = w.heard.copy(clock = Times.Clock(c.hour % 12 + if (pm) 12 else 0, c.minute, if (pm) Half.PM else Half.AM))), now) } }
        val h = Times.find(bare, now.clock24, answer = true, timer = w.timer)
        if (h.rest.replace(around, "").isNotBlank() && h.rest != "alarm") return null
        val old = w.heard
        if (w.timer) {
            // "10" after "for how long?" could be anything
            return if (h.seconds != null) go(w.copy(heard = old.copy(seconds = h.seconds)), now) else null
        }
        if (h.clock == null && h.seconds == null && h.day == null && h.part == null) return null
        // "in the evening" after "6 in the morning or in the evening?"
        val clock = when {
            h.clock?.half != null -> h.clock
            h.clock != null -> Times.withPart(h.clock, h.part ?: old.part.takeIf { old.clock == null })
            old.clock != null && old.clock.half == null -> Times.withPart(old.clock, h.part)
            else -> old.clock
        }
        return go(w.copy(heard = old.copy(clock = clock, seconds = h.seconds ?: old.seconds.takeIf { h.clock == null }, day = h.day ?: old.day, unclear = h.unclear, several = h.several, part = h.part ?: old.part)), now)
    }

    private fun go(w: Wish, now: PhoneNow): Step {
        val h = w.heard; val ta = w.tamil
        fun ask(text: String, wish: Wish = w, yes: Wish? = null) = Step.Ask(text, Pending(wish, text, yes))
        if (w.timer) {
            if (h.several) return ask(if (ta) "ஒரு நேரத்தில் ஒரு டைமர் மட்டுமே வைக்க முடியும். முதலில் எவ்வளவு நேரத்துக்கு?" else "I set one timer at a time. For how long should the first one run?", w.copy(heard = Heard(null, null, null, "")))
            val s = h.seconds ?: return ask(if (ta) "எவ்வளவு நேரத்துக்கு டைமர் வைக்க வேண்டும்?" else "For how long should the timer run?")
            if (s !in 1..86_400) return ask(if (ta) "டைமர் 24 மணி நேரம் வரை மட்டுமே. எவ்வளவு நேரத்துக்கு வைக்க வேண்டும்?" else "A timer can run for up to 24 hours. For how long should I set it?")
            return Step.Do(Act.Timer(s, w.label), ta)
        }
        if (w.kind == Kind.Task) return goTask(w, now)
        if (h.several) return ask(if (ta) "ஒரு நேரத்தில் ஒரு அலாரம் மட்டுமே வைக்க முடியும். முதலில் எத்தனை மணிக்கு?" else "I set one alarm at a time. Which time first?", w.copy(heard = Heard(null, h.day, null, "")))
        if (h.unclear) return ask(if (ta) "நேரம் சரியாகப் புரியவில்லை. எத்தனை மணிக்கு, காலையா மாலையா?" else "I didn't get the time clearly. What time, and is it AM or PM?", w.copy(heard = Heard(null, h.day.takeIf { !h.unclear }, null, "")))
        if (h.clock == null) {
            val s = h.seconds ?: return ask(if (ta) "எத்தனை மணிக்கு அலாரம் வைக்க வேண்டும்?" else "For what time should I set the alarm?")
            if (s !in 60..86_340) return ask(if (ta) "அலாரம் அடுத்த 24 மணி நேரத்துக்குள் மட்டுமே. எத்தனை மணிக்கு வைக்க வேண்டும்?" else "That has to be between a minute and 24 hours from now. For what time should I set the alarm?", w.copy(heard = Heard(null, null, null, "")))
            // never earlier than asked: the next full minute
            val at = (now.time + s * 1000L + 59_999) / 60_000 * 60_000
            val c = calendar(now, at)
            return Step.Do(Act.Alarm(at, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), label = w.label), ta)
        }
        var clock = h.clock
        if (clock.half == null) {
            // "today at 6", and 6 in the morning is over
            val left = both(clock).let { l -> if (h.day == Day.In(0)) l.filter { first(it, Day.In(0), now)!! > now.time } else l }
            clock = left.singleOrNull() ?: return ask(if (ta) halvesTamil(clock) else halves(clock))
        }
        val at = first(clock, h.day, now) ?: return ask(if (ta) "அந்த நாள் புரியவில்லை. எந்த நாளில், எத்தனை மணிக்கு?" else "I don't know that day. For which day and time should I set it?", w.copy(heard = Heard(null, null, null, "")))
        val soon = next(clock.hour, clock.minute, now)
        val days = (h.day as? Day.Every)?.days.orEmpty()
        val time = PhoneFacts.time(now, at)
        if (days.isEmpty() && at <= now.time) return ask(
            if (ta) "இன்று ${tamilTime(now, at)} மணி கடந்துவிட்டது. நாளைக்கு வைக்கட்டுமா?" else "$time today has already passed. Should I set it for tomorrow?",
            yes = w.copy(heard = h.copy(clock = clock, day = Day.In(1))),
        )
        if (days.isEmpty() && at != soon) return ask(
            if (ta) "Clock app அடுத்த 24 மணி நேரத்துக்குள் வரும் அலாரத்தை மட்டுமே ஒரு முறைக்கு வைக்கும். அதற்குப் பதிலாக ${day(now, at, true)} ${tamilTime(now, at)} மணிக்குக் காலண்டரில் நினைவூட்டல் சேர்க்கட்டுமா? அது அலாரம் போல ஒலிக்காது."
            else "The Clock app takes a single alarm only for the next 24 hours. Should I put a reminder in your calendar instead, for $time ${day(now, at, false)}? It shows a notification, but doesn't ring like an alarm.",
            yes = w.copy(kind = Kind.Task, heard = h.copy(clock = clock), label = w.label.ifEmpty { if (ta) "அலாரம்" else "Alarm" }, reminds = true),
        )
        return Step.Do(Act.Alarm(at, clock.hour, clock.minute, days, w.label), ta)
    }

    private fun goTask(w: Wish, now: PhoneNow): Step {
        val h = w.heard; val ta = w.tamil
        fun ask(text: String, wish: Wish = w, yes: Wish? = null) = Step.Ask(text, Pending(wish, text, yes))
        val gone = w.copy(heard = Heard(null, h.day, null, ""))
        if (w.label.isEmpty()) return ask(if (ta) "எதை நினைவூட்ட வேண்டும்?" else if (w.reminds) "What should I remind you about?" else "What is the task?")
        if (h.several) return ask(if (ta) "ஒரு நேரம் மட்டும் சொல்லுங்கள். எப்போது?" else "That is more than one time. Which one is it for?", gone)
        if (h.unclear) return ask(if (ta) "நேரம் சரியாகப் புரியவில்லை. எப்போது?" else "I didn't get the time clearly. When is it, and is it AM or PM?", w.copy(heard = Heard(null, null, null, "")))
        if (h.clock == null && h.seconds != null) {
            if (h.seconds < 60) return ask(if (ta) "எப்போது நினைவூட்ட வேண்டும்?" else "That is too soon for a reminder. When should it be?", w.copy(heard = Heard(null, null, null, "")))
            return Step.Do(Act.Task(w.label, (now.time + h.seconds * 1000L + 59_999) / 60_000 * 60_000, true), ta)
        }
        if (h.clock == null) {
            val day = h.day ?: return ask(if (ta) "எப்போது? ஒரு நாளும் நேரமும் சொல்லுங்கள்." else if (w.reminds) "When should I remind you? Say a day and a time." else "For when is it? Say a day, or a day and a time.")
            val on = first(Times.Clock(0, 0, Half.AM), day, now, wholeDay = true) ?: return ask(if (ta) "அந்த நாள் புரியவில்லை. எப்போது?" else "I don't know that day. When is it?", w.copy(heard = Heard(null, null, null, "")))
            if (w.reminds) return ask(if (ta) "எத்தனை மணிக்கு நினைவூட்ட வேண்டும்?" else "At what time should I remind you?")
            return Step.Do(Act.Task(w.label, on, false, (day as? Day.Every)?.days.orEmpty()), ta)
        }
        var clock = h.clock
        if (clock.half == null) {
            val left = both(clock).let { l -> if (h.day == Day.In(0)) l.filter { first(it, h.day, now)!! > now.time } else l }
            clock = left.singleOrNull() ?: return ask(if (ta) halvesTamil(clock) else halves(clock))
        }
        val at = first(clock, h.day, now) ?: return ask(if (ta) "அந்த நாள் புரியவில்லை. எப்போது?" else "I don't know that day. When is it?", w.copy(heard = Heard(null, null, null, "")))
        if (at <= now.time) return ask(
            if (ta) "இன்று ${tamilTime(now, at)} மணி கடந்துவிட்டது. நாளைக்கு வைக்கட்டுமா?" else "${PhoneFacts.time(now, at)} today has already passed. Should I make it tomorrow?",
            yes = w.copy(heard = h.copy(clock = clock, day = Day.In(1))),
        )
        return Step.Do(Act.Task(w.label, at, true, (h.day as? Day.Every)?.days.orEmpty()), ta)
    }

    private fun both(c: Times.Clock) = listOf(Half.AM, Half.PM).map { c.copy(hour = c.hour % 12 + if (it == Half.PM) 12 else 0, half = it) }

    // ---- days and hours ----
    private fun calendar(now: PhoneNow, at: Long = now.time) = Calendar.getInstance(now.zone).apply { timeInMillis = at }
    private fun on(now: PhoneNow, hour: Int, minute: Int, day: Calendar.() -> Unit) = calendar(now).apply { day(); set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    /** When the clock shows that time next. */
    private fun next(hour: Int, minute: Int, now: PhoneNow) = on(now, hour, minute) {}.let { if (it > now.time) it else on(now, hour, minute) { add(Calendar.DAY_OF_MONTH, 1) } }

    /** When [clock] is on [day], which can be over. Null when there is no such day. */
    private fun first(clock: Times.Clock, day: Day?, now: PhoneNow, /** Today still counts. */ wholeDay: Boolean = false): Long? {
        fun at(days: Int) = on(now, clock.hour, clock.minute) { add(Calendar.DAY_OF_MONTH, days) }
        fun ahead(d: Int, at: Long) = at > now.time || wholeDay && d == 0
        fun search(last: Int, fits: (Calendar) -> Boolean) = (0..last).firstOrNull { d -> at(d).let { ahead(d, it) && fits(calendar(now, it)) } }?.let(::at)
        return when (day) {
            null -> next(clock.hour, clock.minute, now)
            is Day.In -> at(day.days)
            is Day.Weekday -> search(7) { it.get(Calendar.DAY_OF_WEEK) == day.day }
            is Day.Every -> search(7) { it.get(Calendar.DAY_OF_WEEK) in day.days }
            is Day.Date -> search(366) { it.get(Calendar.DAY_OF_MONTH) == day.day && (day.month == null || it.get(Calendar.MONTH) == day.month) }
        }
    }

    // ---- what is said ----
    private val DAYS = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
    private val TAMIL_DAYS = listOf("ஞாயிற்றுக்கிழமை", "திங்கட்கிழமை", "செவ்வாய்க்கிழமை", "புதன்கிழமை", "வியாழக்கிழமை", "வெள்ளிக்கிழமை", "சனிக்கிழமை")

    private fun short(c: Times.Clock) = if (c.minute == 0) "${c.hour}" else "%d:%02d".format(java.util.Locale.ENGLISH, c.hour, c.minute)
    private fun halves(c: Times.Clock): String = short(c).let { t ->
        if (c.hour == 12) "$t at night or $t in the afternoon?" else "$t in the morning or $t ${if (c.hour <= 3) "in the afternoon" else if (c.hour <= 7) "in the evening" else "at night"}?"
    }
    private fun halvesTamil(c: Times.Clock): String = short(c).let { t ->
        if (c.hour == 12) "இரவு $t மணியா, மதியம் $t மணியா?" else "${if (c.hour <= 3) "இரவு" else "காலை"} $t மணியா, ${if (c.hour <= 3) "மதியம்" else if (c.hour <= 6) "மாலை" else "இரவு"} $t மணியா?"
    }

    /** "காலை 6:30", or "18:30" on a phone with a 24-hour clock. */
    private fun tamilTime(now: PhoneNow, at: Long): String {
        if (now.clock24) return PhoneFacts.time(now, at)
        val c = calendar(now, at); val h = c.get(Calendar.HOUR_OF_DAY)
        val part = when (h) { 0 -> "நள்ளிரவு"; in 1..3 -> "அதிகாலை"; in 4..11 -> "காலை"; in 12..15 -> "மதியம்"; in 16..18 -> "மாலை"; else -> "இரவு" }
        return "$part %d:%02d".format(java.util.Locale.ENGLISH, (h + 11) % 12 + 1, c.get(Calendar.MINUTE))
    }

    /** "today", "tomorrow, Sunday 27 December" */
    private fun day(now: PhoneNow, at: Long, tamil: Boolean): String {
        val c = calendar(now, at)
        fun same(days: Int) = calendar(now).apply { add(Calendar.DAY_OF_MONTH, days) }.let { it.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR) && it.get(Calendar.YEAR) == c.get(Calendar.YEAR) }
        if (same(0)) return if (tamil) "இன்று" else "today"
        val name = TAMIL_DAYS[c.get(Calendar.DAY_OF_WEEK) - 1]; val date = PhoneFacts.date(now, at).substringBeforeLast(' ').replace(",", "")
        if (same(1)) return if (tamil) "நாளை $name" else "tomorrow, $date"
        return if (tamil) "$name, ${TamilTalk.MONTHS[c.get(Calendar.MONTH)]} ${c.get(Calendar.DAY_OF_MONTH)}" else "on $date"
    }

    private fun every(days: Set<Int>, tamil: Boolean): String {
        val week = (Calendar.MONDAY..Calendar.SATURDAY) + Calendar.SUNDAY
        val names = week.filter { it in days }.map { (if (tamil) TAMIL_DAYS else DAYS)[it - 1] }
        return when {
            days == Times.ALL -> if (tamil) "தினமும்" else "every day"
            days == Times.WORKDAYS -> if (tamil) "திங்கள் முதல் வெள்ளி வரை" else "every weekday, Monday to Friday"
            tamil -> "ஒவ்வொரு ${names.joinToString(", ")}யும்"
            else -> "every " + if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " and " + names.last()
        }
    }

    /** "1 hour 30 minutes" */
    internal fun long(seconds: Int, tamil: Boolean, forIt: Boolean = false): String {
        val parts = listOf(seconds / 3600, seconds / 60 % 60, seconds % 60)
        val names = if (tamil) listOf("மணி நேரம்" to "மணி நேரம்", "நிமிடம்" to "நிமிடங்கள்", "வினாடி" to "வினாடிகள்") else listOf("hour" to "hours", "minute" to "minutes", "second" to "seconds")
        val all = parts.zip(names).filter { it.first > 0 }.map { (n, w) -> "$n ${if (n == 1) w.first else w.second}" }.joinToString(" ")
        // "for 5 minutes" is an ending of the last word
        return if (!forIt) all else if (all.endsWith("ம்")) all.dropLast(2) + "த்துக்கு" else all.dropLast(2) + "ளுக்கு"
    }

    /** What is said after the Clock app was asked. "Set" only when Android shows it, or, for a timer, took it. */
    fun done(act: Act, how: Result, now: PhoneNow, tamil: Boolean): String {
        if (act is SyncPage) return if (how != Result.Taken) (if (tamil) "Android அந்தப் பக்கத்தைத் திறக்கவில்லை." else "Android didn't let me open that page. It is in Android's settings, under Passwords and accounts.")
            else if (tamil) "Sync settings திறக்கிறேன். உங்கள் Google account ஐத் தட்டி, Calendar ஐ ஆன் செய்து, ஒரு நிமிடம் கழித்து மீண்டும் கேளுங்கள்." else "Opening the sync settings. Tap your Google account, turn on Calendar, wait a minute, then ask me again."
        if (act is CalendarApp) return if (how != Result.Taken) (if (tamil) "Google Calendar app ஐத் திறக்க முடியவில்லை." else "I couldn't open the Google Calendar app. Is it on this phone?")
            else if (tamil) "Google Calendar ஐத் திறக்கிறேன். Settings, General, “Share Google Calendar data with other apps” ஐ ஆன் செய்து, மீண்டும் கேளுங்கள்." else "Opening Google Calendar. Open its menu, then Settings, General, and turn on \u201cShare Google Calendar data with other apps\u201d. Then ask me again."
        if (act is Act.Task) return doneTask(act, how, now, tamil)
        val note = (if (act is Act.Alarm) act.label else (act as Act.Timer).label).let { if (it.isEmpty()) "" else " \u201c$it\u201d" }
        val what = when (act) {
            is Act.Alarm -> if (tamil) "${if (act.days.isEmpty()) day(now, act.at, true) else every(act.days, true)} ${tamilTime(now, act.at)} மணிக்கு$note அலாரம்" else "larm$note"
            else -> if (tamil) "${long((act as Act.Timer).seconds, true, forIt = true)} டைமர்$note" else "imer$note"
        }
        val whenIs = when (act) {
            is Act.Alarm -> PhoneFacts.time(now, act.at) + " " + if (act.days.isEmpty()) day(now, act.at, false) else every(act.days, false)
            else -> long((act as Act.Timer).seconds, false)
        }
        val a = if (act is Act.Alarm) "A$what" else "T$what"
        val an = if (act is Act.Alarm) "an a$what" else "a t$what"
        return when (how) {
            Result.Set -> if (tamil) "$what வைத்துவிட்டேன்." else "$a set for $whenIs."
            Result.Taken -> if (tamil) "$what தொடங்கிவிட்டது." else "$a started for $whenIs."
            Result.Hidden -> if (tamil) "$what Clock app இல் வைத்தேன். அதற்கு முன் வேறு ஒரு அலாரம் இருக்கிறது, அதனால் என்னால் சரிபார்க்க முடியவில்லை." else "I gave the Clock app $an for $whenIs. Another alarm rings before it, so I can't see it to check."
            Result.Missing, Result.NotSynced -> if (tamil) "$what வைக்க Clock app இடம் சொன்னேன், ஆனால் அது இன்னும் தெரியவில்லை. Clock app இல் சரிபார்க்கவும்." else "I asked the Clock app for $an at $whenIs, but Android doesn't show it yet. Please check it in the Clock app."
            Result.NoApp -> if (tamil) "இந்த போனில் அலாரம் வைக்கும் Clock app கிடைக்கவில்லை." else "I can't find a Clock app on this phone that takes ${if (act is Act.Alarm) "alarms" else "timers"}, so nothing is set."
            Result.Refused, Result.NotAllowed -> if (tamil) "Android அதை அனுமதிக்கவில்லை. எதுவும் வைக்கவில்லை." else "Android didn't let me do that, so nothing is set."
            Result.Behind -> if (tamil) "Thunai திரையில் திறந்திருக்கும்போது மட்டுமே என்னால் அதை வைக்க முடியும். எதுவும் வைக்கவில்லை." else "Android lets me do that only while Thunai is open on the screen, so nothing is set. Open Thunai and ask me again."
        }
    }

    /** What [step] leaves open: "Should I open the sync settings?" */
    fun after(step: Step.Do, how: Result, said: String): Pending? =
        if (step.act is Act.Task && (how == Result.NoApp || how == Result.NotSynced)) Pending(Wish(Kind.Task, Heard(null, null, null, ""), step.act.title, step.tamil), said, opens = if (how == Result.NoApp) CalendarApp else SyncPage) else null

    private fun doneTask(act: Act.Task, how: Result, now: PhoneNow, tamil: Boolean): String {
        val day = if (act.days.isEmpty()) day(now, act.at, tamil) else every(act.days, tamil)
        val at = if (tamil) day + if (act.timed) " ${tamilTime(now, act.at)} மணிக்கு" else "" else if (act.timed) "${PhoneFacts.time(now, act.at)} $day" else day
        return when (how) {
            Result.Set, Result.Taken, Result.Hidden -> if (tamil) "\u201c${act.title}\u201d, $at: Google காலண்டரில் சேர்த்துவிட்டேன்.${if (act.timed) " அந்த நேரத்தில் நினைவூட்டும்." else ""}"
                else "Added to your Google calendar: \u201c${act.title}\u201d, $at.${if (act.timed) " It reminds you at that time." else ""}"
            Result.NotSynced -> if (tamil) "\u201c${act.title}\u201d, $at: இந்த போனின் Google காலண்டரில் சேர்த்தேன். ஆனால் calendar sync ஆஃப் ஆக இருக்கிறது, அதனால் வேறு சாதனங்களில் தெரியாது. அதை ஆன் செய்ய sync settings திறக்கட்டுமா?"
                else "Added to the Google calendar on this phone: \u201c${act.title}\u201d, $at. Calendar sync is off here, so it won't show on your other devices. Should I open the sync settings, to turn it on?"
            Result.NoApp -> if (tamil) "இந்த போனின் Google காலண்டர் எனக்குத் தெரியவில்லை, அதனால் எதுவும் சேர்க்கவில்லை. Google Calendar app இல் Settings, General, “Share Google Calendar data with other apps” ஆன் ஆக இருக்க வேண்டும். Calendar sync உம் ஆன் ஆக இருக்க வேண்டும். Google Calendar ஐத் திறக்கட்டுமா?" else "Android shows me no Google calendar on this phone, so nothing is added. Two switches must be on: \u201cShare Google Calendar data with other apps\u201d in the Google Calendar app, under Settings, General, and Calendar sync for your Google account. Should I open Google Calendar?"
            Result.NotAllowed -> if (tamil) "காலண்டருக்கு அனுமதி இல்லாததால் எதுவும் சேர்க்கவில்லை." else "I can add it only if you allow the calendar, so nothing is added. Ask me again to allow it, or allow it in Android's settings for Thunai."
            Result.Behind -> if (tamil) "முதலில் Thunai ஐத் திறந்து காலண்டருக்கு அனுமதி கொடுங்கள். எதுவும் சேர்க்கவில்லை." else "Android has to ask you about the calendar first, and can do that only while Thunai is open. Nothing is added yet. Open Thunai and ask me again."
            Result.Missing, Result.Refused -> if (tamil) "காலண்டர் அதை ஏற்கவில்லை. எதுவும் சேர்க்கவில்லை." else "The calendar didn't take it, so nothing is added."
        }
    }
}
