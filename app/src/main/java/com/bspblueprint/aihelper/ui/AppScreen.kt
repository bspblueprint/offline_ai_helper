package com.bspblueprint.aihelper.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.aihelper.R
import com.bspblueprint.aihelper.BuildConfig
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.ModelState
import com.bspblueprint.aihelper.Msg
import com.bspblueprint.aihelper.VoiceState
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.update.UpdateState
import java.text.DateFormat
import java.util.Date

private enum class Page { Chat, Chats, Notes, Settings }

@Composable
fun AppScreen(hub: Hub, onPickNotes: () -> Unit, onMic: () -> Unit, onCall: () -> Unit) {
    AppTheme(hub.theme) {
        var page by rememberSaveable { mutableStateOf(Page.Chat) }
        val drawer = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        BackHandler(page != Page.Chat) { page = Page.Chat }
        BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }
        val go: (Page) -> Unit = { p -> page = p; scope.launch { drawer.close() } }
        Box(Modifier.fillMaxSize()) {
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = page == Page.Chat,
            drawerContent = { ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceVariant) { Drawer(hub, go) } },
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    if (page == Page.Chat) ChatTopBar(hub, onMenu = { scope.launch { drawer.open() } })
                    else PageTopBar(when (page) { Page.Chats -> "Chats"; Page.Notes -> "Notes"; else -> "Settings" }) { page = Page.Chat }
                    Box(Modifier.weight(1f)) {
                        when (page) {
                            Page.Chat -> ChatPage(hub, onMic, onCall, openSettings = { page = Page.Settings })
                            Page.Chats -> ChatsPage(hub) { page = Page.Chat }
                            Page.Notes -> NotesPage(hub, onPickNotes)
                            Page.Settings -> SettingsPage(hub)
                        }
                    }
                }
            }
        }
        AnimatedVisibility(hub.callOn, enter = fadeIn(), exit = fadeOut()) { CallScreen(hub) }
        }
        BackHandler(hub.callOn) { hub.endCall() }
    }
}

/** The side panel: a new chat, recent chats, notes and settings. */
@Composable
private fun Drawer(hub: Hub, go: (Page) -> Unit) {
    val recent = remember(hub.chatId, hub.busy) { hub.chats.list().take(15) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("Thunai", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(8.dp))
        DrawerRow("✎  New chat", bold = true) { hub.newChat(); go(Page.Chat) }
        DrawerRow("📄  Notes") { go(Page.Notes) }
        DrawerRow("⚙  Settings") { go(Page.Settings) }
        Spacer(Modifier.height(12.dp))
        Text("Recent", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(recent, key = { it.id }) { c ->
                DrawerRow(c.title, selected = c.id == hub.chatId) { hub.openChat(c.id); go(Page.Chat) }
            }
        }
        DrawerRow("All chats") { go(Page.Chats) }
    }
}

@Composable
private fun DrawerRow(text: String, bold: Boolean = false, selected: Boolean = false, onClick: () -> Unit) {
    Text(
        text, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (bold) FontWeight.SemiBold else null,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
    )
}

/** A quiet header: the menu, the app's name, and a new chat. */
@Composable
private fun ChatTopBar(hub: Hub, onMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconText("☰", onClick = onMenu)
        Text("Thunai", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        IconText("✎", enabled = !hub.busy) { hub.newChat() }
    }
}

/** The model in use, picked from the message box at any time; the chat stays as it is. */
@Composable
private fun ModelChip(hub: Hub, onManage: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(16.dp)).clickable { open = true }.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(shortName(hub.choice.name) + if (hub.model == ModelState.Loading) " · loading" else "", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(" ⌄", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Models.all.forEach { m ->
                val have = hub.isDownloaded(m)
                val dl = hub.downloads[m.id]
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(shortName(m.name) + if (m.id == hub.choice.id) "  ✓" else "", fontWeight = FontWeight.Medium)
                            Text(
                                when { dl != null -> "Downloading ${dl.percent}%"; have -> "On this phone · ${mb(m.bytes)}"; else -> "Tap to download · ${mb(m.bytes)}" },
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    enabled = dl == null && !hub.busy && hub.model != ModelState.Loading,
                    onClick = { open = false; if (have) hub.use(m) else hub.download(m) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Manage models") }, onClick = { open = false; onManage() })
        }
    }
}

@Composable
private fun PageTopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconText("←", onClick = onBack)
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun IconText(symbol: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(symbol, fontSize = 20.sp, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline) }
}

private fun shortName(name: String) = name.removeSuffix(" Instruct")

// ---------------- chat ----------------

@Composable
private fun ChatPage(hub: Hub, onMic: () -> Unit, onCall: () -> Unit, openSettings: () -> Unit) {
    val list = rememberLazyListState()
    val last = hub.messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(hub.messages.size, last) { if (hub.messages.isNotEmpty()) list.scrollToItem(hub.messages.size - 1, Int.MAX_VALUE / 2) }
    Column(Modifier.fillMaxSize().imePadding()) {
        if (hub.model != ModelState.Ready) ModelCard(hub)
        if (hub.messages.isEmpty() && hub.model == ModelState.Ready) Box(Modifier.weight(1f).fillMaxWidth()) { Welcome(hub) }
        else LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = list,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            itemsIndexed(hub.messages, key = { i, _ -> "${hub.chatId}-$i" }) { i, m ->
                Box(Modifier.animateItem()) {
                    if (m.role == "user") UserMessage(m)
                    else AnswerMessage(m, writing = hub.busy && i == hub.messages.lastIndex, onSpeak = if (hub.speakingAs != null) ({ hub.speak(m.text) }) else null)
                }
            }
        }
        VoiceLine(hub)
        InputBar(hub, onMic, onCall, openSettings)
    }
}

