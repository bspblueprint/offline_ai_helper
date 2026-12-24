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
import com.bspblueprint.aihelper.voice.PhoneSpeaker
import com.bspblueprint.aihelper.voice.Said
import com.bspblueprint.aihelper.voice.SherpaSpeaker
import com.bspblueprint.aihelper.voice.Sound
import com.bspblueprint.aihelper.voice.SpeechFeed
import com.bspblueprint.aihelper.voice.VoiceChoice
import com.bspblueprint.aihelper.voice.Voices
import com.bspblueprint.aihelper.voice.sentences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The voices on the test phone, with the real model writing at the same time. The numbers in the log are this phone's, not a real one's. */
@RunWith(AndroidJUnit4::class)
class VoiceOnPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application
    private val dir: File get() = File(app.filesDir, "models")
    private val gguf get() = File(dir, Models.QWEN_05B.file)
    private val question = "What is a device tree, and why does the Linux kernel need it? Explain in five sentences."

    private fun log(s: String) { Log.i("AiHelperTest", s) }

    private fun files(v: VoiceChoice) = File(dir, v.pack!!.key)

    @Test fun piperSpeaksAndTheAppHearsIt() = runBlocking {
        val speaker = SherpaSpeaker.make(app, Voices.CORI, files(Voices.CORI))
        speaker.synth("Hello.")
        val began = SystemClock.elapsedRealtime()
        val (samples, rate) = speaker.synth("Check the kernel log for the sensor. The devices are listed in the config.")
        log("piper made ${samples.size * 1000L / rate} ms of speech in ${SystemClock.elapsedRealtime() - began} ms")
        SherpaSpeaker.release(speaker)
        // speech to text takes 16 kHz
        val n = (samples.size.toLong() * 16000 / rate).toInt()
        val at16 = FloatArray(n + 16000) { i -> if (i >= n) 0f else { val x = i.toDouble() * rate / 16000; val j = x.toInt(); val t = (x - j).toFloat(); samples[j] * (1 - t) + samples[minOf(j + 1, samples.size - 1)] * t } }
        val listener = Listener(File(dir, "parakeet"), 2, app.assets)
        val heard = listener.transcribe(at16).lowercase()
        listener.release()
        log("heard: $heard")
        assertTrue("heard: $heard", "kernel" in heard && "sensor" in heard)
        assertTrue("the old voice left this word out; heard: $heard", "device" in heard)
    }

    /** Before: Kokoro on four cores, once the whole answer is written. Then Kokoro while it is being written. Now: Piper. */
    @Test fun piperStartsSoonerAndDoesntGetStuck() = runBlocking {
        Llm.init(app.applicationInfo.nativeLibraryDir)
        assertEquals(0, Llm.load(gguf.path, 2048, 4))
        suspend fun ask(v: VoiceChoice, threads: Int, whileWriting: Boolean): Said {
            Llm.warm(Prompt.SYSTEM)
            val s = SherpaSpeaker.make(app, v, files(v), threads)
            s.synth("Hello.") // the first sentence after loading is slower
            val chat = Prompt.build(emptyList(), question)
            var tokens = 0.0
            if (whileWriting) coroutineScope {
                val said = Channel<String>(Channel.UNLIMITED)
                launch { s.sayStream(said) }
                val feed = SpeechFeed(s::knows)
                val r = withContext(Dispatchers.Default) { Llm.chat(chat, 110, 0f) { t -> feed.feed(t).forEach { said.trySend(it) }; true } }
                tokens = r.tokensPerSecond
                feed.finish().forEach { said.trySend(it) }; said.close()
            } else {
                val text = StringBuilder()
                val began = SystemClock.elapsedRealtime()
                tokens = withContext(Dispatchers.Default) { Llm.chat(chat, 110, 0f) { t -> text.append(t); true } }.tokensPerSecond
                val wrote = SystemClock.elapsedRealtime() - began
                s.sayStream(s.sentences(text.toString()))
                return s.last!!.copy(firstMs = s.last!!.firstMs + wrote).also { log("${v.name} on $threads after writing: $it, load %.2f, model %.1f tokens/s".format(it.load, tokens)); SherpaSpeaker.release(s) }
            }
            return s.last!!.also { log("${v.name} on $threads while writing: $it, load %.2f, model %.1f tokens/s".format(it.load, tokens)); SherpaSpeaker.release(s) }
        }
        val heart = Voices.byId("heart")
        val before = ask(heart, 4, whileWriting = false)
        val beforeLive = ask(heart, 4, whileWriting = true)
        val now = ask(Voices.CORI, 2, whileWriting = true)
        Llm.unload()
        assertTrue("first sound: before $before, now $now", now.firstMs < before.firstMs && now.firstMs < beforeLive.firstMs)
        assertTrue("work for the voice: before $beforeLive, now $now", now.load < beforeLive.load / 2)
        assertTrue("stuck: before $beforeLive, now $now", now.stuckMs <= beforeLive.stuckMs)
    }

    private fun waitFor(what: String, seconds: Int, done: () -> Boolean) {
        val began = SystemClock.elapsedRealtime()
        while (!done()) {
            assertTrue("$what took more than $seconds s", SystemClock.elapsedRealtime() - began < seconds * 1000)
            Thread.sleep(20)
        }
        log("$what after ${SystemClock.elapsedRealtime() - began} ms")
    }

    private fun put(v: VoiceChoice) = v.pack!!.files.keys.forEach { File(files(v), it).copyTo(File(Fetcher(app).dir, "${v.pack!!.key}/$it"), overwrite = true) }

    /** Through the same code as the screens: an answer is said while it is written, and the open chat is read before the next question. */
    @Test fun answersAreSaidWhileTheyAreWritten() {
        val store = Store(app)
        val c = Models.QWEN_05B
        store.model = c.id; store.speak = true; store.voiceId = Voices.CORI.id; store.currentChat = null
        val model = File(Fetcher(app).dir, c.file)
        if (!model.exists()) gguf.copyTo(model)
        put(Voices.CORI)
        lateinit var hub: Hub
        inst.runOnMainSync { hub = Hub(app) }
        waitFor("model and voice", 200) { hub.model == ModelState.Ready && hub.speakingAs == Voices.CORI.name }
        inst.runOnMainSync { hub.send(question) }
        waitFor("question", 10) { hub.busy }
        waitFor("first sound", 200) { hub.speaking || !hub.busy }
        assertTrue("it should speak before the answer is finished: ${hub.messages.last().text}", hub.busy)
        waitFor("answer", 300) { !hub.busy }
        waitFor("speech", 200) { !hub.speaking }
        assertNotNull(hub.speakerLoad())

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
        val r = Llm.chat(chat, 1, 0f) { true }
        log("reopened chat: $r")
        assertTrue("the chat should be read already: $r", r.reused > r.promptTokens * 3 / 4)

        // another voice that isn't on the phone: Android's own voice takes over, or the app says that there is none
        inst.runOnMainSync { hub.deleteVoice(Voices.CORI) }
        waitFor("backup", 60) { hub.speakerNote != null }
        log("backup: speaking as ${hub.speakingAs}, note: ${hub.speakerNote}")
        assertTrue("${hub.speakerNote}", hub.speakerNote!!.contains(Voices.CORI.name))
        if (hub.speakingAs != null) {
            assertEquals(Voices.PHONE.name, hub.speakingAs)
            inst.runOnMainSync { hub.speak("The backup voice is speaking.") }
            waitFor("backup speaks", 60) { hub.speaking }
            waitFor("backup finishes", 60) { !hub.speaking }
        }
        inst.runOnMainSync { store.speak = false; hub.deleteModel(c) }
    }

    /** What the phone's own voice can do here; a test phone may have none that works offline. */
    @Test fun thePhonesOwnVoiceSaysWhetherItCanSpeak() = runBlocking {
        lateinit var phone: PhoneSpeaker
        inst.runOnMainSync { phone = PhoneSpeaker(app) }
        val can = phone.ready()
        log("the phone's own voice can speak: $can")
        if (can) {
            var heard = false
            phone.sayStream(phone.sentences("Check the kernel log. Then check the clock.")) { heard = true }
            assertTrue(heard)
        }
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
        val speaker = SherpaSpeaker.make(app, Voices.CORI, files(Voices.CORI))
        val asked = listOf("Open YouTube." to listOf("open", "youtube"), "Which command shows why a driver did not probe?" to listOf("command", "driver", "probe"),
            "The kernel panics because it cannot mount the root file system. What should I check first, the boot arguments or the device tree?" to listOf("mount", "check", "device"))
        val tapes = asked.map { (q, _) -> speaker.synth(q).let { (s, r) -> to16k(s, r) } }
        SherpaSpeaker.release(speaker)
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

    /** The two lighter voices say every word, with less work than the main one. */
    @Test fun theLighterVoicesAreClearAndNeedLessWork() = runBlocking {
        val said = "Check the kernel log first, then measure the clock and the voltage of the sensor. Finally restart the board."
        val listener = Listener(File(dir, "parakeet"), 2, app.assets)
        val loads = (listOf(Voices.CORI) + Voices.fast).map { v ->
            val s = SherpaSpeaker.make(app, v, files(v))
            s.synth("Hello.")
            val runs = (1..5).map {
                val began = SystemClock.elapsedRealtime()
                val (samples, rate) = s.synth(said)
                ((SystemClock.elapsedRealtime() - began).toDouble() / (samples.size * 1000L / rate)) to to16k(samples, rate)
            }
            SherpaSpeaker.release(s)
            val load = runs.map { it.first }.sorted()[2]
            val heard = listener.transcribe(runs[0].second)
            log("${v.name}: %.3f s of work for 1 s of speech; heard: $heard".format(load))
            if (v != Voices.CORI) assertTrue("${v.name}: $heard", listOf("check", "log", "clock", "board").count { it in heard.lowercase() } >= 3)
            load
        }
        listener.release()
        assertTrue("work: $loads", loads.drop(1).all { it < loads[0] })
    }

    @Test fun samplesPlay() {
        lateinit var hub: Hub
        inst.runOnMainSync { hub = Hub(app) }
        Voices.all.filter { it.pack != null }.forEach { v ->
            inst.runOnMainSync { hub.sample(v) }
            assertEquals(v.id, hub.sampling)
        }
        inst.runOnMainSync { hub.sample(Voices.fast[0]) }
        waitFor("the sample ends by itself", 15) { hub.sampling == null }
        inst.runOnMainSync { hub.sample(Voices.CORI); hub.sample(Voices.CORI) }
        assertEquals("a second tap stops it", null, hub.sampling)
    }
}
