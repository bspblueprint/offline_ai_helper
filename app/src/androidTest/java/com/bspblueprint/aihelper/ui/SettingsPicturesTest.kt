package com.bspblueprint.aihelper.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.AiApp
import com.bspblueprint.aihelper.voice.TamilVoice
import com.bspblueprint.aihelper.voice.TamilVoices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Draws every page of Settings as wide as a Realme X, and keeps pictures of them, which the workflow uploads. */
@RunWith(AndroidJUnit4::class)
class SettingsPicturesTest {
    @get:Rule val screen = createComposeRule()

    /** The test phone may have no Tamil voices, so these are made up, with the names of Google's. */
    @Test fun tamilVoicesCanBeReadAndPicked() {
        val voices = TamilVoices.sorted(listOf("tag-local", "tac-network", "tac-local", "tad-local").map { TamilVoice("ta-in-x-$it", TamilVoices.sexByName("ta-in-x-$it"), 400, "network" in it, it != "tad-local") })
        var picked by mutableStateOf(TamilVoices.inUse(voices, null)?.name); var played = ""; var got = 0
        var text by mutableStateOf(1f)
        screen.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = text)) {
                AppTheme("light") { Surface(color = MaterialTheme.colorScheme.background) { Box(Modifier.width(360.dp).testTag("card")) { TamilVoiceCard(voices, picked, { picked = it.name }, { played = it.name }, { got++ }) } } }
            }
        }
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "pictures").apply { mkdirs() }
        for (t in listOf(1f, 1.5f)) {
            text = t; screen.waitForIdle()
            File(dir, "tamil-voices-$t.png").outputStream().use { screen.onNodeWithTag("card").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // large text: each name stays on one or two lines, next to its button
        for (n in listOf("Female voice", "Male voice 1", "Male voice 2")) screen.onAllNodesWithText(n, useUnmergedTree = true)[0].getUnclippedBoundsInRoot().let { b -> assertTrue("$n: $b", b.height < 54.dp && b.right <= 300.dp) }
        text = 1f; screen.waitForIdle()
        screen.runOnIdle { assertEquals("ta-in-x-tac-local", picked) }
        screen.onNodeWithContentDescription("Play Male voice 2").performClick()
        screen.runOnIdle { assertEquals("ta-in-x-tag-local", played); assertEquals("playing doesn't pick", "ta-in-x-tac-local", picked) }
        screen.onNodeWithText("Male voice 2").performClick()
        screen.runOnIdle { assertEquals("ta-in-x-tag-local", picked) }
        screen.onNodeWithText("Male voice 1").performClick()
        screen.runOnIdle { assertEquals("one that isn't downloaded can't be picked", "ta-in-x-tag-local", picked) }
        screen.onNodeWithText("Get it").performClick(); screen.runOnIdle { assertEquals(1, got) }
    }

    @Test fun everyPageOpensAndCanBeRead() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val hub = (app as AiApp).hub
        val dir = File(app.filesDir, "pictures").apply { mkdirs() }
        var part by mutableStateOf<SettingsPart?>(null)
        var look by mutableStateOf("light")
        var text by mutableStateOf(1f)
        screen.setContent {
            // the test phone is 393 dp wide; 360 by 780 is a Realme X
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = text)) {
                AppTheme(look) { Surface(color = MaterialTheme.colorScheme.background) { Box(Modifier.size(360.dp, 700.dp).testTag("page")) { SettingsScreen(hub, part) { part = it } } } }
            }
        }
        fun picture(name: String) {
            screen.waitForIdle()
            File(dir, "$name.png").outputStream().use { screen.onNodeWithTag("page").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        for ((l, t) in listOf("light" to 1f, "dark" to 1f, "light" to 1.5f)) {
            look = l; text = t; part = null
            picture("$l-$t-0-list")
            SettingsPart.entries.forEach { p -> part = p; picture("$l-$t-${p.ordinal + 1}-${p.name}") }
        }
        // large text: every row of the list keeps its words whole and inside the screen
        part = null; screen.waitForIdle()
        SettingsPart.entries.filter { it != SettingsPart.Models }.forEach { p ->
            val b = screen.onNodeWithText(p.title, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("${p.title}: $b", b.height < 54.dp && b.right <= 330.dp)
        }
        text = 1f; screen.waitForIdle()
        screen.onNodeWithText("Look").performClick()
        screen.runOnIdle { assertEquals(SettingsPart.Look, part) }
        val before = hub.theme
        screen.onNodeWithText("Dark").performClick()
        screen.runOnIdle { assertEquals("dark", hub.theme); hub.chooseTheme(before) }
    }
}
