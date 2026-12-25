package com.bspblueprint.aihelper.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.AiApp
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.ModelState
import com.bspblueprint.aihelper.Msg
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Draws the chat and the live chat as large as a Realme X and a Pixel 9a, in the light and in the dark, and keeps pictures of them. */
@RunWith(AndroidJUnit4::class)
class ScreensPicturesTest {
    @get:Rule val screen = createComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val hub get() = (inst.targetContext.applicationContext as AiApp).hub

    /** A phone's screen in dp, and how dense it is drawn so that it fits on the test phone's. */
    private class Phone(val name: String, val size: DpSize, val density: Float)
    private val phones = listOf(Phone("realme", DpSize(360.dp, 780.dp), 2.5f), Phone("pixel", DpSize(412.dp, 924.dp), 2.15f))
    private var phone by mutableStateOf(phones[0])
    private var text by mutableStateOf(1f)

    private fun picture(name: String) {
        screen.waitForIdle()
        val dir = File(inst.targetContext.filesDir, "pictures").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { screen.onNodeWithTag("phone").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun liveChat() {
        var look by mutableStateOf("light"); var phase by mutableStateOf(Hub.CallPhase.Listening); var heard by mutableStateOf(""); var reply by mutableStateOf(""); var still by mutableStateOf(Face())
        screen.setContent {
            CompositionLocalProvider(LocalDensity provides Density(phone.density, text)) {
                AppTheme(look) { Box(Modifier.requiredSize(phone.size).testTag("phone")) { CallView(phase, heard, reply, { 0f }, {}, {}, still) } }
            }
        }
        val q = "How do I list the I2C buses on my board?"; val a = "Run i2cdetect with the option minus l. It lists every I2C bus that Linux knows, with its number and its name."
        for ((p, t) in listOf(phones[0] to 1f, phones[1] to 1f, phones[0] to 1.5f)) for (l in listOf("light", "dark")) {
            phone = p; text = t; look = l
            val name = "$l-${p.name}" + if (t > 1f) "-large-text" else ""
            phase = Hub.CallPhase.Listening; heard = ""; reply = ""; still = Moves.face(Mood.Idle, 0); picture("$name-call-1-idle")
            still = Moves.face(Mood.Attentive, 0, 0.7f); heard = q; picture("$name-call-2-attentive")
            phase = Hub.CallPhase.Thinking; still = Moves.face(Mood.Thinking, 400); picture("$name-call-3-thinking")
            phase = Hub.CallPhase.Speaking; reply = a; still = Moves.face(Mood.Speaking, 110); picture("$name-call-4-speaking")
            screen.onNodeWithContentDescription("End live chat", useUnmergedTree = true).assertIsDisplayed()
            val robot = screen.onNodeWithContentDescription("Thunai").getUnclippedBoundsInRoot()
            assertTrue("the robot keeps its size: $name $robot", robot.width >= 130.dp && robot.height >= 140.dp)
        }
    }

    @Test fun chat() {
        val before = hub.messages.toList(); val theme = hub.theme
        screen.waitUntil(180_000) { hub.model != ModelState.Loading }
        fun messages(m: List<Msg>) = inst.runOnMainSync { hub.messages.clear(); hub.messages.addAll(m) }
        val talk = listOf(
            Msg("user", "Which command lists the I2C buses?"),
            Msg("assistant", "Use **i2cdetect** from i2c-tools:\n```bash\ni2cdetect -l\n```\nThen scan one bus, for example bus 1, with `i2cdetect -y 1`."),
            Msg("user", "Make this professional: send me the file fast."),
            Msg("assistant", "Could you please share the file at your earliest convenience?"),
        )
        var look by mutableStateOf("light")
        try {
            screen.setContent {
                CompositionLocalProvider(LocalDensity provides Density(phone.density, text)) {
                    key(phone, look) { Box(Modifier.requiredSize(phone.size).testTag("phone")) { AppScreen(hub, {}, {}, {}) } }
                }
            }
            for (p in phones) for (l in listOf("light", "dark")) {
                val name = "$l-${p.name}"
                inst.runOnMainSync { hub.chooseTheme(l) }
                phone = p; look = l
                messages(emptyList()); picture("$name-chat-1-welcome")
                listOf("Menu", "New chat", "Speak", "Live voice chat").forEach { d ->
                    val b = screen.onNodeWithContentDescription(d).getUnclippedBoundsInRoot()
                    assertTrue("$d can be tapped: $b", b.width >= 40.dp && b.height >= 40.dp && b.right <= p.size.width)
                }
                messages(talk); picture("$name-chat-2-answer")
                screen.onNodeWithContentDescription("Menu").performClick(); picture("$name-chat-3-menu")
                screen.onNodeWithText("Notes").performClick(); picture("$name-chat-4-notes")
                screen.onNodeWithContentDescription("Back").performClick(); screen.waitForIdle()
                screen.onNodeWithContentDescription("Menu").performClick(); screen.waitForIdle()
                screen.onNodeWithText("All chats").performClick(); picture("$name-chat-5-chats")
                screen.onNodeWithContentDescription("Back").performClick()
            }
        } finally { messages(before); inst.runOnMainSync { hub.chooseTheme(theme) } }
    }
}
