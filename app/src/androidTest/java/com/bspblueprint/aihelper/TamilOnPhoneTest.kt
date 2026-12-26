package com.bspblueprint.aihelper

import android.app.Application
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.voice.Ears
import com.bspblueprint.aihelper.voice.Hearing
import com.bspblueprint.aihelper.voice.Listener
import com.bspblueprint.aihelper.voice.PhoneVoice
import com.bspblueprint.aihelper.voice.Recording
import com.bspblueprint.aihelper.voice.Sound
import com.bspblueprint.aihelper.voice.Speaks
import com.bspblueprint.aihelper.voice.TamilFiles
import com.bspblueprint.aihelper.voice.TamilListener
import com.bspblueprint.aihelper.voice.TamilRoom
import com.bspblueprint.aihelper.voice.TwoTongues
import com.bspblueprint.aihelper.voice.WhichTongue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Hearing Tamil and English in one live chat, with a real Tamil recording. The times in the log are the test phone's. */
@RunWith(AndroidJUnit4::class)
class TamilOnPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application
    private val given = File(app.filesDir, "models/${TamilFiles.KEY}")

    private fun log(s: String) { Log.i("AiHelperTest", s) }
    private fun until(what: String, seconds: Int = 300, done: () -> Boolean) { val end = SystemClock.elapsedRealtime() + seconds * 1000L; while (!done()) { assertTrue("$what took too long", SystemClock.elapsedRealtime() < end); Thread.sleep(20) } }

    @After fun asBefore() { Models.all.forEach { Llm.unload(it.slot) }; File(Fetcher(app).dir, TamilFiles.KEY).deleteRecursively(); Store(app).apply { speaks = null; currentChat = null } }

    /** Arrives as fast as from a microphone, with a faint hiss after its end. */
    private class Tape(private val speech: FloatArray) : Sound {
        private var at = 0; private var t0 = 0L; private val hiss = java.util.Random(1)
        override fun start() { t0 = SystemClock.elapsedRealtime() }
        override fun read(into: ShortArray): Int {
            (t0 + (at + into.size) / 16 - SystemClock.elapsedRealtime()).let { if (it > 0) Thread.sleep(it) }
            for (i in into.indices) into[i] = (((if (at + i < speech.size) speech[at + i] else 0f) + 0.002f * hiss.nextGaussian().toFloat()) * 32767).toInt().coerceIn(-32768, 32767).toShort()
            at += into.size; return into.size
        }
        override fun stop() {}
    }

    /** What only this app holds, in MB. Android can't take that back, unlike pages of a file. */
    private fun own() = File("/proc/self/status").readLines().first { it.startsWith("RssAnon") }.filter(Char::isDigit).toInt() / 1024

    /** Beside Gemma on the graphics chip there may be little memory left. Then the weights stay in their file, and the words must be the same. */
    @Test fun needsLittleMemoryAndHearsTheSame() {
        val clip = File(app.cacheDir, "tamil.wav").apply { inst.context.assets.open("tamil.wav").use { a -> outputStream().use { a.copyTo(it) } } }
        val tape = Recording.read(clip); val long = FloatArray(16000 * 25) { tape[it % tape.size] }
        val heard = mutableMapOf<TamilRoom, String>(); val took = mutableMapOf<TamilRoom, Int>()
        for (room in listOf(TamilRoom.Small, TamilRoom.Quick)) {
            val before = own(); val began = SystemClock.elapsedRealtime()
            val t = TamilListener(given, 4, room); val loaded = SystemClock.elapsedRealtime() - began; val then = own() - before
            val times = (1..3).map { val b = SystemClock.elapsedRealtime(); heard[room] = t.transcribe(tape); SystemClock.elapsedRealtime() - b }
            var most = 0; val watch = kotlin.concurrent.thread { try { while (true) { most = maxOf(most, own()); Thread.sleep(5) } } catch (e: InterruptedException) { } }
            t.transcribe(long); watch.interrupt(); watch.join(); took[room] = most - before
            log("tamil: $room loaded in $loaded ms, took $then MB of its own, ${own() - before} MB after use and ${most - before} MB at most in a sentence of 25 s; $times ms for ${tape.size / 16} ms of speech: ${heard[room]}")
            t.release()
        }
        assertEquals(heard[TamilRoom.Quick], heard[TamilRoom.Small]); assertTrue("$heard", TAMIL_WORDS.count { it in heard.getValue(TamilRoom.Small) } >= TAMIL_WORDS.size - 1)
        assertTrue("$took", took.getValue(TamilRoom.Small) < TamilRoom.SMALL / 1_000_000 + 100)
    }

    @Test fun hearsTamilAndEnglishAndTellsWhich() = runBlocking {
        assertEquals("the files of the known version", emptyList<String>(), TamilFiles.missing(given))
        val clip = File(app.cacheDir, "tamil.wav").apply { inst.context.assets.open("tamil.wav").use { a -> outputStream().use { a.copyTo(it) } } }
        val tamilTape = Recording.read(clip)
        lateinit var voice: PhoneVoice; inst.runOnMainSync { voice = PhoneVoice(app) }; assertTrue(voice.look())
        val wav = File(app.cacheDir, "english.wav"); assertNull(voice.toFile("How do I load a kernel module on my board?", wav))
        val englishTape = Recording.read(wav)

        val before = Debug.getPss() / 1000
        val began = SystemClock.elapsedRealtime()
        val tamil = TamilListener(given, 2, TamilRoom.Quick)
        val loaded = SystemClock.elapsedRealtime() - began
        val listener = Listener(File(app.filesDir, "models/parakeet"), 2, app.assets)
        for ((name, tape) in listOf("Tamil" to tamilTape, "English" to englishTape)) for (how in listOf(Speaks.Auto, if (name == "Tamil") Speaks.Tamil else Speaks.English)) {
            val both = TwoTongues({ how }, listener::transcribe) { tamil::transcribe }
            val ears = object : Ears by listener { override suspend fun hear(sound: FloatArray, pause: Boolean) = both.hear(sound, pause) }
            val h = Hearing(ears, Tape(tape)); val start = SystemClock.elapsedRealtime(); val shown = mutableListOf<String>()
            val text = h.run(onText = { shown += it })
            log("tamil: $name spoken, button on ${how.label}: ${SystemClock.elapsedRealtime() - start - tape.size / 16} ms after the last word, first words ${h.firstWordsAt} ms into ${tape.size / 16} ms, waited ${h.waitedMs} ms: $text")
            assertEquals(text, name == "Tamil", WhichTongue.isTamil(text))
            if (name == "English") { assertTrue(text, "kernel module" in text.lowercase()); assertFalse("no Tamil on the way: $shown", shown.any(WhichTongue::isTamil)) }
            else assertTrue(text, TAMIL_WORDS.count { it in text } >= TAMIL_WORDS.size - 1)
        }
        val b = SystemClock.elapsedRealtime(); tamil.transcribe(tamilTape)
        log("tamil: loaded in $loaded ms, the app then used ${Debug.getPss() / 1000 - before} MB more; ${SystemClock.elapsedRealtime() - b} ms for ${tamilTape.size / 16} ms of speech")
        // rather nothing than words made of noise
        val none = Hearing(object : Ears by listener { override suspend fun hear(sound: FloatArray, pause: Boolean) = tamil.transcribe(sound) }, Tape(FloatArray(100)), maxSeconds = 4).run()
        assertEquals("", none)
        tamil.release(); listener.release()
    }

    /** The app's side: the button is kept, and a Tamil question gets a Tamil answer, also from the command list. */
    @Test fun answersInTamil() {
        TheModel.inPlace(app)
        given.copyRecursively(File(Fetcher(app).dir, TamilFiles.KEY), overwrite = true)
        Store(app).apply { speak = false; currentChat = null; useWeb = false; bigModel = null; speaks = null }
        lateinit var h: Hub
        inst.runOnMainSync { h = Hub(app) }
        until("loading") { h.canSelfTest }
        assertTrue(h.tamilReady); assertEquals(Speaks.Auto, h.speaks)
        inst.runOnMainSync { h.nextSpeaks() }; assertEquals(Speaks.Tamil, h.speaks); assertEquals(Speaks.Tamil, Speaks.of(Store(app).speaks))
        for (t in SelfTest.QUESTIONS.filter { it.tamil }) {
            val a = runBlocking { h.testOneNow(t) }
            log("tamil: '${t.ask}' -> ${if (SelfTest.right(t, a) || a.error.startsWith("The Tamil voice")) "" else "LOOK "}${a.model}, first word %.1f s, ${a.wordsPerSecond} words/s: ${a.text.replace("\n", " / ")}".format(a.firstWord))
            assertTrue("${t.ask}: ${a.text}", a.text.any { it in '\u0B80'..'\u0BFF' })
        }
        inst.runOnMainSync { h.deleteTamil() }
        until("deleting", 60) { !File(Fetcher(app).dir, TamilFiles.KEY).exists() }; assertFalse(h.tamilReady)
    }

    /** tamil.wav is from Google's FLEURS (CC-BY-4.0): "அதே வரிசையில், ஆண்கள் முழங்கால்களை மறைக்கும் கால்சட்டை அணிய வேண்டும்." */
    private companion object { val TAMIL_WORDS = listOf("வரிசையில்", "ஆண்கள்", "முழங்கால்களை", "அணிய", "வேண்டும்") }
}
