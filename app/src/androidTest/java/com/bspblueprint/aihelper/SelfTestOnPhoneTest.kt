package com.bspblueprint.aihelper

import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.ui.AppTheme
import com.bspblueprint.aihelper.ui.SelfTestScreen
import com.bspblueprint.aihelper.voice.TamilFiles
import com.bspblueprint.aihelper.voice.VoiceFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The whole self-test with the real models, on a phone that has a chat and a note of its own. */
@RunWith(AndroidJUnit4::class)
class SelfTestOnPhoneTest {
    @get:Rule val screen = createComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application

    private fun until(what: String, seconds: Int, done: () -> Boolean) { val end = SystemClock.elapsedRealtime() + seconds * 1000L; while (!done()) { assertTrue("$what took too long", SystemClock.elapsedRealtime() < end); Thread.sleep(50) } }

    @After fun unload() { Models.all.forEach { Llm.unload(it.slot) }; Store(app).currentChat = null }

    @Test fun asksEverythingAndLeavesTheChatsAlone() {
        TheModel.inPlace(app)
        val tamil = File(Fetcher(app).dir, TamilFiles.KEY); File(app.filesDir, "models/${TamilFiles.KEY}").copyRecursively(tamil, overwrite = true)
        VoiceFiles.parakeet.files.keys.forEach { File(app.filesDir, "models/parakeet/$it").copyTo(File(Fetcher(app).dir, "parakeet/$it"), overwrite = true) }
        val chats = Chats(app.filesDir); val id = chats.newId()
        chats.save(id, listOf(Msg("user", "My secret word is Zanzibarium"), Msg("assistant", "I will keep it.")))
        Store(app).apply { speak = false; currentChat = id; useWeb = true; bigModel = null }
        File(app.filesDir, "self-test").deleteRecursively()
        lateinit var h: Hub
        inst.runOnMainSync { h = Hub(app) }
        until("loading", 200) { h.voice == VoiceState.Ready && h.canSelfTest && h.messages.size == 2 && h.tongues != null }
        val before = chats.list().map { it.id to it.updated }

        // stopped in the middle: the chat comes back, and what was answered is kept
        inst.runOnMainSync { h.startSelfTest() }
        assertTrue(h.testing); inst.runOnMainSync { h.send("not now") }
        until("the first answer", 200) { h.selfTest.answers.size == 1 }
        inst.runOnMainSync { h.stopSelfTest() }
        until("stopping", 60) { !h.testing }
        assertEquals(listOf("My secret word is Zanzibarium", "I will keep it."), h.messages.map { it.text })
        assertTrue(h.selfTest.lastReport(), "stopped after 1 of" in h.selfTest.lastReport())

        val began = SystemClock.elapsedRealtime()
        until("ready again", 100) { h.canSelfTest }
        var look by mutableStateOf("light")
        inst.runOnMainSync { h.selfTest.open = true; h.startSelfTest() }
        screen.setContent { AppTheme(look) { Box(Modifier.size(360.dp, 700.dp).testTag("test")) { SelfTestScreen(h) } } }
        fun picture(name: String) { screen.waitForIdle(); File(app.filesDir, "pictures").apply { mkdirs() }.let { File(it, "$name.png") }.outputStream().use { screen.onNodeWithTag("test").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }
        until("five answers", 600) { h.selfTest.answers.size >= 5 }
        picture("self-test-running")
        until("the self-test", 2700) { !h.testing }
        val report = h.selfTest.lastReport()
        report.lines().forEach { Log.i("AiHelperTest", "self-test| $it"); Thread.sleep(4) }
        Log.i("AiHelperTest", "self-test: ${h.selfTest.answers.size} questions in ${(SystemClock.elapsedRealtime() - began) / 1000} s")
        for (l in listOf("light", "dark")) { look = l; picture("self-test-done-$l") }
        screen.onNodeWithText("Share").assertIsDisplayed()

        val all = h.selfTest.answers.toList()
        assertEquals(SelfTest.QUESTIONS.size, all.size); assertEquals("", h.selfTest.problem)
        fun answer(ask: String) = all.first { it.first.ask == ask }.let { (q, a) -> a.also { assertTrue("$ask: $a", SelfTest.right(q, a) || a.error.isNotEmpty()) } }
        assertEquals("nothing is looked up about the story", "", answer("What is the name of the company?").web)
        assertTrue(answer("What percent of the boards failed?").text.startsWith("6%. That is 12 ÷ 200"))
        assertTrue(answer("What is 15% of 3,400?").text.startsWith("510."))
        // YouTube isn't on every test phone; Settings is
        assertEquals("Opening Settings.", all.first { it.first.ask == "Open settings" }.second.text)
        all.filter { it.first.group == "English to Tamil" }.forEach { (q, a) -> assertTrue("${q.ask}: ${a.voice}", a.voice.any { s -> s.any { it in '\u0B80'..'\u0BFF' } }) }
        for (must in listOf("App version: ", "Models: LFM2.5 350M and Gemma 4 E2B", "Phone: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}", "Seconds to the first word: ", "Words per second: ", "Sent to the voice:", "Online source: ", "Error: ")) assertTrue(must, must in report)
        // from the command list, whatever else the model says about them
        val listed = all.filter { it.second.commands.isNotEmpty() }
        assertTrue("${listed.size}", listed.size >= 23); assertTrue("From the command list: i2cdetect -l" in report)
        val garbled = listed.filter { (q, a) -> !SelfTest.right(q, a) }.map { it.first.ask }
        Log.i("AiHelperTest", "self-test: command questions to look at: $garbled"); assertTrue("$garbled", garbled.size <= 3)
        // the English voice says it, and the app hears it as English
        all.first { it.first.group == "Hearing English" }.second.let { assertEquals("", it.skipped); assertTrue(it.text, "kernel module" in it.text.lowercase()) }
        // no chats in the report, no report in the chats
        assertFalse("Zanzibarium" in report)
        assertEquals(listOf("My secret word is Zanzibarium", "I will keep it."), h.messages.map { it.text })
        assertEquals(before, chats.list().map { it.id to it.updated })
        assertEquals("Thunai is still at the front", false, h.speaking)

        // what another app gets when the report is shared with it: this file, under its name
        val file = File(app.filesDir, "self-test/${SelfTest.NAME}")
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.reports", file)
        assertEquals(report, app.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })
        assertEquals("text/plain", app.contentResolver.getType(uri))
        assertTrue("nothing else can be shared", runCatching { FileProvider.getUriForFile(app, "${app.packageName}.reports", File(app.filesDir, "chats/$id.json")) }.isFailure)
        chats.delete(id)
    }
}
