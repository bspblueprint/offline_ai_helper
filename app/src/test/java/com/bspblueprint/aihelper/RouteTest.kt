package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.phone.AppName
import com.bspblueprint.aihelper.phone.AppNames
import com.bspblueprint.aihelper.phone.PhoneFacts
import com.bspblueprint.aihelper.phone.PhoneNow
import com.bspblueprint.aihelper.route.Route
import com.bspblueprint.aihelper.web.WebQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.TimeZone

class RouteTest {
    private val apps = listOf("YouTube", "WhatsApp", "Gmail", "Settings", "Files", "Clock").map { AppName(it, it) }

    /** As Hub.act decides, without a model. */
    private fun rule(q: String): Boolean = !WebQuestion.isWriting(q) &&
        (AppNames.request(q)?.let { AppNames.find(it.name, apps) !is AppNames.Found.None } == true || WebQuestion.of(q)?.live == true || PhoneFacts.asks(q))

    /** The plain part of the routing. What the small model then says about the rest is tested on the phone, with the model itself. */
    @Test fun theRulesSortDailyQuestions() {
        val file = listOf(File("src/test/resources/routes.tsv"), File("app/src/test/resources/routes.tsv")).first { it.exists() }
        val all = file.readLines().map { it.split('\t') }
        val wrong = all.filter { (k, q) -> (if (rule(q)) "RULE" else if (Route.maybeSimple(q)) "SMALL" else "BIG") != k }
        println("rules: ${all.size - wrong.size} of ${all.size} right; wrong: $wrong")
        assertTrue("$wrong", wrong.size <= 3)
        assertTrue("never a hard question for the small model: $wrong", wrong.none { it[0] == "BIG" && Route.maybeSimple(it[1]) })
    }

    @Test fun onlyAClearSimpleCounts() {
        listOf("SIMPLE", " simple.", "SIMPLE\n\nExample").forEach { assertTrue(it, Route.isSimple(it)) }
        listOf("COMPLEX", "", "Python", "SIMPLE or COMPLEX", "Not SIMPLE", "SIMPLER").forEach { assertFalse(it, Route.isSimple(it)) }
    }

    private val now = PhoneNow(1_798_113_600_000, TimeZone.getTimeZone("Asia/Kolkata"), false, battery = 62, freeStorage = 20_500_000_000, storage = 128_000_000_000, model = "realme RMX1901", android = "11")

    @Test fun timeAndDateNeedNoModel() {
        mapOf(
            "What is the time now?" to "It is 5:30 PM.", "Time enna aachu" to "It is 5:30 PM.", "Please tell the time once" to "It is 5:30 PM.", "Current time" to "It is 5:30 PM.", "what time is it now da" to "It is 5:30 PM.",
            "Tell me today's date please" to "Today is Thursday, 24 December 2026.", "Today which day?" to "Today is Thursday, 24 December 2026.", "what is the month now" to "Today is Thursday, 24 December 2026.",
            "what day will it be tomorrow" to "Tomorrow is Friday, 25 December 2026.", "battery level of my phone" to "The battery is at 62%, not charging.",
            "How much free storage do I have?" to "Free storage: 20.5 GB of 128.0 GB.", "at what time is my alarm" to "No alarm is set.", "Do I have internet now?" to "The phone has no internet now.",
        ).forEach { (q, a) -> assertTrue(q, PhoneFacts.asks(q)); assertEquals(q, a, PhoneFacts.answer(q, now)) }
        listOf(
            "How do I set the system time from the RTC on boot", "what is the command to see the date in linux", "What is the best time to exercise?", "How much time does rice take to cook?", "How to save phone battery", "Why is my phone slow?",
            "How do I check free disk space with a command?", "What is the battery driver in the kernel?", "What is a real time clock?", "What is the difference between date and time in C?", "When is Pongal?", "I have no time today",
        ).forEach { assertFalse(it, PhoneFacts.asks(it)) }
    }
}
