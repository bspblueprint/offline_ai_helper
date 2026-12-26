package com.bspblueprint.aihelper.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.OutlinedButton
import com.bspblueprint.aihelper.llm.Models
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.ModelState
import com.bspblueprint.aihelper.Msg
import com.bspblueprint.aihelper.VoiceState
import com.bspblueprint.aihelper.llm.Tensor
import java.text.DateFormat
import java.util.Date

private enum class Page { Chat, Chats, Notes, Settings }

@Composable
fun AppScreen(hub: Hub, onPickNotes: () -> Unit, onMic: () -> Unit, onCall: () -> Unit, onGallery: () -> Unit = {}, onCamera: () -> Unit = {}) {
    // a screen that goes off would end a measurement of this phone's speed, and it would begin again each time
    val view = androidx.compose.ui.platform.LocalView.current
    val measures = hub.trying || hub.measuring != null || hub.comparing || hub.testing
    LaunchedEffect(measures) { view.keepScreenOn = measures }
    AppTheme(hub.theme) {
        if (hub.comparing) { ComparisonScreen(hub); return@AppTheme }
        var page by rememberSaveable { mutableStateOf(Page.Chat) }
        if (hub.selfTest.open) { SelfTestScreen(hub); return@AppTheme }
        val drawer = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        // which page of Settings is open; null is the list of them
        var part by rememberSaveable { mutableStateOf<SettingsPart?>(null) }
        val back: () -> Unit = { if (page == Page.Settings && part != null) part = null else page = Page.Chat }
        val settings: (SettingsPart?) -> Unit = { part = it; page = Page.Settings }
        BackHandler(page != Page.Chat) { back() }
        BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }
        val go: (Page) -> Unit = { p -> page = p; part = null; scope.launch { drawer.close() } }
        Box(Modifier.fillMaxSize()) {
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = page == Page.Chat,
            drawerContent = { ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceVariant, drawerContentColor = MaterialTheme.colorScheme.onSurface) { Drawer(hub, go) } },
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    if (page == Page.Chat) ChatTopBar(hub, onMenu = { scope.launch { drawer.open() } })
                    else PageTopBar(when (page) { Page.Chats -> "Chats"; Page.Notes -> "Notes"; else -> part?.title ?: "Settings" }, back)
                    Box(Modifier.weight(1f)) {
                        when (page) {
                            Page.Chat -> ChatPage(hub, onMic, onCall, onGallery, onCamera, openSettings = settings)
                            Page.Chats -> ChatsPage(hub) { page = Page.Chat }
                            Page.Notes -> NotesPage(hub, onPickNotes)
                            Page.Settings -> SettingsScreen(hub, part) { part = it }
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
        Text("Thunai", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp))
        DrawerRow("New chat", R.drawable.ic_new, bold = true) { hub.newChat(); go(Page.Chat) }
        DrawerRow("Notes", R.drawable.ic_note) { go(Page.Notes) }
        DrawerRow("Settings", R.drawable.ic_settings) { go(Page.Settings) }
        Spacer(Modifier.height(12.dp))
        Text("Recent", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(recent, key = { it.id }) { c ->
                DrawerRow(c.title, selected = c.id == hub.chatId) { hub.openChat(c.id); go(Page.Chat) }
            }
        }
        DrawerRow("All chats", R.drawable.ic_chats) { go(Page.Chats) }
    }
}

@Composable
private fun DrawerRow(text: String, icon: Int? = null, bold: Boolean = false, selected: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 14.dp).size(22.dp))
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (bold) FontWeight.SemiBold else null)
    }
}

/** A quiet header: the menu, the app's name, and a new chat. */
@Composable
private fun ChatTopBar(hub: Hub, onMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(R.drawable.ic_menu, "Menu", onClick = onMenu)
        Text("Thunai", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        IconAction(R.drawable.ic_new, "New chat", enabled = !hub.busy) { hub.newChat() }
    }
}

@Composable
private fun PageTopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(R.drawable.ic_back, "Back", onClick = onBack)
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun IconAction(icon: Int, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) { Icon(painterResource(icon), contentDescription = description, modifier = Modifier.size(24.dp)) }
}

// ---------------- chat ----------------

