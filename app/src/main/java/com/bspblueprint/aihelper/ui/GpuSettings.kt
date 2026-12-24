package com.bspblueprint.aihelper.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.ModelState
import com.bspblueprint.aihelper.llm.GpuState

/** Settings: run the model on the graphics chip, and a test that shows whether that is faster on this phone. */
@Composable
fun GpuSettings(hub: Hub) {
    val gpu = hub.gpu
    val small = MaterialTheme.typography.labelSmall
    LaunchedEffect(gpu.closedApp) { if (!gpu.closedApp) hub.lookForGpu() }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("GPU (graphics chip)", fontWeight = FontWeight.Medium)
        gpu.note?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        when (val s = gpu.state) {
            GpuState.Unknown -> if (gpu.closedApp) OutlinedButton(onClick = { gpu.lookAgain() }) { Text("Check the GPU again") }
            GpuState.Looking -> Text("Checking this phone's GPU…", style = MaterialTheme.typography.bodySmall)
            is GpuState.Unable -> Text(s.message, style = MaterialTheme.typography.bodySmall)
            is GpuState.Able -> {
                val free = !hub.busy && !hub.callOn && gpu.testing == null && hub.model != ModelState.Loading
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Write answers on the GPU", Modifier.weight(1f))
                    Switch(checked = gpu.on, enabled = free, onCheckedChange = { hub.useGpu(it) })
                }
                Text("${s.name}. On many phones the CPU is faster for these models, so compare them first. With the GPU on, the model takes longer to start.", style = small)
                gpu.testing?.let { step ->
                    // a phone that goes to sleep slows down, which would spoil the test
                    val view = LocalView.current
                    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
                    Text(step, style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    TextButton(onClick = { hub.stopSpeedTest() }) { Text("Stop the test") }
                }
                if (gpu.testing == null) {
                    OutlinedButton(onClick = { hub.testSpeed() }, enabled = free && hub.isDownloaded(hub.choice)) { Text(if (gpu.result == null) "Compare CPU and GPU" else "Compare again") }
                    gpu.testProblem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    gpu.result?.let { r ->
                        Text(r.advice(), fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
                        r.lines().forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                        Text("Tested with ${r.model}.", style = small)
                    }
                }
            }
        }
    }
}

/** In the chat: says that the GPU was given up, until it is read. */
@Composable
fun GpuNote(hub: Hub) {
    val note = hub.gpu.note ?: return
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(note, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = { hub.gpu.clearNote() }) { Text("OK") }
    }
}
