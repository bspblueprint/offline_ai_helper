package com.bspblueprint.aihelper.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.AiApp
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

    @Test fun everyPageOpensAndCanBeRead() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val hub = (app as AiApp).hub
        val dir = File(app.filesDir, "pictures").apply { deleteRecursively(); mkdirs() }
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
