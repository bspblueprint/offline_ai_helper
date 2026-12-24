package com.bspblueprint.aihelper.ui

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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

    /** A narrow screen with large text: each choice under Look stays on one line, inside the screen. */
    @Test fun lookChoicesStayReadableWithLargeText() {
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

    /** A voice in Settings with the largest text: its name and its button both keep whole words. */
    @Test fun voiceRowStaysReadableWithTheLargestText() {
        var scale by mutableStateOf(1f)
        screen.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = scale)) {
                MaterialTheme { Box(Modifier.width(332.dp)) { ChoiceRow("Kristin", "US, a woman's voice", false, true, {}) { OutlinedButton({}) { Text("Get (67 MB)") } } } }
            }
        }
        fun at(s: String) = screen.onNodeWithText(s, useUnmergedTree = true).getUnclippedBoundsInRoot()
        for (s in listOf(1f, 1.3f, 2f)) {
            scale = s
            screen.waitForIdle()
            val name = at("Kristin"); val button = at("Get (67 MB)")
            Log.i("AiHelperTest", "voice row at 332 dp, text x$s: name ${name.left},${name.top} to ${name.right},${name.bottom}; button ${button.left},${button.top} to ${button.right},${button.bottom}")
            assertTrue("the name is broken over lines at x$s: $name", name.height < 36.dp * s)
            assertTrue("the button's text is broken over lines at x$s: $button", button.height < 32.dp * s)
            assertTrue("the button runs off the screen at x$s: $button", button.right <= 332.dp)
            assertTrue("the button should be beside the name only with normal text (x$s)", (button.left > name.right && button.top < name.bottom + 20.dp && s == 1f) || button.top >= name.bottom)
        }
    }
}
