package com.bspblueprint.aihelper

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.system.Os
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.GpuState
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.llm.Speed
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The GPU switch and the speed test, through the same code as the screens. The Android 11 test phone has Vulkan 1.1, like every
 * Android 11 phone, so there the app must stay on the CPU and say why. The newer test phone has a GPU made in software: slow, but it runs the same path.
 */
@RunWith(AndroidJUnit4::class)
class GpuOnPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application
    private val prefs get() = app.getSharedPreferences("gpu", Context.MODE_PRIVATE)
    private val oldPhone = Build.VERSION.SDK_INT <= 30
    private val c = Models.QWEN_05B
    private var hub: Hub? = null

    @Before fun aModelIsInUse() {
        Os.setenv("GGML_VK_VISIBLE_DEVICES", "0", true) // llama.cpp skips GPUs made in software unless told
        prefs.edit().clear().commit()
        Store(app).model = c.id
        val f = File(Fetcher(app).dir, c.file)
        if (!f.exists()) File(app.filesDir, "models/${c.file}").copyTo(f)
    }

    @After fun clean() {
        hub?.let { h -> inst.runOnMainSync { h.deleteModel(c) } }
        prefs.edit().clear().commit()
    }

    private fun open(): Hub { inst.runOnMainSync { hub = Hub(app) }; return hub!! }

    private fun waitFor(what: String, seconds: Int, done: () -> Boolean) {
        val began = SystemClock.elapsedRealtime()
        while (!done()) {
            assertTrue("$what took more than $seconds s", SystemClock.elapsedRealtime() - began < seconds * 1000)
            Thread.sleep(100)
        }
        Log.i("AiHelperTest", "$what after ${SystemClock.elapsedRealtime() - began} ms")
    }

    private fun ask(h: Hub): Msg {
        inst.runOnMainSync { h.newChat(); h.send("Which command shows the kernel log? Answer in five words.") }
        waitFor("answer", 400) { !h.busy && h.messages.size == 2 }
        val m = h.messages.last()
        Log.i("AiHelperTest", "answer: ${m.text} (${m.stats})")
        return m
    }

    @Test fun switchedOnItUsesTheGpuOrSaysWhyNot() {
        prefs.edit().putBoolean("on", true).commit()
        val h = open()
        waitFor("model", 400) { h.model == ModelState.Ready }
        Log.i("AiHelperTest", "GPU: ${h.gpu.state}, on ${h.gpu.on}, note ${h.gpu.note}")
        val m = ask(h)
        assertTrue(m.text, m.stats.contains("words/s"))
        if (oldPhone) {
            assertTrue(h.gpu.state is GpuState.Unable)
            assertFalse("the switch goes back", h.gpu.on)
            assertTrue("${h.gpu.note}", h.gpu.note!!.contains("Vulkan 1.1") && h.gpu.note!!.contains("CPU"))
            assertFalse(m.stats.contains("GPU"))
        } else {
            assertTrue("${h.gpu.state}", h.gpu.state is GpuState.Able)
            assertTrue("${h.gpu.note}", h.gpu.on)
            assertTrue(m.stats, m.stats.endsWith("GPU"))
            assertFalse("the mark is taken off when the GPU is idle", prefs.getBoolean("working", true))
        }
    }

    @Test fun speedTestComparesBoth() {
        val h = open()
        waitFor("model", 200) { h.model == ModelState.Ready }
        assertFalse("off unless someone turns it on", h.gpu.on)
        inst.runOnMainSync { h.testSpeed() }
        waitFor("speed test", 900) { h.gpu.testing == null }
        waitFor("model again", 200) { h.model == ModelState.Ready }
        Log.i("AiHelperTest", "speed test: ${h.gpu.result?.lines()} ${h.gpu.result?.advice()} ${h.gpu.testProblem}")
        if (oldPhone) {
            assertNotNull(h.gpu.testProblem)
        } else {
            val r = h.gpu.result!!
            assertTrue("$r", r.cpu.written > 10 && r.gpu.readMs > 0)
            assertTrue("$r", r.verdict != Speed.Verdict.Wrong)
        }
        assertFalse(h.gpu.on)
    }

    @Test fun afterTheGpuClosedTheAppItStartsOnTheCpu() {
        prefs.edit().putBoolean("on", true).putBoolean("working", true).commit()
        val h = open()
        assertFalse(h.gpu.on)
        assertTrue(h.gpu.note!!.contains("back on the CPU"))
        assertEquals(GpuState.Unknown, h.gpu.state)
        waitFor("model", 200) { h.model == ModelState.Ready }
        assertFalse(ask(h).stats.contains("GPU"))
    }
}
