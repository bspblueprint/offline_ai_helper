package com.bspblueprint.aihelper.ui

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min

/** What the robot is doing. */
enum class Mood { Idle, Attentive, Thinking, Speaking }

/** One still picture of the robot. Two equal ones look the same, so nothing is drawn again. */
data class Face(
    val tilt: Float = 0f, val ears: Float = 0f, val lookX: Float = 0f, val lookY: Float = 0f,
    val eyes: Float = 1f, val open: Float = 1f, val mouth: Float = 0f, val smile: Float = 1f,
    /** Where the right hand is. */
    val handX: Float = 152f, val handY: Float = 196f,
    /** Which of the three thinking dots is lit, or -1 for no dots. */
    val dots: Int = -1,
    /** How many arcs of sound reach the ear, or -1 for none shown. */
    val sound: Int = -1,
) {
    fun towards(to: Face, part: Float): Face {
        fun mix(a: Float, b: Float) = a + (b - a) * part
        return to.copy(
            tilt = mix(tilt, to.tilt), ears = mix(ears, to.ears), lookX = mix(lookX, to.lookX), lookY = mix(lookY, to.lookY),
            eyes = mix(eyes, to.eyes), open = mix(open, to.open), mouth = mix(mouth, to.mouth), smile = mix(smile, to.smile),
            handX = mix(handX, to.handX), handY = mix(handY, to.handY),
        )
    }
}

/**
 * How the robot moves. It changes its face a few times a second and stands still in between, so the phone draws nothing then:
 * the processor belongs to the model, which is often writing at the same time.
 */
internal object Moves {
    /** How long it takes from one mood to the next, and how often it is drawn on the way. */
    const val CHANGE = 200L
    const val CHANGE_STEP = 40L

    private val syllables = floatArrayOf(0.35f, 0.9f, 0.5f, 0.15f, 0.7f, 1f, 0.4f, 0f, 0.6f, 0.25f, 0.85f, 0.45f, 0f)

    /** How often the face can change in a mood, in milliseconds. */
    fun step(mood: Mood) = when (mood) { Mood.Idle -> 60L; Mood.Attentive -> 100L; Mood.Thinking -> 100L; Mood.Speaking -> 180L }

    /** The face after [ms] in [mood]. [level] is how loud the voice is, 0 to 1. */
    fun face(mood: Mood, ms: Long, level: Float = 0f): Face {
        val open = blink(ms, if (mood == Mood.Idle) 3800 else 4600)
        return when (mood) {
            // now and then it looks around
            Mood.Idle -> Face(open = open, lookX = when (ms % 11400) { in 5400..6300 -> 0.6f; in 9300..10000 -> -0.5f; else -> 0f })
            Mood.Attentive -> Face(tilt = -5f, ears = 1f, eyes = 1.15f, open = open, smile = 0.7f, handX = 177f, handY = 124f, sound = (level * 3).toInt().coerceIn(0, 3))
            Mood.Thinking -> Face(tilt = 4f, lookX = if (ms / 2400 % 2 == 0L) 0.8f else -0.6f, lookY = -0.8f, eyes = 0.95f, open = open, smile = 0.15f, handX = 122f, handY = 149f, dots = (ms / 600 % 3).toInt())
            Mood.Speaking -> Face(open = open, mouth = syllables[(ms / step(mood) % syllables.size).toInt()])
        }
    }

    private fun blink(ms: Long, every: Long) = when (ms % every - (every - 400)) { in 0..59 -> 0.35f; in 60..179 -> 0f; in 180..239 -> 0.35f; else -> 1f }
}

/** Tells a voice from the noise of the room, by how much louder it is. */
internal class Loudness {
    private var room = 0.01f
    private var until = 0L

    /** Whether someone seems to be speaking at [now], or was a moment ago. */
    fun speaks(level: Float, now: Long): Boolean {
        room += (level - room) * if (level < room) 0.5f else 0.02f
        if (level > max(0.012f, room * 2.5f)) until = now + 700
        return now < until
    }
}

