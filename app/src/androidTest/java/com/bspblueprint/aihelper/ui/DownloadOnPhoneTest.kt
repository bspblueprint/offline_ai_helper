package com.bspblueprint.aihelper.ui

import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.AiApp
import com.bspblueprint.aihelper.Fetcher
import com.bspblueprint.aihelper.ModelState
import com.bspblueprint.aihelper.SplitDownload
import com.bspblueprint.aihelper.llm.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Downloads both models from Hugging Face the way the button does, in parts, and starts them. */
@RunWith(AndroidJUnit4::class)
class DownloadOnPhoneTest {
    @get:Rule val screen = createComposeRule()

    @Test fun bothModelsComeInPartsAndStart() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext.applicationContext as AiApp
        val hub = app.hub
        fun until(what: String, seconds: Int, done: () -> Boolean) {
            val end = SystemClock.elapsedRealtime() + seconds * 1000L
            while (!done()) { assertTrue("$what took too long: ${hub.downloadProblem} ${hub.downloads.values}", SystemClock.elapsedRealtime() < end); Thread.sleep(50) }
        }
        val dir = Fetcher(app).dir
        until("the start", 300) { hub.model != ModelState.Loading }
        inst.runOnMainSync { hub.deleteModels() }
        until("deleting", 30) { Models.all.none { File(dir, it.file).exists() } }

        screen.setContent { AppTheme("light") { Surface(color = MaterialTheme.colorScheme.background) { Column(Modifier.width(360.dp).testTag("download").padding(16.dp), Arrangement.spacedBy(8.dp)) { ModelDownload(hub) } } } }

        // cancelled half-way: nothing stays behind
        inst.runOnMainSync { hub.download() }
        until("the first bytes", 60) { hub.downloads.values.any { it.done > 5_000_000 } }
        inst.runOnMainSync { hub.cancelDownload() }
        until("cleaning up", 30) { dir.listFiles().orEmpty().none { ".split" in it.name } }
        assertTrue(hub.downloads.isEmpty()); assertFalse(hub.splitting)

        val began = SystemClock.elapsedRealtime()
        inst.runOnMainSync { hub.download() }
        val most = mutableMapOf<String, Int>(); var notice = false; var pictured = false; var fastest = 0L
        until("the download", 900) {
            hub.downloads.toMap().forEach { (id, d) -> most[id] = maxOf(most[id] ?: 0, d.parts.count { it.done > 0 && it.done < it.length }) }
            fastest = maxOf(fastest, hub.downloads.values.sumOf { it.speed })
            notice = notice || app.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == 1 }
            if (!pictured && hub.downloads[Models.QWEN.id]?.let { it.percent in 15..80 && it.speed > 0 } == true) {
                pictured = true
                File(app.filesDir, "pictures").apply { mkdirs() }.let { File(it, "download.png") }.outputStream().use { screen.onNodeWithTag("download").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            hub.haveModels.size == Models.all.size || hub.downloadProblem != null
        }
        Log.i("AiHelperTest", "split download: both models in ${SystemClock.elapsedRealtime() - began} ms, most connections at once $most, fastest ${fastest / 1_000_000} MB/s, notice: $notice")
        assertNull(hub.downloadProblem)
        assertTrue("several connections at once: $most", most[Models.LFM.id]!! >= 3 && most[Models.QWEN.id]!! >= 6)
        assertTrue("the notification", notice)
        Models.all.forEach { m ->
            assertEquals("byte for byte the same as in one piece", -1L, java.nio.file.Files.newInputStream(File(dir, m.file).toPath()).buffered(1 shl 20).use { a -> File(app.filesDir, "models/${m.file}").inputStream().buffered(1 shl 20).use { b -> firstDifference(a, b) } })
            assertFalse(SplitDownload.begun(File(dir, m.file + ".split")))
        }
        until("starting the models", 300) { hub.model == ModelState.Ready || hub.model is ModelState.Problem }
        assertEquals(ModelState.Ready, hub.model)
        until("the notification going away", 20) { app.getSystemService(NotificationManager::class.java).activeNotifications.none { it.id == 1 } }
        inst.runOnMainSync { hub.deleteModels() }
        until("deleting", 60) { Models.all.none { File(dir, it.file).exists() } }
    }

    private fun firstDifference(a: java.io.InputStream, b: java.io.InputStream): Long {
        val x = ByteArray(1 shl 20); val y = ByteArray(1 shl 20); var at = 0L
        fun fill(s: java.io.InputStream, to: ByteArray): Int { var n = 0; while (n < to.size) { val r = s.read(to, n, to.size - n); if (r < 0) break; n += r }; return n }
        while (true) {
            val n = fill(a, x); val m = fill(b, y)
            if (n != m || !x.contentEquals(y)) return at
            if (n < x.size) return -1
            at += n
        }
    }
}