@Composable
private fun ChatPage(hub: Hub, onMic: () -> Unit, onCall: () -> Unit, onGallery: () -> Unit, onCamera: () -> Unit, openSettings: (SettingsPart?) -> Unit) {
    val list = rememberLazyListState()
    val last = hub.messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(hub.messages.size, last) { 
        // a card can be longer than the screen: then the question and the answer above it show, and not its end
        if (hub.messages.lastOrNull()?.cards?.isNotEmpty() == true) list.scrollToItem(maxOf(0, hub.messages.size - 2))
        else if (hub.messages.isNotEmpty()) list.scrollToItem(hub.messages.size - 1, Int.MAX_VALUE / 2)
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        when (hub.model) {
            ModelState.Loading -> LoadingBar(hub.loadPart, hub.trying, hub.tryingWay)
            ModelState.Ready -> hub.pickProblem?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            else -> ModelCard(hub)
        }
        if (hub.messages.isEmpty() && (hub.model == ModelState.Ready || hub.model == ModelState.Loading)) Box(Modifier.weight(1f).fillMaxWidth()) { Welcome(hub) }
        else LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = list,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            itemsIndexed(hub.messages, key = { i, _ -> "${hub.chatId}-$i" }) { i, m ->
                Box(Modifier.animateItem()) {
                    if (m.role == "user") UserMessage(m, hub::photoFile)
                    else AnswerMessage(m, writing = hub.busy && i == hub.messages.lastIndex, onSpeak = if (hub.speakingAs != null) ({ hub.speak(m.text) }) else null,
                        onAskBig = if (i == hub.messages.lastIndex && m.model == Models.LFM.short) (hub.big.short to { hub.askBig() }) else null)
                }
            }
        }
        if (hub.askForTamil) TamilVoiceOffer(hub)
        VoiceLine(hub)
        InputBar(hub, onMic, onCall, onGallery, onCamera, openSettings)
    }
}

@Composable
private fun Welcome(hub: Hub) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        RobotHead(88.dp)
        Spacer(Modifier.height(16.dp))
        val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
        Text(when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("How can I help you today?", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(if (hub.store.useWeb) "The AI runs on this phone. When it looks up a small thing online, the answer shows what was sent." else "Runs on this phone. Nothing you type or say leaves it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(22.dp))
        listOf(
            "Correct my English: I am having two brothers.",
            "Make this professional: send me the file fast.",
            "ITC share price and fundamentals",
            "Write a shell loop that renames all .txt files.",
        ).forEach { q ->
            Text(
                q, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { hub.send(q) }.padding(horizontal = 16.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun UserMessage(m: Msg, photoFile: (String) -> String) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
        m.photo?.let { Photo(photoFile(it), Modifier.widthIn(max = 220.dp).heightIn(max = 220.dp)) }
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.padding(start = 40.dp).widthIn(max = 340.dp)) {
            SelectionContainer { Text(m.text, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) }
        }
    }
}

/** Answers sit on the page itself, without a bubble, with small actions under them. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun AnswerMessage(m: Msg, writing: Boolean, onSpeak: (() -> Unit)?, onAskBig: Pair<String, () -> Unit>? = null) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RobotHead(22.dp, busy = writing)
            Text("  " + (m.model.ifEmpty { "Thunai" }), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (m.text.isEmpty() && writing) TypingDots()
        else Rich(m.text)
        m.cards.forEach { StockView(it) }
        if (m.sources.isNotEmpty()) Text("From your notes: " + m.sources.joinToString("; "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        // the right command stands here also when the model garbled it
        if (m.commands.isNotEmpty() && !writing) SelectionContainer { Text(bold("From the command list: " + m.commands.joinToString(", ") { "`$it`" }), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
        if (m.web.isNotEmpty()) Text("Looked up online: " + m.web, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        if (!writing && m.text.isNotBlank()) {
            FlowRow(verticalArrangement = Arrangement.Center) {
                if (onAskBig != null) OutlinedButton(onClick = onAskBig.second, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 2.dp)) { Text("Ask ${onAskBig.first}", style = MaterialTheme.typography.labelMedium) }
                SmallAction("Copy") { copy(context, m.text) }
                SmallAction("Share") { share(context, m.text) }
                if (onSpeak != null) SmallAction("Listen", onSpeak)
            }
            val stats = listOf(m.stats, m.voice).filter { it.isNotEmpty() }.joinToString(" · ")
            if (stats.isNotEmpty()) Text(stats, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SmallAction(label: String, onClick: () -> Unit) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp))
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
                    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant)) {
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

/** Three dots that light up in turn while the model starts its answer. They change twice a second, so that the processor is left to the model. */
@Composable
private fun TypingDots() {
    var lit by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(400); withFrameNanos {}; lit = (lit + 1) % 3 } }
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.padding(vertical = 6.dp).size(34.dp, 8.dp).graphicsLayer()) {
        val r = size.height / 2
        for (i in 0..2) drawCircle(color, r, Offset(r + i * (size.width - 2 * r) / 2, r), alpha = if (i == lit) 1f else 0.35f)
    }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("text", text))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

