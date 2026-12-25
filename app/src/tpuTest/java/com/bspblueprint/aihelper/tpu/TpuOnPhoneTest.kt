package com.bspblueprint.aihelper.tpu

import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.Fetcher
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.ui.AppTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.DeflaterOutputStream

/** Everything around the TPU, on a phone that has none: the TPU's program repeats the question instead of answering it. Only a Pixel 9 can show the rest. */
@RunWith(AndroidJUnit4::class)
class TpuOnPhoneTest {
    @get:Rule val screen = createComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application
    private val model = File(Fetcher(app).dir, TpuTest.GEMMA3.file)
    private fun log(s: String) { Log.i("AiHelperTest", s) }

    /** A file in the form of the real one, with a small tokenizer of the same kind and nothing else in it. */
    @Before fun aModel() {
        val special = listOf("<pad>", "<eos>", "<bos>", "<unk>", "<start_of_turn>", "<end_of_turn>", "\n")
        val vocab = special + (0..255).map { "<0x%02X>".format(it) } + ('!'..'~').map { "$it" } + listOf("▁", "th", "the", "த")
        val j = JSONObject().put("added_tokens", JSONArray(special.mapIndexed { i, s -> JSONObject().put("id", i).put("content", s) }))
            .put("model", JSONObject().put("type", "BPE").put("unk_token", "<unk>").put("byte_fallback", true).put("vocab", JSONObject().apply { vocab.forEachIndexed { i, s -> put(s, i) } }).put("merges", JSONArray(listOf("t h", "th e"))))
        val text = j.toString().toByteArray(); val packed = ByteArrayOutputStream().also { o -> DeflaterOutputStream(o).use { it.write(text) } }.toByteArray()
        model.outputStream().use { it.write("LITERTLM".toByteArray()); it.write(ByteArray(0x4000 - 8)); it.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(text.size.toLong()).array()); it.write(packed); it.write(ByteArray(0x8000)) }
        Engine.tokenizer(app).delete()
        app.getSharedPreferences("tpu", 0).edit().clear().commit()
    }
    @After fun gone() { model.delete(); Engine.tokenizer(app).delete(); app.getSharedPreferences("tpu", 0).edit().clear().commit() }

    private suspend fun talks(open: suspend () -> Engine) {
        val e = open(); log("tpu test: loaded in ${e.loadSeconds} s, ${e.facts}")
        try {
            assertTrue(e.pid > 0); e.start("Be brief.")
            val parts = mutableListOf<String>()
            val r = e.ask("the reg 0xFE01 தமிழ் 😀 ok", 200) { parts += it }
            log("tpu test: $r in ${parts.size} parts")
            assertEquals("words, numbers and Tamil come back whole", "the reg 0xFE01 தமிழ் 😀 ok", r.text)
            assertTrue(parts.size > 5 && parts.none { '\uFFFD' in it }); assertTrue(r.first > 0 && r.writing > 0 && r.writeTokens > 0 && r.readTokens > 0)
            assertEquals("the next question begins afresh", "again", e.ask("again", 200).text)
            assertTrue("no longer than asked", e.ask("word ".repeat(100), 10).let { it.cut && it.text.length < 40 })
            val slow = e.ask("word ".repeat(200), 2000) { if (it.length > 20) e.stop() }
            assertTrue("it stops when told", slow.text.length < 900)
            try { e.ask("x".repeat(5000), 10); fail("too long") } catch (x: EngineProblem) { assertTrue(x.message!!, "Too long" in x.message!!) }
            assertEquals("and goes on after that", "still here", e.ask("still here", 50).text)
        } finally { e.close() }
    }

    @Test fun aProgramOfItsOwnAnswers() = runBlocking { talks { Engine.tpuProgram(app, model, "yes") } }
    @Test fun theSameInsideTheAppAnswers() = runBlocking { talks { Engine.tpuInside(app, model, "yes") } }

    /** Without a TPU both ways say why, with the messages of the phone. */
    @Test fun aPhoneWithoutATpuSaysSo() = runBlocking {
        for (open in listOf<suspend () -> Engine>({ Engine.tpuProgram(app, model, "open") }, { Engine.tpuInside(app, model, "open") })) try { open().close(); fail("there is no TPU here") } catch (e: EngineProblem) {
            log("tpu test: '${e.message}', details: ${e.details}")
            assertEquals("The TPU didn't start", e.message); assertTrue(e.details, "libedgetpu_litert.so" in e.details)
        }
        try { Engine.tpuProgram(app, model).close(); fail("not a real model") } catch (e: EngineProblem) { assertEquals("The file isn't Gemma 3 1B for a Tensor G4", e.message) }
    }

    /** A crash in the middle comes out as words, and the caller can give up. */
    @Test fun aCrashIsOnlyAMessage() = runBlocking {
        for (open in listOf<suspend () -> Engine>({ Engine.tpuProgram(app, model, "yes") }, { Engine.tpuInside(app, model, "yes") })) {
            val e = open(); e.start("Be brief.")
            try { e.ask("word ".repeat(300), 2000) { android.os.Process.sendSignal(e.pid, 11) }; fail("it was ended") } catch (x: EngineProblem) { log("tpu test: '${x.message}'"); assertTrue(x.message!!, "ended while it was answering" in x.message!!) }
            assertTrue(e.isClosed)
            val again = open(); again.start("Be brief."); val began = SystemClock.elapsedRealtime()
            assertEquals(null, withTimeoutOrNull(500) { again.ask("word ".repeat(300), 2000) })
            assertTrue("giving up doesn't wait for the answer", SystemClock.elapsedRealtime() - began < 5000)
            again.close()
        }
    }

    private fun until(what: String, seconds: Int, done: () -> Boolean) { val end = SystemClock.elapsedRealtime() + seconds * 1000L; while (!done()) { assertTrue("$what took too long", SystemClock.elapsedRealtime() < end); Thread.sleep(100) } }
    private fun picture(name: String) {
        screen.waitForIdle(); val dir = File(app.filesDir, "pictures").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { screen.onNodeWithTag("phone").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The whole test as someone sees it: start, compare with the real Gemma 4, ask, and what happens when the TPU is gone. */
    @Test fun theWholeTest() {
        lateinit var t: TpuTest
        inst.runOnMainSync { t = TpuTest(app).apply { pretend = "yes"; questions = listOf(1, 4, Side.LONG); rest = {} } }
        screen.setContent { CompositionLocalProvider(LocalDensity provides Density(2f, 1f)) { AppTheme("light") { Surface(Modifier.requiredSize(412.dp, 1500.dp).testTag("phone"), color = MaterialTheme.colorScheme.background) { TpuScreen(t) {} } } } }
        picture("light-tpu-1-begin")
        inst.runOnMainSync { t.begin() }; until("starting", 60) { t.doing == null }
        assertTrue(t.reportText(), t.started!!.ok); assertEquals(TpuTest.PROGRAM, t.started!!.way); assertTrue(File(app.filesDir, "self-test/Thunai-TPU-test.txt").readText().contains("TPU STARTED: yes"))
        inst.runOnMainSync { t.ask("hello board") }; until("asking", 30) { t.doing == null }
        assertEquals("hello board", t.own); assertTrue(t.ownBy, "the TPU" in t.ownBy)
        picture("light-tpu-2-started")
        assumeTrue("Gemma 4 is only on one of the test phones", t.have(Models.GEMMA_LITE))
        inst.runOnMainSync { t.compare() }; until("comparing", 900) { t.doing == null }
        log("tpu test report:\n${t.reportText()}".take(3500))
        assertEquals(null, t.problem); val a = t.tpu!!; val b = t.today!!
        assertEquals("", b.problem); assertEquals(3, b.given.size); assertTrue("Gemma 4 knows dmesg, and that 17 + 26 is 43", b.right >= 2); assertTrue(b.load > 0 && b.memory > 0 && b.first > 0)
        assertEquals("", a.problem); assertEquals(3, a.given.size)
        picture("light-tpu-3-compared")
        // kept for the next time the app is opened
        inst.runOnMainSync { assertEquals(b, TpuTest(app).today) }
        // the TPU is gone in the middle: the processor answers
        inst.runOnMainSync { t.pretend = "open"; t.ask("What is the capital of France? One word.") }; until("asking the processor", 300) { t.doing == null }
        log("tpu test: '${t.own}', ${t.ownBy}"); assertTrue(t.own, "Paris" in t.own); assertTrue(t.ownBy, "the processor" in t.ownBy)
    }

    /** What a phone shows on which the TPU doesn't start. */
    @Test fun itSaysWhenTheTpuDoesNotStart() {
        lateinit var t: TpuTest
        inst.runOnMainSync { t = TpuTest(app).apply { pretend = "open"; begin() } }; until("starting", 60) { t.doing == null }
        val s = t.started!!; log("tpu test: $s")
        assertFalse(s.ok); assertNotNull(s.details); assertTrue(s.problem, "As a program of its own" in s.problem && "Inside the app" in s.problem)
        screen.setContent { CompositionLocalProvider(LocalDensity provides Density(2f, 1f)) { AppTheme("dark") { Surface(Modifier.requiredSize(412.dp, 924.dp).testTag("phone"), color = MaterialTheme.colorScheme.background) { TpuScreen(t) {} } } } }
        picture("dark-tpu-no-start")
    }
}
