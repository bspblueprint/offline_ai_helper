package com.bspblueprint.aihelper.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.aihelper.BuildConfig
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.ModelState
import com.bspblueprint.aihelper.Msg
import com.bspblueprint.aihelper.VoiceState
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.update.UpdateState
import com.bspblueprint.aihelper.voice.VoiceFiles
import java.text.DateFormat
import java.util.Date

private enum class Page { Chat, Chats, Notes, Settings }

@Composable
fun AppScreen(hub: Hub, onPickNotes: () -> Unit, onMic: () -> Unit) {
    AppTheme {
        var page by rememberSaveable { mutableStateOf(Page.Chat) }
        BackHandler(page != Page.Chat) { page = Page.Chat }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                TopBar(page, hub, onPage = { page = it })
                HorizontalDivider()
                Box(Modifier.weight(1f)) {
                    when (page) {
                        Page.Chat -> ChatPage(hub, onMic, openSettings = { page = Page.Settings })
                        Page.Chats -> ChatsPage(hub) { page = Page.Chat }
                        Page.Notes -> NotesPage(hub, onPickNotes)
                        Page.Settings -> SettingsPage(hub)
                    }
                }
            }
        }
    }
}

@Composable
private fun TopBar(page: Page, hub: Hub, onPage: (Page) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (page != Page.Chat) TextButton(onClick = { onPage(Page.Chat) }) { Text("‹ Chat") }
        Text(
            when (page) { Page.Chat -> "Thunai"; Page.Chats -> "Past chats"; Page.Notes -> "My notes"; Page.Settings -> "Settings" },
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        if (page == Page.Chat) {
            TextButton(onClick = { hub.newChat() }, enabled = !hub.busy) { Text("New") }
            TextButton(onClick = { onPage(Page.Chats) }) { Text("Chats") }
            TextButton(onClick = { onPage(Page.Notes) }) { Text("Notes") }
            TextButton(onClick = { onPage(Page.Settings) }) { Text("⚙") }
        }
    }
}

// ---------------- chat ----------------

@Composable
private fun ChatPage(hub: Hub, onMic: () -> Unit, openSettings: () -> Unit) {
    val list = rememberLazyListState()
    val last = hub.messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(hub.messages.size, last) { if (hub.messages.isNotEmpty()) list.scrollToItem(hub.messages.size - 1, Int.MAX_VALUE / 2) }
    Column(Modifier.fillMaxSize().imePadding()) {
        if (hub.model != ModelState.Ready) ModelCard(hub)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (hub.messages.isEmpty() && hub.model == ModelState.Ready) item { Hints(hub) }
            itemsIndexed(hub.messages, key = { i, _ -> "${hub.chatId}-$i" }) { i, m ->
                Bubble(m, writing = hub.busy && i == hub.messages.lastIndex, onSpeak = if (hub.voice == VoiceState.Ready && m.role == "assistant") ({ hub.speak(m.text) }) else null)
            }
        }
        VoiceLine(hub)
        InputRow(hub, onMic, openSettings)
    }
}

@Composable
private fun Hints(hub: Hub) {
    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Everything runs on this phone. Nothing you type leaves it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        listOf(
            "My I2C sensor doesn't show in i2cdetect. What should I check?",
            "Which commands show why a driver didn't probe?",
            "Write a device tree node for a GPIO LED on gpio1 pin 5.",
            "Kernel panic: VFS unable to mount root fs. Next steps?",
        ).forEach { q ->
            OutlinedButton(onClick = { hub.send(q) }, modifier = Modifier.fillMaxWidth()) { Text(q, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun Bubble(m: Msg, writing: Boolean, onSpeak: (() -> Unit)?) {
    val mine = m.role == "user"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Surface(
            color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(14.dp), modifier = Modifier.widthIn(max = 340.dp),
        ) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (m.text.isEmpty() && writing) Text("Thinking…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Rich(m.text)
                if (m.sources.isNotEmpty()) Text("From your notes: " + m.sources.joinToString("; "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                if (!writing && (m.stats.isNotEmpty() || onSpeak != null)) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.stats, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false))
                    if (onSpeak != null && m.text.isNotBlank()) TextButton(onClick = onSpeak) { Text("🔊 Read aloud", style = MaterialTheme.typography.labelSmall) }
                }
            }
        }
    }
}

/** Text with ``` code blocks shown in a box with a Copy button, and **bold**. */
@Composable
private fun Rich(text: String) {
    val context = LocalContext.current
    val parts = text.split("```")
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            parts.forEachIndexed { i, part ->
                if (i % 2 == 1) {
                    val code = part.substringAfter('\n', part).trimEnd()
                    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp)).padding(8.dp)) {
                        Box(Modifier.horizontalScroll(rememberScrollState())) { Text(code, fontFamily = FontFamily.Monospace, fontSize = 13.sp) }
                        if (code.isNotBlank()) Text("Copy", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.End).clickable { copy(context, code) }.padding(4.dp))
                    }
                } else if (part.isNotBlank()) Text(bold(part.trim('\n')))
            }
        }
    }
}

