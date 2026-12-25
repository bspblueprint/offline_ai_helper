package com.bspblueprint.aihelper.ui

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.AiApp
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.ModelState
import com.bspblueprint.aihelper.Prompt
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Models
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/** The robot on a real screen, with the phone's own clock: how often it is drawn, and whether the model writes slower next to it. */
@RunWith(AndroidJUnit4::class)
class RobotOnPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun onScreen(test: (show: (Hub.CallPhase?) -> Unit, frames: AtomicInteger) -> Unit) {
        val activity = inst.startActivitySync(Intent(inst.targetContext, ComponentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
        var phase by mutableStateOf<Hub.CallPhase?>(null)
        val frames = AtomicInteger()
        val counter = Window.OnFrameMetricsAvailableListener { _, _, dropped -> frames.addAndGet(1 + dropped) }
        inst.runOnMainSync {
            activity.window.addOnFrameMetricsAvailableListener(counter, Handler(Looper.getMainLooper()))
            activity.setContent { AppTheme("dark") { phase?.let { CallView(it, "What is a device tree?", "A device tree describes the hardware.", { 0f }, {}, {}) } } }
        }
        try { test({ p -> inst.runOnMainSync { phase = p }; Thread.sleep(1500) }, frames) } finally { inst.runOnMainSync { activity.finish() } }
    }

    @Test fun itIsDrawnOnlyAFewTimesASecond() = onScreen { show, frames ->
        val most = mapOf(Hub.CallPhase.Listening to 4f, Hub.CallPhase.Thinking to 4f, Hub.CallPhase.Speaking to 9f)
        val work = mutableMapOf<Hub.CallPhase, Float>()
        val seen = most.keys.associateWith { p ->
            show(p); frames.set(0); val began = Process.getElapsedCpuTime()
            Thread.sleep(8000)
            work[p] = (Process.getElapsedCpuTime() - began) / 8f; frames.get() / 8f
        }
        Log.i("AiHelperTest", "robot, drawings a second: $seen, the app's processor time in ms a second: $work")
        // 57 to 115 ms while it speaks, by how fast the computer under the test phone is. An animation that is drawn at every refresh of the screen took over 800.
        work.forEach { (p, ms) -> assertTrue("$p takes $ms ms of a processor core each second", ms < 250f) }
        seen.forEach { (p, n) -> assertTrue("$p: $n drawings a second", n <= most.getValue(p)) }
        assertTrue("it moves: $seen", seen.getValue(Hub.CallPhase.Thinking) > 1f && seen.getValue(Hub.CallPhase.Speaking) > 3f)
    }

    @Test fun theModelWritesAsFastBesideIt() {
        val hub = (inst.targetContext.applicationContext as AiApp).hub
        val end = SystemClock.elapsedRealtime() + 180_000
        while (hub.model == ModelState.Loading && SystemClock.elapsedRealtime() < end) Thread.sleep(200)
        assumeTrue("the models are on the phone", hub.model == ModelState.Ready)
        fun speed(): Double = Llm.chat(Models.GEMMA.slot, listOf("system" to Prompt.SYSTEM, "user" to "Explain what a device tree is, in detail."), 16, 0f) { true }.tokensPerSecond
        speed()
        onScreen { show, _ ->
            val without = mutableListOf<Double>(); val thinking = mutableListOf<Double>(); val speaking = mutableListOf<Double>()
            repeat(3) { show(null); without += speed(); show(Hub.CallPhase.Thinking); thinking += speed(); show(Hub.CallPhase.Speaking); speaking += speed() }
            Log.i("AiHelperTest", "tokens a second with nothing on the screen $without, beside the thinking robot $thinking, beside the speaking robot $speaking")
            // The test phone has no graphics chip: its processor paints every picture, and the model waits for that. A real phone's doesn't, so
            // this only catches an animation that takes the processor away, as the screen before this robot did: next to it the model wrote 0.1 tokens a second here.
            assertTrue("$without, thinking $thinking, speaking $speaking", minOf(thinking.max(), speaking.max()) > without.max() * 0.5)
        }
    }
}
