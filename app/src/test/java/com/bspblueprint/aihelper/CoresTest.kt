package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.llm.Cores
import com.bspblueprint.aihelper.llm.Speed
import com.bspblueprint.aihelper.llm.Team
import com.bspblueprint.aihelper.llm.Threads
import org.junit.Assert.assertEquals
import org.junit.Test

class CoresTest {
    // Snapdragon 710: 6 slow, 2 fast
    private val realmeX = Cores(List(6) { 1_708_800L } + List(2) { 2_208_000L })
    // Tensor G4: 4 slow, 3 fast, 1 fastest
    private val pixel9a = Cores(List(4) { 1_950_000L } + List(3) { 2_600_000L } + 3_105_000L)

    @Test fun countsOnlyTheFastCores() {
        assertEquals(2, realmeX.count)
        assertEquals(4, pixel9a.count)
        assertEquals(4, Cores(List(8) { 2_000_000L }).count)
        assertEquals(4, Cores(emptyList()).count)
    }

    @Test fun measuresWhatFitsThePhone() {
        assertEquals(listOf(Team(2), Team(2, 0b1100_0000), Team(4), Team(8)), realmeX.teams)
        assertEquals(listOf(Team(4), Team(4, 0b1111_0000), Team(3, 0b1111_0000), Team(6), Team(8)), pixel9a.teams)
        assertEquals("no fast ones to tie to", listOf(Team(4), Team(6), Team(8)), Cores(List(8) { 2_000_000L }).teams)
        assertEquals(listOf(Team(4)), Cores(emptyList()).teams)
        assertEquals(listOf(Team(4)), Cores(List(4) { 2_000_000L }).teams)
    }

    @Test fun changesOnlyForAClearGain() {
        val (usual, tied, more) = realmeX.teams
        assertEquals(Threads(usual, usual), Cores.best(usual, mapOf(usual to Speed(10.0, 4.0), tied to Speed(10.3, 4.1), more to Speed(9.0, 2.0))))
        assertEquals("each for what it does best", Threads(write = tied, read = more), Cores.best(usual, mapOf(usual to Speed(10.0, 4.0), tied to Speed(10.3, 5.0), more to Speed(14.0, 3.0))))
        assertEquals(Threads(usual, usual), Cores.best(usual, emptyMap()))
    }
}
