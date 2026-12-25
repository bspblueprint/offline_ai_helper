package com.bspblueprint.aihelper.tpu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TpuReportTest {
    private val all = TpuQuestions.ALL
    private fun side(name: String, words: Int, seconds: Double, right: Boolean) = Side(name, all.mapIndexed { i, _ -> Given(i, if (right && i == 4) "43" else List(words) { "word" }.joinToString(" "), 0.5 + i / 10.0, seconds) }, memory = 900, watts = 3.0, seconds = 60.0, write = 20.0, read = 500.0)

    @Test fun theChecksKnowRightFromWrong() {
        val good = listOf(null, "`dmesg`", "printenv", "i2cset -y 1 0x50 0x1A 0x3F 115200 2048", "43", "She doesn't have any idea about this bug.", null, "நாளை காலை 10 மணிக்கு கூட்டம்.", all[8].expected)
        all.forEachIndexed { i, q -> q.right?.let { r -> assertTrue(q.title, r(good[i]!!)); assertFalse(q.title, r("I don't know.")) } }
        assertTrue("the address is in the list that the question gives", all[Side.LONG].expected in all[Side.LONG].ask)
    }

    @Test fun wordsASecondAreCountedOverAllLongAnswers() {
        assertEquals(10.0, side("a", 21, 2.0, false).words, 0.01)
        assertEquals("no time was taken", 0.0, side("a", 21, 0.0, false).words, 0.01)
        assertEquals("the middle one, without the long text", 0.9, side("a", 21, 2.0, false).first, 0.01)
        assertEquals(1.3, side("a", 21, 2.0, false).firstLong, 0.01)
    }

    @Test fun itSaysWhatWasMeasuredAndKeepsIt() {
        val a = side("TPU", 41, 2.0, false); val b = side("Today", 21, 2.0, true)
        assertEquals(a, Side.of(a.json().toString()))
        assertTrue(TpuReport.verdict(a, b), "2.0 times as fast" in TpuReport.verdict(a, b) && "0 of the checked answers right" in TpuReport.verdict(a, b) && "Gemma 4 got 1." in TpuReport.verdict(a, b))
        assertTrue("slower" in TpuReport.verdict(b, a))
        assertTrue("no answer" in TpuReport.verdict(Side("TPU", problem = "x"), b))
        val s = Started(false, problem = "The TPU didn't start", details = "tachyon: no such library")
        assertEquals(s, Started.of(s.json().toString()))
        val t = TpuReport.text(s, a, b)
        listOf("TPU STARTED: no", "tachyon: no such library", "=== 9. Long text ===", "(a list of 60 devices)", "[LOOK AT THIS]", "180 J (3.0 W)").forEach { assertTrue(it, it in t) }
        assertFalse("0xFE011340" in t)
    }
}
