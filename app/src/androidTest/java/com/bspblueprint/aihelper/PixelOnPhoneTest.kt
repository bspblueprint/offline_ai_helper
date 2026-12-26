package com.bspblueprint.aihelper

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.ChatResult
import com.bspblueprint.aihelper.llm.Lite
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.llm.Tensor
import com.bspblueprint.aihelper.llm.Turn
import com.bspblueprint.aihelper.llm.Way
import com.bspblueprint.aihelper.llm.Ways
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** What a Pixel 9 gets, on a test phone that takes itself for one. It has no graphics chip, so it shows as well that the app goes on when that can't work. */
@RunWith(AndroidJUnit4::class)
class PixelOnPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application
    private val gemma = File(Fetcher(app).dir, Models.GEMMA_LITE.file)

    private fun log(s: String) { Log.i("AiHelperTest", s) }
    private fun until(what: String, seconds: Int = 400, done: () -> Boolean) { val end = SystemClock.elapsedRealtime() + seconds * 1000L; while (!done()) { assertTrue("$what took too long", SystemClock.elapsedRealtime() < end); Thread.sleep(20) } }
    private fun hub(): Hub { lateinit var h: Hub; inst.runOnMainSync { h = Hub(app) }; until("loading") { h.model != ModelState.Loading }; return h }
    private fun ask(h: Hub, q: String): Msg { val n = h.messages.size; inst.runOnMainSync { h.send(q) }; until(q, 600) { h.messages.size == n + 2 && !h.busy }; Thread.sleep(100); return h.messages.last().also { log("pixel: '$q' -> ${it.model}, ${it.stats}: ${it.text.replace("\n", " / ").take(200)}") } }

    /** Gemma's file for llama.cpp, only for as long as a test needs it. */
    private fun withTheOtherForm(test: () -> Unit) {
        val given = File(app.filesDir, "models/${Models.GEMMA.file}"); val place = File(Fetcher(app).dir, Models.GEMMA.file)
        assertTrue(given.renameTo(place) || given.copyTo(place, overwrite = true).isFile)
        try { test() } finally { if (given.isFile) place.delete() else assertTrue(place.renameTo(given) || place.copyTo(given).isFile && place.delete()) }
    }

    @Before fun asAPixel() {
        val given = File(app.filesDir, "models/${Models.GEMMA_LITE.file}")
        if (!gemma.isFile && given.isFile) assertTrue(given.renameTo(gemma) || given.copyTo(gemma).exists() && given.delete())
        assumeTrue("the model for the Pixel is only on one of the test phones", gemma.isFile)
        TheModel.inPlace(app, listOf(Models.LFM))
        Tensor.here = true
        Store(app).apply { speak = false; currentChat = null; useWeb = false; keepReady = false; bigModel = null; tried = null; useChip = true; comparison = 2; wayAtWork = null; wayCutShort = 0; setMeasured(Models.GEMMA.id, null) }
    }

    @After fun asBefore() {
        Lite.unload(); Llm.unload(0); Llm.unload(1)
        Tensor.here = false
        Store(app).apply { currentChat = null; useWeb = true; keepReady = true; tried = null; useChip = true; bigModel = null; wayAtWork = null; wayCutShort = 0 }
    }

    /** The engine itself: it answers, remembers, stops, and starts again. */
    @Test fun gemmaAnswersRemembersAndStops() {
        assertNull(Lite.load(gemma.path, WayTrial.cache(app), Way(Way.LITE, draft = true), 4096))
        val system = Turn("system", Prompt.SYSTEM)
        fun ask(turns: List<Turn>, max: Int = 60, on: (String) -> Boolean = { true }): Pair<String, ChatResult> { val sb = StringBuilder(); val r = Lite.chat(turns, max, 0f) { sb.append(it); on(sb.toString()) }; log("lite: '${turns.last().text}' -> ${sb.toString().replace("\n", " / ")} ($r)"); return sb.toString() to r }
        val one = listOf(system, Turn("user", "What is the capital of France? One word."))
        val (a, r) = ask(one)
        assertEquals(ChatResult.DONE, r.code); assertTrue(a, "Paris" in a); listOf("<|", "|>", "<turn").forEach { assertFalse(a, it in a) }
        val two = one + Turn("assistant", a) + Turn("user", "And of Japan? One word.")
        assertTrue("Tokyo" in ask(two).first)
        val (part, s) = ask(two + Turn("assistant", "Tokyo") + Turn("user", "Tell me a long story about a robot."), 400) { Lite.words(it) < 12 }
        assertEquals(ChatResult.STOPPED, s.code); assertTrue(part.length < 600)
        assertTrue("after a stop, from the start again", "Rome" in ask(two + Turn("assistant", "Tokyo") + Turn("user", "And of Italy? One word.")).first)
        assertEquals(ChatResult.TOO_LONG, ask(listOf(system, Turn("user", "word ".repeat(9000)))).second.code)
    }

    /** Left alone, it answers, and no test begins by itself. The chip, which can't work here, leaves it to the processor. */
    @Test fun itAnswersAtOnceAndTestsNothingByItself() {
        val h = hub()
        assertEquals(ModelState.Ready, h.model); assertEquals(Models.GEMMA_LITE, h.big)
        assertEquals("the chip first, then the processor", listOf(Ways.LITE[0]), h.tried.map { it.way }); assertEquals(Ways.LITE[1], h.way()); assertNotNull(h.chipProblem)
        assertFalse(h.comparing)
        inst.runOnMainSync { h.shown(true) }
        val end = SystemClock.elapsedRealtime() + 25_000
        while (SystemClock.elapsedRealtime() < end) { assertFalse("nothing is tried", h.trying); assertNull("or measured", h.measuring); assertEquals(ModelState.Ready, h.model); Thread.sleep(50) }
        inst.runOnMainSync { h.shown(false) }
        assertTrue("Paris" in ask(h, "What is the capital of France? One word.").text)
        WayTrial.cache(app).walk().filter { it.isFile }.forEach { log("pixel: prepared ${it.name}, ${it.length() / 1_000_000} MB") }
    }

    /** The choice in Settings: it is taken into use at once, and kept. */
    @Test fun theProcessorCanBePicked() {
        val h = hub()
        inst.runOnMainSync { h.chooseChip(false) }
        until("loading") { h.model != ModelState.Loading }
        assertEquals(ModelState.Ready, h.model); assertFalse(h.way().gpu); assertNull("nothing to explain", h.chipProblem); assertFalse(Store(app).useChip)
        assertTrue("Paris" in ask(h, "What is the capital of France? One word.").text)
        // the chip gets a new chance when it is picked again; here it fails again, and that is said
        lateinit var asked: Way; inst.runOnMainSync { h.chooseChip(true); asked = h.way() }
        assertEquals(Ways.LITE[0], asked)
        until("loading") { h.model != ModelState.Loading }
        assertEquals(ModelState.Ready, h.model); assertFalse(h.way().gpu); assertNotNull(h.chipProblem); assertTrue(Store(app).useChip)
        assertTrue("Tokyo" in ask(h, "What is the capital of Japan? One word.").text)
    }

    /** The comparison of the test APK, asked for: every way is tried by itself, and it ends. */
    @Test fun theComparisonTriesEveryWayWhenAskedFor() {
        val h = hub()
        inst.runOnMainSync { h.compareAgain() }
        until("the start", 90) { inst.runOnMainSync { h.tryWays() }; h.trying }
        until("trying", 1500) { !h.trying }
        until("loading") { h.model != ModelState.Loading }
        h.tried.forEach { log("pixel: ${it.toJson()}") }
        val cpu = h.tried.first { it.way == Way(Way.LITE, boost = true) }
        assertEquals("", cpu.problem); assertTrue("numbers right: ${cpu.right} ${cpu.wrong}", cpu.right.size >= 4)
        assertTrue("no graphics chip here", h.tried.filter { it.way.gpu }.let { l -> l.size >= 2 && l.all { it.problem.isNotEmpty() } })
        assertEquals(ModelState.Ready, h.model); assertEquals(2, Store(app).comparison); assertEquals(Models.GEMMA_LITE, h.big); assertFalse(h.way().gpu)
        inst.runOnMainSync { h.leaveComparison() }
        assertTrue("Paris" in ask(h, "What is the capital of France? One word.").text)
    }

    /** It reads a photo, and follow-ups know the photo. */
    @Test fun itReadsAPhoto() {
        val h = hub()
        val f = File(app.cacheDir, "test.png"); val b = Bitmap.createBitmap(3000, 2000, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(Color.WHITE); drawRect(200f, 300f, 2800f, 1700f, Paint().apply { color = Color.rgb(20, 60, 160) }); drawText("GATE 58", 1500f, 1150f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 460f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(h.mayAddPhoto())
        inst.runOnMainSync { h.addPhoto(Uri.fromFile(f)) }
        until("the photo") { h.photo != null }
        val a = ask(h, "What is written on the sign? Reply with the text only.")
        assertTrue(a.text, "58" in a.text); assertEquals(Models.GEMMA_LITE, h.big); assertNull(h.photo)
        val kept = h.messages[h.messages.size - 2].photo; assertNotNull(kept); assertTrue(File(h.photoFile(kept!!)).length() in 1000..600_000)
        val c = ask(h, "Which colour is the sign? One word.")
        assertTrue(c.text, "blue" in c.text.lowercase())
        // the self-test in between asks the model that answers without a photo, and gives this chat back as it was
        until("ready for the self-test") { h.canSelfTest }
        val chat = h.messages.map { it.text to it.photo }
        inst.runOnMainSync { h.startSelfTest() }
        until("the first answer of the self-test") { h.selfTest.answers.isNotEmpty() }
        inst.runOnMainSync { h.stopSelfTest() }
        until("the end of the self-test", 60) { !h.testing }
        assertEquals(Models.GEMMA_LITE.short, h.selfTest.answers.first().second.model); assertTrue(h.selfTest.lastReport(), "LFM2.5 350M and Gemma 4 E2B" in h.selfTest.lastReport())
        assertEquals(chat, h.messages.map { it.text to it.photo })
        val d = ask(h, "Is the sign red or blue? One word.")
        assertTrue(d.text, "blue" in d.text.lowercase()); assertEquals(Models.GEMMA_LITE, h.big)
        // it is still there after the app was closed, and goes with its chat
        val id = h.chatId
        val again = h.chats.load(id); assertEquals(kept, again.first { it.role == "user" }.photo)
        inst.runOnMainSync { h.newChat(); h.deleteChat(id) }
        assertFalse(File(h.photoFile(kept)).exists())
        assertTrue("and without a photo", "pointer" in ask(h, "What is a pointer in C? One sentence.").text.lowercase())
    }

    @Test fun itTranslatesToTamil() {
        Store(app).bigModel = Models.GEMMA_LITE.id
        val h = hub(); assertEquals(Models.GEMMA_LITE, h.big)
        Translations.check(h, ::log)
    }

    /** The self-test with Gemma in Google's engine: the sums come from it too, and Stop ends it in the middle of an answer. */
    @Test fun theSelfTestAsksGemmaAndStops() {
        Store(app).bigModel = Models.GEMMA_LITE.id
        val h = hub()
        assertEquals(Models.GEMMA_LITE, h.big)
        val long = SelfTest.QUESTIONS.indexOfFirst { "insmod" in it.ask }
        until("ready for the self-test") { h.canSelfTest }
        inst.runOnMainSync { h.startSelfTest() }
        until("a long answer", 1500) { !h.testing || h.selfTest.at == long && h.busy && (h.messages.lastOrNull()?.takeIf { it.role == "assistant" }?.text?.length ?: 0) > 20 }
        assertTrue("it is still asking", h.testing)
        val began = SystemClock.elapsedRealtime()
        inst.runOnMainSync { h.stopSelfTest() }
        until("stopping", 30) { !h.testing }
        log("pixel: the self-test stopped after ${SystemClock.elapsedRealtime() - began} ms")
        h.selfTest.lastReport().lines().forEach { log("pixel self-test| $it"); Thread.sleep(4) }
        val all = h.selfTest.answers.toList()
        assertEquals("the answer that was stopped isn't in it", long, all.size); assertTrue("stopped after $long of" in h.selfTest.lastReport())
        assertTrue("LFM2.5 350M and Gemma 4 E2B" in h.selfTest.lastReport())
        fun answer(ask: String) = all.first { it.first.ask == ask }.second
        assertEquals(Models.GEMMA_LITE.short, answer("Who found the fault?").model); assertTrue(answer("Who found the fault?").text, "Ravi" in answer("Who found the fault?").text)
        // Gemma finds the numbers, the code does the sum
        answer("What percent of the boards failed?").let { assertEquals(Models.GEMMA_LITE.short, it.model); assertTrue(it.text, it.text.startsWith("6%. That is ")) }
        assertTrue("nothing of it stays in the chat", h.messages.isEmpty())
        until("ready again") { h.canSelfTest }
        assertTrue("it answers as before", "Paris" in ask(h, "What is the capital of France? One word.").text)
        assertEquals(Models.GEMMA_LITE, h.big)
    }

    /** A way that ends the app twice in an answer gets no third chance, and there is always one that answers. */
    @Test fun aWayThatEndsTheAppIsLeft() {
        val chip = Ways.LITE[0]; val cpu = Ways.LITE[1]
        Store(app).apply { wayAtWork = chip.id; wayCutShort = 1 }
        val h = hub()
        assertEquals("the processor takes over", Models.GEMMA_LITE, h.big); assertEquals(cpu, h.way()); assertEquals(ModelState.Ready, h.model)
        assertTrue(h.chipProblem, "ended twice" in h.chipProblem!!)
        assertTrue("Paris" in ask(h, "What is the capital of France? One word.").text)
        Lite.unload(); Llm.unload(0); Llm.unload(1)
        // it ended the app with a photo: that says nothing about answers without one
        Store(app).apply { tried = null; wayAtWork = chip.copy(build = Way.PHOTO_CPU).id; wayCutShort = 1 }
        lateinit var photo: Hub; lateinit var used: Way; inst.runOnMainSync { photo = Hub(app); used = photo.way() }
        assertEquals(chip, used)
        until("loading") { photo.model != ModelState.Loading }
        assertEquals(ModelState.Ready, photo.model)
        // Google's engine can't load it any more: the app asks for the other form of Gemma, and answers with that
        Lite.unload(); Llm.unload(0); Llm.unload(1)
        val aside = File(gemma.path + ".aside"); assertTrue(gemma.renameTo(aside))
        try {
            gemma.writeBytes("LITERTLM".toByteArray() + ByteArray(2_000_000))
            val third = hub()
            assertEquals(ModelState.Missing, third.model); assertEquals(Models.GEMMA, third.big); assertNotNull(third.pickProblem)
            withTheOtherForm {
                val fourth = hub()
                assertEquals(ModelState.Ready, fourth.model); assertEquals(Models.GEMMA, fourth.big)
                assertTrue("Rome" in ask(fourth, "What is the capital of Italy? One word.").text)
                Llm.unload(1)
            }
        } finally { gemma.delete(); assertTrue(aside.renameTo(gemma)) }
    }

    /** What the test APK does, up to its result. */
    @Test fun theComparisonLooksAtThePhone() = runBlocking {
        val p = WayTrial.run(app, Way(Way.PROBE), gemma)
        log("pixel: ${p.toJson()}")
        assertEquals("", p.problem); assertTrue(p.answer, "together" in p.answer); assertTrue(p.hardware.cores, "%" in p.hardware.cores)
    }

    /** On every other phone nothing of this is there. */
    @Test fun otherPhonesStayAsTheyWere() {
        Tensor.here = false
        assertEquals(listOf(Models.GEMMA), Models.big)
        withTheOtherForm {
        val h = hub()
        assertEquals(Models.GEMMA, h.big); assertEquals(ModelState.Ready, h.model); assertFalse(h.comparing); assertFalse(Lite.loaded)
        inst.runOnMainSync { h.tryWays() }; assertFalse(h.trying)
        assertFalse(Models.GEMMA_LITE.id in h.haveModels); assertFalse("the processor only", h.way().gpu)
        }
    }
}
