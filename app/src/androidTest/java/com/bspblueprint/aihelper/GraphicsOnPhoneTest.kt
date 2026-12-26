package com.bspblueprint.aihelper

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.GpuResult
import com.bspblueprint.aihelper.llm.GpuTry
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Measured
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.llm.Speed
import com.bspblueprint.aihelper.llm.Team
import com.bspblueprint.aihelper.llm.Threads
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Trying the graphics chip. */
@RunWith(AndroidJUnit4::class)
class GraphicsOnPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application

    private fun log(s: String) { Log.i("AiHelperTest", s) }
    private fun until(what: String, seconds: Int = 400, done: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + seconds * 1000L
        while (!done()) { assertTrue("$what took too long", SystemClock.elapsedRealtime() < end); Thread.sleep(20) }
    }
    private fun hub(): Hub { lateinit var h: Hub; inst.runOnMainSync { h = Hub(app) }; return h }
    private fun ask(h: Hub, q: String): Msg { val n = h.messages.size; inst.runOnMainSync { h.send(q) }; until(q) { h.messages.size == n + 2 && !h.busy }; Thread.sleep(100); return h.messages.last() }
    private fun fresh() { TheModel.inPlace(app); Store(app).apply { speak = false; currentChat = null; useWeb = false; bigModel = null; keepReady = false } }

    @After fun asBefore() {
        Models.all.forEach { Llm.unload(it.slot) }
        app.getSharedPreferences("aihelper", 0).edit().remove("gpu.${Models.GEMMA.id}").remove("measured.${Models.GEMMA.id}").commit()
        Store(app).apply { currentChat = null; useWeb = true; keepReady = true }
    }

    /** The test APK's comparison tries it in a process of its own: whatever this phone's graphics driver does, there is a result. */
    @Test fun tryingTheGraphicsChipAlwaysEnds() = runBlocking {
        fresh()
        assertTrue("test builds have its library", GpuTrial.possible(app))
        val r = GpuTrial.run(app, File(app.filesDir, "models/${Models.GEMMA.file}").takeIf { it.isFile } ?: File(Fetcher(app).dir, Models.GEMMA.file), Threads(Team(4), Team(4)), noThink = false, careful = true)
        log("graphics: ${r.toString().replace('\n', '|')}, best ${r.best}")
        assertTrue(r.toString(), r.problem.isNotEmpty() || r.tries.isNotEmpty())
    }

    /** On a phone that isn't a Pixel 9 the processor answers, also when an earlier version found the graphics chip faster, and nothing is tried by itself. */
    @Test fun otherPhonesAnswerOnTheProcessorOnly() {
        fresh()
        val good = GpuResult("Chip", Speed(10.0, 5.0), listOf(GpuTry(999, Speed(40.0, 20.0), 1.0)))
        assertNotNull(good.best)
        Store(app).apply { setGpu(Models.GEMMA.id, good.toString()); setMeasured(Models.GEMMA.id, Measured(Threads(Team(4), Team(4)), Speed(10.0, 5.0), Speed(10.0, 5.0)).toString()) }
        val h = hub()
        until("loading") { h.model != ModelState.Loading }
        assertEquals(ModelState.Ready, h.model); assertFalse(h.way().gpu)
        inst.runOnMainSync { h.shown(true) }
        val end = SystemClock.elapsedRealtime() + 20_000
        while (SystemClock.elapsedRealtime() < end) { assertFalse(h.trying); assertEquals(ModelState.Ready, h.model); Thread.sleep(50) }
        inst.runOnMainSync { h.shown(false) }
        assertTrue("Paris" in ask(h, "What is the capital of France? One word.").text)
    }

    /** The check that compares words finds the same way of working right, and another text wrong. */
    @Test fun theCheckTellsRightFromWrong() {
        Llm.init(app.applicationInfo.nativeLibraryDir)
        val m = Models.GEMMA
        assertEquals(0, Llm.load(m.slot, File(app.filesDir, "models/${m.file}").path, 1024, 4, noThink = false))
        val chat = listOf("system" to Prompt.SYSTEM, "user" to "Explain what a mutex is.")
        val right = Llm.likely(m.slot, chat, n = 24)
        assertTrue(right.size in 8..24)
        assertEquals(1.0, GpuResult.same(right, Llm.likely(m.slot, chat, given = right)), 0.0)
        val other = GpuResult.same(right, Llm.likely(m.slot, listOf("user" to "Write a poem about the rain."), given = right))
        log("graphics: the check gives ${other} for another text")
        assertTrue("$other", other < GpuResult.SAME)
    }
}
