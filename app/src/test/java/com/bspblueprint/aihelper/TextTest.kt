package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.notes.Chunks
import com.bspblueprint.aihelper.voice.SpokenText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTest {
    @Test fun splitsLongTextIntoOverlappingPieces() {
        val text = (1..300).joinToString(" ") { "word$it" } + "\n\n" + (1..200).joinToString(" ") { "more$it" }
        val parts = Chunks.split(text)
        assertTrue(parts.size > 2)
        assertTrue(parts.all { it.length <= 900 })
        assertTrue(parts.first().startsWith("word1 "))
        assertTrue(parts.last().endsWith("more200"))
    }

    @Test fun searchTermsSkipCommonWords() {
        assertEquals(listOf("check", "i2c", "bus"), Chunks.terms("How do I check the I2C bus?"))
    }

    @Test fun rareWordsScoreHigher() {
        val df = mapOf("i2c" to 1, "the" to 50)
        val a = Chunks.score("the i2c bus", listOf("i2c"), df, 100, 3.0)
        val b = Chunks.score("the bus", listOf("i2c"), df, 100, 3.0)
        assertTrue(a > b)
    }

    @Test fun codeIsNotReadOut() {
        val s = SpokenText.sentences("Run this:\n```sh\ndmesg | grep i2c\n```\nDone.") { true }
        assertEquals(3, s.size)
        assertTrue(s[1].contains("screen"))
    }

    @Test fun unknownWordsAreSpelled() {
        assertEquals("I two C", SpokenText.word("I2C", { false }))
        assertEquals("forty eight", SpokenText.number(48))
        assertEquals("kernel.", SpokenText.word("kernel.", { it == "kernel" }))
    }

    @Test fun liveChatSpeaksWholeSentencesAsTheyArrive() {
        val feed = com.bspblueprint.aihelper.voice.SpeechFeed { true }
        assertEquals(listOf("Run dmesg first."), feed.feed("Run dmesg first. Then"))
        assertEquals(listOf("Then check.", "I've put the command on the screen."), feed.feed(" check.\n```sh\nls\n```\nDone"))
        assertEquals(listOf("Done"), feed.finish())
    }
}
