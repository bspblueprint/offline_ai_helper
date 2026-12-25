package com.bspblueprint.aihelper.ui

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.aihelper.BuildConfig
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.llm.GpuResult
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.llm.Tried
import com.bspblueprint.aihelper.llm.Way
import com.bspblueprint.aihelper.llm.Ways
import kotlinx.coroutines.delay
import org.json.JSONObject

/** What was measured, ready for the screen and for sending as text. */
internal class Report(val tried: List<Tried>, val used: Way?, vulkan: GpuResult?) {
    data class Row(val name: String, val first: String, val words: String, val tokens: String, val right: String, val note: String = "", val used: Boolean = false)

    val rows: List<Row> = tried.filter { it.way.engine != Way.PROBE && it.way.build !in PHOTO }.sortedBy { if (it.problem.isEmpty()) it.seconds else Double.MAX_VALUE }.map { t ->
        if (t.problem.isNotEmpty()) Row(t.way.name, "–", "–", "–", "–", t.problem)
        else Row(t.way.name, "%.1f".format(t.first), "%.1f".format(t.words), "%.0f / %.1f".format(t.read, t.write), if (t.asked == 0) "–" else "${t.right.size}/${t.asked}",
            if (t.way.build.isEmpty() && !Ways.right(t, tried)) "Not used: " + t.wrong.ifEmpty { "wrong answers." } else "", t.way == used)
    } + vulkan?.let { v ->
        val way = v.tries.firstOrNull { it.layers > 99 }
        listOf(Row("Gemma 4 with llama.cpp, graphics chip (Vulkan)", "–", "–", way?.speed?.let { "%.0f / %.1f".format(it.read, it.write) } ?: "–", way?.takeIf { it.problem.isEmpty() }?.let { "${(it.same * 100).toInt()}%" } ?: "–", way?.problem?.ifEmpty { null } ?: v.problem))
    }.orEmpty()

    private val today = tried.firstOrNull { it.way.engine == Way.LLAMA && it.way.team.cores == 0L && !it.way.boost && it.way.build.isEmpty() }
    private val asked = tried.firstOrNull { it.way.engine == Way.LLAMA && it.way.boost && it.way.team.cores != 0L && it.way.build.isEmpty() }
    private val probe = tried.firstOrNull { it.way.engine == Way.PROBE }?.let { runCatching { JSONObject(it.answer) }.getOrNull() }

    /** What the phone did, each fact with its name. */
    val why: List<Pair<String, String>> = buildList {
        probe?.let { p ->
            add("Top clocks, GHz" to p.optString("top")); add("Real, one core at a time" to p.optString("alone"))
            add("Real, fast cores (${p.optString("fast")}) together" to p.optString("together") + ", asked for more: " + p.optString("asked"))
            add("Memory" to p.optString("memory")); add("Instructions" to p.optString("features")); add("Cores Android allows" to p.optString("allowed"))
        }
        for ((name, t) in listOf("As today" to today, "Full clock asked" to asked)) t?.hardware?.let { h ->
            add("$name, cores" to h.cores); add("$name, clock" to h.clocks)
            if (h.limit.isNotEmpty()) add("$name, limit" to h.limit)
            add("$name, heat" to h.heat); add("$name, power" to h.power); add("$name, memory" to h.memory)
        }
        tried.lastOrNull { it.way.engine == Way.LITE && it.way.gpu && it.problem.isEmpty() }?.hardware?.let { add("Graphics chip, heat and power" to listOf(it.heat, it.power).filter { x -> x.isNotEmpty() }.joinToString(", ")) }
        tried.filter { it.way.build in PHOTO }.forEach { add((if (it.way.build == Way.PHOTO_GPU) "Photo, graphics chip" else "Photo, processor") to if (it.problem.isNotEmpty()) it.problem else (if (it.right.isNotEmpty()) "read right" else "read wrong: ${it.answer}") + " in %.1f s".format(it.first)) }
    }.filter { it.second.isNotBlank() }

    fun text(): String = buildString {
        appendLine("Thunai ${BuildConfig.VERSION_NAME} speed test, ${Build.MANUFACTURER} ${Build.MODEL}, ${if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else ""}, Android ${Build.VERSION.RELEASE}")
        rows.forEach { r -> appendLine("${if (r.used) "USED " else ""}${r.name}: first word ${r.first} s, ${r.words} words/s, tokens/s read/write ${r.tokens}, right ${r.right}${if (r.note.isEmpty()) "" else ". ${r.note}"}") }
        why.forEach { (a, b) -> appendLine("$a: $b") }
    }.trim()

