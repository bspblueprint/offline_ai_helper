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

/** The model that can be picked in place of Qwen3.5, and measuring the speed. */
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
        place.delete()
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

    @Test fun gemmaCanBePickedAndLeft() {
        TheModel.inPlace(app)
        Store(app).apply { speak = false; currentChat = null; useWeb = false; bigModel = null }
        assertTrue("moved, there isn't room for two", given.renameTo(place) || run { given.copyTo(place, overwrite = true); true })
        try {
            val h = hub()
            assertEquals(Models.QWEN, h.big); assertTrue(Models.GEMMA.id in h.haveModels)
            val withQwen = h.memoryUsed!!
            inst.runOnMainSync { h.pick(Models.GEMMA) }
            until("picking") { h.big == Models.GEMMA && h.model == ModelState.Ready && h.loadedInMs != null }
            Thread.sleep(500)
            until("loading it") { h.model == ModelState.Ready && h.memoryUsed != null }
            assertNull(h.pickProblem)
            log("gemma: picked, both loaded in ${h.loadedInMs} ms, the app uses ${h.memoryUsed!! / 1_000_000} MB (with Qwen ${withQwen / 1_000_000} MB)")
            for ((q, must) in listOf("Make this professional: send me the file fast." to "file", "Which Linux command loads a kernel module?" to "mod", "What is the difference between a mutex and a spinlock?" to "spin")) {
                val m = ask(h, q)
                log("gemma: '$q' ${m.stats}: ${m.text.replace("\n", " / ")}")
                assertEquals(Models.GEMMA.short, m.model); assertTrue(m.text, must in m.text.lowercase())
            }
            assertEquals("short corrections stay with the small one", Models.LFM.short, ask(h, "Correct my English: I am having two brothers.").model)
            // the choice is kept, and can be taken back
            Models.all.forEach { Llm.unload(it.slot) }
            val again = hub()
            assertEquals(Models.GEMMA, again.big); assertEquals(ModelState.Ready, again.model)
            inst.runOnMainSync { again.pick(Models.QWEN) }
            until("back") { again.big == Models.QWEN && again.model == ModelState.Ready }
            assertEquals(Models.QWEN.short, ask(again, "What is a pointer in C? One sentence.").model)
        } finally { if (place.exists() && !given.exists()) place.renameTo(given) || place.copyTo(given, overwrite = true).exists() }
    }

    /** A picked model that can't be loaded must not leave someone without answers, also not when Android ends the app each time. */
    @Test fun aModelThatDoesNotFitGivesWayToQwen() {
        TheModel.inPlace(app)
        Store(app).apply { speak = false; currentChat = null; useWeb = false; bigModel = Models.GEMMA.id }
        place.writeBytes(ByteArray(2_000_000).also { "GGUF".toByteArray().copyInto(it) })
        val h = hub()
        assertEquals(ModelState.Ready, h.model); assertEquals(Models.QWEN, h.big); assertNotNull(h.pickProblem)
        Models.all.forEach { Llm.unload(it.slot) }
        Store(app).apply { bigModel = Models.GEMMA.id; loadsCutShort = 2 }
        val second = hub()
        assertEquals(ModelState.Ready, second.model); assertEquals(Models.QWEN, second.big); assertNotNull(second.pickProblem)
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
