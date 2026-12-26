package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.phone.ClockTalk
import com.bspblueprint.aihelper.phone.ClockTalk.Act
import com.bspblueprint.aihelper.phone.ClockTalk.Pending
import com.bspblueprint.aihelper.phone.ClockTalk.Result
import com.bspblueprint.aihelper.phone.ClockTalk.Step
import com.bspblueprint.aihelper.phone.PhoneNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class ClockTalkTest {
    private val india = TimeZone.getTimeZone("Asia/Kolkata")
    // Saturday, 26 December 2026, 10:56:20 AM in India
    private val now = PhoneNow(1_798_262_780_000, india, false)

    /** "Sun 06:00", "Mon-Fri 06:00", "timer 600", "? ..." for a question, "- ..." for only words, and null for the model. With "| label". */
    private fun told(step: Step?): String? = when (step) {
        null -> null
        is Step.Ask -> "? ${step.text}"
        is Step.Say -> "- ${step.text}"
        is Step.Do -> when (val a = step.act) {
            is Act.Timer -> "timer ${a.seconds}" + if (a.label.isEmpty()) "" else " | ${a.label}"
            is Act.Task -> SimpleDateFormat(if (a.timed) "EEE d HH:mm" else "EEE d", Locale.ENGLISH).apply { timeZone = india }.format(Date(a.at)).let { (if (a.days.isEmpty()) it else "days ${a.days.sorted().joinToString("")} ${it.substringAfterLast(' ')}") + " | ${a.title}" }
            ClockTalk.SyncPage -> "sync page"
            ClockTalk.CalendarApp -> "calendar app"
            is Act.Alarm -> {
                val at = SimpleDateFormat("EEE HH:mm", Locale.ENGLISH).apply { timeZone = india }.format(Date(a.at))
                assertTrue(at, a.at > now.time && a.at % 60_000 == 0L && at.endsWith("%02d:%02d".format(a.hour, a.minute)))
                (if (a.days.isEmpty()) at else "days ${a.days.sorted().joinToString("")} %02d:%02d".format(a.hour, a.minute)) + if (a.label.isEmpty()) "" else " | ${a.label}"
            }
        }
    }
    private fun ask(q: String, at: PhoneNow = now) = told(ClockTalk.step(q, at))
    private fun all(vararg l: Pair<String, String?>) { val wrong = l.mapNotNull { (q, w) -> val g = ask(q); if (g == w || w != null && w.endsWith("*") && g?.startsWith(w.dropLast(1)) == true) null else "$q\n   wanted $w\n   got    $g" }; assertTrue(wrong.joinToString("\n", "${wrong.size} wrong:\n"), wrong.isEmpty()) }

    @Test fun alarms() = all(
        "Set an alarm for 6 AM" to "Sun 06:00", "set an alarm for 6 a.m." to "Sun 06:00", "Set alarm at 6:30 pm." to "Sat 18:30", "set an alarm for six thirty a m" to "Sun 06:30", "Set an alarm for 6.45 AM please" to "Sun 06:45",
        "please set an alarm for tomorrow morning at 6" to "Sun 06:00", "Can you set an alarm at 5 o'clock in the evening?" to "Sat 17:00", "wake me up at 5:45 tomorrow morning" to "Sun 05:45", "wake me up tomorrow at 7 am" to "Sun 07:00",
        "Hey Thunai, set an alarm for half past six in the morning" to "Sun 06:30", "set an alarm for quarter to seven am" to "Sun 06:45", "set the alarm for quarter past 9 tonight" to "Sat 21:15", "set an alarm for 1830" to "Sat 18:30", "set an alarm for 18:30" to "Sat 18:30",
        "set an alarm for 630 am" to "Sun 06:30", "alarm 6 am" to "Sun 06:00", "alarm for 6:15 am tomorrow" to "Sun 06:15", "6 am alarm" to "Sun 06:00", "I need an alarm at 4 PM today" to "Sat 16:00", "keep an alarm for 6 in the evening" to "Sat 18:00",
        "set an alarm for noon" to "Sat 12:00", "set an alarm for midnight" to "Sun 00:00", "set an alarm for 12 tonight" to "Sun 00:00", "set an alarm for 12 noon" to "Sat 12:00", "Set an alarm for 12 PM" to "Sat 12:00", "Set an alarm for 12 AM" to "Sun 00:00",
        "set an alarm for five forty five tomorrow morning" to "Sun 05:45", "set an alarm for tomorrow 6 AM" to "Sun 06:00", "Set a 6 AM alarm" to "Sun 06:00", "set my alarm to 6 am" to "Sun 06:00", "set an alarm for Sunday at 6 AM" to "Sun 06:00",
        "Set an alarm for today at 6" to "Sat 18:00", "set an alarm for 2 at night" to "Sun 02:00", "set up an alarm for eleven thirty PM" to "Sat 23:30", "set an alarm tonight at 10" to "Sat 22:00", "set one alarm for 6 am" to "Sun 06:00",
        "wake me up at six in the morning" to "Sun 06:00", "set an alarm for 7 PM on 26 December" to "Sat 19:00", "Set an alarm at 6:05 AM." to "Sun 06:05", "set an alarm for six oh five am" to "Sun 06:05", "Set an alarm for 10:56 PM" to "Sat 22:56", "Set an alarm for 6:30pm" to "Sat 18:30", "set an alarm for me at 5:30 in the morning" to "Sun 05:30",
        "I have to wake up at 5 AM tomorrow" to "Sun 05:00", "set an alarm for 0600 hours in the morning" to "Sun 06:00",
    )

    @Test fun afterSomeTime() = all(
        "set an alarm in 30 minutes" to "Sat 11:27", "wake me up in an hour" to "Sat 11:57", "wake me after half an hour" to "Sat 11:27", "set an alarm 2 hours from now" to "Sat 12:57", "wake me up in 1 hour and 30 minutes" to "Sat 12:27",
        "set an alarm for one and a half hours from now" to "Sat 12:27", "wake me up in 30 hours" to "? That has to be*",
    )

    @Test fun repeated() = all(
        "set an alarm for 6 AM every day" to "days 1234567 06:00", "wake me up every weekday at 6:30 am" to "days 23456 06:30", "set a daily alarm for 7 AM" to "days 1234567 07:00", "set an alarm every Monday and Wednesday at 5 pm" to "days 24 17:00",
        "set an alarm for 8 am on weekends" to "days 17 08:00", "set an alarm every morning at 6" to "days 1234567 06:00", "set an alarm for 9 PM on Mondays" to "days 2 21:00", "set an alarm Monday to Friday at 6 AM" to "days 23456 06:00",
    )

    @Test fun whatItIsFor() = all(
        "set an alarm for 6 PM to call mom" to "Sat 18:00 | call mom", "set an alarm to take my medicine at 9 pm" to "Sat 21:00 | take my medicine", "Set an alarm for the meeting at 4 PM" to "Sat 16:00 | meeting", "set an alarm for 6 AM called Morning walk" to "Sun 06:00 | Morning walk",
        "set an alarm for 5 PM to flash the board" to "Sat 17:00 | flash the board", "set an alarm for 7 pm to write the report" to "Sat 19:00 | write the report", "set an alarm at 6 am to take 2 tablets" to "Sun 06:00 | take 2 tablets",
        "set a timer for 10 minutes to boil the eggs" to "timer 600 | boil the eggs", "wake me up at 6 am for the train" to "Sun 06:00 | train",
    )

    @Test fun timers() = all(
        "Set a timer for 10 minutes" to "timer 600", "set a timer for ten minutes" to "timer 600", "Start a 5 minute timer" to "timer 300", "timer 30 seconds" to "timer 30", "set a timer for an hour and a half" to "timer 5400", "set timer for 1 hour 30 minutes" to "timer 5400",
        "set a timer for half an hour" to "timer 1800", "please set a timer of 2 and a half minutes" to "timer 150", "10 minute timer" to "timer 600", "set a timer for twenty five minutes" to "timer 1500", "start the timer for 45 secs" to "timer 45", "set a timer for quarter of an hour" to "timer 900",
        "set a timer for 90 minutes" to "timer 5400", "set a timer for one hundred and twenty seconds" to "timer 120", "Start a countdown of 3 minutes" to "timer 180", "set a timer" to "? For how long should the timer run?", "start timer" to "? For how long should the timer run?", "set a timer for 30 hours" to "? A timer can run*",
    )

    /** A wrong time is worse than no alarm. */
    @Test fun asksWhenItIsNotClear() = all(
        "set an alarm for 6" to "? 6 in the morning or 6 in the evening?", "set an alarm for 6:30" to "? 6:30 in the morning or 6:30 in the evening?", "wake me up at 9" to "? 9 in the morning or 9 at night?", "set an alarm for 12" to "? 12 at night or 12 in the afternoon?", "set an alarm for 2 o'clock" to "? 2 in the morning or 2 in the afternoon?",
        "set an alarm for tomorrow at 6" to "? 6 in the morning or 6 in the evening?", "set an alarm" to "? For what time should I set the alarm?", "wake me up" to "? For what time*", "Wake me up tomorrow" to "? For what time*", "set an alarm for tomorrow morning" to "? For what time*",
        "set an alarm for 7 AM in the evening" to "? I didn't get the time*", "set an alarm for 6 AM and 7 AM" to "? I set one alarm at a time*", "set an alarm for 25:30" to "? I didn't get the time*", "wake me up before 6 AM" to "? I didn't get*", "set an alarm 10 minutes before 6 AM" to "? I didn't get*", "set an alarm for 6 to 7" to "? I didn't get*", "set an alarm for 6 hours" to "? I didn't get*", "set a timer for 5 minutes and another for 10 minutes" to "? I set one timer at a time*", "காலை 6 மணிக்கும் 7 மணிக்கும் அலாரம் வை" to "? ஒரு நேரத்தில்*", "set an alarm for the morning walk at 6" to "? 6 in the morning or*",
        "set an alarm for 6 AM today" to "? 6:00 AM today has already passed. Should I set it for tomorrow?", "set an alarm for Monday at 6 AM" to "? The Clock app takes a single alarm only for the next 24 hours. Should I put a reminder in your calendar instead, for 6:00 AM on Monday 28 December? It shows a notification, but doesn't ring like an alarm.",
        "set an alarm for 8 PM tomorrow" to "? The Clock app takes*", "set an alarm for the day after tomorrow at 6 am" to "? The Clock app takes*", "set an alarm for 5 AM on 1 January" to "? The Clock app takes a single alarm only for the next 24 hours. Should I put a reminder in your calendar instead, for 5:00 AM on Friday 1 January?*",
    )

    @Test fun leavesTheRestAlone() = all(
        *listOf(
            "How do I set an alarm in Linux?", "How to set an alarm with rtcwake", "What is a timer interrupt?", "Set a timer interrupt for 10 ms on the STM32", "set up a timer in the kernel driver", "Start a timer callback every 5 seconds in C", "When is my next alarm?", "Is an alarm set?", "What is the time?",
            "Why did my alarm not ring?", "Correct this: set an alarm for 6 AM", "Translate to Tamil: set an alarm for 6 AM", "The alarm rang at 6 AM", "Write a timer driver", "set the clock to 100 MHz", "wake up from suspend with the RTC alarm", "wake me up when the build is finished", "Don't set an alarm for 6 AM",
            "create a timer with hrtimer for 10 seconds", "Open Clock", "open YouTube", "set the bootdelay to 5 seconds", "write an alarm app in Kotlin", "make a timer in Python for 10 seconds", "அலாரம் என்றால் என்ன", "அலாரம் எப்படி வைப்பது", "kernel timer என்றால் என்ன", "மணி என்ன", "நாளை என்ன கிழமை",
        ).map { it to null }.toTypedArray(),
        "cancel my alarm" to "- I can set alarms and timers, but not change or stop them. Say “open Clock” to do that there.", "delete the 6 AM alarm" to "- I can set*", "stop the timer" to "- I can set*", "அலாரத்தை நிறுத்து" to "- அலாரத்தையும்*",
    )

    @Test fun tamil() = all(
        "காலை 6 மணிக்கு அலாரம் வை" to "Sun 06:00", "காலை ஆறு மணிக்கு அலாரம் வை" to "Sun 06:00", "நாளை காலை 6 மணிக்கு alarm set பண்ணு" to "Sun 06:00", "நாளைக்கு காலையில் ஐந்து மணிக்கு என்னை எழுப்பு" to "Sun 05:00", "மாலை ஆறரை மணிக்கு அலாரம் வைங்க" to "Sat 18:30",
        "காலை 6:30 மணிக்கு அலாரம் வைக்கவும்" to "Sun 06:30", "காலை ஆறு முப்பது மணிக்கு அலாரம் செட் பண்ணுங்க" to "Sun 06:30", "இரவு 10 மணிக்கு அலாரம் வை" to "Sat 22:00", "எனக்கு மதியம் 2 மணிக்கு ஒரு அலாரம் வை" to "Sat 14:00", "காலை ஏழேகால் மணிக்கு அலாரம் வை" to "Sun 07:15", "இன்று இரவு 9 மணிக்கு அலாரம் வை" to "Sat 21:00",
        "6 AM க்கு அலாரம் வை" to "Sun 06:00", "அலாரம் காலை 6 மணி" to "Sun 06:00", "தினமும் காலை 6 மணிக்கு அலாரம் வை" to "days 1234567 06:00", "ஒவ்வொரு திங்கட்கிழமையும் காலை 7 மணிக்கு அலாரம் வை" to "days 2 07:00", "காலை 6 மணி 30 நிமிடத்துக்கு அலாரம் வை" to "Sun 06:30",
        "10 நிமிடத்துக்கு டைமர் வை" to "timer 600", "பத்து நிமிடம் டைமர் வை" to "timer 600", "அரை மணி நேரத்துக்கு டைமர் வை" to "timer 1800", "ஒரு மணி நேரம் டைமர் போடு" to "timer 3600", "ஒன்றரை மணி நேரத்துக்கு டைமர் செட் பண்ணு" to "timer 5400", "5 minutes timer set பண்ணு" to "timer 300", "இருபத்தைந்து நிமிடத்துக்கு டைமர் வை" to "timer 1500", "30 செகண்ட் டைமர் வை" to "timer 30", "காலை ஐந்து முப்பதுக்கு அலாரம் வை" to "Sun 05:30", "காலைல 5 மணிக்கு எழுப்பி விடுங்க" to "Sun 05:00", "நாளை காலை ஆறு மணிக்கு அலாரம் வைக்க முடியுமா" to "Sun 06:00",
        "திங்கள் முதல் வெள்ளி வரை காலை 6 மணிக்கு அலாரம் வை" to "days 23456 06:00", "மாத்திரை சாப்பிட இரவு 9 மணிக்கு அலாரம் வை" to "Sat 21:00 | மாத்திரை சாப்பிட",
        "பத்து நிமிடம் கழித்து என்னை எழுப்பு" to "Sat 11:07", "அரை மணி நேரம் கழித்து அலாரம் வை" to "Sat 11:27",
        "6 மணிக்கு அலாரம் வை" to "? காலை 6 மணியா, மாலை 6 மணியா?", "நாளை ஆறு மணிக்கு என்னை எழுப்பி விடு" to "? காலை 6 மணியா, மாலை 6 மணியா?", "அலாரம் வை" to "? எத்தனை மணிக்கு அலாரம் வைக்க வேண்டும்?", "டைமர் வை" to "? எவ்வளவு நேரத்துக்கு டைமர் வைக்க வேண்டும்?", "இன்று காலை 6 மணிக்கு அலாரம் வை" to "? இன்று காலை 6:00 மணி கடந்துவிட்டது. நாளைக்கு வைக்கட்டுமா?",
        // Tamil in English letters
        "kaalai 6 manikku alarm vai" to "Sun 06:00", "naalaikku kaalaila 5 manikku alarm set pannu" to "Sun 05:00", "6 manikku alarm vai" to "? 6 in the morning or 6 in the evening?", "10 nimisham timer vai" to "timer 600",
    )

    /** One chat, message by message. */
    private fun chat(vararg l: Pair<String, String?>) { var p: Pending? = null; for ((q, w) in l) { val s = ClockTalk.step(q, now, p); val g = told(s); assertTrue("$q\n   wanted $w\n   got    $g", g == w || w != null && w.endsWith("*") && g?.startsWith(w.dropLast(1)) == true); p = (s as? Step.Ask)?.next } }

    @Test fun understandsTheAnswer() {
        chat("set an alarm for 6" to "? 6 in*", "morning" to "Sun 06:00")
        chat("set an alarm for 6" to "? 6 in*", "In the evening, please." to "Sat 18:00")
        chat("set an alarm for 6" to "? 6 in*", "6 PM" to "Sat 18:00")
        chat("set an alarm for 6:30 to call mom" to "? 6:30 in*", "am" to "Sun 06:30 | call mom")
        chat("set an alarm for 6" to "? 6 in*", "6 in the morning" to "Sun 06:00")
        chat("set an alarm for 6" to "? 6 in*", "tomorrow morning" to "Sun 06:00")
        chat("set an alarm for 6" to "? 6 in*", "6" to "? 6 in*", "evening" to "Sat 18:00")
        chat("set an alarm for 12" to "? 12 at*", "night" to "Sun 00:00")
        chat("set an alarm for 1" to "? 1 in the morning or 1 in the afternoon?", "afternoon" to "Sat 13:00")
        chat("set an alarm" to "? For what*", "7" to "? 7 in*", "morning" to "Sun 07:00")
        chat("set an alarm" to "? For what*", "seven thirty pm" to "Sat 19:30")
        chat("set an alarm" to "? For what*", "at 6 AM tomorrow" to "Sun 06:00")
        chat("set an alarm for tomorrow morning" to "? For what*", "6:15" to "Sun 06:15")
        chat("set an alarm for tomorrow" to "? For what*", "6 in the morning" to "Sun 06:00")
        chat("set a timer" to "? For how*", "10 minutes" to "timer 600")
        chat("set a timer" to "? For how*", "half an hour please" to "timer 1800")
        chat("set an alarm for 6 AM today" to "? 6:00*", "yes" to "Sun 06:00")
        chat("set an alarm for Monday at 6 AM" to "? The*", "Yes, please" to "Mon 28 06:00 | Alarm")
        chat("set an alarm for Monday at 6 AM" to "? The*", "no" to "- Okay, I haven't set anything.")
        chat("set an alarm for 6" to "? 6 in*", "cancel" to "- Okay*", "morning" to null)
        chat("set an alarm for 6" to "? 6 in*", "What is a device tree?" to null)
        chat("set an alarm for 6" to "? 6 in*", "yes" to null)
        chat("set an alarm for 6" to "? 6 in*", "set a timer for 5 minutes" to "timer 300")
        chat("set an alarm for 6 AM and 7 AM" to "? I set*", "6 AM" to "Sun 06:00")
        chat("6 மணிக்கு அலாரம் வை" to "? காலை*", "காலை" to "Sun 06:00"); chat("6 மணிக்கு அலாரம் வை" to "? காலை*", "மாலை ஆறு மணிக்கு" to "Sat 18:00")
        chat("அலாரம் வை" to "? எத்தனை*", "காலை ஏழு மணிக்கு" to "Sun 07:00"); chat("டைமர் வை" to "? எவ்வளவு*", "பத்து நிமிடம்" to "timer 600"); chat("6 மணிக்கு அலாரம் வை" to "? காலை*", "வேண்டாம்" to "- சரி*")
        chat("இன்று காலை 6 மணிக்கு அலாரம் வை" to "? இன்று*", "ஆமா" to "Sun 06:00")
    }

    @Test fun saysExactlyWhatWasSet() {
        fun said(q: String, how: Result = Result.Set, at: PhoneNow = now) = (ClockTalk.step(q, at) as Step.Do).let { ClockTalk.done(it.act, how, at, it.tamil) }
        assertEquals("Alarm set for 6:00 AM tomorrow, Sunday 27 December.", said("set an alarm for 6 am"))
        assertEquals("Alarm “call mom” set for 18:00 today.", said("set an alarm for 6 pm to call mom", at = now.copy(clock24 = true)))
        assertEquals("Alarm set for 6:30 AM every weekday, Monday to Friday.", said("wake me up at 6:30 am every weekday"))
        assertEquals("Alarm set for 5:00 PM every Monday and Wednesday.", said("set an alarm every monday and wednesday at 5 pm"))
        assertEquals("Timer started for 1 hour 30 minutes.", said("set a timer for 90 minutes", Result.Taken))
        assertEquals("நாளை ஞாயிற்றுக்கிழமை காலை 6:00 மணிக்கு அலாரம் வைத்துவிட்டேன்.", said("காலை 6 மணிக்கு அலாரம் வை"))
        assertEquals("இன்று மாலை 6:30 மணிக்கு அலாரம் வைத்துவிட்டேன்.", said("மாலை ஆறரை மணிக்கு அலாரம் வை"))
        assertEquals("1 மணி நேரம் 30 நிமிடங்களுக்கு டைமர் தொடங்கிவிட்டது.", said("ஒன்றரை மணி நேரத்துக்கு டைமர் வை", Result.Taken)); assertEquals("1 நிமிடத்துக்கு டைமர் தொடங்கிவிட்டது.", said("ஒரு நிமிடம் டைமர் வை", Result.Taken))
        // nothing says "set" when it isn't known to be
        for (how in Result.entries - Result.Set - Result.Taken) for (q in listOf("set an alarm for 6 am", "set a timer for 5 minutes")) assertFalse("$how", Regex("(?:Alarm|Timer) (?:set|started)").containsMatchIn(said(q, how)))
        assertEquals("I asked the Clock app for an alarm at 6:00 AM tomorrow, Sunday 27 December, but Android doesn't show it yet. Please check it in the Clock app.", said("set an alarm for 6 am", Result.Missing))
        assertEquals("I can't find a Clock app on this phone that takes timers, so nothing is set.", said("set a timer for 5 minutes", Result.NoApp))
    }

    @Test fun tasks() = all(
        "Remind me to call the bank tomorrow at 5 PM" to "Sun 27 17:00 | Call the bank", "remind me tomorrow at 5 pm to call the bank" to "Sun 27 17:00 | Call the bank", "remind me at 9 PM to take my tablets" to "Sat 26 21:00 | Take my tablets", "Remind me in 10 minutes to check the oven" to "Sat 26 11:07 | Check the oven",
        "Remind me about the meeting on Monday at 10 AM" to "Mon 28 10:00 | Meeting", "remind me every day at 9 pm to take tablets" to "days 1234567 21:00 | Take tablets", "Set a task on my phone to call the doctor on Tuesday at 4 PM" to "Tue 29 16:00 | Call the doctor", "Add a task to buy milk tomorrow" to "Sun 27 | Buy milk",
        "add a new task called review the driver patch for Monday" to "Mon 28 | Review the driver patch", "Create a task to fix the device tree by Friday" to "Fri 1 | Fix the device tree", "Add a task buy milk tomorrow" to "Sun 27 | Buy milk", "Add \"pay the bill\" to my tasks for tomorrow" to "Sun 27 | Pay the bill",
        "Put dentist appointment on my calendar for 28 December at 11 AM" to "Mon 28 11:00 | Dentist appointment", "Set a reminder to pay the rent on 1 January at 9 AM" to "Fri 1 09:00 | Pay the rent", "new task: record the video on Sunday" to "Sun 27 | Record the video",
        "Set a task in my calendar for tomorrow at 5 PM to buy vegetables" to "Sun 27 17:00 | Buy vegetables", "Set one task for me. Tomorrow I have to go to the doctor." to "Sun 27 | Go to the doctor", "நாளை மாலை 5 மணிக்கு doctor appointment calendar ல add பண்ணு" to "Sun 27 17:00 | Doctor appointment",
        // what is part of the task stays in it
        "remind me to walk for 30 minutes at 6 am" to "Sun 27 06:00 | Walk for 30 minutes", "remind me to buy 2 apples at 5 pm" to "Sat 26 17:00 | Buy 2 apples", "remind me to cook for 2 people tomorrow at 11 am" to "Sun 27 11:00 | Cook for 2 people",
        "remind me to submit the Friday report tomorrow at 10 am" to "Sun 27 10:00 | Submit the Friday report", "remind me to prepare for tomorrow's meeting at 8 pm" to "Sat 26 20:00 | Prepare for tomorrow's meeting", "remind me to wish Ravi good night at 10 pm" to "Sat 26 22:00 | Wish Ravi good night",
        "Remind me to call mom at 6" to "? 6 in the morning or 6 in the evening?", "Remind me to call mom" to "? When should I remind you? Say a day and a time.", "remind me next Monday to send the report" to "? At what time*", "Set a task on the phone" to "? What is the task?", "add a task: buy milk" to "? For when is it?*", "Remind me" to "? What should I remind you about?",
        "remind me at 6 AM today to walk" to "? 6:00 AM today has already passed. Should I make it tomorrow?", "remind me at 5 PM and 6 PM to call" to "? That is more than one time*",
        "நாளை காலை 9 மணிக்கு பால் வாங்க நினைவூட்டு" to "Sun 27 09:00 | பால் வாங்க", "நாளை மாலை 5 மணிக்கு வங்கிக்கு போன் பண்ணனும்னு ஞாபகப்படுத்து" to "Sun 27 17:00 | வங்கிக்கு போன் பண்ணனும்", "பத்து நிமிடம் கழித்து அடுப்பை அணைக்க நினைவூட்டு" to "Sat 26 11:07 | அடுப்பை அணைக்க", "நாளை பால் வாங்க ஒரு டாஸ்க் சேர்" to "Sun 27 | பால் வாங்க",
        "அம்மாவுக்கு போன் பண்ண ஞாபகப்படுத்து" to "? எப்போது?*", "What are my tasks for today" to "- I can add tasks*", "delete my reminder" to "- I can add tasks*",
        *listOf(
            "Remind me how DMA works", "Remind me what bootcmd is", "Create a task in FreeRTOS", "Create a task for the scheduler in Zephyr", "add a task in the bitbake recipe", "set task affinity in linux", "Make a to-do list app in Kotlin", "Make a to-do list for my trip", "write a task list for a wedding",
            "What is a task in Linux?", "list tasks in linux", "Correct this: remind me to call mom", "Translate: remind me to call mom at 5", "I need to call the bank tomorrow",
        ).map { it to null }.toTypedArray(),
    )

    @Test fun asksForWhatATaskNeeds() {
        chat("Set a task on the phone" to "? What is the task?", "Call the doctor tomorrow at 4 PM" to "Sun 27 16:00 | Call the doctor")
        chat("Set a task on the phone" to "? What is the task?", "buy milk" to "? For when*", "tomorrow" to "Sun 27 | Buy milk")
        chat("Remind me to call mom" to "? When*", "tomorrow at 5" to "? 5 in the morning or 5 in the evening?", "evening" to "Sun 27 17:00 | Call mom")
        chat("Remind me to call mom" to "? When*", "in 20 minutes" to "Sat 26 11:17 | Call mom"); chat("Remind me to call mom" to "? When*", "on Monday" to "? At what time*", "10 AM" to "Mon 28 10:00 | Call mom")
        chat("Remind me to call mom" to "? When*", "no" to "- Okay, I haven't added anything."); chat("Set a task on the phone" to "? What is the task?", "What is a device tree?" to null)
        chat("அம்மாவுக்கு போன் பண்ண ஞாபகப்படுத்து" to "? எப்போது*", "நாளை காலை பத்து மணிக்கு" to "Sun 27 10:00 | அம்மாவுக்கு போன் பண்ண")
    }

    @Test fun saysWhereATaskWent() {
        fun said(q: String, how: Result) = (ClockTalk.step(q, now) as Step.Do).let { ClockTalk.done(it.act, how, now, it.tamil) }
        val q = "remind me to call the bank tomorrow at 5 pm"
        assertEquals("Added to your Google calendar: “Call the bank”, 5:00 PM tomorrow, Sunday 27 December. It reminds you at that time.", said(q, Result.Set))
        assertEquals("Added to your Google calendar: “Buy milk”, on Monday 28 December.", said("add a task to buy milk on Monday", Result.Set))
        assertTrue("sync is off" in said(q, Result.NotSynced))
        // "yes" to "Should I open Google Calendar?"
        val step = ClockTalk.step(q, now) as Step.Do; val none = said(q, Result.NoApp); val asked = ClockTalk.after(step, Result.NoApp, none)
        assertTrue(none, "no Google calendar" in none && "Share Google Calendar data with other apps" in none && none.endsWith("Should I open Google Calendar?")); assertEquals(none, asked?.asked)
        assertEquals("calendar app", told(ClockTalk.step("yes please", now, asked))); assertEquals("sync page", told(ClockTalk.step("yes", now, ClockTalk.after(step, Result.NotSynced, said(q, Result.NotSynced))))); assertEquals("- Okay, I haven't added anything.", told(ClockTalk.step("no", now, asked))); assertNull(ClockTalk.step("What is I2C?", now, asked))
        assertNull(ClockTalk.after(step, Result.Set, "")); assertNull(ClockTalk.after(step, Result.Refused, ""))
        // no other result says that it was added
        for (how in listOf(Result.NoApp, Result.NotAllowed, Result.Refused, Result.Behind, Result.Missing)) for (l in listOf(q, "நாளை காலை 9 மணிக்கு பால் வாங்க நினைவூட்டு")) assertTrue("$how: ${said(l, how)}", Regex("nothing is added|Nothing is added|எதுவும் சேர்க்கவில்லை").containsMatchIn(said(l, how)))
    }

    @Test fun aPhoneWithA24HourClock() {
        val p = now.copy(clock24 = true)
        assertEquals("Sun 06:30", ask("set an alarm for 06:30", p)); assertEquals("? 6:30 in the morning or 6:30 in the evening?", ask("set an alarm for 6:30", p)); assertEquals("? 6:30 in the morning or 6:30 in the evening?", ask("set an alarm for 06:30"))
    }

    @Test fun knowsARequestFromAQuestion() {
        listOf("set an alarm for whenever", "please set a timer in my app", "wake me up when it rains", "அலாரம் வை").forEach { assertTrue(it, ClockTalk.wants(it)) }
        listOf("when is my next alarm", "what is a timer interrupt", "the alarm rang").forEach { assertFalse(it, ClockTalk.wants(it)) }
        assertNull(ClockTalk.step("x".repeat(200) + " set an alarm for 6 am", now)); assertFalse(ClockTalk.mayBe("What is I2C?"))
    }
}