private fun bold(s: String): AnnotatedString = buildAnnotatedString {
    val chunks = s.split("**")
    chunks.forEachIndexed { i, c ->
        val inline = c.split('`')
        inline.forEachIndexed { j, t ->
            val style = SpanStyle(fontWeight = if (i % 2 == 1) FontWeight.Bold else null, fontFamily = if (j % 2 == 1) FontFamily.Monospace else null)
            withStyle(style) { append(t) }
        }
    }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("command", text))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

@Composable
private fun VoiceLine(hub: Hub) {
    val line = when {
        hub.listening -> "Listening… tap ■ when you're done, or just pause."
        hub.transcribing -> "Turning your words into text…"
        hub.speaking -> "Speaking… tap ■ to stop."
        else -> null
    } ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Text(line, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        if (hub.listening) LinearProgressIndicator(progress = { (hub.micLevel * 8f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}

@Composable
private fun InputRow(hub: Hub, onMic: () -> Unit, openSettings: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val ready = hub.model == ModelState.Ready
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text, onValueChange = { text = it }, modifier = Modifier.weight(1f),
            placeholder = { Text(if (ready) "Ask about Linux, BSP, a log…" else "The model isn't ready yet") },
            maxLines = 6, enabled = ready,
        )
        Spacer(Modifier.width(6.dp))
        val busyVoice = hub.listening || hub.speaking
        when {
            hub.busy || busyVoice -> RoundButton("■") { if (hub.listening) hub.stopListening() else hub.stop() }
            text.isNotBlank() -> RoundButton("➤", enabled = ready) { hub.send(text); text = "" }
            hub.voice == VoiceState.Ready -> RoundButton("🎙", enabled = ready && !hub.transcribing) { onMic() }
            else -> RoundButton("🎙", enabled = true) { openSettings() }
        }
    }
}

@Composable
private fun RoundButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, shape = CircleShape, modifier = Modifier.size(52.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        Text(label, fontSize = 20.sp)
    }
}

@Composable
private fun ModelCard(hub: Hub) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(10.dp)) {
        Column(Modifier.padding(12.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (val s = hub.model) {
                ModelState.Loading -> { Text("Loading ${hub.choice.name} into memory…"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                is ModelState.Problem -> { Text(s.message, color = MaterialTheme.colorScheme.error); ModelList(hub) }
                ModelState.Missing -> {
                    Text("Download a model to start. It's downloaded once, then works without internet. Wi-Fi is best, and the download goes on if you leave the app.", style = MaterialTheme.typography.bodyMedium)
                    ModelList(hub)
                }
                ModelState.Ready -> {}
            }
        }
    }
}

/** Every model the app offers: download it, use it, or delete it. Only one is in memory at a time. */
@Composable
private fun ModelList(hub: Hub) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Models.all.forEach { m ->
            val active = hub.choice.id == m.id
            val dl = hub.downloads[m.id]
            val have = hub.isDownloaded(m) && dl == null
            Column(Modifier.fillMaxWidth()) {
                Text(m.name + when {
                    active && hub.model == ModelState.Ready -> "  · in use"
                    active && hub.model == ModelState.Loading -> "  · loading"
                    else -> ""
                }, fontWeight = FontWeight.Medium)
                Text(m.about, style = MaterialTheme.typography.labelSmall)
                hub.downloadProblems[m.id]?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                when {
                    dl != null -> {
                        Text("Downloading: ${dl.percent}% of ${mb(dl.total.takeIf { it > 0 } ?: m.bytes)}" + if (dl.paused) " (waiting for the network)" else "", style = MaterialTheme.typography.labelMedium)
                        LinearProgressIndicator(progress = { dl.percent / 100f }, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = { hub.cancelDownload(m) }) { Text("Cancel") }
                    }
                    have -> Row {
                        if (!active || hub.model is ModelState.Problem) TextButton(onClick = { hub.use(m) }, enabled = !hub.busy && hub.model != ModelState.Loading) { Text("Use this one") }
                        TextButton(onClick = { hub.deleteModel(m) }, enabled = !hub.busy && hub.model != ModelState.Loading) { Text("Delete") }
                    }
                    else -> OutlinedButton(onClick = { hub.download(m) }) { Text("Download (${mb(m.bytes)})") }
                }
            }
        }
    }
}

