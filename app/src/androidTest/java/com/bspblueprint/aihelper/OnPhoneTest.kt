package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.web.WebQuestion
import com.bspblueprint.aihelper.route.Route
import com.bspblueprint.aihelper.phone.AppNames
import com.bspblueprint.aihelper.phone.AppName
import com.bspblueprint.aihelper.llm.Models
import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.phone.PhoneFacts
import com.bspblueprint.aihelper.voice.VoiceFiles
import org.junit.After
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

    /** Whether [dailyUse] still watches the screen's thread. It ends with the test, also when that fails: the thread would never rest for the tests after it. */
    @Volatile private var watching = false
    @After fun stopWatching() { watching = false }

    /** Both models side by side: each answers, a follow-up doesn't read the chat again, and going back in a chat works. */
    @Test fun bothModelsAnswerAndRemember() {
        Llm.init(ctx.applicationInfo.nativeLibraryDir)
        val lfm = Models.LFM.slot; val big = Models.GEMMA.slot
        assertEquals(0, Llm.load(lfm, File(dir, Models.LFM.file).path, 1024, 4, noThink = false))
        assertEquals(0, Llm.load(big, File(dir, Models.GEMMA.file).path, 2048, 4, noThink = false))
        assertEquals(0, Llm.warm(lfm, Prompt.SMALL)); assertEquals(0, Llm.warm(big, Prompt.SYSTEM))
        fun ask(slot: Int, chat: List<Pair<String, String>>, max: Int = 48): Pair<String, com.bspblueprint.aihelper.llm.ChatResult> {
            val sb = StringBuilder(); val r = Llm.chat(slot, chat, max, 0f) { sb.append(it); true }
            Log.i("AiHelperTest", "slot $slot: '${chat.last().second}' -> $sb ($r)")
            return sb.toString() to r
        }
        val fixed = ask(lfm, listOf("system" to Prompt.SMALL, "user" to "Correct my English: I am having two brothers"))
        assertTrue(fixed.first, "have two" in fixed.first); assertTrue("${fixed.second}", fixed.second.reused > 10)
        val q1 = "Which Linux command lists the I2C buses? Answer in one short line."
        val a1 = ask(big, listOf("system" to Prompt.SYSTEM, "user" to q1))
        assertTrue(a1.first, a1.first.isNotBlank() && "<think>" !in a1.first); assertTrue("the instructions are read already: ${a1.second}", a1.second.reused > 20)
        val start = listOf("system" to Prompt.SYSTEM, "user" to q1, "assistant" to a1.first)
        val a2 = ask(big, start + ("user" to "And how do I scan bus 1?"))
        if (a1.second.code == 0 && a1.second.newTokens < 48) assertTrue("the follow-up reads only what is new: ${a2.second}", a2.second.reused >= a1.second.promptTokens)
        // another question in place of the last one: back to the instructions, not to nothing
        val a3 = ask(big, listOf("system" to Prompt.SYSTEM, "user" to "What is the capital of France? One word."), 12)
        assertTrue(a3.first, "Paris" in a3.first); assertTrue("${a3.second}", a3.second.reused > 20)
        Llm.unload(lfm); Llm.unload(big)
        assertEquals(com.bspblueprint.aihelper.llm.ChatResult.NO_MODEL, Llm.chat(big, start, 4, 0f) { true }.code)
    }

    /** The app was closed while it unpacked, and is opened again: it goes on without downloading, and the voice starts. */
    @Test fun reopeningFinishesTheVoiceWithoutDownloadingAgain() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = ctx.applicationContext as Application
        val store = Store(app)
        val voiceDir = Fetcher(app).dir
        val packs = listOf(VoiceFiles.parakeet)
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
            if (v == VoiceState.Ready || v is VoiceState.Problem) break
            Thread.sleep(50)
        }
        assertEquals(VoiceState.Ready, seen.last())
        assertTrue("it should not ask to download again: $seen", VoiceState.Off !in seen)
        val percents = seen.filterIsInstance<VoiceState.Unpacking>().map { it.percent }
        assertTrue("progress should move: $percents", percents.size > 10 && percents == percents.sorted())
        packs.forEach { p ->
            assertTrue(p.ready(File(voiceDir, p.key)))
            assertFalse("the download should be removed once unpacked", File(voiceDir, p.archiveName).exists())
        }
        inst.runOnMainSync { hub.deleteListener() }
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
            for (i in 1..3) { found = com.bspblueprint.aihelper.web.Web.find(WebQuestion.of(q)!!); if (found != null) break; kotlinx.coroutines.delay(2000) }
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
            listOf("What is the temperature now?", "gold price today", "1 gram of gold", "TCS share price").forEach { q ->
                val n = hub.messages.size
                inst.runOnMainSync { hub.send(q) }
                while (hub.messages.size < n + 2 && SystemClock.elapsedRealtime() - began < 260_000) Thread.sleep(20)
                Log.i("AiHelperTest", "offline: $q -> ${hub.messages.last().text}")
                assertTrue(hub.messages.last().text, hub.messages.last().text.startsWith("That is not available offline"))
            }
        } finally { shell("svc wifi enable"); shell("svc data enable") }
    }




    /** The second start takes over what the first one read, and answers the same. */
    @Test fun theInstructionsAreReadOnlyOnce() {
        Llm.init(ctx.applicationInfo.nativeLibraryDir)
        val m = Models.GEMMA
        val kept = File(ctx.cacheDir, "kept-test").apply { delete() }
        fun start(): Triple<Int, Long, String> {
            assertEquals(0, Llm.load(m.slot, File(dir, m.file).path, 1024, 4, noThink = false))
            val t = SystemClock.elapsedRealtime()
            val r = Llm.warm(m.slot, Prompt.SYSTEM, kept = kept.path)
            val took = SystemClock.elapsedRealtime() - t
            val sb = StringBuilder()
            val a = Llm.chat(m.slot, listOf("system" to Prompt.SYSTEM, "user" to "What is the capital of France? One word."), 12, 0f) { sb.append(it); true }
            assertTrue("$a", a.reused > 20)
            Llm.unload(m.slot)
            return Triple(r, took, sb.toString())
        }
        val first = start(); val second = start()
        Log.i("AiHelperTest", "instructions: read in ${first.second} ms, taken over in ${second.second} ms, file ${kept.length() / 1024} KB; '${first.third}' and '${second.third}'")
        assertEquals(0, first.first); assertEquals(1, second.first)
        assertEquals(first.third, second.third)
        // a damaged file is read past, not trusted
        kept.writeBytes(kept.readBytes().copyOf(1000))
        assertEquals(0, start().first)
        kept.delete()
    }

    /** The whole routing, with the real small model giving its label. */
    @Test fun routesDailyQuestions() {
        Llm.init(ctx.applicationInfo.nativeLibraryDir)
        val m = Models.LFM
        assertEquals(0, Llm.load(m.slot, File(dir, m.file).path, 1024, 4, noThink = false))
        Llm.warm(m.slot, Route.START)
        val apps = listOf("YouTube", "WhatsApp", "Gmail", "Settings").map { AppName(it, it) }
        fun rule(q: String) = !WebQuestion.isWriting(q) && (AppNames.request(q)?.let { AppNames.find(it.name, apps) !is AppNames.Found.None } == true ||
            WebQuestion.of(q)?.live == true || PhoneFacts.asks(q))
        fun label(q: String): Pair<String, Long> { val sb = StringBuilder(); val b = SystemClock.elapsedRealtime(); Llm.chat(m.slot, Route.question(q), 4, 0f) { sb.append(it); true }; return sb.toString() to SystemClock.elapsedRealtime() - b }
        val all = InstrumentationRegistry.getInstrumentation().context.assets.open("routes.tsv").bufferedReader().readLines().map { it.split('\t') }
        var right = 0; var alone = 0; var asked = 0; val times = mutableListOf<Long>()
        for ((want, q) in all) {
            val byRule = rule(q)
            val l = if (byRule) null else label(q).also { times += it.second }
            val got = when { byRule -> "RULE"; Route.maybeSimple(q) && Route.isSimple(l!!.first) -> "SMALL"; else -> "BIG" }
            if (got == want) right++ else Log.i("AiHelperTest", "route: '$q' should be $want, went to $got, label ${l?.first}")
            if (!byRule) { asked++; if ((if (Route.isSimple(l!!.first)) "SMALL" else "BIG") == want) alone++ }
            assertFalse("a hard question went to the small model: $q", want == "BIG" && got == "SMALL")
        }
        Log.i("AiHelperTest", "route: $right of ${all.size} right. The small model's label alone: $alone of $asked. A label takes ${times.sorted()[times.size / 2]} ms")
        Llm.unload(m.slot)
        assertTrue("$right of ${all.size}", right >= all.size * 9 / 10)
    }

    /** Prices from the real source. It may turn a server away that asks for the test phone; then the app must have nothing, not something made up. */
    @Test fun marketPrices() = kotlinx.coroutines.runBlocking {
        for (q in listOf("NIFTY and SENSEX today", "gold rate", "1 gram 22 karat gold in Chennai", "8 grams of gold in Salem", "silver rate in Chennai", "TCS share price", "bitcoin price", "What is ITC current price?", "P/E ratio of ITC", "ITC fundamentals", "fundamentals of Tata Motors", "ROE and dividend yield of HDFC Bank", "P/E ratio of Nifty", "Tata Elxsi stock details", "NAV of Parag Parikh Flexi Cap", "top gainers today")) {
            val f = com.bspblueprint.aihelper.web.Web.find(WebQuestion.of(q)!!)
            Log.i("AiHelperTest", "market: $q -> ${f?.text}. From ${f?.from}")
            f?.cards?.forEach { c -> Log.i("AiHelperTest", "market card: ${c.name} ${c.symbol} ${c.price} ${c.change}, ${c.time}, ${c.daily.size} days, ${c.weekly.size} weeks, ${c.facts}, ${c.checks}, ${c.growth}, ${c.years}, ${c.owners}") }
            if (f != null) assertTrue(f.text, Regex("Taken (?:at|on|from)|value of|headlines").containsMatchIn(f.text) && Regex("\\d").containsMatchIn(f.text))
        }
    }

    @Test fun oldModelsCanBeDeleted() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = ctx.applicationContext as Application
        TheModel.inPlace(app)
        val old = Models.OLD.values.map { File(Fetcher(app).dir, it) }
        old.forEach { it.writeBytes(ByteArray(2_000_000)) }
        lateinit var hub: Hub
        inst.runOnMainSync { hub = Hub(app) }
        fun until(done: () -> Boolean) { val b = SystemClock.elapsedRealtime(); while (!done()) { assertTrue(SystemClock.elapsedRealtime() - b < 120_000); Thread.sleep(20) } }
        until { hub.oldModelBytes == old.size * 2_000_000L }
        inst.runOnMainSync { hub.deleteOldModels() }
        until { hub.oldModelBytes == 0L }
        assertTrue(old.none { it.exists() })
        until { hub.model == ModelState.Ready }
        assertTrue("the model in use stays", File(Fetcher(app).dir, Models.GEMMA.file).exists())
    }

    /** Asked or begun in the moment the app opens, while the last chat is still being read: nothing gets mixed, nothing gets lost. */
    @Test fun anEarlyQuestionKeepsTheChatsApart() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = ctx.applicationContext as Application
        val chats = Chats(app.filesDir)
        Store(app).speak = false
        repeat(15) { n ->
            val id = chats.newId()
            chats.save(id, listOf(Msg("user", "old question"), Msg("assistant", "old answer")))
            Store(app).currentChat = id
            val fresh = n % 2 == 0
            lateinit var hub: Hub
            inst.runOnMainSync { hub = Hub(app); if (fresh) hub.newChat(); hub.send("What is the time now?") }
            val b = SystemClock.elapsedRealtime()
            while (hub.messages.lastOrNull()?.text?.startsWith("It is") != true) { assertTrue(SystemClock.elapsedRealtime() - b < 60_000); Thread.sleep(5) }
            Thread.sleep(150)
            var texts = emptyList<String>(); inst.runOnMainSync { texts = hub.messages.map { it.text } }
            assertEquals("$n: $texts", if (fresh) 2 else 4, texts.size)
            assertEquals("the old chat is as it was", if (fresh) 2 else 4, chats.load(id).size)
            while (hub.model == ModelState.Loading) { assertTrue(SystemClock.elapsedRealtime() - b < 120_000); Thread.sleep(20) }
            chats.delete(id)
        }
        Models.all.forEach { Llm.unload(it.slot) }
        Store(app).currentChat = null
    }

    /** The app as it is used every day, with the numbers for the pull request. The screen's own thread is watched all the time. */
    @Test fun dailyUse() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = ctx.applicationContext as Application
        TheModel.inPlace(app)
        Store(app).apply { speak = false; currentChat = null; useWeb = false }
        File(app.cacheDir, "read").deleteRecursively()
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        var longest = 0L; var last = 0L; watching = true
        val beat = object : Runnable { override fun run() { val n = SystemClock.uptimeMillis(); if (last > 0) longest = maxOf(longest, n - last); last = n; if (watching) main.postDelayed(this, 10) } }
        fun until(what: String, done: () -> Boolean): Long { val b = SystemClock.elapsedRealtime(); while (!done()) { if (SystemClock.elapsedRealtime() - b >= 300_000) watching = false; assertTrue("$what took too long", SystemClock.elapsedRealtime() - b < 300_000); Thread.sleep(5) }; return SystemClock.elapsedRealtime() - b }
        lateinit var hub: Hub
        val loads = (1..2).map { n ->
            if (n == 2) Models.all.forEach { Llm.unload(it.slot) }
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
        Log.i("AiHelperTest", "daily: both models loaded in ${loads[0]} ms the first time, ${loads[1]} ms after that; longest pause of the screen ${longest} ms; the app uses ${hub.memoryUsed!! / 1_000_000} MB, the phone has ${hub.phone.memory().availMem / 1_000_000} MB free")
        assertTrue("the screen stood still for $longest ms", longest < 700)
        for ((q, must) in listOf(
            "Correct my English: I am having two brothers." to "have two", "Make this professional: send me the file fast." to "file",
            "Which Linux command lists the I2C buses?" to "i2c", "Write a shell loop that renames all .txt files to .md." to "mv",
            "What is the difference between insmod and modprobe?" to "modprobe",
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
            assertTrue("words should show as they are written: $steps", steps > 1)
            assertEquals(q, if (q.startsWith("Correct")) Models.LFM.short else Models.GEMMA.short, a.model)
        }
        // the button under an answer of the small model
        inst.runOnMainSync { hub.newChat(); hub.send("Correct this: she go to office daily") }
        until("the small answer") { hub.messages.size == 2 && !hub.busy }
        assertEquals(Models.LFM.short, hub.messages.last().model)
        inst.runOnMainSync { hub.askBig() }
        until("the big answer") { hub.messages.size == 3 && !hub.busy && hub.messages.last().text.isNotEmpty() }
        Log.i("AiHelperTest", "daily: asked again: '${hub.messages[1].text}' and then ${hub.messages.last().model}: '${hub.messages.last().text.replace("\n", " / ")}' ${hub.messages.last().stats}")
        assertEquals(Models.GEMMA.short, hub.messages.last().model)
        inst.runOnMainSync { hub.send("And what is the past tense of it?") }
        until("a follow-up") { hub.messages.size == 5 && !hub.busy }
        assertEquals("a question about the last answer isn't for the small model", Models.GEMMA.short, hub.messages.last().model)
        Log.i("AiHelperTest", "daily: follow-up: ${hub.messages.last().text.replace("\n", " / ")} ${hub.messages.last().stats}")
        watching = false
        Store(app).useWeb = true
        assertTrue("the screen stood still for $longest ms", longest < 700)
        Log.i("AiHelperTest", "daily: longest pause of the screen in all $longest ms")
    }
}

/** Puts the models that this test phone has where the app looks for them. They are big, so they stay there for all tests. */
object TheModel {
    fun inPlace(app: Application, models: List<com.bspblueprint.aihelper.llm.ModelChoice> = listOf(Models.LFM, Models.GEMMA)) = models.forEach { m ->
        val to = File(Fetcher(app).dir, m.file); val from = File(app.filesDir, "models/${m.file}")
        if (from.isFile && to.length() != from.length()) from.copyTo(to, overwrite = true)
    }
}
