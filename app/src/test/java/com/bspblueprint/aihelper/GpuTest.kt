package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.llm.GpuResult
import com.bspblueprint.aihelper.llm.GpuTry
import com.bspblueprint.aihelper.llm.Speed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpuTest {
    private val cpu = Speed(20.0, 8.0)
    private fun of(vararg t: GpuTry) = GpuResult("Mali-G715", cpu, t.toList())

    @Test fun onlyAFasterChipWithTheRightWordsIsUsed() {
        val fast = GpuTry(999, Speed(40.0, 12.0), 1.0); val shared = GpuTry(12, Speed(30.0, 14.0), 0.97)
        assertEquals(shared, of(fast, shared).best)
        assertNull("wrong words, however fast", of(GpuTry(999, Speed(400.0, 120.0), 0.4)).best)
        assertTrue(of(GpuTry(999, Speed(400.0, 120.0), 0.4)).wrong)
        assertNull("a little faster isn't enough", of(GpuTry(999, Speed(20.0, 8.5), 1.0)).best)
        assertNull("quick to read, slow to write", of(GpuTry(999, Speed(200.0, 5.0), 1.0)).best)
        assertNull(of(GpuTry(999, null, 0.0, "it crashed or hung")).best); assertFalse(of(GpuTry(999, null, 0.0, "it crashed or hung")).wrong)
        assertNull(GpuResult("", null, emptyList(), "its driver is too old or missing").best)
    }

    @Test fun isReadBackAsItWasWritten() {
        listOf(of(GpuTry(999, Speed(40.0, 12.0), 0.96875), GpuTry(12, null, 0.0, "it crashed or hung")).copy(careful = true), GpuResult("", null, emptyList(), "its driver is too old or missing"), GpuResult("Mali-G715", cpu, emptyList()))
            .forEach { assertEquals(it, GpuResult.of(it.toString())) }
        assertNull(GpuResult.of(null)); assertNull(GpuResult.of("")); assertNull(GpuResult.of("Mali"))
    }

    @Test fun countsTheSameWords() {
        assertEquals(0.75, GpuResult.same(intArrayOf(1, 2, 3, 4), intArrayOf(1, 2, 3, 5)), 0.0)
        assertEquals("cut short", 0.0, GpuResult.same(intArrayOf(1, 2, 3), intArrayOf(1, 2)), 0.0)
        assertEquals(0.0, GpuResult.same(IntArray(0), IntArray(0)), 0.0)
    }
}