private fun mb(bytes: Long) = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "${bytes / 1_000_000} MB"

// ---------------- past chats ----------------

@Composable
private fun ChatsPage(hub: Hub, onOpen: () -> Unit) {
    var all by remember { mutableStateOf(hub.chats.list()) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    if (all.isEmpty()) { Text("No chats yet.", Modifier.padding(16.dp)); return }
    LazyColumn(Modifier.fillMaxSize()) {
        items(all, key = { it.id }) { c ->
            Row(Modifier.fillMaxWidth().clickable { hub.openChat(c.id); onOpen() }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(fmt.format(Date(c.updated)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { hub.deleteChat(c.id); all = hub.chats.list() }) { Text("Delete") }
            }
            HorizontalDivider()
        }
    }
}

// ---------------- notes ----------------

@Composable
private fun NotesPage(hub: Hub, onPickNotes: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Add datasheets, logs, your own notes or code: text files and PDFs. When you ask a question, the app finds the best matching parts and gives them to the model.", style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onPickNotes, enabled = hub.noteWork == null) { Text("Add files") }
            Spacer(Modifier.width(12.dp))
            Text("Use notes in answers", Modifier.weight(1f))
            var on by remember { mutableStateOf(hub.store.useNotes) }
            Switch(checked = on, onCheckedChange = { on = it; hub.store.useNotes = it })
        }
        hub.noteWork?.let { Text(it, color = MaterialTheme.colorScheme.primary); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        hub.noteProblem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text("Scanned PDFs hold pictures of text, which the app can't read yet. Schematics can't be read either.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider()
        if (hub.docs.isEmpty()) Text("No notes yet.")
        LazyColumn(Modifier.weight(1f)) {
            items(hub.docs, key = { it.id }) { d ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(d.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${d.chunks} parts · ${d.chars / 1000} thousand characters", style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = { hub.deleteNote(d.id) }) { Text("Remove") }
                }
            }
        }
    }
}

// ---------------- settings ----------------

@Composable
private fun SettingsPage(hub: Hub) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Section("Models")
        Text("Storage holds many models, but only one is in memory at a time. Switching takes a few seconds.", style = MaterialTheme.typography.bodySmall)
        ModelList(hub)
        Text("Processor cores for answers", fontWeight = FontWeight.Medium)
        var threads by remember { mutableStateOf(hub.store.threads) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            listOf(2, 4, 6).forEach { n ->
                RadioButton(selected = threads == n, onClick = { threads = n; hub.setThreads(n) }); Text("$n  ")
            }
        }
        Text("4 is usually fastest. Try 2 if the phone gets hot.", style = MaterialTheme.typography.labelSmall)

        Section("Voice")
        Text("Speak your question and hear the answer, all offline. Whisper base.en turns speech into text, and Kokoro reads answers aloud. English only for now.", style = MaterialTheme.typography.bodyMedium)
        when (val v = hub.voice) {
            VoiceState.Off -> Button(onClick = { hub.enableVoice() }) { Text("Download voice (about ${VoiceFiles.WHISPER_MB + VoiceFiles.KOKORO_MB} MB)") }
            is VoiceState.Downloading -> { Text("Downloading voice: ${v.percent}%" + if (v.paused) " (waiting for the network)" else ""); LinearProgressIndicator(progress = { v.percent / 100f }, modifier = Modifier.fillMaxWidth()) }
            is VoiceState.Unpacking -> { Text("Unpacking the voice: ${v.percent}%. Keep the app open."); LinearProgressIndicator(progress = { v.percent / 100f }, modifier = Modifier.fillMaxWidth()) }
            VoiceState.Loading -> Text("Starting the voice…")
            is VoiceState.Problem -> { Text(v.message, color = MaterialTheme.colorScheme.error); Button(onClick = { hub.enableVoice() }) { Text("Try again") } }
            VoiceState.Ready -> {
                var speak by remember { mutableStateOf(hub.store.speak) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Read every answer aloud", Modifier.weight(1f)); Switch(checked = speak, onCheckedChange = { speak = it; hub.store.speak = it })
                }
                Text("Answers to spoken questions are always read aloud.", style = MaterialTheme.typography.labelSmall)
                Text("Voice", fontWeight = FontWeight.Medium)
                var picked by remember { mutableStateOf(hub.store.voice) }
                VoiceFiles.voices.forEach { (id, name) ->
                    Row(Modifier.fillMaxWidth().clickable { picked = id; hub.store.voice = id }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = picked == id, onClick = { picked = id; hub.store.voice = id }); Text(name, Modifier.weight(1f))
                        TextButton(onClick = { picked = id; hub.store.voice = id; hub.speak("Hello Karuna. Run dmesg and check the I2C bus.") }) { Text("Try") }
                    }
                }
                OutlinedButton(onClick = { hub.deleteVoice() }) { Text("Delete the voice files") }
            }
        }

        Section("App updates")
        UpdateRow(hub, context)

        Section("About")
        Text("Version ${BuildConfig.VERSION_NAME}. Everything runs on this phone; the app uses the internet only to download models and check for updates.", style = MaterialTheme.typography.bodySmall)
        Text("Made with: llama.cpp (MIT), Qwen2.5 models (Apache-2.0), sherpa-onnx (Apache-2.0), Whisper (MIT), Kokoro (Apache-2.0), PdfBox-Android (Apache-2.0), Apache Commons Compress (Apache-2.0).", style = MaterialTheme.typography.labelSmall)
        var info by remember { mutableStateOf<String?>(null) }
        TextButton(onClick = { info = hub.systemInfo() }) { Text("Show processor features") }
        info?.let { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(6.dp))
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    HorizontalDivider()
}

@Composable
private fun UpdateRow(hub: Hub, context: Context) {
    val u = hub.updater
    when (val s = u.state) {
        UpdateState.Idle -> OutlinedButton(onClick = { u.check() }) { Text("Check for a new version") }
        UpdateState.Checking -> Text("Checking GitHub…")
        UpdateState.Newest -> { Text("This is the newest version."); OutlinedButton(onClick = { u.check() }) { Text("Check again") } }
        is UpdateState.Found -> {
            Text("Version ${s.release.name} is ready" + if (s.release.size > 0) " (${mb(s.release.size)})." else ".")
            Button(onClick = { if (u.allowed()) u.install(s.release) else context.startActivity(u.allowIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
                Text(if (u.allowed()) "Download and install" else "Allow installing updates")
            }
        }
        is UpdateState.Getting -> { Text("Downloading ${s.release.name}: ${s.percent}%"); LinearProgressIndicator(progress = { s.percent / 100f }, modifier = Modifier.fillMaxWidth()) }
        is UpdateState.Asking -> Text("Android will ask you to install it.")
        is UpdateState.Problem -> { Text(s.message, color = MaterialTheme.colorScheme.error); OutlinedButton(onClick = { u.check() }) { Text("Try again") } }
    }
}
