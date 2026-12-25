package com.bspblueprint.aihelper.tpu

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.bspblueprint.aihelper.MainActivity
import com.bspblueprint.aihelper.Store
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.speedText
import com.bspblueprint.aihelper.timeText
import com.bspblueprint.aihelper.ui.AppTheme
import com.bspblueprint.aihelper.ui.Card
import com.bspblueprint.aihelper.ui.Note
import com.bspblueprint.aihelper.ui.PartsBar
import com.bspblueprint.aihelper.ui.mb

/** What the test APK opens with. */
class TpuActivity : ComponentActivity() {
    private val test by lazy { TpuTest.of(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val theme = Store(this).theme
        setContent { AppTheme(theme) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { TpuScreen(test, onOpen = ::openThunai) } } }
    }

    private fun openThunai() {
        // its own speed test would be in the way; it stays in Settings
        Store(this).comparison = 2
        test.leave(); startActivity(Intent(this, MainActivity::class.java)); finish()
    }

    override fun onDestroy() { if (isFinishing) test.leave(); super.onDestroy() }
}

@Composable
internal fun TpuScreen(t: TpuTest, onOpen: () -> Unit) {
    val context = LocalContext.current; val busy = t.doing != null; val started = t.started
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("TPU test", style = MaterialTheme.typography.headlineSmall)
        Note("${Build.MODEL} · ${if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else "chip unknown"} · Android ${Build.VERSION.RELEASE}. Your Thunai isn't changed by this test.")
        if (!t.possible) { Card { Text("This phone has no Tensor G4 chip", fontWeight = FontWeight.Medium); Note("The test is only for the Pixel 9 phones, like the Pixel 9a.") }; TextButton(onClick = onOpen) { Text("Open Thunai") }; return@Column }

        t.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        if (busy) Working(t)

        Card {
            Text("1. Does the TPU start?", fontWeight = FontWeight.Medium)
            when {
                started == null -> {
                    Note("Thunai asks Google's TPU service on this phone to run a small model, Gemma 3 1B.")
                    Note("First tap \"Free the memory\" in the notification of your other Thunai: it keeps Gemma 4 loaded, and both together may be too much.")
                    if (!t.have(TpuTest.GEMMA3)) {
                        Note("The model comes from Hugging Face. It is Google's, and using it means accepting the Gemma terms of use.")
                        TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TpuTest.TERMS))) } }) { Text("Read the terms") }
                    }
                }
                started.ok -> {
                    Text("Yes, the TPU works", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                    Note("It ran ${started.way}. Loading took ${"%.1f".format(started.load)} s, and the first answer was: ${started.answer}")
                    if (started.problem.isNotEmpty()) Note(started.problem)
                }
                else -> {
                    Text("No, the TPU didn't start", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium)
                    Note("Thunai would go on with the processor, as today. Please share the report: it has the exact messages.")
                    var more by remember { mutableStateOf(false) }
                    SelectionContainer { Text(if (more) (started.problem + "\n\n" + started.details).trim() else started.problem, style = MaterialTheme.typography.bodySmall) }
                    if (started.details.isNotEmpty()) TextButton(onClick = { more = !more }) { Text(if (more) "Less" else "Show all messages") }
                }
            }
            if (!busy) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val label = if (started != null) "Try again" else if (t.have(TpuTest.GEMMA3)) "Start" else "Accept, download ${mb(TpuTest.GEMMA3.bytes)} and start"
                if (started == null) Button(onClick = { t.begin() }) { Text(label) } else OutlinedButton(onClick = { t.begin() }) { Text(label) }
                if (started != null && !started.ok) Button(onClick = { t.share(context) }) { Text("Share") }
            }
        }

        if (started?.ok == true) Card {
            Text("2. Is it better than today's Gemma?", fontWeight = FontWeight.Medium)
            val a = t.tpu; val b = t.today
            if (a != null && b != null) { Text(TpuReport.verdict(a, b)); Numbers(TpuReport.rows(a, b)) }
            else Note("Both answer the same ${t.questions.size} questions, one after the other, for about five minutes. Unplug the phone, close other apps and leave this screen open.")
            if (!busy) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val label = if (b != null) "Compare again" else if (t.have(Models.GEMMA_LITE)) "Compare" else "Download Gemma 4 (${mb(Models.GEMMA_LITE.bytes)}) and compare"
                if (b != null) { Button(onClick = { t.share(context) }) { Text("Share") }; OutlinedButton(onClick = { t.compare() }) { Text(label) } } else Button(onClick = { t.compare() }) { Text(label) }
            }
            if (a != null && b != null) Answers(a, b)
        }

        if (started?.ok == true) Card {
            Text("3. Ask your own question", fontWeight = FontWeight.Medium)
            var q by rememberSaveable { mutableStateOf("") }
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Your question") }, maxLines = 5)
            Button(onClick = { t.ask(q.trim()) }, enabled = !busy && q.isNotBlank()) { Text("Ask the TPU") }
            if (t.own.isNotEmpty()) SelectionContainer { Text(t.own) }
            if (t.ownBy.isNotEmpty()) Note(t.ownBy)
        }
        if (!busy) TextButton(onClick = onOpen) { Text("Open Thunai") }
        Note("The TPU part is pixel-tensor-npu by xThr45hx (MIT licence). It is not an official way of Google's for this phone.")
    }
}

