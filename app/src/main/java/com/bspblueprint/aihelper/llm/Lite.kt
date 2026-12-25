package com.bspblueprint.aihelper.llm

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** One thing that was said: by whom, the words as the model gets them, and the file of a photo that goes with them. */
data class Turn(val role: String, val text: String, val photo: String? = null)

/**
 * Gemma 4 with Google's LiteRT-LM engine, on the graphics chip or the processor. Used on Pixel 9 phones only. It keeps the open chat read, so that a
 * follow-up question reads only its own words. The part that looks at photos is in the same file, and the engine loads it with the first photo.
 */
object Lite {
    private val lock = ReentrantLock()
    private var engine: Engine? = null
    private var talk: Conversation? = null
    /** What [talk] has read and written, word for word. */
    private var seen: List<Turn> = emptyList()
    private var context = 0
    @Volatile private var running: Conversation? = null
    @Volatile private var stopped = false
    /** For comparing: the engine then keeps its own count of tokens a second. Set before [load]. */
    var counts = false
    /** Tokens a second in the last answer, by the engine's own count. */
    @OptIn(ExperimentalApi::class)
    fun speed(): Speed? = lock.withLock { runCatching { talk?.getBenchmarkInfo()?.let { Speed(it.lastPrefillTokensPerSecond, it.lastDecodeTokensPerSecond) } }.getOrNull() }
    /** The threads that came with the engine. */
    @Volatile var tids = IntArray(0); private set
    val loaded get() = engine != null

    /** Loads the model. Returns null when it is ready, or why not. Slow, the first time most of all: it prepares the model for this phone and keeps that in [cache]. */
    @OptIn(ExperimentalApi::class)
    fun load(path: String, cache: File, way: Way, contextTokens: Int, photosOnGpu: Boolean = way.gpu): String? = lock.withLock {
        free()
        val before = threads()
        try {
            Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
            ExperimentalFlags.enableBenchmark = counts
            val e = Engine(EngineConfig(
                modelPath = path,
                backend = if (way.gpu) Backend.GPU() else Backend.CPU(threadCount = way.team.count),
                visionBackend = if (photosOnGpu) Backend.GPU() else Backend.CPU(),
                maxNumTokens = contextTokens,
                cacheDir = cache.apply { mkdirs() }.path,
                // adaptive: it guesses only while that is measured to be faster
                speculativeDecodingConfig = SpeculativeDecodingConfig(if (way.draft) SpeculativeDecodingMode.ADAPTIVE else SpeculativeDecodingMode.OFF),
            ))
            e.initialize()
            engine = e; context = contextTokens
            tids = (threads() - before.toSet()).toIntArray()
            null
        } catch (t: Throwable) {
            Log.w("AiHelper", "LiteRT-LM not loaded: ${way.id}", t)
            free()
            reason(t)
        }
    }

    /** What the engine says about a failure, without the places in its code. */
    fun reason(t: Throwable) = (t.message ?: t.javaClass.simpleName).replace(Regex("\\[[^\\]]*\\.(?:cc|h):\\d+\\]"), " ").replace(Regex("(?:ERROR|└|├|│|\\s)+:?\\s*"), " ").trim().take(220)

    private fun threads() = File("/proc/self/task").list().orEmpty().mapNotNull { it.toIntOrNull() }

    fun unload() { stop(); lock.withLock { free() } }

    private fun free() {
        endTalk()
        runCatching { engine?.close() }.onFailure { Log.w("AiHelper", "LiteRT-LM close", it) }
        engine = null
    }

    private fun endTalk() { runCatching { talk?.close() }; talk = null; seen = emptyList() }

    fun stop() { stopped = true; runCatching { running?.cancelProcess() } }

    private fun message(t: Turn): Message {
        val what = listOfNotNull(t.photo?.takeIf { File(it).isFile }?.let { Content.ImageFile(it) }, Content.Text(t.text))
        return if (t.role == "assistant") Message.model(t.text) else Message.user(Contents.of(what))
    }

    /** About how many tokens that is. A photo takes up to 280. */
    private fun size(turns: List<Turn>) = turns.sumOf { it.text.length / 3 + 8 + if (it.photo != null) 280 else 0 }