@Composable
private fun Welcome(hub: Hub) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Orb(56.dp)
        Spacer(Modifier.height(16.dp))
        val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
        Text(when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("How can I help with your board today?", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(if (hub.store.useWeb) "The AI runs on this phone. When it looks up a small thing online, the answer shows what was sent." else "Runs on this phone. Nothing you type or say leaves it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(22.dp))
        listOf(
            "My I2C sensor doesn't show in i2cdetect. What should I check?",
            "Which commands show why a driver didn't probe?",
            "Write a device tree node for a GPIO LED on gpio1 pin 5.",
            "Kernel panic: VFS unable to mount root fs. Next steps?",
        ).forEach { q ->
            Text(
                q, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                    .clickable { hub.send(q) }.padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun UserMessage(m: Msg) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.widthIn(max = 300.dp)) {
            SelectionContainer { Text(m.text, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) }
        }
    }
}

/** Answers sit on the page itself, without a bubble, with small actions under them. */
@Composable
private fun AnswerMessage(m: Msg, writing: Boolean, onSpeak: (() -> Unit)?) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Orb(18.dp, busy = writing)
            Text("  " + (m.model.ifEmpty { "Thunai" }), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (m.text.isEmpty() && writing) TypingDots()
        else Rich(m.text)
        if (m.sources.isNotEmpty()) Text("From your notes: " + m.sources.joinToString("; "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        if (m.web.isNotEmpty()) Text("Looked up online: " + m.web, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        if (!writing && m.text.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
            SmallAction("Copy") { copy(context, m.text) }
            SmallAction("Share") { share(context, m.text) }
            if (onSpeak != null) SmallAction("🔊 Listen", onSpeak)
            Spacer(Modifier.weight(1f))
            if (m.stats.isNotEmpty()) Text(m.stats, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SmallAction(label: String, onClick: () -> Unit) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp))
}

/** Text with ``` code blocks shown in a box with a Copy button, and **bold**. */
@Composable
private fun Rich(text: String) {
    val context = LocalContext.current
    val parts = text.split("```")
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            parts.forEachIndexed { i, part ->
                if (i % 2 == 1) {
                    val code = part.substringAfter('\n', part).trimEnd()
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(part.substringBefore('\n').trim().ifEmpty { "code" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            if (code.isNotBlank()) SmallAction("Copy") { copy(context, code) }
                        }
                        Box(Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) {
                            Text(code, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        }
                    }
                } else if (part.isNotBlank()) Text(bold(part.trim('\n')), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp))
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

private fun share(context: Context, text: String) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Three dots that rise in turn while the model starts its answer. */
@Composable
private fun TypingDots() {
    val t = rememberInfiniteTransition(label = "dots")
    Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        (0..2).forEach { i ->
            val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(500, delayMillis = i * 160), RepeatMode.Reverse), label = "dot$i")
            Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = a)))
        }
    }
}

/** Thunai's mark: a small glowing orb, which pulses while it works. */
@Composable
fun Orb(size: androidx.compose.ui.unit.Dp, busy: Boolean = false) {
    val accent = MaterialTheme.colorScheme.primary
    val t = rememberInfiniteTransition(label = "orb")
    val p by t.animateFloat(0.85f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    val scale = if (busy) p else 1f
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2 * scale
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f), accent, accent.copy(alpha = 0.8f)), Offset(center.x - r * 0.35f, center.y - r * 0.4f), r * 1.6f), r, center)
    }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("text", text))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

