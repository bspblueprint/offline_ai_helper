package com.bspblueprint.aihelper.ui

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChoicesLayoutTest {
    @get:Rule val screen = createComposeRule()

    /** A narrow screen with large text: each choice stays on one line, inside the screen. */
    @Test fun sideBySideChoicesStayReadableWithLargeText() {
        val labels = listOf("Same as phone", "Light", "Dark")
        screen.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.5f)) {
                MaterialTheme { Box(Modifier.width(320.dp)) { Choices(labels.map { it to it }, "Dark") {} } }
            }
        }
        val bounds = labels.map { it to screen.onNodeWithText(it).getUnclippedBoundsInRoot() }
        Log.i("AiHelperTest", "look choices at 320 dp, large text: " + bounds.joinToString { (label, b) -> "$label ${b.left},${b.top} to ${b.right},${b.bottom}" })
        // one line of this text is about 36 dp high; a label broken into several lines is at least twice that
        bounds.forEach { (label, b) ->
            assertTrue("$label is broken over lines: $b", b.height < 54.dp)
            assertTrue("$label runs off the screen: $b", b.right <= 320.dp)
        }
    }
}
