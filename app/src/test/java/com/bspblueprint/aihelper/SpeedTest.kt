package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.llm.Run
import com.bspblueprint.aihelper.llm.Speed
import com.bspblueprint.aihelper.llm.Speed.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedTest {
    /** Reads [read] and writes [write] word pieces a second. */
    private fun run(read: Int, write: Int, same: Int = 48) = Run(0, 200, 200_000L / read, 48, 48_000L / write, same)

    @Test fun saysWhichIsFaster() {
        val slower = Speed("Qwen", run(60, 16), run(20, 2))
        assertEquals(Verdict.Slower, slower.verdict)
        assertTrue(slower.advice(), slower.advice().startsWith("The CPU is ") && slower.advice().endsWith("Keep the GPU off."))
        assertEquals("CPU: writes 12.0 words/s, reads 45.0 words/s", slower.lines().first())
        assertEquals(Verdict.Faster, Speed("Qwen", run(20, 5), run(60, 10)).verdict)
        assertEquals("The GPU is 2.1 times faster on this phone. Turn it on.", Speed("Qwen", run(20, 5), run(60, 10)).advice())
        assertEquals(Verdict.Same, Speed("Qwen", run(40, 10), run(41, 10)).verdict)
    }

    @Test fun noticesWrongWordsAndAGpuThatNeverFinishes() {
        assertEquals(Verdict.Wrong, Speed("Qwen", run(20, 5), run(60, 40, same = 3)).verdict)
        assertEquals(Verdict.Same, Speed("Qwen", run(40, 10), run(40, 10, same = 44)).verdict)
        val never = Speed("Qwen", run(20, 5), Run(0, 128, 61_000, 0, 0, 0))
        assertEquals(Verdict.TooSlow, never.verdict)
        assertTrue(never.lines().last().startsWith("GPU: writes 0.0 words/s"))
    }

    @Test fun resultIsKept() {
        val s = Speed("Qwen2.5 1.5B Instruct", run(60, 16), run(20, 2, same = 45))
        assertEquals(s, Speed.parse(s.save()))
        assertNull(Speed.parse(null))
        assertNull(Speed.parse("something else"))
    }
}
