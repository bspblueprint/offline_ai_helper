package com.bspblueprint.aihelper.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.AiApp
import com.bspblueprint.aihelper.ModelState
import com.bspblueprint.aihelper.Msg
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.Store
import com.bspblueprint.aihelper.llm.Hardware
import com.bspblueprint.aihelper.llm.Lite
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.llm.Team
import com.bspblueprint.aihelper.llm.Tensor
import com.bspblueprint.aihelper.llm.Tried
import com.bspblueprint.aihelper.llm.Way
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Draws what only a Pixel 9 shows, at the size of a Pixel 9a. The numbers on the result screen are made up. */
@RunWith(AndroidJUnit4::class)
class PixelPicturesTest {
    @get:Rule val screen = createComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val hub get() = (inst.targetContext.applicationContext as AiApp).hub

    @Before fun newPhone() { assumeTrue(android.os.Build.VERSION.SDK_INT >= 31); Tensor.here = true }
    @After fun back() { Tensor.here = false }

    private fun picture(name: String) {
        screen.waitForIdle()
        val dir = File(inst.targetContext.filesDir, "pictures").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { screen.onNodeWithTag("phone").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun theResultFitsOnOneScreen() {
        val hw = Hardware("97% on cores 4-6, 3% on core 7", "1.4 of 2.6 GHz on cores 4-6, 1.9 of 3.1 GHz on cores 7", "cores 7 held to 2.4 GHz", "41% to 63% of the limit", "4.2 W, asked, 5 of 5 threads raised", "1650 MB used, 120 MB swapped out, 3 waits for storage, 2100 MB free")
        fun qwen(w: Way, words: Double) = Tried(w, 1.2, words, 11.0, words * 1.4, hardware = hw)
        fun gemma(gpu: Boolean, draft: Boolean, words: Double, right: List<Int>) = Tried(Way(Way.LITE, gpu, draft, boost = true), 0.6, words, 99.0, words * 1.3, right = right, asked = 5, hardware = hw, wrong = if (right.size < 5) "FE05F1C0 became 0xFE05F1D0." else "")
        val pinned = Way(Way.LLAMA, team = Team(4, 0xF0)); val all = (0..4).toList()
        val probe = """{"top":"2.0 2.0 2.0 2.0 2.6 2.6 2.6 3.1","alone":"1.9 1.9 1.9 1.9 2.6 2.6 2.6 3.1","fast":"4 5 6 7","together":"1.4 1.4 1.4 1.9","asked":"2.5 2.5 2.5 2.8","memory":"20 GB/s together, 14 alone","allowed":"0-7 (/top-app)","features":"dotprod yes, i8mm yes, SVE2 yes, SME no"}"""
        val tried = listOf(Tried(Way(Way.PROBE), answer = probe), qwen(Way(Way.LLAMA), 1.0), qwen(pinned, 2.0), qwen(pinned.copy(boost = true), 3.0), qwen(Way(Way.LLAMA, team = Team(3, 0x70), boost = true), 2.5), qwen(Way(Way.LLAMA, team = Team(1, 0x80), boost = true), 1.5),
            qwen(pinned.copy(boost = true, build = "libggml-cpu-android_armv8.2_2.so"), 1.4), qwen(pinned.copy(boost = true, build = "libggml-cpu-android_armv9.0_1.so"), 2.8), qwen(Way(Way.LLAMA, boost = true), 2.2),
            gemma(false, false, 4.0, all), gemma(false, true, 4.5, all), gemma(true, false, 6.0, all), gemma(true, true, 9.0, listOf(0, 1, 2, 4)),
            Tried(Way(Way.LITE, true, false, boost = true, build = Way.PHOTO_GPU), 2.0, 1.0, right = listOf(0), asked = 1))
        val r = Report(tried, tried[11].way, null)
        var look by mutableStateOf("light")
        screen.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2.15f, 1f)) {
                AppTheme(look) { Surface(Modifier.requiredSize(412.dp, 924.dp).testTag("phone"), color = MaterialTheme.colorScheme.background) { Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { Result(r, {}, {}) } } }
            }
        }
        for (l in listOf("light", "dark")) { look = l; picture("$l-pixel-speed-result") }
        screen.onNodeWithText("Send as text").assertIsDisplayed()
        val bottom = screen.onNodeWithText("Send as text").getUnclippedBoundsInRoot().bottom
        assertTrue("all of it on one screen: $bottom", bottom <= 924.dp)
        listOf("USED", "1.4 of 2.6 GHz", "FE05F1C0 became").forEach { assertTrue(it, it in r.text()) }
    }

    /** Settings › Models as a Pixel 9 shows it, with the choice between the graphics chip and the processor. */
    @Test fun theChoiceOfTheChipCanBeRead() {
        screen.waitUntil(180_000) { hub.model != ModelState.Loading }
        // the app itself started before this phone took itself for a Pixel
        lateinit var h: Hub; inst.runOnMainSync { h = Hub(inst.targetContext.applicationContext as AiApp) }
        assumeTrue("PixelOnPhoneTest puts the model there", Models.GEMMA_LITE.id in h.haveModels)
        screen.waitUntil(400_000) { h.model != ModelState.Loading }
        var look by mutableStateOf("light")
        try {
            screen.setContent { CompositionLocalProvider(LocalDensity provides Density(2.15f, 1f)) { AppTheme(look) { Surface(Modifier.requiredSize(412.dp, 924.dp).testTag("phone"), color = MaterialTheme.colorScheme.background) { SettingsScreen(h, SettingsPart.Models) {} } } } }
            screen.onNodeWithText("Processor only").performScrollTo(); picture("light-pixel-chip-failed")
            screen.onNodeWithText("Try the graphics chip again").assertIsDisplayed()
            inst.runOnMainSync { h.chooseChip(false) }
            screen.waitUntil(400_000) { h.model != ModelState.Loading }
            for (l in listOf("light", "dark")) { look = l; screen.onNodeWithText("Processor only").performScrollTo(); picture("$l-pixel-chip-choice") }
            screen.onNodeWithText("Graphics chip (fastest)").assertIsDisplayed()
        } finally { Store(inst.targetContext).apply { useChip = true; tried = null }; Lite.unload(); Llm.unload(0) }
    }

    @Test fun aChatWithAPhoto() {
        val h = hub; val before = h.messages.toList(); val theme = h.theme
        screen.waitUntil(180_000) { h.model != ModelState.Loading }
        val f = File(inst.targetContext.cacheDir, "p.png"); val b = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888); Canvas(b).drawColor(Color.rgb(40, 90, 160)); f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val name = h.photos.add(Uri.fromFile(f))!!
        var look by mutableStateOf("light")
        try {
            inst.runOnMainSync { h.leaveComparison(); h.messages.clear(); h.messages.addAll(listOf(Msg("user", "What is in this photo?", photo = name), Msg("assistant", "A plain blue area.", model = "Gemma 4"))); h.addPhoto(Uri.fromFile(f)) }
            screen.setContent { CompositionLocalProvider(LocalDensity provides Density(2.15f, 1f)) { key(look) { Box(Modifier.requiredSize(412.dp, 924.dp).testTag("phone")) { AppScreen(h, {}, {}, {}) } } } }
            screen.waitUntil(10_000) { h.photo != null }
            for (l in listOf("light", "dark")) {
                inst.runOnMainSync { h.chooseTheme(l) }; look = l
                Thread.sleep(800); picture("$l-pixel-photo-chat")
            }
            listOf("Take a photo", "Pick a photo", "Remove the photo").forEach { screen.onNodeWithContentDescription(it).assertIsDisplayed() }
        } finally { inst.runOnMainSync { h.removePhoto(); h.messages.clear(); h.messages.addAll(before); h.chooseTheme(theme) }; h.photos.delete(listOf(name)) }
    }
}
