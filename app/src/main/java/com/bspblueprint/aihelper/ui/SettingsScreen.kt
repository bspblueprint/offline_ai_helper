package com.bspblueprint.aihelper.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.aihelper.BuildConfig
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.ModelState
import com.bspblueprint.aihelper.R
import com.bspblueprint.aihelper.VoiceState
import com.bspblueprint.aihelper.llm.Fit
import com.bspblueprint.aihelper.llm.ModelChoice
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.update.UpdateState

/** The pages of Settings, in the order of the list. */
enum class SettingsPart(val title: String, val icon: Int) {
    Models("Models and downloads", R.drawable.ic_chip),
    Voice("Voice", R.drawable.ic_voice),
    Speech("Speech to text", R.drawable.ic_mic),
    Internet("Internet", R.drawable.ic_globe),
    Look("Look", R.drawable.ic_look),
    Updates("App updates", R.drawable.ic_update),
    About("About", R.drawable.ic_info),
}

/** The list of pages, or one of them. */
@Composable
internal fun SettingsScreen(hub: Hub, part: SettingsPart?, open: (SettingsPart?) -> Unit) {
    // each page starts at its top
    key(part) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (part) {
                null -> SettingsList(hub, open)
                SettingsPart.Models -> ModelsPage(hub)
                SettingsPart.Voice -> VoicePage(hub)
                SettingsPart.Speech -> SpeechPage(hub)
                SettingsPart.Internet -> InternetPage(hub)
                SettingsPart.Look -> LookPage(hub)
                SettingsPart.Updates -> Card { UpdatesPage(hub, LocalContext.current) }
                SettingsPart.About -> AboutPage(hub)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** What each page is set to now, so that most questions are answered without opening it. */
private fun summary(hub: Hub, part: SettingsPart): String = when (part) {
    SettingsPart.Models -> when {
        hub.downloads.isNotEmpty() -> "Downloading ${hub.downloads.values.first().percent}%"
        hub.model == ModelState.Missing -> "No model yet"
        else -> (if (hub.auto) "Auto · " else "") + hub.choice.name.removeSuffix(" Instruct")
    }
    SettingsPart.Voice -> hub.speakingAs ?: hub.speakerChoice.name
    SettingsPart.Speech -> when (val v = hub.voice) {
        VoiceState.Ready -> "Ready, works offline"
        VoiceState.Off -> "Not downloaded"
        is VoiceState.Downloading -> "Downloading ${v.percent}%"
        is VoiceState.Problem -> "Needs attention"
        else -> "Starting…"
    }
    SettingsPart.Internet -> if (hub.store.useWeb) "Looks up small things online" else "Off, nothing is looked up"
    SettingsPart.Look -> looks.first { it.first == hub.theme }.second
    SettingsPart.Updates -> if (hub.updater.state is UpdateState.Found) "A new version is ready" else "Version ${BuildConfig.VERSION_NAME}"
    SettingsPart.About -> "Licences and privacy"
}

@Composable
private fun SettingsList(hub: Hub, open: (SettingsPart?) -> Unit) {
    listOf(
        listOf(SettingsPart.Models, SettingsPart.Voice, SettingsPart.Speech, SettingsPart.Internet),
        listOf(SettingsPart.Look, SettingsPart.Updates, SettingsPart.About),
    ).forEach { group ->
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column {
                group.forEachIndexed { i, p ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = MaterialTheme.colorScheme.outline)
                    PartRow(p, summary(hub, p)) { open(p) }
                }
            }
        }
    }
}

@Composable
internal fun PartRow(part: SettingsPart, summary: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick, role = Role.Button).heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
            Icon(painterResource(part.icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(part.title, style = MaterialTheme.typography.bodyLarge)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(painterResource(R.drawable.ic_next), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

// ---------------- the pieces of a page ----------------

@Composable
internal fun Card(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/** A heading above a card. */
@Composable
internal fun Heading(text: String) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 4.dp))

/** A line of explanation. */
@Composable
internal fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun SwitchRow(title: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(end = 12.dp)); Switch(checked = on, onCheckedChange = null)
    }
}

/** One choice a line, for a few choices with longer names. */
@Composable
internal fun <T> ChoiceList(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    Column {
        options.forEach { (value, label) ->
            Row(Modifier.fillMaxWidth().selectable(selected == value, role = Role.RadioButton) { onPick(value) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected == value, onClick = null); Text(label, Modifier.padding(start = 12.dp))
            }
        }
    }
}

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

// ---------------- the pages ----------------