/** The face to draw now, as it moves in [mood]. Read it only while drawing: a new face then draws the robot again and nothing else. [still] is a picture that doesn't move. */
@Composable
private fun faces(mood: Mood, level: () -> Float, still: Face?): () -> Face {
    val now by rememberUpdatedState(mood)
    val loud by rememberUpdatedState(level)
    var face by remember { mutableStateOf(still ?: Moves.face(mood, 0)) }
    val moving = still == null && animationsOn()
    if (moving) LaunchedEffect(Unit) {
        var last = now; var from = face; var began = clock(); var changing = false
        while (true) {
            val m = now
            if (m != last) { last = m; from = face; began = clock(); changing = true }
            val ms = clock() - began
            changing = changing && ms < Moves.CHANGE
            val to = Moves.face(m, ms, (loud() * 10f).coerceIn(0f, 1f))
            val next = if (changing) from.towards(to, ms.toFloat() / Moves.CHANGE) else to
            // waits for the screen, so it stops when the app isn't on it; nothing is asked of the screen while the face stays the same
            if (next != face) { withFrameNanos {}; face = next }
            delay(if (changing) Moves.CHANGE_STEP else Moves.step(m))
        }
    }
    val shown = still ?: if (moving) null else Moves.face(mood, 0)
    return { shown ?: face }
}

/** The robot of the live chat. [still] is a picture of it that doesn't move. */
@Composable
fun Robot(mood: Mood, level: () -> Float, modifier: Modifier = Modifier, still: Face? = null) {
    val face = faces(mood, level, still)
    val colors = robotColors()
    val smile = remember { Path() }
    // the face is read only while drawing, and the picture is a layer of its own: a new face draws this part of the screen again and nothing else
    Canvas(modifier.graphicsLayer()) {
        val s = min(size.width / WIDTH, size.height / HEIGHT)
        withTransform({ translate((size.width - WIDTH * s) / 2, (size.height - HEIGHT * s) / 2); scale(s, s, Offset.Zero) }) {
            val f = face()
            body(f, colors)
            rotate(f.tilt, Offset(100f, 146f)) { head(f, colors, smile, antenna = true) }
            front(f, colors)
        }
    }
}

/** Only the robot's head: Thunai's mark in the chat. It looks around while it writes, and otherwise is a plain picture. */
@Composable
fun RobotHead(size: Dp, busy: Boolean = false) {
    var face by remember { mutableStateOf(Face()) }
    if (busy && animationsOn()) LaunchedEffect(Unit) {
        try {
            while (true) for (f in WRITING) { withFrameNanos {}; face = f; delay(450) }
        } finally { face = Face() }
    }
    HeadOnly(size) { face }
}

/** The robot's head with the moods of the live chat, for the bubble over other apps. */
@Composable
fun TalkingHead(mood: Mood, level: () -> Float, size: Dp, still: Face? = null) = HeadOnly(size, faces(mood, level, still))

@Composable
private fun HeadOnly(size: Dp, face: () -> Face) {
    val colors = robotColors()
    val smile = remember { Path() }
    Canvas(Modifier.size(size).graphicsLayer()) {
        // the antenna is too thin to be seen in a very small picture
        val antenna = size.value >= 28
        val top = if (antenna) 6f else 24f
        val s = this.size.minDimension / 162f
        withTransform({ scale(s, s, Offset.Zero); translate(-19f, -top) }) { head(face(), colors, smile, antenna) }
    }
}

private val WRITING = listOf(Face(lookX = -0.8f, lookY = 0.4f), Face(lookY = 0.4f), Face(lookX = 0.8f, lookY = 0.4f), Face(lookY = 0.4f, open = 0f))

private fun clock() = android.os.SystemClock.uptimeMillis()

/** False when animations are switched off in the phone's settings. */
@Composable
private fun animationsOn(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
}

// ---------------- the drawing, on a sheet of 200 by 220 ----------------

private const val WIDTH = 200f
private const val HEIGHT = 220f

private class RobotColors(light: Color, val shade: Color, val edge: Color, val ear: Color, val visor: Color, val shadow: Color) {
    val glow = Color(0xFFA6F3E6)
    val scarf = Color(0xFFF0A030)
    val scarfEnd = Color(0xFFD98518)
    val head = Brush.linearGradient(listOf(light, shade), Offset(60f, 40f), Offset(140f, 146f))
    val body = Brush.linearGradient(listOf(light, shade), Offset(66f, 150f), Offset(134f, 206f))
}

