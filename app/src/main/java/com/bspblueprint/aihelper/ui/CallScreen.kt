package com.bspblueprint.aihelper.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.aihelper.Hub
import kotlin.math.PI
import kotlin.math.sin

/** The live voice chat: a glowing orb that listens, thinks and speaks, with what was said under it. */
@Composable
fun CallScreen(hub: Hub) {
    val phase = hub.callPhase
    val t = rememberInfiniteTransition(label = "orb")
    val breath by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
    val spin by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(3000)), label = "spin")
    val level by animateFloatAsState((hub.micLevel * 10f).coerceIn(0f, 1f), tween(120), label = "level")
    val accent = MaterialTheme.colorScheme.primary
    // A Surface, not a plain box: this screen lies over the rest of the app, and only a Surface gives text without a
    // colour of its own the theme's colour. Without one that text is black, which can't be read on the dark theme.
    Surface(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) {}, color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Live chat · offline", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(260.dp).clip(CircleShape).clickable(enabled = phase == Hub.CallPhase.Speaking || phase == Hub.CallPhase.Thinking) { hub.interrupt() },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2, size.height / 2)
                    val base = size.minDimension * 0.30f
                    val grow = when (phase) {
                        Hub.CallPhase.Listening -> 0.10f * breath + 0.35f * level
                        Hub.CallPhase.Hearing, Hub.CallPhase.Thinking -> 0.06f * breath
                        Hub.CallPhase.Speaking -> 0.12f + 0.08f * sin(spin * 3)
                    }
                    // soft halo
                    drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.35f), Color.Transparent), c, base * (1.9f + grow)), base * (1.9f + grow), c)
                    // the orb, with light moving across it while it thinks or speaks
                    val shift = if (phase == Hub.CallPhase.Listening) 0f else sin(spin) * base * 0.35f
                    drawCircle(
                        Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f), accent, accent.copy(alpha = 0.75f)), Offset(c.x - base * 0.35f + shift, c.y - base * 0.4f), base * (1.6f + grow)),
                        base * (1f + grow), c,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                when (phase) {
                    Hub.CallPhase.Listening -> if (hub.callHeard.isEmpty()) "Go ahead, I'm listening" else "Listening…"
                    Hub.CallPhase.Hearing -> "Getting your words…"
                    Hub.CallPhase.Thinking -> "Thinking…"
                    Hub.CallPhase.Speaking -> "Speaking · tap the circle to cut in"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.weight(1f))
            if (hub.callHeard.isNotEmpty()) Text("You: " + hub.callHeard, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            if (hub.callReply.isNotEmpty()) Text(hub.callReply.replace(Regex("```[\\s\\S]*?(```|$)"), "[command on screen]").takeLast(220), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(28.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Box(
                    Modifier.size(68.dp).clip(CircleShape).background(Color(0xFFD93B3B)).clickable { hub.endCall() },
                    contentAlignment = Alignment.Center,
                ) { Text("✕", color = Color.White, fontSize = 26.sp) }
            }
            Text("End", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
