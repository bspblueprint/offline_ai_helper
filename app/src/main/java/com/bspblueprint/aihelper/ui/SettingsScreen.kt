package com.bspblueprint.aihelper.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.bspblueprint.aihelper.PartShare
import com.bspblueprint.aihelper.speedText
import com.bspblueprint.aihelper.timeText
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
import com.bspblueprint.aihelper.SelfTest
import com.bspblueprint.aihelper.VoiceState
import com.bspblueprint.aihelper.llm.ModelChoice
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.llm.Tensor
import com.bspblueprint.aihelper.llm.Way
import com.bspblueprint.aihelper.llm.Ways
import com.bspblueprint.aihelper.update.UpdateState

/** The pages of Settings, in the order of the list. */
enum class SettingsPart(val title: String, val icon: Int) {
    Models("Models", R.drawable.ic_chip),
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
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
    SettingsPart.Models -> hub.downloads.values.takeIf { it.isNotEmpty() }?.let { d -> "Downloading ${d.sumOf { it.done } * 100 / d.sumOf { it.total }.coerceAtLeast(1)}%" } ?: when (hub.model) {
        ModelState.Missing -> "Not downloaded"
        ModelState.Loading -> "Loading…"
        ModelState.Ready -> "LFM2.5 and ${hub.big.short}, ready"
        is ModelState.Problem -> "Needs attention"
    }
    SettingsPart.Voice -> hub.tongues?.let { t -> if (t.isEmpty()) "Needs attention" else "Phone's own voice, " + t.joinToString(" and ") { it.title } } ?: "Starting…"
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
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            Column {
                group.forEachIndexed { i, p ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 64.dp))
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
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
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
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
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
    Card {
        Text("${Models.LFM.name}  ·  ${mb(Models.LFM.bytes)}", fontWeight = FontWeight.Medium); Note(Models.LFM.job)
        when (hub.model) {
            ModelState.Missing -> ModelDownload(hub)
            ModelState.Loading -> LoadingBar(hub.loadPart, hub.trying, hub.tryingWay)
            else -> {
                (hub.model as? ModelState.Problem)?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
                hub.loadedInMs?.let { Note("Loaded with ${hub.big.name} in %.1f s.".format(it / 1000f) + (hub.memoryUsed?.let { m -> " The app then used ${mb(m)} of memory." } ?: "")) }
            }
        }
    }
    Heading("Who answers everything else")
    Card {
        hub.pickProblem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        val free = hub.model != ModelState.Loading && !hub.busy
        Models.big.forEach { m ->
            val here = m.id in hub.haveModels
            Row(Modifier.fillMaxWidth().selectable(hub.big == m, enabled = here && free, role = Role.RadioButton) { hub.pick(m) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = hub.big == m, onClick = null, enabled = here && free)
                Column(Modifier.padding(start = 12.dp)) { Text("${m.name}  ·  ${mb(m.bytes)}", fontWeight = FontWeight.Medium); Note(m.job) }
            }
            if (m == Models.QWEN && hub.fasterQwen) FasterQwen(hub)
            if (m != hub.big && !here) ModelDownload(hub, listOf(m), " and use")
            if (m != hub.big && here) TextButton(onClick = { hub.delete(m) }, enabled = free) { Text("Delete ${m.name} (${mb(m.bytes)})") }
        }
        Note("All models run on this phone. Only the picked one is loaded, next to ${Models.LFM.name}. Each answer shows who wrote it.")
    }
    Heading("When I use another app")
    Card {
        var keep by remember { mutableStateOf(hub.store.keepReady) }
        SwitchRow("Keep the models loaded", keep) { keep = it; hub.chooseKeepReady(it) }
        Note("Android then doesn't end Thunai when you leave it for a while. A quiet notification shows it, and can free the memory. Swiping Thunai away closes it.")
    }
    Heading("Speed on this phone")
    Card {
        val auto = hub.store.threads == 0
        val now = hub.measuring
        val m = hub.measured
        if (m != null) {
            Column { Text("Reads %.1f tokens a second".format(m.now.read), fontWeight = FontWeight.Medium); Note("%.1f before, with ${hub.cores.usual} threads. Now: ${m.threads.read}.".format(m.before.read)) }
            Column { Text("Writes %.1f tokens a second".format(m.now.write), fontWeight = FontWeight.Medium); Note("%.1f before, with ${hub.cores.usual} threads. Now: ${m.threads.write}.".format(m.before.write)) }
        }
        // on a Pixel 9: what answers now, and what it was compared with
        if (Tensor.here && hub.tried.isNotEmpty()) Column {
            Text("Answers with: ${hub.way().name}", fontWeight = FontWeight.Medium)
            hub.tried.filter { it.way.build.isEmpty() && it.way.engine != Way.PROBE }.forEach { t ->
                Note("${t.way.name}: " + if (t.problem.isNotEmpty()) "${t.problem}." else if (!Ways.right(t, hub.tried)) "wrong answers, so it isn't used." else "%.1f words a second, first word after %.1f s.".format(t.words, t.first))
            }
        }
        hub.gpuResult?.let { g ->
            val used = g.best
            Column {
                Text("Graphics chip: " + if (used != null) "used" else "not used", fontWeight = FontWeight.Medium)
                if (g.problem.isNotEmpty()) Note(listOf(g.name, g.problem).filter { it.isNotEmpty() }.joinToString(": ") + ".")
                g.cpu?.let { Note("${g.name}. In the same test the processor alone read %.1f and wrote %.1f.".format(it.read, it.write)) }
                g.tries.forEach { t ->
                    Note((if (t.layers > 99) "Chip alone: " else "Shared: ") + (if (t.problem.isNotEmpty()) t.problem else (t.speed?.let { "read %.1f, wrote %.1f, ".format(it.read, it.write) } ?: "") + "${(t.same * 100).toInt()}% of the words right") + ".")
                }
            }
        }
        if (now != null) { LinearProgressIndicator(progress = { now }, modifier = Modifier.fillMaxWidth()); Note("Measuring with ${hub.big.name}…") }
        else if (auto) TextButton(onClick = { hub.measureAgain() }, enabled = hub.model == ModelState.Ready && !hub.busy) { Text(if (m == null) "Measure now" else "Measure again") }
        Note(if (auto) "Thunai tries the thread counts that fit this phone and keeps the fastest. It does so once by itself, while the app is open and idle. A token is about three quarters of a word." else "Pick Auto below to have the fastest setting measured.")
    }
    Heading("Self-test")
    Card {
        Text("Check the answers on this phone", fontWeight = FontWeight.Medium)
        Note("Thunai asks itself ${SelfTest.QUESTIONS.size} fixed questions and writes a report. Your chats and notes are left out. Nothing is sent unless you share it.")
        Button(onClick = { hub.selfTest.open = true; hub.startSelfTest() }, enabled = hub.canSelfTest) { Text("Run self-test") }
        if (hub.model == ModelState.Missing) Note("It needs the models first.")
        if (hub.selfTest.hasReport) TextButton(onClick = { hub.selfTest.open = true }) { Text("Open the last report") }
    }
    if (hub.model is ModelState.Ready || hub.model is ModelState.Problem) TextButton(onClick = { hub.deleteModels() }, enabled = !hub.busy) { Text("Delete all models") }
    if (hub.oldModelBytes > 0) {
        Heading("Old models")
        Card {
            Text("${mb(hub.oldModelBytes)} can be freed", fontWeight = FontWeight.Medium)
            Note("Models that an earlier version downloaded, such as Qwen2.5, Phi-4 mini or Llama. Thunai no longer uses them.")
            Button(onClick = { hub.deleteOldModels() }) { Text("Delete old models") }
        }
    }
    Heading("Processor cores for answers")
    Card {
        var threads by remember { mutableStateOf(hub.store.threads) }
        Choices(listOf(0, 2, 4, 6).map { it to if (it == 0) "Auto" else "$it" }, threads) { threads = it; hub.setThreads(it) }
        Note("Auto uses what was fastest on this phone, or its ${hub.cores.count} fast cores until that is known. Try 2 if the phone gets hot.")
    }
}