/** An answer was in Tamil, and the phone has no voice for it. */
@Composable
private fun TamilVoiceOffer(hub: Hub) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("The Tamil voice isn't on this phone.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = { hub.getVoices() }) { Text("Get it") }
    }
}

@Composable
private fun VoiceLine(hub: Hub) {
    val line = when {
        hub.hearingText.isNotEmpty() -> hub.hearingText
        hub.listening -> "Listening… tap stop when you're done, or just pause."
        hub.transcribing -> "Turning your words into text…"
        hub.speaking -> "Speaking… tap stop to end it."
        hub.waiting != null -> "Your question waits until the models are loaded: ${hub.waiting}"
        hub.checking -> "Getting the latest value…"
        else -> null
    } ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(line, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        if (hub.listening) LinearProgressIndicator(progress = { (hub.micLevel * 8f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}

/** A rounded box for the question: the model picker, the microphone, live chat and send live inside it. */
@Composable
private fun InputBar(hub: Hub, onMic: () -> Unit, onCall: () -> Unit, onGallery: () -> Unit, onCamera: () -> Unit, openSettings: (SettingsPart?) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val ready = hub.model == ModelState.Ready
    // what needs no model works at once; other questions wait until it has been loaded
    val canAsk = hub.waiting == null && !hub.checking
    val voiceReady = hub.voice == VoiceState.Ready
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(24.dp)),
    ) {
        Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)) {
            hub.photoProblem?.let { Text(it, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            hub.photo?.let { name ->
                Row(Modifier.padding(start = 6.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Photo(hub.photoFile(name), Modifier.heightIn(max = 72.dp).widthIn(max = 120.dp))
                    IconAction(R.drawable.ic_close, "Remove the photo") { hub.removePhoto() }
                }
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
                if (text.isEmpty()) Text(if (hub.photo != null) "Ask about the photo…" else "Ask anything…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                BasicTextField(
                    value = text, onValueChange = { text = it }, enabled = true, maxLines = 6,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // photos are read by Gemma on a Pixel 9; other phones don't have it
                if (Tensor.here) {
                    IconAction(R.drawable.ic_camera, "Take a photo", enabled = !hub.busy, onClick = onCamera)
                    IconAction(R.drawable.ic_photo, "Pick a photo", enabled = !hub.busy, onClick = onGallery)
                }
                Spacer(Modifier.weight(1f))
                val busyVoice = hub.listening || hub.speaking
                when {
                    hub.busy || busyVoice || hub.waiting != null -> RoundButton(R.drawable.ic_stop, "Stop") { if (hub.listening) hub.stopListening() else hub.stop() }
                    text.isNotBlank() || hub.photo != null -> RoundButton(R.drawable.ic_send, "Send", enabled = canAsk) { hub.send(text); text = "" }
                    else -> {
                        MicButton(enabled = canAsk && !hub.transcribing) { if (voiceReady) onMic() else openSettings(SettingsPart.Speech) }
                        Spacer(Modifier.width(4.dp))
                        CallButton(enabled = ready) { if (voiceReady) onCall() else openSettings(SettingsPart.Speech) }
                    }
                }
            }
        }
    }
}

/** The usual outline microphone, as other apps draw it. */
@Composable
private fun MicButton(enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_mic), contentDescription = "Speak",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(24.dp),
        )
    }
}

/** Starts the live voice chat: the robot itself. */
@Composable
private fun CallButton(enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Live voice chat" }.alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center,
    ) { RobotHead(38.dp) }
}

@Composable
private fun RoundButton(icon: Int, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(if (enabled) colors.primary else colors.outline).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), contentDescription = description, tint = if (enabled) colors.onPrimary else colors.onSurfaceVariant, modifier = Modifier.size(24.dp)) }
}