@Composable
private fun ModelsPage(hub: Hub) {
    val (have, more) = Models.all.partition { hub.isDownloaded(it) && hub.downloads[it.id] == null }
    Card {
        SwitchRow("Auto", hub.auto) { on -> if (!hub.busy) { if (on) hub.useAuto() else hub.use(hub.choice) } }
        Note("Thunai chooses the model for each question. A small one stays loaded and answers fast. For hard maths and reasoning a bigger one takes over, if it is on this phone, not too heavy for it, and enough memory is free. Pick a model yourself and it answers everything.")
        if (hub.auto && have.none(Fit::isSmall)) Text("Download a small model too, so that the app starts fast. Best for this phone: ${Fit.quick(hub.autoThreads).name.removeSuffix(" Instruct")}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
    if (have.isNotEmpty()) { Heading("On this phone"); have.forEach { Card { ModelRow(hub, it) } } }
    if (more.isNotEmpty()) { Heading("Get more"); more.forEach { Card { ModelRow(hub, it) } } }
    Note("You can keep several models. One is in memory at a time; switching takes a few seconds.")
    Heading("Processor cores for answers")
    Card {
        var threads by remember { mutableStateOf(hub.store.threads) }
        Choices(listOf(0, 2, 4, 6).map { it to if (it == 0) "Auto (${hub.autoThreads})" else "$it" }, threads) { threads = it; hub.setThreads(it) }
        Note("Auto uses this phone's fast cores. Try 2 if the phone gets hot.")
    }
}

/** Every model the app offers, for someone who has none yet. */
@Composable
internal fun ModelList(hub: Hub) = Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { Models.all.forEach { m -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { ModelRow(hub, m) } } }

/** A model: download it, use it, or delete it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelRow(hub: Hub, m: ModelChoice) {
    val active = hub.choice.id == m.id
    val dl = hub.downloads[m.id]
    val have = hub.isDownloaded(m) && dl == null
    Text(m.name.removeSuffix(" Instruct"), fontWeight = FontWeight.Medium)
    if (active && have) Text(if (hub.model == ModelState.Loading) "Loading…" else if (hub.auto) "Loaded by Auto" else "In use", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    Note(m.about)
    if (m == Fit.quick(hub.autoThreads)) Text("Recommended for this phone", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    hub.fitNote(m)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    hub.downloadProblems[m.id]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    when {
        dl != null -> {
            Text("Downloading: ${dl.percent}% of ${mb(dl.total.takeIf { it > 0 } ?: m.bytes)}" + if (dl.paused) " (waiting for the network)" else "", style = MaterialTheme.typography.labelMedium)
            LinearProgressIndicator(progress = { dl.percent / 100f }, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = { hub.cancelDownload(m) }) { Text("Cancel") }
        }
        have -> FlowRow {
            if (!active || hub.auto || hub.model is ModelState.Problem) TextButton(onClick = { hub.use(m) }, enabled = !hub.busy) { Text("Use this one") }
            TextButton(onClick = { hub.deleteModel(m) }, enabled = !hub.busy && hub.model != ModelState.Loading) { Text("Delete") }
        }
        else -> OutlinedButton(onClick = { hub.download(m) }) { Text("Download (${mb(m.bytes)})") }
    }
}

@Composable
private fun InternetPage(hub: Hub) {
    Card {
        var web by remember { mutableStateOf(hub.store.useWeb) }
        SwitchRow("Look up small things online", web) { web = it; hub.store.useWeb = it }
        Note("For questions like \"who is…\", news, the weather and money rates, when the phone has internet.")
    }
    Heading("What is sent")
    Card {
        Note("Only the search words of that question, and every answer shows them:")
        listOf("Facts" to "Wikipedia", "News" to "Google News", "Weather" to "Open-Meteo, the town's name only", "Money rates" to "Frankfurter, the two currencies only").forEach { (what, where) ->
            Column { Text(what, style = MaterialTheme.typography.bodyMedium); Note(where) }
        }
    }
    Heading("What is never sent")
    Card { Note("Your chats, notes, voice, logs and location. As with any website, these services see your internet address. Without internet, or with this off, nothing is sent.") }
}

private val looks = listOf("system" to "Same as phone", "light" to "Light", "dark" to "Dark")

@Composable
private fun LookPage(hub: Hub) = Card { ChoiceList(looks, hub.theme) { hub.chooseTheme(it) } }

@Composable
private fun AboutPage(hub: Hub) {
    Card {
        Text("Thunai ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Medium)
        Note("The AI, your chats, notes and voice stay on this phone. The app uses the internet to download models and voices, to check for updates, and to look up small things if that is on.")
    }
    Heading("Made with")
    Card { MADE_WITH.forEach { (what, licence) -> Column { Text(what, style = MaterialTheme.typography.bodyMedium); Note(licence) } } }
    Heading("For support")
    Card {
        var info by remember { mutableStateOf<String?>(null) }
        TextButton(onClick = { info = if (info == null) hub.systemInfo() else null }) { Text(if (info == null) "Show processor features" else "Hide processor features") }
        info?.let { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
    }
}

private val MADE_WITH = listOf(
    "llama.cpp" to "MIT", "KleidiAI" to "Apache-2.0, BSD-3-Clause", "Qwen2.5 models" to "Apache-2.0", "Llama 3.2 models" to "Llama 3.2 Community License. Built with Llama.", "Phi-4 mini, by Microsoft" to "MIT",
    "sherpa-onnx" to "Apache-2.0", "Parakeet 110M, by NVIDIA and Suno" to "CC-BY-4.0", "Silero VAD" to "MIT", "Whisper" to "MIT", "Piper voices" to "MIT, from public domain recordings. Kathleen: CC0. Danny: CC-BY-SA 4.0, from Mimic 3.", "Kokoro" to "Apache-2.0",
    "PdfBox-Android" to "Apache-2.0", "Apache Commons Compress" to "Apache-2.0",
)

@Composable
private fun UpdatesPage(hub: Hub, context: Context) {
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
