package com.bspblueprint.aihelper.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.SelfTest

/** The self-test while it runs, and its report. It covers the app, so that nobody asks something else in the middle. */
@Composable
internal fun SelfTestScreen(hub: Hub) {
    val t = hub.selfTest; val context = LocalContext.current
    val leave = { if (hub.testing) hub.stopSelfTest() else t.open = false }
    BackHandler { leave() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Self-test", style = MaterialTheme.typography.headlineSmall)
            val all = SelfTest.QUESTIONS.size
            if (hub.testing) {
                val at = t.at ?: 0
                LinearProgressIndicator(progress = { at / all.toFloat() }, modifier = Modifier.fillMaxWidth())
                Text("Question ${at + 1} of $all: ${SelfTest.QUESTIONS[at].group}", fontWeight = FontWeight.Medium)
                Note("Please leave this screen open. Nothing is said aloud, and no app is opened. The two gold questions get their price online, as always.")
            } else if (t.answers.isNotEmpty()) {
                val good = t.answers.count { (q, a) -> SelfTest.right(q, a) }
                val skipped = t.answers.count { it.second.skipped.isNotEmpty() }
                Text(if (t.problem.isEmpty()) "Done: $good of ${t.answers.size - skipped} hold what was expected" + (if (skipped > 0) ", $skipped not checked" else "") else "The test was ${t.problem} after ${t.answers.size} of $all questions", fontWeight = FontWeight.Medium)
                Note("The report has these questions, your phone's model and the app's version. It has no chats and no notes, and stays on this phone until you share it.")
            }
            val list = rememberLazyListState()
            LaunchedEffect(t.answers.size) { if (hub.testing && t.answers.isNotEmpty()) list.animateScrollToItem(t.answers.size - 1) }
            if (t.answers.isEmpty() && !hub.testing) {
                val last = remember { t.lastReport() }
                LazyColumn(Modifier.weight(1f)) { item { SelectionContainer { Text(last, style = MaterialTheme.typography.bodySmall) } } }
            } else LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(t.answers) { i, (q, a) ->
                    val right = SelfTest.right(q, a) || a.skipped.isNotEmpty()
                    Card {
                        Text("${i + 1}. " + q.ask.lines().last(), fontWeight = FontWeight.Medium)
                        Text(a.skipped.ifEmpty { a.text.ifEmpty { "(no answer)" } }, style = MaterialTheme.typography.bodyMedium)
                        if (!right) Text("Look at this. Expected: ${q.expected}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        if (a.error.isNotEmpty()) Text(a.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        if (a.commands.isNotEmpty()) Note("From the command list: " + a.commands.joinToString(" | "))
                        if (a.skipped.isEmpty()) Note(listOfNotNull(a.model.ifEmpty { null }, (if (q.hears) "text after %.1f s" else "first word %.1f s").format(a.firstWord), a.wordsPerSecond?.let { "%.1f words/s".format(it) }).joinToString(" · "))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hub.testing) TextButton(onClick = leave) { Text("Stop") }
                else {
                    Button(onClick = { t.share(context) }, enabled = t.hasReport) { Text("Share") }
                    TextButton(onClick = leave) { Text("Close") }
                }
            }
        }
    }
}
