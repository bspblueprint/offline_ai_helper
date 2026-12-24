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

}
