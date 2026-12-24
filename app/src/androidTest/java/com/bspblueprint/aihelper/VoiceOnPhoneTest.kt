package com.bspblueprint.aihelper

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.voice.Listener
import com.bspblueprint.aihelper.voice.PhoneSpeaker
import com.bspblueprint.aihelper.voice.Said
import com.bspblueprint.aihelper.voice.SherpaSpeaker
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

    @Test fun piperSpeaksAndWhisperHearsIt() = runBlocking {
        val speaker = SherpaSpeaker.make(app, Voices.CORI, files(Voices.CORI))
        speaker.synth("Hello.")
        val began = SystemClock.elapsedRealtime()
        val (samples, rate) = speaker.synth("Check the kernel log for the sensor. The devices are listed in the config.")
        log("piper made ${samples.size * 1000L / rate} ms of speech in ${SystemClock.elapsedRealtime() - began} ms")
        SherpaSpeaker.release(speaker)
        // Whisper takes 16 kHz
        val n = (samples.size.toLong() * 16000 / rate).toInt()
        val at16 = FloatArray(n + 16000) { i -> if (i >= n) 0f else { val x = i.toDouble() * rate / 16000; val j = x.toInt(); val t = (x - j).toFloat(); samples[j] * (1 - t) + samples[minOf(j + 1, samples.size - 1)] * t } }
        val listener = Listener(File(dir, "whisper"), 2)
        val heard = listener.transcribe(at16).lowercase()
        listener.release()
        log("heard: $heard")
        assertTrue("heard: $heard", "kernel" in heard && "sensor" in heard)
        assertTrue("the old voice left this word out; heard: $heard", "devices" in heard)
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
}
