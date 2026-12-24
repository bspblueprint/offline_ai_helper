package com.bspblueprint.aihelper.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.R
import com.bspblueprint.aihelper.VoiceState
import com.bspblueprint.aihelper.voice.VoiceChoice
import com.bspblueprint.aihelper.voice.VoiceFiles
import com.bspblueprint.aihelper.voice.Voices

private const val TRY = "Hello. This is how I sound on your phone. Ask me anything, and I will read the answer to you."

/** Which voice reads answers aloud. */
@Composable
internal fun VoicePage(hub: Hub) {
    Card {
        Text(hub.speakingAs?.let { "Speaking now: $it" } ?: if (hub.speakerNote == null) "Starting the voice…" else "No voice yet", fontWeight = FontWeight.Medium)
        hub.speakerNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        // how the voice does on this very phone, once it has said something
        if (!hub.speaking) hub.speakerLoad()?.let { load ->
            Note("On this phone it takes %.2f s to make 1 s of speech.".format(load) + if (load > 0.9f) " That is too slow, so it will get stuck. Pick a Piper voice or the phone's own." else "")
        }
        var speak by remember { mutableStateOf(hub.store.speak) }
        SwitchRow("Read every answer aloud", speak) { speak = it; hub.store.speak = it }
        Note("Answers to spoken questions are always read aloud. English only for now.")
    }
    Heading("Fuller sound")
    Card { Voices.piper.forEach { VoiceRow(hub, it) } }
    Heading("Faster, plainer sound")
    Card {
        Voices.fast.forEach { VoiceRow(hub, it) }
        VoiceRow(hub, Voices.PHONE)
    }
    Note("Tap the triangle to hear a voice before you get it.")
    var more by remember { mutableStateOf(Voices.kokoro.any { it.id == hub.speakerChoice.id }) }
    TextButton(onClick = { more = !more }) { Text(if (more) "Hide the Kokoro voices" else "More voices: Kokoro (slow)") }
    if (more) {
        Card { Voices.kokoro.forEach { VoiceRow(hub, it) } }
        Note("Kokoro needs a very fast phone. On others it gets stuck between sentences. The five voices share one download.")
    }
}

/** Turning spoken questions into text. */
@Composable
internal fun SpeechPage(hub: Hub) {
    Card {
        Text("Speak your questions", fontWeight = FontWeight.Medium)
        Note("Needed for the microphone and the live chat. Your words are turned into text on this phone, without internet. English only for now.")
        when (val v = hub.voice) {
            VoiceState.Off -> {
                val voiceToo = hub.speakerChoice.pack?.takeIf { !hub.isOnPhone(hub.speakerChoice) && hub.voiceDownloads[it.key] == null }
                Button(onClick = { hub.enableVoice() }) { Text("Download (${mb(VoiceFiles.parakeet.bytes + (voiceToo?.bytes ?: 0))}${if (voiceToo != null) " with ${hub.speakerChoice.name}'s voice" else ""})") }
            }
            VoiceState.Loading -> Text("Starting…")
            VoiceState.Ready -> {
                Text(if (hub.oldListener) "On this phone (Whisper, the slower one)" else "On this phone", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = { hub.deleteListener() }) { Text("Delete") }
            }
            else -> Fetch(v, onRetry = { hub.enableVoice() })
        }
    }
    hub.newListener?.let {
        Card {
            Text("A faster one is on its way", fontWeight = FontWeight.Medium)
            Note("It is ${mb(VoiceFiles.parakeet.bytes)} and replaces Whisper once it has been downloaded over Wi-Fi.")
            Fetch(it, onRetry = { hub.getNewListener() }, onNow = { hub.getNewListener() })
        }
    }
}

@Composable
private fun VoiceRow(hub: Hub, v: VoiceChoice) {
    val have = remember(hub.voicesChanged, hub.voiceDownloads.size) { hub.isOnPhone(v) }
    val getting = v.pack?.let { hub.voiceDownloads[it.key] }
    val picked = hub.speakerChoice.id == v.id
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center) {
        ChoiceRow(v.name, v.about, picked, enabled = getting == null, onPick = { hub.pickVoice(v) }) {
            val playing = hub.sampling == v.id
            IconButton(onClick = { hub.sample(v) }) {
                Icon(painterResource(if (playing) R.drawable.ic_stop else R.drawable.ic_play), contentDescription = if (playing) "Stop" else "Hear ${v.name}", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            }
            when {
                getting != null -> TextButton(onClick = { hub.cancelVoice(v) }) { Text("Cancel") }
                !have -> OutlinedButton(onClick = { hub.getVoice(v) }) { Text("Get (${mb(v.pack!!.bytes)})") }
                picked -> TextButton(onClick = { hub.speak(TRY) }, enabled = hub.speakingAs != null) { Text("Try") }
                v.pack != null -> TextButton(onClick = { hub.deleteVoice(v) }) { Text("Delete") }
            }
        }
        if (getting != null && picked) Fetch(getting, onRetry = { hub.getVoice(v) }, onNow = { hub.getVoice(v) })
    }
}

/** A radio button with a name, a line about it, and a button at the end. With large text the button goes under the text, which would otherwise be squeezed. */
@Composable
internal fun ChoiceRow(name: String, about: String, picked: Boolean, enabled: Boolean, onPick: () -> Unit, button: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val beside = maxWidth / LocalDensity.current.fontScale >= 320.dp
        Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onPick), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = picked, enabled = enabled || picked, onClick = onPick)
            Column(Modifier.weight(1f)) {
                Text(name)
                Text(about, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!beside) Row(verticalAlignment = Alignment.CenterVertically) { button() }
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
