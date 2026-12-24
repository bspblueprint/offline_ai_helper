package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.phone.PhoneFacts
import com.bspblueprint.aihelper.phone.PhoneFacts.About
import com.bspblueprint.aihelper.phone.PhoneNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class PhoneFactsTest {
    // 24 December 2026, 12:00 UTC
    private val now = PhoneNow(1_798_113_600_000, TimeZone.getTimeZone("Asia/Kolkata"), true, battery = 62, charging = false,
        freeStorage = 20_500_000_000, storage = 128_000_000_000, freeMemory = 2_900_000_000, memory = 7_800_000_000, model = "realme RMX1901", android = "11", language = "English (India)")

    @Test fun theTimeIsThePhonesOwn() {
        assertEquals("\n\n(From my phone, right now: it is 17:30 on Thursday, 24 December 2026, India Standard Time.)", PhoneFacts.forQuestion("What is the time?", now))
        assertEquals("5:30 PM", PhoneFacts.time(now.copy(clock24 = false)))
        assertTrue(PhoneFacts.forQuestion("time?", now.copy(zone = TimeZone.getTimeZone("UTC"))).contains("12:00 on Thursday"))
    }

    @Test fun otherFactsComeOnlyWhenAsked() {
        assertEquals(emptySet<About>(), PhoneFacts.about("Why does my I2C sensor not probe?"))
        assertEquals(emptySet<About>(), PhoneFacts.about("Which kernel option enables DMA memory for the camera?"))
        assertEquals(setOf(About.Battery), PhoneFacts.about("how much battery is left"))
        assertEquals(setOf(About.Storage), PhoneFacts.about("How much storage is free?"))
        assertEquals(setOf(About.Alarm), PhoneFacts.about("When is my next alarm?"))
        assertEquals(setOf(About.Phone), PhoneFacts.about("Which phone is this"))
        assertEquals("\n\n(From my phone, right now: The battery is at 62%, not charging.)", PhoneFacts.forQuestion("battery level?", now))
        listOf("Explain how the internet works", "Write a poem about rain", "What is a device tree?").filter { PhoneFacts.about(it).isEmpty() }.forEach { assertEquals(it, "", PhoneFacts.forQuestion(it, now)) }
        listOf("How old is someone born in 1989?", "Plan my week", "When is Pongal?", "How many days until Friday?").forEach { assertTrue(it, "24 December 2026" in PhoneFacts.forQuestion(it, now)) }
        assertEquals("Free storage: 20.5 GB of 128.0 GB.", PhoneFacts.say(now, About.Storage))
        assertEquals("The phone has no internet now.", PhoneFacts.say(now, About.Network))
        assertEquals("No alarm is set.", PhoneFacts.say(now, About.Alarm))
    }
}
