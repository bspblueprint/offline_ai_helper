package com.bspblueprint.aihelper

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.voice.Hearing
import com.bspblueprint.aihelper.voice.Listener
import com.bspblueprint.aihelper.voice.PhoneVoice
import com.bspblueprint.aihelper.voice.SpokenText
import com.bspblueprint.aihelper.voice.Tongue
import com.bspblueprint.aihelper.voice.Sound
import com.bspblueprint.aihelper.voice.sentences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The voice of the test phone, with the real model writing at the same time. The numbers in the log are this phone's, not a real one's. */
@RunWith(AndroidJUnit4::class)
class VoiceOnPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application
    private val dir: File get() = File(app.filesDir, "models")
    private val question = "What is a device tree, and why does the Linux kernel need it? Explain in five sentences."

    private fun log(s: String) { Log.i("AiHelperTest", s) }

    /** The phone's own voice, as a recording for speech to text. */
    private fun tape(phone: PhoneVoice, text: String): FloatArray = runBlocking {
        val f = File(app.cacheDir, "tape.wav"); f.delete()
        assertEquals(null, phone.toFile(text, f))
        val b = java.nio.ByteBuffer.wrap(f.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val rate = b.getInt(24); val channels = b.getShort(22).toInt()
        assertEquals("16 bit", 16, b.getShort(34).toInt())
        var at = 12
        while (b.getInt(at) != 0x61746164) at += 8 + b.getInt(at + 4) // "data"
        at += 8
        to16k(FloatArray((b.capacity() - at) / 2 / channels) { b.getShort(at + it * 2 * channels) / 32768f }, rate)
    }

    private fun phone(): PhoneVoice { lateinit var p: PhoneVoice; inst.runOnMainSync { p = PhoneVoice(app) }; assertTrue("the test phone has an English voice", runBlocking { p.look() }); return p }

    /** Units and technical words, as the voice says them and the app hears them. */
    @Test fun theVoiceSaysEveryWord() {
        val p = phone(); assertTrue(p.has(Tongue.English))
        val listener = Listener(File(dir, "parakeet"), 2, app.assets)
        for ((written, must) in listOf(
            "Check the kernel log for the sensor." to listOf("kernel", "sensor"), "The delay is 50 milliseconds." to listOf("millisecond"), "The delay is 50\u00a0ms." to listOf("millisecond"),
            "The clock runs at 100 MHz." to listOf("megahertz"), "It draws 5 mA." to listOf("milli"),
        )) {
            val said = SpokenText.sentences(written).joinToString(" ")
            val t = tape(p, said)
            val heard = listener.transcribe(t.copyOf(t.size + 16000)).lowercase()
            log("voice: '$written' is said as '$said', heard: $heard")
            must.forEach { assertTrue("$it in: $heard", it in heard || it == "megahertz" && "mhz" in heard || it.startsWith("milli") && (" ms" in heard || " ma" in heard)) }
        }
        listener.release()
    }

    /** With a Tamil voice it reads Tamil; without one it says so, reads the English part, and offers the voice. */
    @Test fun tamilIsReadOrOffered() {
        val store = Store(app); store.currentChat = null; store.speak = false
        lateinit var hub: Hub
        inst.runOnMainSync { hub = Hub(app) }
        waitFor("voice", 60) { hub.tongues != null }
        log("voice: languages on the test phone: ${hub.tongues}")
        assertTrue(Tongue.English in hub.tongues!!)
        inst.runOnMainSync { hub.speak("The board failed. மொத்தம் 200 பலகைகளில் 12 தோல்வியடைந்தன. Check the log.") }
        waitFor("speaks", 30) { hub.speaking }
        waitFor("finishes", 60) { !hub.speaking }
        Thread.sleep(300)
        assertEquals("it offers the Tamil voice when that is missing", hub.tamilMissing, hub.askForTamil)
        assertNull(hub.speakerNote)
        assertNotNull(hub.spokeAfter); log("voice: the first word after ${hub.spokeAfter} s, with nothing else to do")
        // Android's own screen for voices
        inst.startActivitySync(android.content.Intent(app, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        fun front() = inst.uiAutomation.executeShellCommand("dumpsys activity activities").let { fd -> android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().readText() }.lines().firstOrNull { "mResumedActivity" in it || "topResumedActivity" in it }.orEmpty()
        inst.runOnMainSync { hub.getVoices() }
        waitFor("the voice screen", 20) { front().let { it.isNotEmpty() && app.packageName !in it } }
        log("voice: Android's screen: ${front().trim()}"); assertNull(hub.speakerNote)
        inst.uiAutomation.executeShellCommand("input keyevent KEYCODE_HOME").close()
    }

    @Test fun theOldVoicesFreeTheirSpace() {
        val at = Fetcher(app).dir
        val old = PhoneVoice.OLD_PACKS.flatMap { listOf(File(at, "$it/voice.onnx"), File(at, "$it.tar.bz2")) }
        old.forEach { it.parentFile!!.mkdirs(); it.writeBytes(ByteArray(1000)) }
        val stays = File(at, "parakeet-note").apply { writeText("x") }
        inst.runOnMainSync { Hub(app) }
        waitFor("old voices", 20) { old.none { it.exists() } && PhoneVoice.OLD_PACKS.none { File(at, it).exists() } }
        assertTrue(stays.delete())
    }

    private fun waitFor(what: String, seconds: Int, done: () -> Boolean) {
        val began = SystemClock.elapsedRealtime()
        while (!done()) {
            assertTrue("$what took more than $seconds s", SystemClock.elapsedRealtime() - began < seconds * 1000)
            Thread.sleep(20)
        }
        log("$what after ${SystemClock.elapsedRealtime() - began} ms")
    }

    /** Through the same code as the screens: an answer is said while it is written, and the open chat is read before the next question. */
    @Test fun answersAreSaidWhileTheyAreWritten() {
        val store = Store(app)
        store.speak = true; store.currentChat = null
        TheModel.inPlace(app)
        lateinit var hub: Hub
        inst.runOnMainSync { hub = Hub(app) }
        waitFor("model and voice", 200) { hub.model == ModelState.Ready && hub.speakingAs != null }
        inst.runOnMainSync { hub.send(question) }
        waitFor("question", 10) { hub.busy }
        waitFor("first sound", 200) { hub.speaking || !hub.busy }
        assertTrue("it should speak before the answer is finished: ${hub.messages.last().text}", hub.busy)
        waitFor("answer", 300) { !hub.busy }
        waitFor("speech", 200) { !hub.speaking }
        log("voice: ${hub.messages.last().stats}, ${hub.messages.last().voice}")
        assertTrue(hub.messages.last().voice, hub.messages.last().voice.startsWith("voice after "))

        // stopping is quick, and the next answer is heard again
        inst.runOnMainSync { hub.speak(hub.messages.last().text) }
        waitFor("listen again", 60) { hub.speaking }
        inst.runOnMainSync { hub.stop() }
        waitFor("stopped", 2) { !hub.speaking }

        // the app is opened again with this chat: the model reads it before anyone asks
        inst.runOnMainSync { hub = Hub(app) }
        waitFor("model again", 200) { hub.model == ModelState.Ready }
        val chat = Prompt.build(hub.messages.toList(), "Thanks. And what is a device tree overlay?")
        Thread.sleep(1000) // the reading has begun
        val r = Llm.chat(Models.QWEN.slot, chat, 1, 0f) { true }
        log("reopened chat: $r")
        assertTrue("the chat should be read already: $r", r.reused > r.promptTokens * 3 / 4)

        inst.runOnMainSync { store.speak = false; hub.newChat() }
    }

    /** A recording that arrives as fast as a microphone gives it. After its end comes a faint hiss. */
    private class Tape(private val speech: FloatArray, private val noise: Float = 0.002f) : Sound {
        private var at = 0; private var t0 = 0L
        private val hiss = java.util.Random(1)
        override fun start() { t0 = SystemClock.elapsedRealtime() }
        override fun read(into: ShortArray): Int {
            val due = t0 + (at + into.size) / 16
            (due - SystemClock.elapsedRealtime()).let { if (it > 0) Thread.sleep(it) }
            for (i in into.indices) { val v = (if (at + i < speech.size) speech[at + i] else 0f) + noise * hiss.nextGaussian().toFloat(); into[i] = (v * 32767).toInt().coerceIn(-32768, 32767).toShort() }
            at += into.size
            return into.size
        }
        override fun stop() {}
    }

    private fun to16k(samples: FloatArray, rate: Int) = FloatArray((samples.size.toLong() * 16000 / rate).toInt()) { i ->
        val x = i.toDouble() * rate / 16000; val j = x.toInt(); val t = (x - j).toFloat(); samples[j] * (1 - t) + samples[minOf(j + 1, samples.size - 1)] * t
    }

    /** Before: Whisper began after 1.2 seconds of quiet. Now the words come during the speech. The times are this test phone's. */
    @Test fun wordsShowWhileSomeoneSpeaks() = runBlocking {
        val speaker = phone()
        val asked = listOf("Open YouTube." to listOf("open", "youtube"), "Which command shows why a driver did not probe?" to listOf("command", "driver", "probe"),
            "The kernel panics because it cannot mount the root file system. What should I check first, the boot arguments or the device tree?" to listOf("mount", "check", "device"))
        val tapes = asked.map { (q, _) -> tape(speaker, q) }
        val old = Listener(File(dir, "whisper"), 2, app.assets)
        val oldMs = tapes.map { t -> val b = SystemClock.elapsedRealtime(); val s = old.transcribe(t); (1200 + SystemClock.elapsedRealtime() - b).also { log("whisper: $it ms after the last word: $s") } }
        old.release()
        val l = Listener(File(dir, "parakeet"), 2, app.assets)
        tapes.forEachIndexed { i, tape ->
            val h = Hearing(l, Tape(tape))
            val began = SystemClock.elapsedRealtime()
            val texts = mutableListOf<String>()
            val text = h.run(onText = { texts += it })
            val after = SystemClock.elapsedRealtime() - began - tape.size / 16
            log("now: $after ms after the last word, first words ${h.firstWordsAt} ms into ${tape.size / 16} ms, ${h.updates} updates, waited ${h.waitedMs} ms for the text: $text")
            asked[i].second.forEach { assertTrue("$it in: $text", it in text.lowercase()) }
            assertTrue("before ${oldMs[i]} ms, now $after ms", after < oldMs[i])
            assertTrue("words should show during the speech: $texts", h.firstWordsAt in 1..(tape.size / 16 + 300))
        }
        // soft speech, which a loudness check misses
        val soft = Hearing(l, Tape(FloatArray(tapes[1].size) { tapes[1][it] * 0.04f }, noise = 0.0005f)).run()
        log("soft speech: $soft")
        assertTrue("soft: $soft", "command" in soft.lowercase() || "driver" in soft.lowercase())
        // nobody speaks
        val none = Hearing(l, Tape(FloatArray(100)), maxSeconds = 4).run()
        assertEquals("", none)
        // stop is pressed in the middle
        val cut = Hearing(l, Tape(tapes[2]))
        launch(Dispatchers.Default) { kotlinx.coroutines.delay(2500); cut.stop() }
        val part = cut.run()
        log("stopped early: $part")
        assertTrue(part, part.isNotEmpty() && "arguments" !in part.lowercase())
        l.release()
    }
}
