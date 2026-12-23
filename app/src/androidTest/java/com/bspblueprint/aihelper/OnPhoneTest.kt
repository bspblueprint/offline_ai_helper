package com.bspblueprint.aihelper

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.voice.Listener
import com.bspblueprint.aihelper.voice.Speaker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Runs on the test phone with real models, which the workflow copies into the app's private folder first. */
@RunWith(AndroidJUnit4::class)
class OnPhoneTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir: File get() = File(ctx.filesDir, "models")

    @Test fun modelAnswersAndRemembersTheChat() {
        Llm.init(ctx.applicationInfo.nativeLibraryDir)
        val f = File(dir, "qwen2.5-0.5b-instruct-q4_k_m.gguf")
        assertTrue("no model at ${f.path}", f.canRead())
        assertEquals(0, Llm.load(f.path, 2048, 4))
        assertEquals(0, Llm.warm(Prompt.SYSTEM))
        val q1 = "Which Linux command lists the I2C buses? Answer in one short line."
        val a1 = StringBuilder()
        val r1 = Llm.chat(listOf("system" to Prompt.SYSTEM, "user" to q1), 64, 0f) { a1.append(it); true }
        Log.i("AiHelperTest", "answer 1: $a1 ($r1)")
        assertEquals(0, r1.code)
        assertTrue("the system text should already be read", r1.reused > 50)
        assertTrue(r1.newTokens > 0 && a1.isNotBlank())
        val a2 = StringBuilder()
        val r2 = Llm.chat(listOf("system" to Prompt.SYSTEM, "user" to q1, "assistant" to a1.toString(), "user" to "And how do I scan bus 1?"), 48, 0f) { a2.append(it); true }
        Log.i("AiHelperTest", "answer 2: $a2 ($r2)")
        assertEquals(0, r2.code)
        assertTrue("the follow-up should reuse what the model already read", r2.reused > r1.promptTokens / 2)
        Llm.unload()
    }

    @Test fun kokoroSpeaksAndWhisperHearsIt() {
        val speaker = Speaker(File(dir, "kokoro"), 2)
        val (samples, rate) = speaker.synth("Check the kernel log for the sensor.", 3)
        assertTrue(samples.size > rate / 2)
        speaker.release()
        // Whisper takes 16 kHz
        val n = (samples.size.toLong() * 16000 / rate).toInt()
        val at16 = FloatArray(n) { i -> val x = i * rate / 16000.0; val j = x.toInt(); val t = (x - j).toFloat(); samples[j] * (1 - t) + samples[minOf(j + 1, samples.size - 1)] * t }
        val listener = Listener(File(dir, "whisper"), 2)
        val heard = listener.transcribe(at16)
        listener.release()
        Log.i("AiHelperTest", "heard: $heard")
        assertTrue("heard: $heard", heard.lowercase().contains("kernel"))
    }
}
