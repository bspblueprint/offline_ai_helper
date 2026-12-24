package com.bspblueprint.aihelper

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.phone.PhoneFacts
import com.bspblueprint.aihelper.voice.VoiceFiles
import com.bspblueprint.aihelper.voice.Voices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /** The app was closed while it unpacked, and is opened again: it goes on without downloading, and the voice starts. */
    @Test fun reopeningFinishesTheVoiceWithoutDownloadingAgain() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = ctx.applicationContext as Application
        val store = Store(app)
        val voiceDir = Fetcher(app).dir
        val packs = listOf(VoiceFiles.parakeet, Voices.CORI.pack!!)
        packs.forEach { p ->
            File(voiceDir, p.key).deleteRecursively()
            File(dir, "packs/${p.archiveName}").copyTo(File(voiceDir, p.archiveName), overwrite = true)
            store.setDownloadId(p.key, -1) // Android has forgotten the download
        }
        // one file done, one cut short
        File(voiceDir, "whisper").deleteRecursively()
        val half = File(voiceDir, "parakeet").apply { mkdirs() }
        File(dir, "parakeet/tokens.txt").copyTo(File(half, "tokens.txt"), overwrite = true)
        File(half, "encoder.int8.onnx").writeBytes(ByteArray(1000))

        val began = SystemClock.elapsedRealtime()
        lateinit var hub: Hub
        inst.runOnMainSync { hub = Hub(app) }
        val seen = mutableListOf<VoiceState>()
        while (SystemClock.elapsedRealtime() - began < 600_000) {
            val v = hub.voice
            if (v != seen.lastOrNull()) { seen += v; Log.i("AiHelperTest", "voice after ${SystemClock.elapsedRealtime() - began} ms: $v") }
            if ((v == VoiceState.Ready && hub.speakingAs == Voices.CORI.name) || v is VoiceState.Problem) break
            Thread.sleep(50)
        }
        assertEquals(VoiceState.Ready, seen.last())
        assertEquals("the picked voice: ${hub.speakerNote}", Voices.CORI.name, hub.speakingAs)
        assertTrue("it should not ask to download again: $seen", VoiceState.Off !in seen)
        val percents = seen.filterIsInstance<VoiceState.Unpacking>().map { it.percent }
        assertTrue("progress should move: $percents", percents.size > 10 && percents == percents.sorted())
        packs.forEach { p ->
            assertTrue(p.ready(File(voiceDir, p.key)))
            assertFalse("the download should be removed once unpacked", File(voiceDir, p.archiveName).exists())
        }
        inst.runOnMainSync { hub.deleteListener(); hub.deleteVoice(Voices.CORI) }
    }

    /** Someone who had Whisper from an older version: it keeps working, and the faster one replaces it as soon as it is there. */
    @Test fun whisperWorksUntilParakeetHasReplacedIt() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = ctx.applicationContext as Application
        val voiceDir = Fetcher(app).dir
        val p = VoiceFiles.parakeet
        File(voiceDir, p.key).deleteRecursively()
        val old = File(voiceDir, "whisper").apply { mkdirs() }
        VoiceFiles.whisper.files.keys.forEach { File(dir, "whisper/$it").copyTo(File(old, it), overwrite = true) }
        File(dir, "packs/${p.archiveName}").copyTo(File(voiceDir, p.archiveName), overwrite = true)
        Store(app).setDownloadId(p.key, -1)
        lateinit var hub: Hub
        inst.runOnMainSync { hub = Hub(app) }
        val began = SystemClock.elapsedRealtime()
        var whisperReady = false
        while (SystemClock.elapsedRealtime() - began < 300_000) {
            if (hub.voice == VoiceState.Ready && hub.oldListener) whisperReady = true
            if (hub.voice == VoiceState.Ready && !hub.oldListener) break
            Thread.sleep(20)
        }
        Thread.sleep(1000)
        Log.i("AiHelperTest", "whisper worked meanwhile: $whisperReady, replaced after ${SystemClock.elapsedRealtime() - began} ms")
        assertTrue(whisperReady)
        assertEquals(VoiceState.Ready, hub.voice)
        assertFalse(hub.oldListener)
        assertTrue(p.ready(File(voiceDir, p.key)))
        assertFalse("the old files should be gone", File(old, "base.en-encoder.int8.onnx").exists())
        inst.runOnMainSync { hub.deleteListener() }
    }

    /** The time in the answer is the phone's, also for a second question much later in the same chat. */
    @Test fun theModelTellsThePhonesTime() {
        Llm.init(ctx.applicationInfo.nativeLibraryDir)
        assertEquals(0, Llm.load(File(dir, "qwen2.5-0.5b-instruct-q4_k_m.gguf").path, 2048, 4))
        val real = com.bspblueprint.aihelper.phone.Phone(ctx).now()
        Log.i("AiHelperTest", "this phone: $real")
        assertTrue(real.model.isNotBlank() && real.battery != null && real.freeStorage!! > 0 && real.freeMemory!! > 0)
        fun ask(history: List<Msg>, q: String, now: com.bspblueprint.aihelper.phone.PhoneNow): Msg {
            val sent = q + PhoneFacts.forQuestion(q, now)
            val sb = StringBuilder()
            Llm.chat(Prompt.build(history, sent), 60, 0f) { sb.append(it); true }
            Log.i("AiHelperTest", "asked '$q' at ${PhoneFacts.time(now)}: $sb")
            return Msg("assistant", sb.toString())
        }
        val first = real.copy(time = 1_798_113_600_000, zone = java.util.TimeZone.getTimeZone("Asia/Kolkata"), clock24 = true, battery = 62)
        val a1 = ask(emptyList(), "What is the time now?", first)
        assertTrue(a1.text, "17:30" in a1.text || "5:30" in a1.text)
        val q1 = Msg("user", "What is the time now?", sent = "What is the time now?" + PhoneFacts.forQuestion("What is the time now?", first))
        val a2 = ask(listOf(q1, a1), "And what is the time now?", first.copy(time = first.time + 95 * 60_000))
        assertTrue(a2.text, "19:05" in a2.text || "7:05" in a2.text)
        val a3 = ask(emptyList(), "How much battery is left on my phone?", first)
        assertTrue(a3.text, "62" in a3.text)
        val a4 = ask(emptyList(), "What is today's date?", first)
        assertTrue(a4.text, "24" in a4.text && "December" in a4.text)
        Llm.unload()
    }

    /** Typed through the same code as the screen, with no model on the phone: the app that is asked for comes to the front. */
    @Test fun opensAnAppWithoutTheModel() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = ctx.applicationContext as Application
        // Android lets an app open another one only while it is on the screen itself
        inst.startActivitySync(android.content.Intent(app, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        val hub = (app as AiApp).hub
        val names = hub.apps.all()
        Log.i("AiHelperTest", "apps: ${names.joinToString { it.label }}")
        assertTrue(names.any { it.label == "Settings" })
        assertTrue("Thunai doesn't list itself", names.none { it.id == app.packageName })
        fun front() = inst.uiAutomation.executeShellCommand("dumpsys activity activities").let { fd -> android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().readText() }.lines().firstOrNull { "mResumedActivity" in it }.orEmpty()
        val began = SystemClock.elapsedRealtime()
        inst.runOnMainSync { hub.newChat(); hub.send("Please open settings") }
        while (SystemClock.elapsedRealtime() - began < 15_000 && "settings" !in front().lowercase()) Thread.sleep(100)
        Log.i("AiHelperTest", "after ${SystemClock.elapsedRealtime() - began} ms at the front: ${front().trim()}; ${hub.messages.last().text}")
        assertTrue(front(), "com.android.settings" in front())
        assertEquals("Opening Settings.", hub.messages.last().text)
    }

    /** The real services, from the test phone. */
    @Test fun looksThingsUpOnline() = kotlinx.coroutines.runBlocking {
        Log.i("AiHelperTest", "network: ${com.bspblueprint.aihelper.phone.Phone(ctx).network()}")
        for ((q, must) in listOf("Who invented the transistor?" to "Shockley", "weather in Chennai" to "Chennai", "100 dollars in rupees" to "INR", "latest news about India" to "headlines", "Who is the current prime minister of India?" to "minister")) {
            var found: com.bspblueprint.aihelper.web.Found? = null
            for (i in 1..3) { found = com.bspblueprint.aihelper.web.Web.find(com.bspblueprint.aihelper.web.WebQuestion.of(q)!!); if (found != null) break; kotlinx.coroutines.delay(2000) }
            Log.i("AiHelperTest", "$q -> ${found?.from}, sent '${found?.sent}': ${found?.text}")
            assertTrue("$q: $found", found != null && found.text.contains(must, true))
        }
    }

    /** With the internet off, a question like that goes to the model at once, and says that nothing was looked up. */
    @Test fun worksWithTheInternetOff() {
        val inst = InstrumentationRegistry.getInstrumentation()
        fun shell(c: String) = inst.uiAutomation.executeShellCommand(c).close()
        val app = ctx.applicationContext as Application
        val c = com.bspblueprint.aihelper.llm.Models.QWEN_05B
        Store(app).apply { model = c.id; speak = false; currentChat = null }
        val file = File(Fetcher(app).dir, c.file)
        if (!file.exists()) File(dir, c.file).copyTo(file)
        shell("svc wifi disable"); shell("svc data disable")
        try {
            lateinit var hub: Hub
            inst.runOnMainSync { hub = Hub(app) }
            val began = SystemClock.elapsedRealtime()
            while ((hub.model != ModelState.Ready || hub.phone.network() != null) && SystemClock.elapsedRealtime() - began < 120_000) Thread.sleep(100)
            assertEquals(null, hub.phone.network())
            inst.runOnMainSync { hub.newChat(); hub.send("What is the capital of France?") }
            Thread.sleep(300)
            while (hub.busy && SystemClock.elapsedRealtime() - began < 240_000) Thread.sleep(50)
            Log.i("AiHelperTest", "offline: ${hub.messages.last().text}")
            assertTrue(hub.messages.last().text, "Paris" in hub.messages.last().text)
            assertEquals("", hub.messages.last().web)
            inst.runOnMainSync { hub.deleteModel(c) }
        } finally { shell("svc wifi enable"); shell("svc data enable") }
    }

    /** Time and date come without any model, and the router's own time is measured. */
    @Test fun simpleThingsNeedNoModel() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val router = com.bspblueprint.aihelper.route.Router(ctx.assets.open("router.bin"))
        val questions = listOf("What is the time now?", "open youtube please", "Who won the match last night", "How do I write a device tree node for a GPIO LED on gpio1 pin 5?")
        repeat(50) { questions.forEach(router::guess) }
        val times = (1..200).map { i -> val t = System.nanoTime(); router.guess(questions[i % 4]); (System.nanoTime() - t) / 1000 }.sorted()
        Log.i("AiHelperTest", "router: ${times[100]} us in the middle, ${times[190]} us for the slowest twentieth")
        assertTrue("${times[100]}", times[100] < 20_000)
        val app = ctx.applicationContext as Application
        val hub = (app as AiApp).hub
        inst.runOnMainSync { hub.newChat() }
        val began = SystemClock.elapsedRealtime()
        inst.runOnMainSync { hub.send("What is the time now?") }
        while (hub.messages.size < 2 && SystemClock.elapsedRealtime() - began < 10_000) Thread.sleep(5)
        Log.i("AiHelperTest", "model ${hub.model}: '${hub.messages.last().text}' after ${SystemClock.elapsedRealtime() - began} ms")
        assertTrue(hub.messages.last().text, hub.messages.last().text.startsWith("It is ") && ":" in hub.messages.last().text)
    }

    /** Two models are loaded side by side: the second one answers, and the first still knows what it has read. */
    @Test fun aSecondModelAnswersBesideTheFirst() {
        Llm.init(ctx.applicationInfo.nativeLibraryDir)
        val f = File(dir, "qwen2.5-0.5b-instruct-q4_k_m.gguf").path
        assertEquals(0, Llm.load(f, 2048, 4))
        assertEquals(0, Llm.warm(Prompt.SYSTEM))
        assertEquals(0, Llm.load(f, 2048, 4, Llm.BIG))
        val chat = listOf("system" to "Answer in one word.", "user" to "What is the capital of France?")
        val a = StringBuilder()
        val r = Llm.chat(chat, 16, 0f, Llm.BIG) { a.append(it); true }
        assertTrue("$a", "Paris" in a.toString()); assertEquals(0, r.reused)
        Llm.unload(Llm.BIG)
        assertEquals(null, Llm.loadedPath(Llm.BIG)); assertEquals(f, Llm.loadedPath())
        val again = Llm.chat(listOf("system" to Prompt.SYSTEM, "user" to "Hi"), 4, 0f) { true }
        Log.i("AiHelperTest", "second model: $a ($r); first one afterwards: $again")
        assertTrue("$again", again.code == 0 && again.reused > 50)
        assertEquals("nothing is loaded there any more", com.bspblueprint.aihelper.llm.ChatResult.NO_MODEL, Llm.chat(chat, 4, 0f, Llm.BIG) { true }.code)
        Llm.unload()
    }

    /**
     * As on a phone where Phi-4 mini was picked: Auto starts with the small model, a question can be asked while it loads, and the choice can be
     * changed both ways in the middle of loading. The big file here is the small model under Phi's name.
     */
    @Test fun autoStartsWithTheSmallModel() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = ctx.applicationContext as Application
        val small = com.bspblueprint.aihelper.llm.Models.QWEN_05B; val phi = com.bspblueprint.aihelper.llm.Models.PHI_4_MINI
        val store = Store(app).apply { model = phi.id; auto = true; speak = false; currentChat = null }
        val files = listOf(small, phi).map { File(Fetcher(app).dir, it.file) }
        files.forEach { if (!it.exists()) File(dir, small.file).copyTo(it) }
        fun until(what: String, done: () -> Boolean) {
            val began = SystemClock.elapsedRealtime()
            while (!done()) { assertTrue("$what took too long", SystemClock.elapsedRealtime() - began < 120_000); Thread.sleep(10) }
            Log.i("AiHelperTest", "auto: $what after ${SystemClock.elapsedRealtime() - began} ms")
        }
        lateinit var hub: Hub
        inst.runOnMainSync { hub = Hub(app); hub.newChat() }
        assertEquals(small, hub.choice); assertEquals(ModelState.Loading, hub.model)
        inst.runOnMainSync { hub.send("What is the time now?") }
        until("the time, while the model loads") { hub.messages.size == 2 }
        assertTrue(hub.messages.last().text.startsWith("It is "))
        inst.runOnMainSync { hub.send("Name one colour of the rainbow.") }
        until("a question that waited") { hub.messages.size == 4 && !hub.busy }
        assertTrue(hub.messages.last().text.isNotBlank() && hub.messages.last().model == "Qwen2.5 0.5B")
        // picked by hand, then back to Auto before it has been loaded
        inst.runOnMainSync { hub.use(phi) }
        assertEquals(phi, hub.choice); assertFalse(store.auto)
        inst.runOnMainSync { hub.useAuto() }
        assertEquals(small, hub.choice); assertTrue(store.auto)
        until("back to the small one") { hub.model == ModelState.Ready }
        inst.runOnMainSync { hub.use(phi) }
        until("the picked one") { hub.model == ModelState.Ready }
        assertEquals(phi, hub.choice)
        inst.runOnMainSync { hub.deleteModel(phi); hub.useAuto() }
        until("auto again") { hub.model == ModelState.Ready }
        assertEquals(small, hub.choice)
        inst.runOnMainSync { hub.deleteModel(small) }
        assertEquals(ModelState.Missing, hub.model)
    }

    /** The second start takes over what the first one read, and answers the same. */
    @Test fun theInstructionsAreReadOnlyOnce() {
        Llm.init(ctx.applicationInfo.nativeLibraryDir)
        val f = File(dir, "qwen2.5-0.5b-instruct-q4_k_m.gguf").path
        val kept = File(ctx.cacheDir, "kept-test").apply { delete() }
        val chat = listOf("system" to Prompt.SYSTEM, "user" to "What is the capital of France? One word.")
        fun start(): Triple<Int, Long, String> {
            assertEquals(0, Llm.load(f, 2048, 4))
            val t = SystemClock.elapsedRealtime()
            val r = Llm.warm(Prompt.SYSTEM, kept = kept.path)
            val took = SystemClock.elapsedRealtime() - t
            val sb = StringBuilder()
            val a = Llm.chat(chat, 12, 0f) { sb.append(it); true }
            assertTrue("$a", a.reused > 50)
            Llm.unload()
            return Triple(r, took, sb.toString())
        }
        val first = start(); val second = start()
        Log.i("AiHelperTest", "instructions: read in ${first.second} ms, taken over in ${second.second} ms, file ${kept.length() / 1024} KB; '${first.third}' and '${second.third}'")
        assertEquals(0, first.first); assertEquals(1, second.first)
        assertEquals(first.third, second.third)
        assertTrue(second.second < first.second)
        // a damaged file is read past, not trusted
        kept.writeBytes(kept.readBytes().copyOf(1000))
        assertEquals(0, start().first)
        // what a question costs with and without the date
        val now = com.bspblueprint.aihelper.phone.Phone(ctx).now()
        assertEquals("", PhoneFacts.forQuestion("Explain how rainbows form", now))
        kept.delete()
    }
}