    private companion object { val PHOTO = setOf(Way.PHOTO_GPU, Way.PHOTO_CPU) }
}

/** The test APK on a Pixel 9: compares every way to answer by itself, and ends on one screen to send. */
@Composable
internal fun ComparisonScreen(hub: Hub) {
    val context = LocalContext.current
    var begun by rememberSaveable { mutableStateOf(hub.store.comparison == 1) }
    var done by remember { mutableStateOf(hub.store.comparison == 2) }
    val needed = listOf(Models.LFM, Models.GEMMA_LITE)
    val here = needed.all { it.id in hub.haveModels }
    // goes on by itself, also after the app was left in the middle
    LaunchedEffect(begun, here) { while (begun && !done) { if (here && !hub.trying) hub.tryWays(full = true); delay(1000); done = hub.store.comparison == 2 } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (done) Result(Report(hub.tried, hub.way(), hub.gpuResult), onShare = { text ->
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send the result"))
            }, onLeave = { hub.leaveComparison() })
            else {
                Text("Speed test", style = MaterialTheme.typography.headlineSmall)
                if (!begun) {
                    Text("Thunai tries every way to answer on this phone, one after the other, and shows one result to send. It takes about 15 minutes after the download.")
                    Text("Before you begin: close your other Thunai, switch battery saver off, and leave the phone on a table with this screen open. The screen stays on by itself.")
                    Button(onClick = { begun = true; hub.store.comparison = 0; hub.download(needed) }) { Text("Begin" + needed.filter { it.id !in hub.haveModels }.sumOf { it.bytes }.let { if (it > 0) " (downloads ${mb(it)})" else "" }) }
                } else if (!here) { Text("Downloading the models."); ModelDownload(hub, needed) }
                else {
                    val now = hub.tryingWay
                    LinearProgressIndicator(progress = { now?.let { (it.step - 1f) / it.of } ?: 0f }, modifier = Modifier.fillMaxWidth())
                    Text(if (now == null) "Getting ready…" else "${now.step} of ${now.of}: ${now.name}", fontWeight = FontWeight.Medium)
                    Text("Please leave the phone alone. Between two tests it cools down for a moment.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Table(Report(hub.tried, null, null).rows)
                }
                TextButton(onClick = { hub.leaveComparison() }) { Text(if (begun) "Stop, and open Thunai" else "Skip, and open Thunai") }
            }
        }
    }
}

@Composable
internal fun Result(r: Report, onShare: (String) -> Unit, onLeave: () -> Unit) {
    Text("Speed test · ${Build.MODEL}", style = MaterialTheme.typography.titleLarge)
    Text(r.used?.let { "Thunai now answers with: ${it.name}" } ?: "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
    Table(r.rows)
    HorizontalDivider()
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            r.why.forEach { (a, b) -> Row { Small(a, Modifier.width(118.dp), MaterialTheme.colorScheme.onSurfaceVariant); Small(b, Modifier.weight(1f)) } }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onShare(r.text()) }) { Text("Send as text") }
        TextButton(onClick = onLeave) { Text("Open Thunai") }
    }
}

@Composable
private fun Small(text: String, modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface, bold: Boolean = false, end: Boolean = false) =
    Text(text, modifier, color = color, fontSize = 10.5.sp, lineHeight = 13.sp, fontWeight = if (bold) FontWeight.SemiBold else null, textAlign = if (end) TextAlign.End else null)

@Composable
private fun Table(rows: List<Report.Row>) {
    if (rows.isEmpty()) return
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable fun line(name: String, a: String, b: String, c: String, d: String, bold: Boolean, color: androidx.compose.ui.graphics.Color) = Row(Modifier.fillMaxWidth()) {
        Small(name, Modifier.weight(1f), color, bold); Small(a, Modifier.width(38.dp), color, bold, true); Small(b, Modifier.width(44.dp), color, bold, true); Small(c, Modifier.width(66.dp), color, bold, true); Small(d, Modifier.width(38.dp), color, bold, true)
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        line("Fastest first", "first word s", "words /s", "tokens/s read / write", "right", false, quiet)
        rows.forEach { r ->
            line(r.name, r.first, r.words, r.tokens, r.right, r.used, if (r.used) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            if (r.note.isNotEmpty()) Small(r.note, color = MaterialTheme.colorScheme.error)
        }
    }
}
