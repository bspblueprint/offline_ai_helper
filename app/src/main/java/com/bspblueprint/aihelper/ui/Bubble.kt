package com.bspblueprint.aihelper.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.R
import com.bspblueprint.aihelper.TalkService
import kotlin.math.hypot

/** The live chat while another app is in front: a small robot that floats over it. A tap on it goes back to Thunai, the red button ends the chat, and it can be pushed aside. */
class Bubble(private val context: Context, private val hub: Hub) : SavedStateRegistryOwner {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val life = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = life
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    private val frame = Frame()
    private var glide: ValueAnimator? = null
    private val wide get() = context.resources.displayMetrics.widthPixels
    private val high get() = context.resources.displayMetrics.heightPixels
    // never the keyboard's window: typing in the other app goes on
    private val at = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.LEFT; x = if (onRight) wide else 0; y = (high * down).toInt(); title = TITLE; accessibilityTitle = TITLE }

    /** False if Android didn't take it. The notification is there in any case. */
    fun show(): Boolean {
        saved.performRestore(null)
        frame.setViewTreeLifecycleOwner(this); frame.setViewTreeSavedStateRegistryOwner(this)
        frame.addView(ComposeView(context).apply {
            setContent {
                AppTheme(hub.theme) {
                    BubbleView(hub.callPhase, hub.callWaits, { hub.micLevel }, onOpen = { context.startActivity(TalkService.back(context)) }, onEnd = { hub.endCall() })
                }
            }
        })
        life.currentState = Lifecycle.State.RESUMED
        return try { windows.addView(frame, at); true } catch (e: Exception) { Log.w("AiHelper", "bubble", e); life.currentState = Lifecycle.State.DESTROYED; false }
    }

    fun remove() {
        glide?.cancel()
        runCatching { windows.removeViewImmediate(frame) }
        life.currentState = Lifecycle.State.DESTROYED
    }

    private fun move(x: Int, y: Int) {
        at.x = x.coerceIn(0, maxOf(0, wide - frame.width)); at.y = y.coerceIn(0, maxOf(0, high - frame.height))
        if (frame.isAttachedToWindow) windows.updateViewLayout(frame, at)
    }

    private fun side() = if (onRight) wide - frame.width else 0

    /** To the nearer side of the screen, where it covers the least. */
    private fun aside() {
        onRight = at.x + frame.width / 2 > wide / 2
        down = at.y / high.toFloat()
        glide?.cancel()
        glide = ValueAnimator.ofInt(at.x, side()).apply { duration = 180; addUpdateListener { move(it.animatedValue as Int, at.y) }; start() }
    }

    /** Takes over a touch once it moves, and leaves the taps to the buttons. It goes by the place on the screen, because the window itself moves. */
    private inner class Frame : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var touchX = 0f; private var touchY = 0f
        private var fromX = 0; private var fromY = 0
        private var pushed = false

        private fun follow(e: MotionEvent) {
            if (!pushed && hypot(e.rawX - touchX, e.rawY - touchY) > slop) pushed = true
            if (pushed) move(fromX + (e.rawX - touchX).toInt(), fromY + (e.rawY - touchY).toInt())
        }

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { glide?.cancel(); touchX = e.rawX; touchY = e.rawY; fromX = at.x; fromY = at.y; pushed = false }
                MotionEvent.ACTION_MOVE -> follow(e)
            }
            return pushed
        }

        @SuppressLint("ClickableViewAccessibility") // the taps are the buttons'
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> follow(e)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (pushed) aside(); pushed = false }
            }
            return true
        }

        // its size is known only now, and changes with the size of the text
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); post { move(side(), at.y) } }

        /** The phone was turned: the same side, at the same part of the height. */
        override fun onConfigurationChanged(new: Configuration?) { super.onConfigurationChanged(new); post { move(side(), (high * down).toInt()) } }
    }

    companion object {
        // where it was put last, for as long as the app runs
        private var onRight = true
        private var down = 0.3f

        private const val TITLE = "Thunai live chat"

        /** Whether Android lets Thunai show over other apps. */
        fun allowed(context: Context) = Settings.canDrawOverlays(context)
    }
}

@Composable
internal fun BubbleView(phase: Hub.CallPhase, waits: Boolean, level: () -> Float, onOpen: () -> Unit, onEnd: () -> Unit, still: Face? = null) {
    val voice = phase == Hub.CallPhase.Listening && still == null && !waits && hearsAVoice(level)
    val (mood, says) = when {
        waits -> Mood.Idle to "Paused"
        phase == Hub.CallPhase.Listening -> (if (voice) Mood.Attentive else Mood.Idle) to "Listening"
        phase == Hub.CallPhase.Speaking -> Mood.Speaking to "Speaking"
        else -> Mood.Thinking to "Thinking"
    }
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                Modifier.clickable(onClickLabel = "Go back to the live chat", onClick = onOpen).semantics { contentDescription = "Thunai's live chat" }
                    .widthIn(min = 72.dp).padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // closed eyes while it doesn't listen
                TalkingHead(mood, level, 46.dp, if (waits) Face(open = 0f, smile = 0.3f) else still)
                Text(says, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Box(Modifier.clickable(onClick = onEnd).size(width = 72.dp, height = 50.dp).semantics { contentDescription = "End live chat" }, contentAlignment = Alignment.Center) {
                Surface(shape = CircleShape, color = EndRed, contentColor = Color.White, modifier = Modifier.size(36.dp)) {
                    Box(contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_close), contentDescription = null, modifier = Modifier.size(20.dp)) }
                }
            }
        }
    }
}

/** In the live chat, until the bubble is allowed or turned down: what it is for, and the way to Android's page for it. */
@Composable
internal fun BubbleOffer(hub: Hub) {
    val context = LocalContext.current
    fun open(action: String) { runCatching { context.startActivity(Intent(action, Uri.parse("package:${context.packageName}"))) }.onFailure { Log.w("AiHelper", action, it) } }
    val again = hub.askedForBubble
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (again) "Not allowed yet. If Android called it a restricted setting, open App info, tap the three dots, then Allow restricted settings, and try again."
            else "To talk in other apps too, let Thunai show a small bubble over them. Android asks once: find Thunai there and switch it on.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Row {
            TextButton(onClick = { hub.offerBubble(false) }) { Text("Not now") }
            if (again) TextButton(onClick = { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }) { Text("App info") }
            TextButton(onClick = { hub.askedForBubble = true; open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION) }) { Text(if (again) "Try again" else "Allow the bubble") }
        }
    }
}