/** Offers the faster file of Qwen3.5 to those who have the one before it. */
@Composable
internal fun FasterQwen(hub: Hub, modifier: Modifier = Modifier) {
    val m = Models.QWEN; val dl = hub.downloads[m.id]
    Column(modifier) {
        hub.downloadProblem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (dl == null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("There is a faster ${m.name}. It takes the place of yours.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { hub.downloadFasterQwen() }) { Text("Download ${mb(m.bytes)}") }
        } else {
            Note("Faster ${m.name}: ${dl.percent}%" + (if (dl.paused) ", waiting for the network" else if (dl.checking) ", checking the file" else "") + ". You can go on asking.")
            LinearProgressIndicator(progress = { dl.percent / 100f }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** The button that downloads the [wanted] models, or how that stands. */
@Composable
internal fun ModelDownload(hub: Hub, wanted: List<ModelChoice> = hub.inUse, also: String = "") {
    hub.downloadProblem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    val missing = wanted.filter { it.id !in hub.haveModels }
    val askNotice = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    if (missing.any { hub.downloads[it.id] == null }) Button(onClick = {
        // the notification shows how far it is; the download works without it too
        if (Build.VERSION.SDK_INT >= 33) askNotice.launch(Manifest.permission.POST_NOTIFICATIONS)
        hub.download(missing)
    }) { Text((if (missing.size == 2) "Download both" else "Download$also") + " (${mb(missing.sumOf { it.bytes })})") }
    missing.forEach { m ->
        hub.downloads[m.id]?.let { dl ->
            Text("${m.name}: ${dl.percent}% of ${mb(dl.total.takeIf { it > 0 } ?: m.bytes)}" + if (dl.paused) " (waiting for the network)" else if (dl.checking) " (checking the file)" else "", style = MaterialTheme.typography.labelMedium)
            if (dl.parts.isEmpty()) LinearProgressIndicator(progress = { dl.percent / 100f }, modifier = Modifier.fillMaxWidth()) else PartsBar(dl.parts)
            if (dl.speed > 0 && !dl.checking) Note(listOf(speedText(dl.speed), timeText(dl.total - dl.done, dl.speed), "${dl.parts.count { it.done < it.length }} connections").filter { it.isNotEmpty() }.joinToString(" · "))
        }
    }
    if (missing.any { hub.downloads[it.id] != null }) TextButton(onClick = { hub.cancelDownload(missing) }) { Text("Cancel") }
}

/** Every part of a download fills up in its own place. */
@Composable
internal fun PartsBar(parts: List<PartShare>) {
    val fill = MaterialTheme.colorScheme.primary; val track = MaterialTheme.colorScheme.secondaryContainer
    Canvas(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))) {
        drawRect(track)
        parts.forEach { drawRect(fill, Offset(it.start * size.width, 0f), Size(it.done * size.width, size.height)) }
    }
}

@Composable
private fun InternetPage(hub: Hub) {
    Card {
        var web by remember { mutableStateOf(hub.store.useWeb) }
        SwitchRow("Look up small things online", web) { web = it; hub.store.useWeb = it }
        Note("Temperature, market prices, money rates, news and questions like \"who is…\", when the phone has internet. Weather and prices come straight from their source, with the time they were taken; no model ever makes them up.")
    }
    Heading("What is sent")
    Card {
        Note("Only the search words of that question, and every answer shows them:")
        listOf("Facts" to "Wikipedia", "News" to "Google News", "Weather" to "Open-Meteo, the town's name only", "Market prices" to "Yahoo Finance, the name of the index, metal or company", "Money rates" to "Frankfurter, the two currencies only").forEach { (what, where) ->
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
        Note("The AI, your chats, notes and voice stay on this phone. The models always run on this phone; no cloud AI is used. The app uses the internet to download the models, to check for updates, and to look up small things if that is on.")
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
    "llama.cpp" to "MIT", "LiteRT-LM, by Google, on Pixel 9 phones" to "Apache-2.0", "KleidiAI" to "Apache-2.0, BSD-3-Clause", "Qwen3.5 2B" to "Apache-2.0", "Gemma 4 E2B, by Google" to "Apache-2.0", "LFM2.5 350M, by Liquid AI" to "LFM Open License 1.0",
    "sherpa-onnx" to "Apache-2.0", "Parakeet 110M, by NVIDIA and Suno" to "CC-BY-4.0", "Silero VAD" to "MIT", "Whisper" to "MIT",
    "PdfBox-Android" to "Apache-2.0", "Apache Commons Compress" to "Apache-2.0",
)

@Composable
private fun UpdatesPage(hub: Hub, context: Context) {
    val u = hub.updater
    if (BuildConfig.TRIAL) {
        if (Tensor.here) Button(onClick = { hub.compareAgain() }) { Text("Speed test") }
        Text("This is a test version."); Note("It is installed beside Thunai and has its own chats and models. New versions come to Thunai itself, so uninstall this one when you have tried it."); return }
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
