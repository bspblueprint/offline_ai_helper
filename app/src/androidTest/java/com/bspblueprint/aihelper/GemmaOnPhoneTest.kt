package com.bspblueprint.aihelper

import android.app.Application
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.ChatResult
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Models
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile

/** The model that answers most questions, and measuring the speed. */
@RunWith(AndroidJUnit4::class)
class GemmaOnPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application
    private val given = File(app.filesDir, "models/${Models.GEMMA.file}")
    private val place = File(Fetcher(app).dir, Models.GEMMA.file)

    private fun log(s: String) { Log.i("AiHelperTest", s) }
    private fun until(what: String, seconds: Int = 300, done: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + seconds * 1000L
        while (!done()) { assertTrue("$what took too long", SystemClock.elapsedRealtime() < end); Thread.sleep(20) }
    }
    private fun hub(): Hub { lateinit var h: Hub; inst.runOnMainSync { h = Hub(app) }; until("loading") { h.model != ModelState.Loading }; return h }
    private fun ask(h: Hub, q: String): Msg { val n = h.messages.size; inst.runOnMainSync { h.send(q) }; until(q) { h.messages.size == n + 2 && !h.busy }; Thread.sleep(100); return h.messages.last() }

    @After fun asBefore() {
        Models.all.forEach { Llm.unload(it.slot) }
        if (place.length() != given.length()) place.delete()
        Models.OLD.values.forEach { o -> listOf("", ".split", ".split.parts").forEach { File(Fetcher(app).dir, o + it).delete() } }
        Store(app).apply { bigModel = null; loadsCutShort = 0; currentChat = null; useWeb = true; Models.big.forEach { setMeasured(it.id, null) } }
    }

    /** Gemma's own marks for a chat, the follow-up that is not read twice, and going back in a chat. */
    @Test fun gemmaAnswersAndRemembers() {
        Llm.init(app.applicationInfo.nativeLibraryDir)
        val slot = Models.GEMMA.slot
        val t = SystemClock.elapsedRealtime()
        assertEquals(0, Llm.load(slot, given.path, 2048, 4, noThink = false))
        assertEquals(0, Llm.warm(slot, Prompt.SYSTEM))
        log("gemma: loaded in ${SystemClock.elapsedRealtime() - t} ms, the app uses ${Debug.getPss() / 1000} MB")
        fun ask(chat: List<Pair<String, String>>, max: Int = 60): Pair<String, ChatResult> {
            val sb = StringBuilder(); val r = Llm.chat(slot, chat, max, 0f) { sb.append(it); true }
            log("gemma: '${chat.last().second}' -> ${sb.toString().replace("\n", " / ")} ($r)")
            listOf("<|", "|>", "<turn", "<channel").forEach { assertFalse(sb.toString(), it in sb) }
            return sb.toString() to r
        }
        val start = listOf("system" to Prompt.SYSTEM, "user" to "What is the capital of France? One word.")
        val a = ask(start)
        assertTrue(a.first, "Paris" in a.first); assertEquals("it stops by itself", ChatResult.DONE, a.second.code); assertTrue(a.second.newTokens < 20)
        assertTrue("the instructions are read already: ${a.second}", a.second.reused > 20)
        val b = ask(start + ("assistant" to a.first) + ("user" to "And of Japan? One word."))
        assertTrue(b.first, "Tokyo" in b.first)
        assertTrue("reads only what is new: ${b.second}", b.second.reused >= a.second.promptTokens)
        val c = ask(listOf("system" to Prompt.SYSTEM, "user" to "Correct this sentence: She have two car."))
        assertTrue(c.first, "has two cars" in c.first)
    }

    /** Someone who updates has only Qwen3.5, which no longer answers: the app offers Gemma, and leaves the old file to its owner. */
    @Test fun someoneWithOnlyQwenIsLedToGemma() {
        TheModel.inPlace(app, listOf(Models.LFM)); place.delete()
        val dir = Fetcher(app).dir
        val qwen = File(dir, Models.OLD.getValue("qwen3.5-2b")).apply { writeBytes(ByteArray(3_000_000)) }
        // a download of it that had been begun isn't gone on with
        val begun = File(dir, Models.OLD.getValue("qwen3.5-2b-before") + ".split").apply { writeBytes(ByteArray(1000)); File("$path.parts").writeText("1 1000 -\n0 10 999") }
        Store(app).apply { speak = false; currentChat = null; useWeb = false; bigModel = "qwen3.5-2b" }
        val h = hub()
        assertEquals(ModelState.Missing, h.model); assertEquals(Models.GEMMA, h.big); assertEquals(setOf(Models.LFM.id), h.haveModels)
        until("looking for old models") { h.oldQwen }
        assertTrue("${h.oldModelBytes}", h.oldModelBytes > 3_000_000); assertTrue(h.downloads.isEmpty())
        assertTrue(ask(h, "What is a mutex?").text, "I need the model for that" in h.messages.last().text)
        assertTrue("the time works without it", ask(h, "What is the time now?").text.startsWith("It is"))
        assertTrue("nobody asked for it to go", qwen.isFile)
        // Gemma has come
        TheModel.inPlace(app)
        val then = hub()
        assertEquals(ModelState.Ready, then.model); assertNull(then.pickProblem)
        log("gemma: both loaded in ${then.loadedInMs} ms, the app uses ${then.memoryUsed!! / 1_000_000} MB")
        val m = ask(then, "What is the difference between a mutex and a spinlock?")
        log("gemma: ${m.stats}: ${m.text.replace("\n", " / ")}"); assertEquals(Models.GEMMA.short, m.model); assertTrue(m.text, "spin" in m.text.lowercase())
        assertEquals("short corrections stay with the small one", Models.LFM.short, ask(then, "Correct my English: I am having two brothers.").model)
        assertTrue(qwen.isFile)
        until("looking again") { then.oldQwen }
        inst.runOnMainSync { then.deleteOldModels() }
        until("deleting") { then.oldModelBytes == 0L }
        assertFalse(qwen.exists() || begun.exists() || then.oldQwen); assertTrue(place.isFile)
    }

    /** A model that can't be loaded: the app says why, and doesn't try for ever when Android ends it each time. */
    @Test fun aModelThatDoesNotFitSaysSo() {
        TheModel.inPlace(app)
        Store(app).apply { speak = false; currentChat = null; useWeb = false; loadsCutShort = 2 }
        val h = hub()
        assertTrue("${h.model}", (h.model as? ModelState.Problem)?.message?.contains("memory was too full") == true)
        assertEquals(0, Store(app).loadsCutShort)
        inst.runOnMainSync { h.tryAgain() }
        until("the second try") { h.model != ModelState.Loading }
        assertEquals(ModelState.Ready, h.model); assertEquals(0, Store(app).loadsCutShort)
        Models.all.forEach { Llm.unload(it.slot) }
        place.writeBytes(ByteArray(2_000_000).also { "GGUF".toByteArray().copyInto(it) })
        assertTrue(hub().model is ModelState.Problem)
        assertEquals(0, Store(app).loadsCutShort)
    }

    @Test fun measuresTheSpeedAndAQuestionGoesFirst() {
        TheModel.inPlace(app)
        Store(app).apply { speak = false; currentChat = null; useWeb = false }
        val h = hub()
        val first = ask(h, "What is the capital of France? One word.")
        Thread.sleep(300)
        inst.runOnMainSync { h.measureSpeed() }
        assertNotNull(h.measuring)
        until("measuring", 600) { h.measuring == null }
        val m = h.measured!!
        log("speed: teams ${h.cores.teams}; $m")
        assertTrue("$m", m.now.write >= m.before.write && m.now.read >= m.before.read && m.before.write > 0)
        // the chat is still read: only the new question is
        val b = ask(h, "And of Japan? One word.")
        log("speed: after measuring: '${first.text}' '${b.text}' ${b.stats}")
        assertTrue(b.text, "Tokyo" in b.text)
        // asked while it measures
        inst.runOnMainSync { h.measureSpeed() }
        Thread.sleep(1500)
        val t = SystemClock.elapsedRealtime()
        val c = ask(h, "And of Italy? One word.")
        log("speed: asked in the middle: '${c.text}' after ${SystemClock.elapsedRealtime() - t} ms, ${c.stats}")
        assertTrue(c.text, "Rome" in c.text); assertNull(h.measuring)
        assertEquals("what was measured before stays", m, h.measured)
    }
}
