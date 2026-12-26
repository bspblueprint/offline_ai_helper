package com.bspblueprint.aihelper

import android.app.Application
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.ui.AppScreen
import com.bspblueprint.aihelper.voice.VoiceFiles
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Found on a phone: its screen went off and locked in the middle of a live chat. Here the phone's screen is set to go off after 10 seconds. */
@RunWith(AndroidJUnit4::class)
class LiveChatScreenTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application
    private val on get() = app.getSystemService(PowerManager::class.java).isInteractive
    private fun shell(c: String) = ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(c)).bufferedReader().readText().trim()
    private fun until(what: String, seconds: Int, done: () -> Boolean) { val end = SystemClock.elapsedRealtime() + seconds * 1000L; while (!done()) { assertTrue("$what took too long", SystemClock.elapsedRealtime() < end); Thread.sleep(50) } }
    private var time = ""; private var plugged = ""

    @After fun asBefore() {
        if (time.isNotEmpty()) { shell("settings put system screen_off_timeout $time"); shell("settings put global stay_on_while_plugged_in ${plugged.toIntOrNull() ?: 0}") }
        shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard")
        Models.all.forEach { Llm.unload(it.slot) }; Store(app).useWeb = true
    }

    @Test fun theScreenStaysOnDuringALiveChatOnly() {
        TheModel.inPlace(app)
        VoiceFiles.parakeet.files.keys.forEach { File(app.filesDir, "models/parakeet/$it").copyTo(File(Fetcher(app).dir, "parakeet/$it"), overwrite = true) }
        Store(app).apply { speak = false; currentChat = null; useWeb = false; bigModel = null }
        inst.uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.RECORD_AUDIO)
        lateinit var h: Hub
        inst.runOnMainSync { h = Hub(app) }
        until("loading", 200) { h.voice == VoiceState.Ready && h.canSelfTest }
        time = shell("settings get system screen_off_timeout"); plugged = shell("settings get global stay_on_while_plugged_in")
        shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard")
        ActivityScenario.launch(ComponentActivity::class.java).use { activity ->
            try {
                activity.onActivity { it.setContent { AppScreen(h, {}, {}, {}) } }
                inst.runOnMainSync { h.startCall() }
                assertTrue(h.callOn)
                Thread.sleep(3000) // the live chat is drawn
                shell("settings put global stay_on_while_plugged_in 0"); shell("settings put system screen_off_timeout 10000")
                shell("input keyevent KEYCODE_WAKEUP"); until("the screen", 10) { on }
                val began = SystemClock.elapsedRealtime()
                while (SystemClock.elapsedRealtime() - began < 30_000) { assertTrue("the screen went off after ${SystemClock.elapsedRealtime() - began} ms", on); assertTrue(h.callOn); Thread.sleep(500) }
                Log.i("AiHelperTest", "live chat: the screen was still on after 30 s, with a limit of 10 s")
                // End: the phone's own time counts again
                inst.runOnMainSync { h.endCall() }
                val ended = SystemClock.elapsedRealtime()
                until("the screen going off after the live chat", 60) { !on }
                Log.i("AiHelperTest", "live chat: the screen went off ${SystemClock.elapsedRealtime() - ended} ms after its end")
                assertFalse(h.callOn)
            } finally {
                inst.runOnMainSync { h.endCall() }
                shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard")
            }
        }
    }
}