    /** Goes to the point in the chat after [history], reading what the model hasn't read yet. */
    private fun goTo(history: List<Turn>, maxNew: Int, temp: Float): Conversation {
        talk?.let { if (seen == history && seen.isNotEmpty()) return it }
        endTalk()
        // only the last photo goes along again: reading each takes time, and the answers about the others are in the chat
        val last = history.indexOfLast { it.photo != null }
        val c = engine!!.createConversation(ConversationConfig(
            systemInstruction = history.firstOrNull { it.role == "system" }?.let { Contents.of(it.text) },
            initialMessages = history.filter { it.role != "system" }.map { t -> message(if (t.photo != null && t !== history[last]) t.copy(photo = null) else t) },
            samplerConfig = if (temp <= 0f) SamplerConfig(topK = 1, topP = 1.0, temperature = 1.0) else SamplerConfig(topK = 40, topP = 0.9, temperature = temp.toDouble()),
            prefillPrefaceOnInit = true, maxOutputToken = maxNew, thinkingConfig = ThinkingConfig(enableThinking = false),
        ))
        talk = c; seen = history
        return c
    }

    /** Reads the open chat before the next question comes. */
    fun ready(history: List<Turn>, maxNew: Int, temp: Float) = lock.withLock {
        if (engine == null || size(history) + maxNew > context) return@withLock
        runCatching { goTo(history, maxNew, temp) }.onFailure { Log.w("AiHelper", "LiteRT-LM read ahead", it); endTalk() }
        Unit
    }

    /** Writes the answer to the last of [turns]. Slow: run it off the main thread. */
    fun chat(turns: List<Turn>, maxNew: Int, temp: Float, onText: (String) -> Boolean): ChatResult = lock.withLock {
        if (engine == null) return@withLock ChatResult(ChatResult.NO_MODEL, 0, 0, 0, 0, 0)
        if (size(turns) + minOf(maxNew, 256) > context) return@withLock ChatResult(ChatResult.TOO_LONG, 0, 0, 0, 0, 0)
        stopped = false
        val began = now(); val firstAt = AtomicLong(0); val lastAt = AtomicLong(began)
        val out = StringBuilder(); val end = CountDownLatch(1)
        var error: Throwable? = null
        try {
            val c = goTo(turns.dropLast(1), maxNew, temp)
            running = c
            if (stopped) { endTalk(); return@withLock ChatResult(ChatResult.STOPPED, 0, 0, 0, 0, 0) }
            c.sendMessageStream(message(turns.last()), object : MessageCallback {
                override fun onMessage(message: Message) {
                    val piece = message.toString()
                    lastAt.set(now())
                    if (piece.isEmpty()) return
                    firstAt.compareAndSet(0, now())
                    out.append(piece)
                    if (!stopped && !onText(piece)) stop()
                }
                override fun onDone() { end.countDown() }
                override fun onError(throwable: Throwable) { error = throwable; end.countDown() }
            })
            // a driver that hangs says nothing at all
            while (!end.await(500, TimeUnit.MILLISECONDS)) if (now() - lastAt.get() > (if (firstAt.get() == 0L) READING else SILENCE)) {
                error = IllegalStateException("no word for a long time"); runCatching { c.cancelProcess() }
                // closing it could wait for ever: it is left alone, and another way answers
                if (!end.await(5, TimeUnit.SECONDS)) { talk = null; engine = null }
                break
            }
        } catch (t: Throwable) { error = t } finally { running = null }
        val e = error
        val code = when {
            stopped || e is CancellationException -> ChatResult.STOPPED
            e != null -> { Log.w("AiHelper", "LiteRT-LM answer", e); ChatResult.FAILED }
            out.isBlank() -> ChatResult.FAILED
            else -> ChatResult.DONE
        }
        // after a stop the engine's memory of the chat can't be trusted
        if (code == ChatResult.DONE) seen = turns + Turn("assistant", out.toString()) else endTalk()
        val first = firstAt.get().takeIf { it > 0 } ?: now()
        // the engine counts other tokens than llama.cpp: words are what both have in common, three of them to four tokens
        ChatResult(code, 0, 0, (words(out) / 0.75).toInt(), first - began, now() - first).also { Log.i("AiHelper", "LiteRT-LM answer: $it") }
    }

    fun words(s: CharSequence) = Regex("\\S+").findAll(s).count()
    private fun now() = android.os.SystemClock.elapsedRealtime()
    /** How long nothing may come: while a long question is being read, and between two words. */
    private const val READING = 180_000L
    private const val SILENCE = 30_000L
}
