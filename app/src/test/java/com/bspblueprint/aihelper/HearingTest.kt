package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.voice.HeardText
import com.bspblueprint.aihelper.voice.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HearingTest {
    private fun Turn.feed(speech: Boolean, ms: Int) = repeat(ms / 32) { feed(speech) }

    @Test fun aPauseEndsAQuestion() {
        val t = Turn()
        t.feed(false, 3000)
        assertFalse(t.started); assertFalse(t.over(""))
        t.feed(true); t.feed(false, 100) // a knock
        assertFalse(t.started)
        t.feed(true, 1000)
        assertTrue(t.started); assertTrue(t.began in 48000..50500)
        t.feed(false, 600)
        assertFalse(t.over("What is the time?"))
        t.feed(false, 300)
        assertTrue(t.over("What is the time?"))
    }

    @Test fun aSentenceThatIsNotFinishedGetsALongerPause() {
        val t = Turn()
        t.feed(true, 1000); t.feed(false, 1000)
        assertFalse(t.over("How do I write a device tree node for a"))
        assertTrue(t.over("How do I write a device tree node"))
        t.feed(false, 700)
        assertTrue(t.over("How do I write a device tree node for a"))
    }

    @Test fun mishearingsArePutRight() {
        mapOf(
            "My I two C sensor is not detected." to "My I2C sensor is not detected.",
            "The U Art console is blank." to "The UART console is blank.",
            "Why does the colonel panic at boot?" to "Why does the kernel panic at boot?",
            "How do I flash the You Boot Image?" to "How do I flash the U-Boot Image?",
            "How do I flash the U boot image?" to "How do I flash the U-Boot image?",
            "Show me the D message command." to "Show me the dmesg command.",
            "Write a device three node for a G P I O LED." to "Write a device tree node for a GPIO LED.",
            "Open You Tube" to "Open YouTube",
            "Open what's app." to "Open WhatsApp.",
        ).forEach { (heard, right) -> assertEquals(right, HeardText.fix(heard)) }
    }

    @Test fun ordinaryTalkStaysAsItIs() {
        listOf("Can you boot Linux from an SD card?", "The colonel retired last year.", "What is up with my board?", "I see two choices.", "A. B. is a name", "Did you get my message?").forEach { assertEquals(it, HeardText.fix(it)) }
        assertEquals("", HeardText.fix("[BLANK_AUDIO] (music)"))
    }
}