@Composable
private fun robotColors(): RobotColors {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val ear = MaterialTheme.colorScheme.primary
    return remember(dark, ear) {
        if (dark) RobotColors(Color(0xFFF1F6F4), Color(0xFFB9C8C3), Color(0xFF8FA39D), ear, Color(0xFF102522), Color.Black.copy(alpha = 0.35f))
        else RobotColors(Color.White, Color(0xFFDDE8E4), Color(0xFFB9CAC4), ear, Color(0xFF14302D), Color.Black.copy(alpha = 0.10f))
    }
}

private fun DrawScope.box(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float) =
    drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r))

private fun DrawScope.arm(fromX: Float, fromY: Float, x: Float, y: Float, c: RobotColors) {
    drawLine(c.edge, Offset(fromX, fromY), Offset(x, y), 15f, StrokeCap.Round)
    drawLine(c.shade, Offset(fromX, fromY), Offset(x, y), 12f, StrokeCap.Round)
    drawCircle(c.ear, 9f, Offset(x, y))
}

private fun DrawScope.body(f: Face, c: RobotColors) {
    drawOval(c.shadow, Offset(56f, 207f), Size(88f, 10f))
    arm(62f, 176f, 48f, 196f, c)
    drawRoundRect(c.body, Offset(64f, 150f), Size(72f, 56f), CornerRadius(24f))
    drawRoundRect(c.edge, Offset(64f, 150f), Size(72f, 56f), CornerRadius(24f), Stroke(1.5f))
    box(c.ear, 92f, 180f, 16f, 10f, 5f)
    rotate(10f, Offset(82f, 160f)) { box(c.scarfEnd, 75f, 160f, 14f, 27f, 5f) }
    box(c.scarf, 62f, 146f, 76f, 17f, 8.5f)
}

private fun DrawScope.head(f: Face, c: RobotColors, smile: Path, antenna: Boolean) {
    if (antenna) {
        drawLine(c.edge, Offset(101f, 42f), Offset(108f, 22f), 5f, StrokeCap.Round)
        drawCircle(c.scarf, 8f, Offset(110f, 17f))
    }
    for (side in SIDES) box(c.ear, 100f + side * (66f + 5f * f.ears) - 11f, 72f - 5f * f.ears, 22f, 44f, 11f)
    drawRoundRect(c.head, Offset(36f, 40f), Size(128f, 106f), CornerRadius(46f))
    drawRoundRect(c.edge, Offset(36f, 40f), Size(128f, 106f), CornerRadius(46f), Stroke(1.5f))
    box(c.visor, 48f, 57f, 104f, 74f, 33f)
    val w = 17f * f.eyes; val h = max(3.6f, 25f * f.eyes * f.open)
    for (side in SIDES) box(c.glow, 100f + side * 23f + f.lookX * 7f - w / 2, 87f + f.lookY * 8f - h / 2, w, h, min(w, h) / 2)
    val x = 100f + f.lookX * 4f; val y = 113f + f.lookY * 4f
    if (f.mouth > 0.05f) {
        val mw = 20f - 4f * f.mouth; val mh = 3.6f + 12f * f.mouth
        box(c.glow, x - mw / 2, y - mh / 2, mw, mh, min(mw, mh) / 2)
    } else {
        smile.rewind(); smile.moveTo(x - 9f, y - 2f); smile.quadraticTo(x, y - 2f + 11f * f.smile, x + 9f, y - 2f)
        drawPath(smile, c.glow, style = Stroke(3.6f, cap = StrokeCap.Round))
    }
}

private val SIDES = floatArrayOf(-1f, 1f)

/** What is in front of the head: the right arm, the dots of a thought, and the sound at the ear. */
private fun DrawScope.front(f: Face, c: RobotColors) {
    arm(138f, 176f, f.handX, f.handY, c)
    if (f.dots >= 0) for (i in 0..2) drawCircle(c.ear, 3.6f + i * 1.3f, Offset(146f + i * 15f, 33f - i * 9f), alpha = if (i == f.dots) 1f else 0.3f)
    if (f.sound >= 0) for (i in 0..2) {
        val r = 16f + i * 8f
        drawArc(c.ear, 144f, 72f, false, Offset(24f - r, 90f - r), Size(2 * r, 2 * r), if (i < f.sound) 0.9f - 0.2f * i else 0.15f, Stroke(3f, cap = StrokeCap.Round))
    }
}
