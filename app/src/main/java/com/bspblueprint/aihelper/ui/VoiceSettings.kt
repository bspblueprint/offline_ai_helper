package com.bspblueprint.aihelper.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.VoiceState
import com.bspblueprint.aihelper.voice.TamilFiles
import com.bspblueprint.aihelper.voice.TamilVoice
import com.bspblueprint.aihelper.voice.TamilVoices
import com.bspblueprint.aihelper.voice.Tongue
import com.bspblueprint.aihelper.voice.VoiceFiles

private const val TRY = "Hello. This is how I sound on your phone. Ask me anything, and I will read the answer to you."

/** The voice that reads answers aloud: the phone's own, in English and Tamil. */
@Composable
internal fun VoicePage(hub: Hub) {
    Card {
        Text(hub.speakingAs ?: if (hub.tongues == null) "Starting the voice…" else "No voice yet", fontWeight = FontWeight.Medium)
        hub.speakerNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        val online = hub.tamilVoices.any { it.name == hub.tamilVoice && it.online }
        Note("Each sentence is read in its own language. " + if (online) "The Tamil voice you picked needs the internet." else "It works offline, and nothing is sent.")
        hub.tongues?.let { here -> Tongue.entries.forEach { t -> TongueRow(hub, t, t in here) } }
        TextButton(onClick = { hub.getVoices() }) { Text("Open Android's voice downloads") }
        hub.spokeAfter?.let { Note("The last time, the first word was heard after %.1f seconds.".format(it)) }
    }
    if (hub.tamilVoices.size > 1) TamilVoiceCard(hub.tamilVoices, hub.tamilVoice, onPick = { hub.chooseTamil(it) }, onPlay = { hub.tryTamil(it) }, onGet = { hub.getVoices() })
    Card {
        var speak by remember { mutableStateOf(hub.store.speak) }
        SwitchRow("Read every answer aloud", speak) { speak = it; hub.store.speak = it }
        Note("Answers to spoken questions are always read aloud.")
    }
}

@Composable
private fun TongueRow(hub: Hub, t: Tongue, here: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(t.title)
            if (here) Note("On this phone") else Text("Not on this phone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (here) TextButton(onClick = { hub.speak(if (t == Tongue.Tamil) Hub.TRY_TAMIL else TRY) }) { Text("Try") } else OutlinedButton(onClick = { hub.getVoices() }) { Text("Get it") }
    }
}

/** Who reads Tamil: every Tamil voice of the phone, each with a button to hear it. */
@Composable
internal fun TamilVoiceCard(voices: List<TamilVoice>, inUse: String?, onPick: (TamilVoice) -> Unit, onPlay: (TamilVoice) -> Unit, onGet: () -> Unit) = Card {
    Text("Tamil voice", fontWeight = FontWeight.Medium)
    Note("Pick who reads Tamil in Thunai. The phone's own setting doesn't change this.")
    val titles = TamilVoices.titles(voices)
    voices.forEach { v ->
        val title = titles.getValue(v.name)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).selectable(v.name == inUse, enabled = v.here || v.online, role = Role.RadioButton) { onPick(v) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = v.name == inUse, onClick = null, enabled = v.here || v.online)
                Column(Modifier.padding(start = 12.dp)) { Text(title); Note(if (v.online) "Needs internet" else if (v.here) "On this phone" else "Not downloaded") }
            }
            if (v.here || v.online) TextButton(onClick = { onPlay(v) }, modifier = Modifier.semantics { contentDescription = "Play $title" }) { Text("Play") }
            else TextButton(onClick = onGet) { Text("Get it") }
        }
    }
    if (voices.any { it.online }) Note("A voice that needs internet gets the text it reads sent to its maker, for example Google. Without internet, the voice on the phone reads.")
}

/** Turning spoken questions into text. */
@Composable
internal fun SpeechPage(hub: Hub) {
    Card {
        Text("Speak your questions", fontWeight = FontWeight.Medium)
        Note("Needed for the microphone and the live chat. Your words are turned into text on this phone, without internet. The microphone hears English.")
        when (val v = hub.voice) {
            VoiceState.Off -> {
                Button(onClick = { hub.enableVoice() }) { Text("Download (${mb(VoiceFiles.parakeet.bytes)})") }
            }
            VoiceState.Loading -> Text("Starting…")
            VoiceState.Ready -> {
                Text(if (hub.oldListener) "On this phone (Whisper, the slower one)" else "On this phone", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = { hub.deleteListener() }) { Text("Delete") }
            }
            else -> Fetch(v, onRetry = { hub.enableVoice() })
        }
    }
    Card {
        Text("Tamil in the live chat", fontWeight = FontWeight.Medium)
        Note("In the live chat you can then speak Tamil, English or both, and Thunai answers in the same language. It hears which one you speak; the button next to End can also fix it.")
        hub.tamilProblem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        val d = hub.tamilDownload
        if (hub.tamilReady) {
            Text("On this phone", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            TextButton(onClick = { hub.deleteTamil() }, enabled = !hub.callOn) { Text("Delete, and free ${mb(TamilFiles.bytes)}") }
        } else if (d != null) {
            Text("Downloading: ${d.percent}%" + if (d.paused) " (waiting for the network)" else if (d.checking) " (checking the file)" else "", style = MaterialTheme.typography.labelMedium)
            LinearProgressIndicator(progress = { d.percent / 100f }, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = { hub.deleteTamil() }) { Text("Cancel") }
        } else Button(onClick = { hub.downloadTamil() }) { Text("Download (${mb(TamilFiles.bytes)})") }
        Note("It takes 150 to 500 MB of memory, only during a live chat: less when the phone has little free.")
    }
    hub.newListener?.let {
        Card {
            Text("A faster one is on its way", fontWeight = FontWeight.Medium)
            Note("It is ${mb(VoiceFiles.parakeet.bytes)} and replaces Whisper once it has been downloaded over Wi-Fi.")
            Fetch(it, onRetry = { hub.getNewListener() }, onNow = { hub.getNewListener() })
        }
    }
}

/** How a download stands. [onNow] starts it again without waiting for Wi-Fi. */
@Composable
private fun Fetch(s: VoiceState, onRetry: () -> Unit, onNow: (() -> Unit)? = null) {
    when (s) {
        is VoiceState.Downloading -> {
            Text("Downloading: ${s.percent}%" + if (s.paused) " (waiting for the network)" else "", style = MaterialTheme.typography.labelMedium)
            LinearProgressIndicator(progress = { s.percent / 100f }, modifier = Modifier.fillMaxWidth())
            if (s.paused && onNow != null) TextButton(onClick = onNow) { Text("Download now") }
        }
        is VoiceState.Unpacking -> {
            Text("Unpacking: ${s.percent}%. Keep the app open.", style = MaterialTheme.typography.labelMedium)
            LinearProgressIndicator(progress = { s.percent / 100f }, modifier = Modifier.fillMaxWidth())
        }
        is VoiceState.Problem -> { Text(s.message, color = MaterialTheme.colorScheme.error); Button(onClick = onRetry) { Text("Try again") } }
        else -> Text("Starting…")
    }
}