/** A thin bar while the model is loaded in the background. Everything else on the screen can be used meanwhile. */
@Composable
internal fun LoadingBar(part: Float, trying: Boolean = false, way: Hub.Trying? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        LinearProgressIndicator(progress = { way?.let { (it.step - 1f) / it.of } ?: part }, modifier = Modifier.fillMaxWidth().height(3.dp))
        Text(if (way != null) "Finding the fastest way on this phone (${way.step} of ${way.of}). Ask anything to stop it." else if (trying) "Testing this phone's graphics chip. Ask anything to stop it." else if (part < 0.995f) "Loading the models… ${(part * 100).toInt()}%" else "Almost ready…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ModelCard(hub: Hub) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (val s = hub.model) {
                is ModelState.Problem -> { Text(s.message, color = MaterialTheme.colorScheme.error); Row { TextButton(onClick = { hub.tryAgain() }) { Text("Try again") }; TextButton(onClick = { hub.deleteModels() }) { Text("Delete the models") } } }
                else -> {
                    val gemma = Models.big.first().name; val lfm = Models.LFM.id in hub.haveModels
                    Text(
                        (hub.pickProblem ?: if (hub.oldQwen) "$gemma now answers in place of Qwen3.5." else if (lfm) "Thunai needs $gemma to answer." else "Download the two models to start.") +
                            " " + (if (lfm) "It is" else "They are") + " downloaded once, and then " + (if (lfm) "answers" else "answer") + " without internet. Wi-Fi is best, and the download goes on if you leave the app.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    ModelDownload(hub)
                    if (hub.oldModelBytes > 0) {
                        Text((if (hub.oldQwen) "Qwen3.5 is" else "Old models are") + " still on this phone, and no longer used.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { hub.deleteOldModels() }) { Text("Delete, and free ${mb(hub.oldModelBytes)}") }
                    }
                }
            }
        }
    }
}

internal fun mb(bytes: Long) = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "${bytes / 1_000_000} MB"

@Composable
private fun Photo(path: String, modifier: Modifier) {
    val picture by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, path) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap() }
    }
    picture?.let { androidx.compose.foundation.Image(it, contentDescription = "Photo", modifier = modifier.clip(MaterialTheme.shapes.medium)) }
}

// ---------------- past chats ----------------

@Composable
private fun ChatsPage(hub: Hub, onOpen: () -> Unit) {
    var all by remember { mutableStateOf(hub.chats.list()) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    if (all.isEmpty()) { Empty("No chats yet", "What you ask is kept here, on this phone."); return }
    LazyColumn(Modifier.fillMaxSize()) {
        items(all, key = { it.id }) { c ->
            Row(Modifier.fillMaxWidth().clickable { hub.openChat(c.id); onOpen() }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(c.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(fmt.format(Date(c.updated)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { hub.deleteChat(c.id); all = hub.chats.list() }) { Text("Delete") }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
    }
}

/** What a page shows when there is nothing on it yet. */
@Composable
private fun Empty(title: String, about: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        RobotHead(64.dp)
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Text(about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

// ---------------- notes ----------------

@Composable
private fun NotesPage(hub: Hub, onPickNotes: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card {
            Text("Add your own notes, documents, manuals or code: text files and PDFs. When you ask a question, the app finds the best matching parts and gives them to the model.", style = MaterialTheme.typography.bodyMedium)
            Note("Scanned PDFs hold pictures of text, which the app can't read yet. Schematics can't be read either.")
            Button(onClick = onPickNotes, enabled = hub.noteWork == null) { Text("Add files") }
            var on by remember { mutableStateOf(hub.store.useNotes) }
            SwitchRow("Use notes in answers", on) { on = it; hub.store.useNotes = it }
        }
        hub.noteWork?.let { Text(it, color = MaterialTheme.colorScheme.primary); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        hub.noteProblem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (hub.docs.isEmpty() && hub.noteWork == null) Empty("No notes yet", "Files that you add are listed here.")
        LazyColumn(Modifier.weight(1f)) {
            items(hub.docs, key = { it.id }) { d ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(d.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Note("${d.chunks} parts · ${d.chars / 1000} thousand characters")
                    }
                    TextButton(onClick = { hub.deleteNote(d.id) }) { Text("Remove") }
                }
            }
        }
    }
}
