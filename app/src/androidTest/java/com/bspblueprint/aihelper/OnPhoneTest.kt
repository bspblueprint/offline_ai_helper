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
        val f = File(dir, com.bspblueprint.aihelper.llm.Models.QWEN.file)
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
        assertEquals(0, Llm.load(File(dir, com.bspblueprint.aihelper.llm.Models.QWEN.file).path, 2048, 4))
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
        for ((q, must) in listOf("Who invented the transistor?" to "Shockley", "weather in Chennai" to "Taken at", "100 dollars in rupees" to "INR", "latest news about India" to "headlines", "Who is the current prime minister of India?" to "minister")) {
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
        Store(app).apply { speak = false; currentChat = null; town = "Chennai" }
        TheModel.inPlace(app)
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
            // a number that has to be looked up is not made up, and doesn't touch the model
            listOf("What is the temperature now?", "gold price today", "TCS share price").forEach { q ->
                val n = hub.messages.size
                inst.runOnMainSync { hub.send(q) }
                while (hub.messages.size < n + 2 && SystemClock.elapsedRealtime() - began < 260_000) Thread.sleep(20)
                Log.i("AiHelperTest", "offline: $q -> ${hub.messages.last().text}")
                assertTrue(hub.messages.last().text, hub.messages.last().text.startsWith("That is not available offline"))
            }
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



    /** The second start takes over what the first one read, and answers the same. */
    @Test fun theInstructionsAreReadOnlyOnce() {
        Llm.init(ctx.applicationInfo.nativeLibraryDir)
        val f = File(dir, com.bspblueprint.aihelper.llm.Models.QWEN.file).path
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

    /** Prices from the real source. It may turn a server away that asks for the test phone; then the app must have nothing, not something made up. */
    @Test fun marketPrices() = kotlinx.coroutines.runBlocking {
        for (q in listOf("NIFTY and SENSEX today", "gold rate", "TCS share price", "bitcoin price")) {
            val f = com.bspblueprint.aihelper.web.Web.find(com.bspblueprint.aihelper.web.WebQuestion.of(q)!!)
            Log.i("AiHelperTest", "market: $q -> ${f?.text}")
            if (f != null) assertTrue(f.text, "Taken at" in f.text && Regex("\\d").containsMatchIn(f.text))
        }
    }

    @Test fun oldModelsCanBeDeleted() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = ctx.applicationContext as Application
        TheModel.inPlace(app)
        val old = com.bspblueprint.aihelper.llm.Models.OLD.values.map { File(Fetcher(app).dir, it) }
        old.forEach { it.writeBytes(ByteArray(2_000_000)) }
        lateinit var hub: Hub
        inst.runOnMainSync { hub = Hub(app) }
        fun until(done: () -> Boolean) { val b = SystemClock.elapsedRealtime(); while (!done()) { assertTrue(SystemClock.elapsedRealtime() - b < 120_000); Thread.sleep(20) } }
        until { hub.oldModelBytes == old.size * 2_000_000L }
        inst.runOnMainSync { hub.deleteOldModels() }
        until { hub.oldModelBytes == 0L }
        assertTrue(old.none { it.exists() })
        until { hub.model == ModelState.Ready }
        assertTrue("the model in use stays", File(Fetcher(app).dir, com.bspblueprint.aihelper.llm.Models.QWEN.file).exists())
    }

    /** The app as it is used every day, with the numbers for the pull request. The screen's own thread is watched all the time. */
    @Test fun dailyUse() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = ctx.applicationContext as Application
        TheModel.inPlace(app)
        Store(app).apply { speak = false; currentChat = null; useWeb = false }
        File(app.cacheDir, "read").deleteRecursively()
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        var longest = 0L; var last = 0L; var watching = true
        val beat = object : Runnable { override fun run() { val n = SystemClock.uptimeMillis(); if (last > 0) longest = maxOf(longest, n - last); last = n; if (watching) main.postDelayed(this, 10) } }
        fun until(what: String, done: () -> Boolean): Long { val b = SystemClock.elapsedRealtime(); while (!done()) { assertTrue("$what took too long", SystemClock.elapsedRealtime() - b < 300_000); Thread.sleep(5) }; return SystemClock.elapsedRealtime() - b }
        lateinit var hub: Hub
        val loads = (1..2).map { n ->
            if (n == 2) Llm.unload()
            inst.runOnMainSync { val t = SystemClock.elapsedRealtime(); hub = Hub(app); Log.i("AiHelperTest", "daily: the app's core made in ${SystemClock.elapsedRealtime() - t} ms on the screen's thread") }
            if (n == 1) { last = 0; main.post(beat) }
            assertEquals(ModelState.Loading, hub.model)
            // no model needed, so no waiting for it
            inst.runOnMainSync { hub.newChat(); hub.send("What is the time now?") }
            val t = until("the time") { hub.messages.size == 2 }
            Log.i("AiHelperTest", "daily: '${hub.messages.last().text}' after $t ms, model ${hub.model}")
            assertEquals(ModelState.Loading, hub.model)
            until("loading") { hub.model != ModelState.Loading }
            assertEquals(ModelState.Ready, hub.model)
            hub.loadedInMs!!
        }
        Log.i("AiHelperTest", "daily: model loaded in ${loads[0]} ms the first time, ${loads[1]} ms after that; longest pause of the screen ${longest} ms")
        assertTrue("the screen stood still for $longest ms", longest < 700)
        for ((q, must) in listOf(
            "Correct my English: I am having two brothers." to "have", "Make this professional: send me the file fast." to "file",
            "Which Linux command lists the I2C buses?" to "i2c", "Write a shell loop that renames all .txt files to .md." to "mv",
        )) {
            inst.runOnMainSync { hub.newChat() }
            Thread.sleep(300)
            val n = hub.messages.size
            var steps = 0; var seen = ""
            val b = SystemClock.elapsedRealtime(); var first = 0L
            inst.runOnMainSync { hub.send(q) }
            until(q) {
                val t = hub.messages.lastOrNull()?.takeIf { it.role == "assistant" }?.text.orEmpty()
                if (t != seen) { seen = t; steps++; if (first == 0L && t.isNotEmpty()) first = SystemClock.elapsedRealtime() - b }
                hub.messages.size == n + 2 && !hub.busy
            }
            val a = hub.messages.last()
            Log.i("AiHelperTest", "daily: '$q' shown after $first ms, in $steps steps, ${a.stats}: ${a.text.replace("\n", " / ")}")
            assertTrue("$q: ${a.text}", must in a.text.lowercase())
            assertTrue("words should show as they are written: $steps", steps > 2)
        }
        watching = false
        Store(app).useWeb = true
        assertTrue("the screen stood still for $longest ms", longest < 700)
        Log.i("AiHelperTest", "daily: longest pause of the screen in all $longest ms")
    }
}

/** Puts the model where the app looks for it. It is big, so it stays there for all tests. */
object TheModel {
    fun inPlace(app: Application) {
        val m = com.bspblueprint.aihelper.llm.Models.QWEN
        val to = File(Fetcher(app).dir, m.file); val from = File(app.filesDir, "models/${m.file}")
        if (to.length() != from.length()) from.copyTo(to, overwrite = true)
    }
}
