package com.bspblueprint.aihelper

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.GpuResult
import com.bspblueprint.aihelper.llm.GpuTry
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.llm.Speed
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The faster model file, and trying the graphics chip. */
@RunWith(AndroidJUnit4::class)
class FasterOnPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application
    private val dir = Fetcher(app).dir

    private fun log(s: String) { Log.i("AiHelperTest", s) }
    private fun until(what: String, seconds: Int = 400, done: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + seconds * 1000L
        while (!done()) { assertTrue("$what took too long", SystemClock.elapsedRealtime() < end); Thread.sleep(20) }
    }
    private fun hub(): Hub { lateinit var h: Hub; inst.runOnMainSync { h = Hub(app) }; return h }
    private fun ask(h: Hub, q: String): Msg { val n = h.messages.size; inst.runOnMainSync { h.send(q) }; until(q) { h.messages.size == n + 2 && !h.busy }; Thread.sleep(100); return h.messages.last() }
    private fun fresh() { TheModel.inPlace(app); Store(app).apply { speak = false; currentChat = null; useWeb = false; bigModel = null; gpuAtWork = false } }

    @After fun asBefore() {
        Models.all.forEach { Llm.unload(it.slot) }
        app.getSharedPreferences("aihelper", 0).edit().remove("gpu.${Models.QWEN.id}").remove("measured.${Models.QWEN.id}").commit()
        Store(app).apply { currentChat = null; useWeb = true; gpuAtWork = false }
        File(dir, Models.QWEN_BEFORE).delete()
    }

    /** Someone who updates has the file before it: it answers at once, and gives way when the faster one has come. */
    @Test fun theFileFromBeforeAnswersUntilTheFasterOneIsThere() {
        fresh()
        val now = File(dir, Models.QWEN.file); val before = File(dir, Models.QWEN_BEFORE)
        assertTrue(now.renameTo(before))
        val h = hub()
        until("loading") { h.model != ModelState.Loading }
        assertEquals(ModelState.Ready, h.model); assertTrue(h.fasterQwen); assertTrue(Models.QWEN.id in h.haveModels)
        inst.runOnMainSync { h.downloadFasterQwen() }
        assertTrue("it answers during the download", "Paris" in ask(h, "What is the capital of France? One word.").text)
        until("the faster one", 900) { !h.fasterQwen || h.downloadProblem != null }
        assertNull(h.downloadProblem)
        until("changing over") { !before.exists() && h.model == ModelState.Ready }
        assertEquals(Models.QWEN.bytes, now.length())
        assertTrue("Tokyo" in ask(h, "And of Japan? One word.").text)
    }

    /** Whatever this phone's graphics driver does, the app goes on answering. */
    @Test fun tryingTheGraphicsChipNeverStopsTheAnswers() {
        fresh()
        val h = hub()
        until("loading") { h.model != ModelState.Loading }
        assertTrue("test builds have its library", GpuTrial.possible(app))
        assertNull(h.gpuResult)
        // it waits until the open chat has been read
        until("the start of the trial", 60) { inst.runOnMainSync { h.tryGpu() }; h.trying }
        // asked in the middle of it: the question goes first
        Thread.sleep(1500)
        val t = SystemClock.elapsedRealtime()
        val a = ask(h, "What is the capital of France? One word.")
        log("graphics: asked in the middle: '${a.text}' after ${SystemClock.elapsedRealtime() - t} ms")
        assertTrue(a.text, "Paris" in a.text); assertFalse(h.trying)
        if (h.gpuResult == null) { until("the next trial", 60) { inst.runOnMainSync { h.tryGpu() }; h.trying }; until("the trial", 800) { !h.trying && h.model == ModelState.Ready } }
        val r = h.gpuResult
        log("graphics: ${r.toString().replace('\n', '|')}, best ${r?.best}")
        assertNotNull(r)
        assertTrue("Tokyo" in ask(h, "And of Japan? One word.").text)
    }

    /** A driver that ends the app in an answer gets no second chance. */
    @Test fun aChipThatEndedTheAppIsNotUsedAgain() {
        fresh()
        val good = GpuResult("Chip", Speed(10.0, 5.0), listOf(GpuTry(999, Speed(40.0, 20.0), 1.0)))
        assertNotNull(good.best)
        Store(app).apply { setGpu(Models.QWEN.id, good.toString()); gpuAtWork = true }
        val h = hub()
        until("loading") { h.model != ModelState.Loading }
        assertEquals(ModelState.Ready, h.model)
        assertNull(h.gpuResult!!.best); assertTrue(h.gpuResult!!.problem.isNotEmpty()); assertFalse(Store(app).gpuAtWork)
        assertTrue("Paris" in ask(h, "What is the capital of France? One word.").text)
    }

    /** The check that compares words finds the same way of working right, and another text wrong. */
    @Test fun theCheckTellsRightFromWrong() {
        Llm.init(app.applicationInfo.nativeLibraryDir)
        val m = Models.QWEN
        assertEquals(0, Llm.load(m.slot, File(app.filesDir, "models/${m.file}").path, 1024, 4, noThink = true))
        val chat = listOf("system" to Prompt.SYSTEM, "user" to "Explain what a mutex is.")
        val right = Llm.likely(m.slot, chat, n = 24)
        assertTrue(right.size in 8..24)
        assertEquals(1.0, GpuResult.same(right, Llm.likely(m.slot, chat, given = right)), 0.0)
        val other = GpuResult.same(right, Llm.likely(m.slot, listOf("user" to "Write a poem about the rain."), given = right))
        log("graphics: the check gives ${other} for another text")
        assertTrue("$other", other < GpuResult.SAME)
    }
}