@Composable
private fun Working(t: TpuTest) = Card {
    Text(t.doing.orEmpty(), fontWeight = FontWeight.Medium)
    val dl = t.download
    if (dl == null) { if (t.part > 0f) LinearProgressIndicator(progress = { t.part }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth()) }
    else {
        if (dl.parts.isEmpty()) LinearProgressIndicator(progress = { dl.percent / 100f }, modifier = Modifier.fillMaxWidth()) else PartsBar(dl.parts)
        Note(listOf("${dl.percent}% of ${mb(dl.total)}", if (dl.checking) "checking the file" else if (dl.paused) "waiting for the network" else if (dl.speed > 0) speedText(dl.speed) else "", if (dl.checking) "" else timeText(dl.total - dl.done, dl.speed)).filter { it.isNotEmpty() }.joinToString(" · "))
    }
    Note("Please leave this screen open.")
    TextButton(onClick = { t.stop() }) { Text("Stop") }
}

@Composable
private fun Numbers(rows: List<TpuReport.Row>) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val small = MaterialTheme.typography.bodySmall
    Row(Modifier.fillMaxWidth()) { Text("", Modifier.weight(1f)); Text("TPU", Modifier.width(92.dp), style = small, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End); Text("Today", Modifier.width(92.dp), style = small, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End) }
    rows.forEach { r -> Row(Modifier.fillMaxWidth()) { Text(r.what, Modifier.weight(1f), style = small); Text(r.tpu, Modifier.width(92.dp), style = small, textAlign = TextAlign.End); Text(r.today, Modifier.width(92.dp), style = small, textAlign = TextAlign.End) } }
}

@Composable
private fun Answers(a: Side, b: Side) = SelectionContainer {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        a.given.forEach { g ->
            val q = TpuQuestions.ALL[g.question]; val h = b.given.firstOrNull { it.question == g.question }
            HorizontalDivider()
            Text(if (q.ask.length > 400) "${q.title}: ${q.ask.substringAfterLast("\n")}" else q.ask, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Answer("TPU", q, g, Modifier.weight(1f)); if (h != null) Answer("Today", q, h, Modifier.weight(1f)) }
            if (q.right != null) Note("Expected: ${q.expected}")
        }
    }
}

@Composable
private fun Answer(who: String, q: TpuQuestion, g: Given, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
    val ok = q.right?.let { g.problem.isEmpty() && it(g.text) }
    Text(who + when (ok) { true -> " · right"; false -> " · look at this"; null -> "" }, style = MaterialTheme.typography.labelMedium, color = if (ok == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    Text(g.problem.ifEmpty { g.text }, style = MaterialTheme.typography.bodySmall)
}
