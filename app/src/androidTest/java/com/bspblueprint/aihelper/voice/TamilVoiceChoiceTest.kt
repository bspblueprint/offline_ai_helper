package com.bspblueprint.aihelper.voice

import android.app.Application
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.Store
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/** With the real Tamil voices of Google's engine. In this package it runs after the others, because it has the engine download them. */
@RunWith(AndroidJUnit4::class)
class TamilVoiceChoiceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application
    private fun log(s: String) { Log.i("AiHelperTest", s) }

    private fun waitFor(seconds: Int, done: () -> Boolean): Boolean { repeat(seconds * 4) { if (done()) return true; Thread.sleep(250) }; return done() }

    @Test fun theChosenVoiceReadsTamil() {
        Store(app).apply { tamilVoice = null; currentChat = null; speak = false }
        lateinit var p: PhoneVoice; inst.runOnMainSync { p = PhoneVoice(app) }
        runBlocking { p.look() }
        fun ready() = p.tamil.filter { it.here && !it.online }
        if (ready().size < 2) {
            // asking for the language makes Google's engine fetch it
            var up = false; lateinit var tts: TextToSpeech
            inst.runOnMainSync { tts = TextToSpeech(app) { up = it == TextToSpeech.SUCCESS } }
            waitFor(20) { up }
            val answer = runCatching { tts.setLanguage(Locale("ta", "IN")) }
            waitFor(60) { runBlocking { p.look() }; ready().size >= 2 }
            log("Tamil voices: asked for the language: $answer"); tts.shutdown()
        }
        log("Tamil voices: ${p.tamil}")
        val women = ready().filter { it.sex == Sex.Female }; val men = ready().filter { it.sex == Sex.Male }
        if (women.isEmpty() || men.isEmpty()) log("Tamil voices: NOT TESTED, this phone has no two to choose from")
        assumeTrue(women.isNotEmpty() && men.isNotEmpty())

        fun tone(): Float { val f = File(app.cacheDir, "choice.wav"); assertNull(runBlocking { p.toFile("வணக்கம். நாளை காலை பத்து மணிக்கு கூட்டம் இருக்கிறது.", f) }); return Tone.of(Recording.read(f))!! }
        val usual = tone(); log("Tamil voices: without a choice $usual Hz"); assertTrue("a woman speaks: $usual", usual >= 162)
        for (v in ready()) { p.chosen = v.name; val hz = tone(); log("Tamil voices: ${v.name} $hz Hz"); assertEquals(v.name, v.sex, TamilVoices.sexByTone(hz)) }

        // the app: picked, heard, and still picked after a restart
        lateinit var hub: Hub; inst.runOnMainSync { hub = Hub(app) }
        assertTrue(waitFor(60) { hub.tongues != null }); assertEquals(p.tamil.size, hub.tamilVoices.size); assertEquals(Sex.Female, hub.tamilVoices.single { it.name == hub.tamilVoice }.sex)
        val man = hub.tamilVoices.first { it.sex == Sex.Male && it.here && !it.online }
        inst.runOnMainSync { hub.chooseTamil(man) }
        assertEquals(man.name, hub.tamilVoice); assertTrue(waitFor(20) { hub.speaking }); assertTrue(waitFor(40) { !hub.speaking }); assertNull(hub.speakerNote)
        inst.runOnMainSync { hub = Hub(app) }
        assertTrue(waitFor(60) { hub.tongues != null }); assertEquals(man.name, hub.tamilVoice)
        // an online one: it speaks, or the voice on the phone does, or it is said why not
        hub.tamilVoices.firstOrNull { it.online }?.let { v ->
            inst.runOnMainSync { hub.tryTamil(v) }
            assertTrue(waitFor(60) { hub.speaking || hub.speakerNote != null }); log("Tamil voices: online ${v.name}: ${hub.speakerNote ?: "spoke"}"); waitFor(40) { !hub.speaking }
            assertNotNull(hub.tamilVoice)
        }
        Store(app).tamilVoice = null
    }
}
