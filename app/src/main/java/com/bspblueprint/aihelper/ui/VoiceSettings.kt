package com.bspblueprint.aihelper.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.VoiceState
import com.bspblueprint.aihelper.voice.VoiceChoice
import com.bspblueprint.aihelper.voice.VoiceFiles
import com.bspblueprint.aihelper.voice.Voices

private const val TRY = "Hello Karuna. Run dmesg, then check the I2C bus. The sensor should answer at address 48."

/** The voice part of Settings: which voice reads answers aloud, and speech to text for spoken questions. */
@Composable
internal fun VoiceSettings(hub: Hub) {
    Text("Hear the answers, and speak your questions, all offline. English only for now.", style = MaterialTheme.typography.bodyMedium)

    Text("Voice", fontWeight = FontWeight.Medium)
    Text(
        hub.speakingAs?.let { "Speaking now: $it" } ?: if (hub.speakerNote == null) "Starting the voice…" else "No voice yet",
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
    )
    hub.speakerNote?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error) }
    // how the voice does on this very phone, once it has said something
    if (!hub.speaking) hub.speakerLoad()?.let { load ->
        Text(
            "On this phone it takes %.1f s to make 1 s of speech.".format(load) + if (load > 0.9f) " That is too slow, so it will get stuck. Pick a Piper voice or the phone's own." else "",
            style = MaterialTheme.typography.labelSmall,
        )
    }
    Voices.piper.forEach { VoiceRow(hub, it) }
    VoiceRow(hub, Voices.PHONE)

    var more by remember { mutableStateOf(Voices.kokoro.any { it.id == hub.speakerChoice.id }) }
    TextButton(onClick = { more = !more }) { Text(if (more) "Hide the Kokoro voices" else "More voices: Kokoro (slow)") }
    if (more) {
        Text("Kokoro needs a very fast phone. On others it gets stuck between sentences. The five voices share one download.", style = MaterialTheme.typography.labelSmall)
        Voices.kokoro.forEach { VoiceRow(hub, it) }
    }

    var speak by remember { mutableStateOf(hub.store.speak) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Read every answer aloud", Modifier.weight(1f)); Switch(checked = speak, onCheckedChange = { speak = it; hub.store.speak = it })
    }
    Text("Answers to spoken questions are always read aloud.", style = MaterialTheme.typography.labelSmall)

    Text("Speech to text", fontWeight = FontWeight.Medium)
    when (val v = hub.voice) {
        VoiceState.Off -> {
            Text("Needed for the microphone and the live chat. Whisper turns your words into text on this phone.", style = MaterialTheme.typography.labelSmall)
            val voiceToo = hub.speakerChoice.pack?.takeIf { !hub.isOnPhone(hub.speakerChoice) && hub.voiceDownloads[it.key] == null }
            Button(onClick = { hub.enableVoice() }) { Text("Download (${mb(VoiceFiles.whisper.bytes + (voiceToo?.bytes ?: 0))}${if (voiceToo != null) " with ${hub.speakerChoice.name}'s voice" else ""})") }
        }
        VoiceState.Loading -> Text("Starting…")
        VoiceState.Ready -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text("On this phone", Modifier.weight(1f)); TextButton(onClick = { hub.deleteListener() }) { Text("Delete") }
        }
        else -> Fetch(v, onRetry = { hub.enableVoice() })
    }
    Text("Voices made with Piper (MIT) from public domain recordings; the word list comes from Kokoro (Apache-2.0).", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun VoiceRow(hub: Hub, v: VoiceChoice) {
    val have = remember(hub.voicesChanged, hub.voiceDownloads.size) { hub.isOnPhone(v) }
    val getting = v.pack?.let { hub.voiceDownloads[it.key] }
    val picked = hub.speakerChoice.id == v.id
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center) {
        val button: @Composable () -> Unit = {
            when {
                getting != null -> TextButton(onClick = { hub.cancelVoice(v) }) { Text("Cancel") }
                !have -> OutlinedButton(onClick = { hub.getVoice(v) }) { Text("Get (${mb(v.pack!!.bytes)})") }
                picked -> TextButton(onClick = { hub.speak(TRY) }, enabled = hub.speakingAs != null) { Text("Try") }
                v.pack != null -> TextButton(onClick = { hub.deleteVoice(v) }) { Text("Delete") }
            }
        }
        ChoiceRow(v.name, v.about, picked, enabled = getting == null, onPick = { hub.pickVoice(v) }, button = button)
        if (getting != null && picked) Fetch(getting, onRetry = { hub.getVoice(v) }, onNow = { hub.getVoice(v) })
    }
}

/** A radio button with a name, a line about it, and a button at the end. With large text the button goes under the text, which would otherwise be squeezed. */
@Composable
internal fun ChoiceRow(name: String, about: String, picked: Boolean, enabled: Boolean, onPick: () -> Unit, button: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val beside = maxWidth / LocalDensity.current.fontScale >= 270.dp
        Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onPick), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = picked, enabled = enabled || picked, onClick = onPick)
            Column(Modifier.weight(1f)) {
                Text(name)
                Text(about, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!beside) button()
            }
            if (beside) button()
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
