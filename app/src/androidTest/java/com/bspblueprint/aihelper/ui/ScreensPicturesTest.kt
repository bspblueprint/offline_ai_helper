package com.bspblueprint.aihelper.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.test.performScrollTo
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
import com.bspblueprint.aihelper.web.Prices
import com.bspblueprint.aihelper.web.StockCard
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

    /** Made up prices, ITC's numbers of December 2026. */
    private val itc: StockCard = run {
        fun prices(n: Int, step: Int) = Prices(IntArray(n) { 20811 - (n - 1 - it) * step }, DoubleArray(n) { 296.5 + 90 * kotlin.math.sin((n - 1 - it) / 45.0) + 6 * kotlin.math.sin(it / 3.0) - 6 * kotlin.math.sin((n - 1) / 3.0) })
        StockCard(
            "ITC", "ITC", "₹296.50", "▼ 2.44%", false, "3:30 PM, 24 December",
            listOf("P/E ratio" to "19.7", "Usual P/E, 5 years" to "about 24.4", "Market value" to "₹3.72 lakh crore", "P/B ratio" to "5.20", "Return on equity" to "29.3%", "Return on capital" to "38.9%", "Dividend yield" to "4.89%", "Debt to equity" to "0.02", "52-week high" to "₹405", "52-week low" to "₹253"),
            listOf(true to "Return on equity is 29.3% (good from 15%)", true to "Sales grew 10% a year over 5 years (good from 10%)", false to "The promoters have pledged 12% of their shares"),
            listOf("Sales, 5 years" to "10% a year", "Profit, 5 years" to "10% a year", "Share price, 1 year" to "-27%"), listOf("Mar 2025" to "75,323 | 35,052", "Mar 2026" to "78,868 | 21,018"), listOf("FIIs" to "33.2%", "DIIs" to "49.8%", "Public" to "16.9%"),
            prices(250, 1), prices(260, 7), "Price: Yahoo Finance. Numbers: Screener.in",
        )
    }

    /** The whole card, opened, and the live chat with it: the robot and the End button must stay. */
    @Test fun stockCard() {
        var look by mutableStateOf("light"); var call by mutableStateOf(false)
        screen.setContent {
            CompositionLocalProvider(LocalDensity provides Density(phone.density, text)) {
                AppTheme(look) { key(phone, look, call) { Box(Modifier.requiredSize(phone.size).testTag("phone")) {
                    if (call) CallView(Hub.CallPhase.Speaking, "What is ITC current price?", "ITC is at ₹296.50, down 2.44% from the last close. Taken at 3:30 PM, 24 December.", { 0f }, {}, {}, Moves.face(Mood.Speaking, 180)) { StockCards(listOf(itc)) }
                    else Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Box(Modifier.padding(12.dp)) { StockView(itc, open = true) } }
                } } }
            }
        }
        for ((p, t) in listOf(phones[0] to 1f, phones[1] to 1f, phones[0] to 1.5f)) for (l in listOf("light", "dark")) {
            phone = p; text = t; look = l
            val name = "$l-${p.name}" + if (t > 1f) "-large-text" else ""
            call = false; picture("$name-stock-card")
            call = true; picture("$name-stock-call")
            screen.onNodeWithContentDescription("End live chat", useUnmergedTree = true).assertIsDisplayed()
            screen.onNodeWithContentDescription("Thunai").getUnclippedBoundsInRoot().let { assertTrue("the robot can still be tapped: $name $it", it.width >= 48.dp && it.height >= 48.dp) }
        }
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
            phase = Hub.CallPhase.Thinking; still = Moves.face(Mood.Thinking, 600); picture("$name-call-3-thinking")
            phase = Hub.CallPhase.Speaking; reply = a; still = Moves.face(Mood.Speaking, 180); picture("$name-call-4-speaking")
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
        val stock = listOf(Msg("user", "ITC share price and fundamentals"), Msg("assistant", "ITC is at ₹296.50, down 2.44% from the last close. Taken at 3:30 PM, 24 December. P/E ratio 19.7, market value ₹3.72 lakh crore, return on equity 29.3%.", web = "Yahoo Finance, Screener.in. Sent: “ITC”", cards = listOf(itc)))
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
                messages(stock); picture("$name-chat-6-stock"); screen.onNodeWithText("5Y").performScrollTo().performClick(); picture("$name-chat-7-stock-5-years")
                messages(talk)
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
