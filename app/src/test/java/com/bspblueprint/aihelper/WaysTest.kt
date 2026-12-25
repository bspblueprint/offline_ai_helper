package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.llm.Checks
import com.bspblueprint.aihelper.llm.Cores
import com.bspblueprint.aihelper.llm.Hardware
import com.bspblueprint.aihelper.llm.Team
import com.bspblueprint.aihelper.llm.Tried
import com.bspblueprint.aihelper.llm.Way
import com.bspblueprint.aihelper.llm.Ways
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WaysTest {
    private val today = Way(Way.LLAMA, team = Team(4))
    private val cpu = Way(Way.LITE, boost = true); private val gpu = cpu.copy(gpu = true); private val ahead = gpu.copy(draft = true)
    private fun lite(w: Way, words: Double, right: List<Int> = (0..4).toList(), first: Double = 0.5) = Tried(w, first = first, words = words, right = right, asked = 5)
    private val now = Tried(today, first = 1.0, words = 3.4)

    @Test fun theFastestRightWayAnswers() {
        val all = listOf(now, lite(cpu, 6.0), lite(gpu, 9.0), lite(ahead, 14.0))
        assertEquals(ahead, Ways.best(all, today))
        assertEquals(listOf(ahead, gpu, cpu, today), Ways.usable(all).map { it.way })
    }

    @Test fun aFastWayThatChangesNumbersIsNotUsed() {
        val all = listOf(now, lite(cpu, 6.0), lite(gpu, 9.0), lite(ahead, 14.0, right = listOf(0, 1, 2, 4)))
        assertEquals(gpu, Ways.best(all, today))
        assertEquals(cpu, Ways.best(listOf(now, lite(cpu, 6.0), lite(gpu, 9.0, right = listOf(1)), lite(ahead, 14.0, right = emptyList())), today))
        // what the model can't do on the processor either says nothing about the chip
        assertEquals(gpu, Ways.best(listOf(now, lite(cpu, 6.0, right = listOf(0, 1, 2)), lite(gpu, 9.0, right = listOf(0, 1, 2))), today))
        // without a right answer to compare with, nothing can be trusted
        assertEquals(today, Ways.best(listOf(now, lite(cpu, 6.0, right = listOf(1)), lite(gpu, 9.0)), today))
        assertEquals(today, Ways.best(listOf(now, lite(gpu, 9.0)), today))
    }

    @Test fun aWayThatFailedOrIsHardlyFasterLeavesThingsAsTheyAre() {
        assertEquals(today, Ways.best(listOf(now, lite(cpu, 3.2), lite(gpu, 9.0).copy(problem = "it crashed")), today))
        assertEquals(today, Ways.best(listOf(now, now.copy(way = today.copy(boost = true), words = 3.5)), today))
        assertEquals(today, Ways.best(emptyList(), today))
        // ways that are only for comparing never answer
        assertEquals(today, Ways.best(listOf(now, now.copy(way = today.copy(build = "libggml-cpu-android_armv9.0_1.so"), words = 20.0)), today))
    }

    @Test fun aResultIsKeptAsItIs() {
        val t = lite(ahead, 14.25, right = listOf(0, 3)).copy(read = 210.5, write = 18.0, loadSeconds = 9.1, problem = "a \"b\"\nc", hardware = Hardware("90% on cores 4-6", "2.6 GHz", "", "x", "3 W", "m"), answer = "A", wrong = "1 became 2.")
        assertEquals(listOf(t, now), Tried.listOf(Tried.text(listOf(t, now))))
        assertEquals(emptyList<Tried>(), Tried.listOf(null)); assertEquals(emptyList<Tried>(), Tried.listOf("nonsense"))
        for (w in listOf(today, gpu, ahead, today.copy(team = Team(3, 0b1110000), build = "x.so"))) assertEquals(w, Way.of(w.id))
    }

    @Test fun theChecksHaveOneRightAnswer() {
        assertEquals(120, Checks.table.lines().size)
        assertEquals("no two addresses are the same", 120, Checks.table.lines().map { it.split(' ')[2] }.toSet().size)
        assertTrue("long enough to show faults: ${Checks.table.length}", Checks.table.length in 3500..6000)
        val (q, must) = Checks.long.first()
        assertTrue(q, "UART7" in q); assertTrue(Checks.table.lines().first { it.startsWith("UART7 ") }.contains(must))
        assertTrue(Checks.right("The address is `0x${must.lowercase()}`.", must)); assertFalse(Checks.right("0x" + must.dropLast(1) + "F", must))
        assertTrue(Checks.right("i2cset  -y 1 0x50 0x1A 0x3F 115200 2048\n", Checks.short[0].second)); assertFalse(Checks.right("i2cset -y 1 0x50 0x1A 0x3F 11520 2048", Checks.short[0].second))
    }

    @Test fun thePixelPlanTakesEveryReasonApart() {
        val pixel9a = Cores(listOf(1950000, 1950000, 1950000, 1950000, 2600000, 2600000, 2600000, 3105000).map { it.toLong() })
        val plan = WayTrial.fullPlan(pixel9a, today, lite = true)
        assertEquals("today's way comes first after the look at the cores", listOf(Way.PROBE, Way.LLAMA), plan.take(2).map { it.engine }); assertEquals(today, plan[1])
        assertTrue(Way(Way.LLAMA, team = Team(4, 0xF0)) in plan); assertTrue(Way(Way.LLAMA, team = Team(3, 0x70), boost = true) in plan); assertTrue(Way(Way.LLAMA, team = Team(1, 0x80), boost = true) in plan)
        assertEquals("Google's engine: chip and processor, with and without guessing ahead", 4, plan.count { it.engine == Way.LITE })
        assertEquals(plan.size, plan.toSet().size)
        assertEquals("Qwen3.5, 3 threads on cores 4-6, full clock asked", Way(Way.LLAMA, team = Team(3, 0x70), boost = true).name)
        assertFalse(WayTrial.plan(today, lite = false).any { it.engine == Way.LITE })
    }
}