@Composable
private fun VoiceLine(hub: Hub) {
    val line = when {
        hub.hearingText.isNotEmpty() -> hub.hearingText
        hub.listening -> "Listening… tap ■ when you're done, or just pause."
        hub.transcribing -> "Turning your words into text…"
        hub.speaking -> "Speaking… tap ■ to stop."
        else -> null
    } ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(line, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        if (hub.listening) LinearProgressIndicator(progress = { (hub.micLevel * 8f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}

/** A rounded box for the question: the model picker, the microphone, live chat and send live inside it. */
@Composable
private fun InputBar(hub: Hub, onMic: () -> Unit, onCall: () -> Unit, openSettings: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val ready = hub.model == ModelState.Ready
    val voiceReady = hub.voice == VoiceState.Ready
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(24.dp)),
    ) {
        Column(Modifier.padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 4.dp)) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
                if (text.isEmpty()) Text(if (ready) "Ask about Linux, BSP, a log…" else "Download a model to start", color = MaterialTheme.colorScheme.onSurfaceVariant)
                BasicTextField(
                    value = text, onValueChange = { text = it }, enabled = ready, maxLines = 6,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ModelChip(hub, onManage = openSettings)
                Spacer(Modifier.weight(1f))
                val busyVoice = hub.listening || hub.speaking
                when {
                    hub.busy || busyVoice -> RoundButton("■", filled = true) { if (hub.listening) hub.stopListening() else hub.stop() }
                    text.isNotBlank() -> RoundButton("↑", filled = true, enabled = ready) { hub.send(text); text = "" }
                    else -> {
                        MicButton(enabled = ready && !hub.transcribing) { if (voiceReady) onMic() else openSettings() }
                        Spacer(Modifier.width(4.dp))
                        // live voice chat
                        RoundButton("◉", filled = true, enabled = ready) { if (voiceReady) onCall() else openSettings() }
                    }
                }
            }
        }
    }
}

/** The usual outline microphone, as other apps draw it. */
@Composable
private fun MicButton(enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_mic), contentDescription = "Speak",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun RoundButton(label: String, filled: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val bg = if (filled && enabled) MaterialTheme.colorScheme.primary else Color.Transparent
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(bg).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (filled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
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
                hub.fitNote(m)?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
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

internal fun mb(bytes: Long) = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "${bytes / 1_000_000} MB"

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
        Choices(listOf(0, 2, 4, 6).map { it to if (it == 0) "Auto (${hub.autoThreads})" else "$it" }, threads) { threads = it; hub.setThreads(it) }
        Text("Auto uses this phone's fast cores. Try 2 if the phone gets hot.", style = MaterialTheme.typography.labelSmall)

        Section("Voice")
        VoiceSettings(hub)

        Section("Internet")
        var web by remember { mutableStateOf(hub.store.useWeb) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Look up small things online", Modifier.weight(1f)); Switch(checked = web, onCheckedChange = { web = it; hub.store.useWeb = it })
        }
        Text(WEB_ABOUT, style = MaterialTheme.typography.labelSmall)

        Section("Look")
        Choices(listOf("system" to "Same as phone", "light" to "Light", "dark" to "Dark"), hub.theme) { hub.chooseTheme(it) }

        Section("App updates")
        UpdateRow(hub, context)

        Section("About")
        Text("Thunai ${BuildConfig.VERSION_NAME}. Everything runs on this phone; the app uses the internet only to download models, check for updates and look up small things, if that is on.", style = MaterialTheme.typography.bodySmall)
        Text("Made with: llama.cpp (MIT), KleidiAI (Apache-2.0, BSD-3-Clause), Qwen2.5 models (Apache-2.0), Llama 3.2 models (Llama 3.2 Community License; Built with Llama), Phi-4 mini by Microsoft (MIT), sherpa-onnx (Apache-2.0), Parakeet 110M by NVIDIA and Suno (CC-BY-4.0), Silero VAD (MIT), Whisper (MIT), Kokoro (Apache-2.0), PdfBox-Android (Apache-2.0), Apache Commons Compress (Apache-2.0).", style = MaterialTheme.typography.labelSmall)
        var info by remember { mutableStateOf<String?>(null) }
        TextButton(onClick = { info = hub.systemInfo() }) { Text("Show processor features") }
        info?.let { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
        Spacer(Modifier.height(24.dp))
    }
}

private const val WEB_ABOUT = "For questions like \"who is…\", news, weather and money rates. Only the search words of that question are sent: to Wikipedia, Google News, Open-Meteo (weather, the town's name) or Frankfurter (rates). " +
    "Your chats, notes, voice, logs and location are not sent. As with any website, they see your internet address. Every answer shows what was sent. Without internet, or with this off, everything stays on the phone."

/** Radio buttons side by side. One that doesn't fit, on a narrow screen or with large text, moves whole to the next line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choices(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    FlowRow(Modifier.fillMaxWidth()) {
        options.forEach { (value, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected == value, onClick = { onPick(value) }); Text(label, Modifier.padding(end = 8.dp))
            }
        }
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
