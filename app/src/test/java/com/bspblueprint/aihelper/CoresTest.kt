package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.llm.Cores
import org.junit.Assert.assertEquals
import org.junit.Test

class CoresTest {
    @Test fun countsOnlyTheFastCores() {
        // Realme X (Snapdragon 710): 6 slow, 2 fast
        assertEquals(2, Cores.count(List(6) { 1_708_800L } + List(2) { 2_208_000L }))
        // Pixel 9a (Tensor G4): 4 slow, 3 fast, 1 fastest
        assertEquals(4, Cores.count(List(4) { 1_950_000L } + List(3) { 2_600_000L } + 3_105_000L))
        assertEquals(4, Cores.count(List(8) { 2_000_000L }))
        assertEquals(4, Cores.count(emptyList()))
    }

    @Test fun saysWhatToExpectOfABigModel() {
        val gb8 = 7_800_000_000L
        fun note(m: com.bspblueprint.aihelper.llm.ModelChoice, memory: Long, cores: Int) = com.bspblueprint.aihelper.llm.Fit.note(m.bytes, memory, cores)
        val m = com.bspblueprint.aihelper.llm.Models
        assertEquals(null, note(m.QWEN_15B, gb8, 2)); assertEquals(null, note(m.LLAMA_1B, gb8, 4))
        // a Realme X has 2 fast cores, a Pixel 9a has 4; both have 8 GB
        assertEquals(true, note(m.PHI_4_MINI, gb8, 2)!!.startsWith("Heavy for this phone"))
        assertEquals(true, note(m.PHI_4_MINI, gb8, 4)!!.startsWith("Runs on this phone, but tight"))
        assertEquals(true, note(m.PHI_4_MINI, 3_900_000_000L, 4)!!.startsWith("Not for this phone"))
    }
}
