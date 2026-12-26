package com.bspblueprint.aihelper

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.voice.Microphone
import com.bspblueprint.aihelper.voice.PhoneVoice
import com.bspblueprint.aihelper.voice.Recording
import com.bspblueprint.aihelper.voice.Sound
import com.bspblueprint.aihelper.voice.VoiceFiles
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
import java.util.concurrent.ConcurrentLinkedQueue

/** The live chat behind another app, in the app as it is used. The workflow runs it by itself, when the models are in place. */
@RunWith(AndroidJUnit4::class)
class BubbleOnPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as AiApp
    private val hub get() = app.hub
    private val auto = inst.uiAutomation
    private val audio = app.getSystemService(AudioManager::class.java)

    private fun log(s: String) { Log.i("AiHelperTest", "bubble: $s") }
    private fun until(what: String, seconds: Int = 20, done: () -> Boolean) { val end = SystemClock.elapsedRealtime() + seconds * 1000L; while (!done()) { assertTrue("$what took too long", SystemClock.elapsedRealtime() < end); Thread.sleep(50) } }
    private fun shell(c: String) = ParcelFileDescriptor.AutoCloseInputStream(auto.executeShellCommand(c)).bufferedReader().readText()
    private fun main(what: () -> Unit) = inst.runOnMainSync(what)
    private fun front() = shell("dumpsys activity activities").lines().firstOrNull { "ResumedActivity" in it }.orEmpty().trim()

    /** A piece of any window on the screen, the bubble's included. */
    private fun find(label: String): AccessibilityNodeInfo? {
        fun AccessibilityNodeInfo.look(): AccessibilityNodeInfo? = if (contentDescription?.toString() == label || text?.toString() == label) this else (0 until childCount).firstNotNullOfOrNull { getChild(it)?.look() }
        return auto.windows.filter { it.type != AccessibilityWindowInfo.TYPE_APPLICATION || label !in BUBBLE }.firstNotNullOfOrNull { it.root?.look() }
    }
    private fun tap(label: String) { until("finding $label") { find(label) != null }; assertTrue(label, generateSequence(find(label)) { it.parent }.first { it.isClickable }.performAction(AccessibilityNodeInfo.ACTION_CLICK)) }

    private fun mayFloat(yes: Boolean) { shell("appops set ${app.packageName} SYSTEM_ALERT_WINDOW ${if (yes) "allow" else "deny"}"); until("the permission") { android.provider.Settings.canDrawOverlays(app) == yes } }
    // not Settings: Android hides what floats over its own settings
    private fun otherApp() { shell("am start -W -a android.intent.action.DIAL"); until("leaving Thunai") { !hub.onScreen } }
    private fun begin() { main { hub.startCall() }; until("the live chat's service") { TalkService.now != null }; assertTrue(hub.callOn) }
    /** Whether the microphone gives this app sound. Null while nothing records. Android counts an app under test as one on the screen, so that
     *  a hidden one gets silence shows only from outside: tools/test-background-mic.sh. */
    private fun hears(): Boolean? = audio.activeRecordingConfigurations.takeIf { it.isNotEmpty() }?.none { it.isClientSilenced }
    private fun picture(name: String) = runCatching { File(app.filesDir, "pictures").apply { mkdirs() }.let { d -> File(d, "$name.png").outputStream().use { auto.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } } }

    /** Arrives as fast as from a microphone, with a faint hiss after its end. */
    private class Tape(private val speech: FloatArray) : Sound {
        private var at = 0; private var t0 = 0L; private val hiss = java.util.Random(1)
        override fun start() { t0 = SystemClock.elapsedRealtime() }
        override fun read(into: ShortArray): Int {
            (t0 + (at + into.size) / 16 - SystemClock.elapsedRealtime()).let { if (it > 0) Thread.sleep(it) }
            for (i in into.indices) into[i] = (((if (at + i < speech.size) speech[at + i] else 0f) + 0.002f * hiss.nextGaussian().toFloat()) * 32767).toInt().coerceIn(-32768, 32767).toShort()
            at += into.size; return into.size
        }
        override fun stop() {}
    }
    private val said = ConcurrentLinkedQueue<FloatArray>()
    private fun recording(words: String): FloatArray {
        lateinit var voice: PhoneVoice; main { voice = PhoneVoice(app) }
        val f = File(app.cacheDir, "bubble.wav")
        return runBlocking { assertTrue(voice.look()); assertNull(voice.toFile(words, f)); Recording.read(f) }
    }

    @Before fun ready() {
        assumeTrue("the app began with its models", hub.model != ModelState.Missing)
        until("the models", 180) { hub.model == ModelState.Ready }
        auto.grantRuntimePermission(app.packageName, Manifest.permission.RECORD_AUDIO)
        auto.serviceInfo = auto.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        val ears = File(Fetcher(app).dir, VoiceFiles.parakeet.key)
        if (!VoiceFiles.parakeet.ready(ears)) File(app.filesDir, "models/parakeet").copyRecursively(ears, overwrite = true)
        main { hub.enableVoice() }; until("speech to text", 60) { hub.voice == VoiceState.Ready }
        Store(app).apply { useWeb = false; threads = 4 }
        shell("am start -W -n ${app.packageName}/${MainActivity::class.java.name}"); until("the app") { hub.onScreen }
        until("a free model", 120) { !hub.busy }
    }

    @After fun asBefore() { main { hub.endCall(); hub.sound = ::Microphone }; shell("appops set ${app.packageName} SYSTEM_ALERT_WINDOW default"); shell("input keyevent HOME") }

    @Test fun hearsBehindAnotherAppAndTheBubbleComesBackAndEnds() {
        mayFloat(true)
        begin()
        until("the microphone") { hears() == true }
        assertNull("no bubble over Thunai itself", find(BACK))
        otherApp()
        until("the bubble") { find(BACK) != null && find(END) != null }
        Thread.sleep(1000); picture("bubble-over-an-app")
        val place = android.graphics.Rect().also { find(BACK)!!.getBoundsInScreen(it) }; val screen = app.resources.displayMetrics
        log("the bubble is at $place of ${screen.widthPixels} x ${screen.heightPixels}, behind ${front()}")
        assertTrue("at the right side: $place", place.right > screen.widthPixels * 0.9 && place.top in screen.heightPixels / 5..screen.heightPixels / 2)
        // pushed to the other side; it goes to the edge by itself
        shell("input swipe ${place.centerX()} ${place.centerY()} ${screen.widthPixels / 3} ${place.centerY() + 300} 600"); Thread.sleep(800)
        find(BACK)!!.getBoundsInScreen(place); log("pushed, it is at $place"); assertTrue("at the left side: $place", place.left < screen.widthPixels * 0.1)
        assertFalse("a push isn't a tap", hub.onScreen)
        tap(BACK)
        until("Thunai at the front") { hub.onScreen }; assertTrue(hub.callOn)
        until("the bubble is gone") { find(BACK) == null }
        otherApp(); tap(END)
        until("the end") { !hub.callOn && TalkService.now == null && find(BACK) == null && hears() == null }
        assertFalse(shell("dumpsys activity services ${app.packageName}").contains("TalkService"))
        assertFalse("ending it doesn't bring Thunai to the front", hub.onScreen)
    }

    /** Asked behind another app, answered aloud there. Then an app is opened by voice from there. */
    @Test fun answersBehindAnotherApp() {
        mayFloat(true)
        val question = recording("What is the capital of France?"); val open = recording("Open settings.")
        main { hub.sound = { Tape(said.poll() ?: FloatArray(100)) } }
        begin()
        shell("input keyevent HOME"); until("leaving Thunai") { !hub.onScreen }
        val home = front(); val n = hub.messages.size
        said += question
        var spoke = false; var aloud = false; val began = SystemClock.elapsedRealtime()
        until("the answer", 240) {
            if (hub.callPhase == Hub.CallPhase.Speaking) { if (!spoke) picture("bubble-speaking"); spoke = true }
            aloud = aloud || audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_ASSISTANT }
            hub.messages.size > n + 1 && !hub.busy && spoke && hub.callPhase == Hub.CallPhase.Listening
        }
        log("'${hub.callHeard}' behind $home -> ${hub.messages.last().text}, ${hub.messages.last().stats}, ${hub.messages.last().voice}, aloud $aloud, ${SystemClock.elapsedRealtime() - began} ms")
        assertFalse(hub.onScreen); assertTrue(hub.messages.last().text, "Paris" in hub.messages.last().text); assertTrue("it was said aloud", aloud)
        log("audio: ${shell("logcat -d -s AudioHardening").lines().filter { "aihelper" in it || "tts" in it }.takeLast(3)}")
        said += open
        until("opening Settings", 60) { "com.android.settings" in front() }
        assertEquals("Opening Settings.", hub.messages.last().text); assertTrue("the chat goes on", hub.callOn)
        shell("input keyevent HOME"); until("the bubble at home") { find(BACK) != null }
    }

    /** Without the permission it goes on with the notification, and the bubble comes once it is allowed. */
    @Test fun withoutTheBubbleItGoesOn() {
        mayFloat(false)
        main { hub.offerBubble(true) }
        begin(); Thread.sleep(1500); picture("bubble-offer"); until("the offer") { find("Allow the bubble") != null }
        otherApp(); Thread.sleep(2500)
        assertNull(find(BACK)); assertTrue(hub.callOn); assertNotNull(TalkService.now); until("the microphone") { hears() == true }
        mayFloat(true); until("the bubble") { find(BACK) != null }
        // End on the notification
        app.startService(Intent(app, TalkService::class.java).setAction("end"))
        until("the end") { !hub.callOn && TalkService.now == null && find(BACK) == null }
    }

    /** It doesn't take the sound of a video for a question. */
    @Test fun waitsWhileAnotherAppPlays() {
        mayFloat(true)
        begin(); otherApp(); until("listening") { hears() == true && !hub.callWaits }
        val size = 44100
        val track = AudioTrack(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build(), AudioFormat.Builder().setSampleRate(44100).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(), size * 2, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE)
        track.write(ShortArray(size) { (300 * Math.sin(it / 20.0)).toInt().toShort() }, 0, size); track.setLoopPoints(0, size - 1, -1); track.play()
        try { until("pausing") { hub.callWaits && hears() == null }; until("its sign") { find("Paused") != null }; picture("bubble-paused") } finally { track.stop(); track.release() }
        until("listening again") { !hub.callWaits && hears() == true }
    }

    private companion object {
        const val BACK = "Thunai's live chat"
        const val END = "End live chat"
        val BUBBLE = setOf(BACK, END, "Paused")
    }
}
