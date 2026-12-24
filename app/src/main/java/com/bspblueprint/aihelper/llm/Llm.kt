package com.bspblueprint.aihelper.llm

import android.util.Log
import androidx.annotation.Keep

/** Called from native code with each new piece of the answer, as UTF-8 bytes. Return false to stop. */
@Keep
fun interface Pieces {
    @Keep fun piece(bytes: ByteArray): Boolean
}

/** What one answer took. */
data class ChatResult(val code: Int, val promptTokens: Int, val reused: Int, val newTokens: Int, val readMs: Long, val writeMs: Long) {
    val done get() = code == DONE || code == STOPPED
    val tokensPerSecond get() = if (writeMs > 0) newTokens * 1000.0 / writeMs else 0.0

    companion object {
        const val DONE = 0
        const val STOPPED = 1
        const val NO_MODEL = -1
        const val TOO_LONG = -2
        const val FAILED = -3
    }
}

/** The small language model, run by llama.cpp on the phone's processor, or on its graphics chip when that is switched on. Everything stays on the phone. */
@Keep
object Llm {
    init {
        System.loadLibrary("aihelper")
    }

    private external fun nativeInit(libDir: String)
    private external fun nativeGpu(): String
    private external fun nativeLoad(path: String, nCtx: Int, nThreads: Int, gpu: Boolean): Int
    private external fun nativeSpeed(system: ByteArray, question: ByteArray, maxNew: Int, maxMs: Long, record: Boolean): LongArray
    private external fun nativeWarm(system: ByteArray): Int
    private external fun nativeStop()
    private external fun nativeUnload()
    private external fun nativeSystemInfo(): String
    private external fun nativeChat(roles: Array<String>, texts: Array<ByteArray>, maxNew: Int, temp: Float, callback: Pieces): LongArray

    @Volatile var loadedPath: String? = null; private set
    @Volatile private var onGpu = false

    /** Told true just before the graphics chip starts to work, and false once it is idle again. */
    @Volatile var gpuMark: ((Boolean) -> Unit)? = null
    private val marking = Any()
    private var working = 0

    private fun <T> marked(gpu: Boolean, work: () -> T): T {
        if (!gpu) return work()
        synchronized(marking) { if (working++ == 0) gpuMark?.invoke(true) }
        try { return work() } finally { synchronized(marking) { if (--working == 0) gpuMark?.invoke(false) } }
    }

    fun init(nativeLibDir: String) = nativeInit(nativeLibDir)

    /** Looks for a graphics chip that can run a model: "ok <name>", "old <Vulkan version>" or "none". The first call loads the graphics driver. */
    fun gpu(): String = marked(true) { nativeGpu() }

    /** 0 when loaded; 1 the file isn't a model it can read; 2 not enough memory; 3 the graphics chip couldn't take it. Slow: run it off the main thread. */
    fun load(path: String, contextTokens: Int, threads: Int, gpu: Boolean = false): Int {
        val r = marked(gpu || onGpu) { nativeLoad(path, contextTokens, threads, gpu) }
        onGpu = gpu && r == 0
        loadedPath = if (r == 0) path else null
        return r
    }

    /** Reads the system text ahead of the first question. Slow: run it off the main thread. */
    fun warm(system: String): Int = marked(onGpu) { nativeWarm(system.toByteArray(Charsets.UTF_8)) }

    /**
     * Times the loaded model on a fixed question. With [record] it keeps what it wrote; the next run without it writes the same
     * text again and counts how often it would have picked the same words. Slow: run it off the main thread.
     */
    fun speed(system: String, question: String, maxNew: Int, maxMs: Long, record: Boolean): Run {
        val r = marked(onGpu) { nativeSpeed(system.toByteArray(Charsets.UTF_8), question.toByteArray(Charsets.UTF_8), maxNew, maxMs, record) }
        return Run(r[0].toInt(), r[1].toInt(), r[2], r[3].toInt(), r[4], r[5].toInt())
    }

    fun unload() { marked(onGpu) { nativeUnload() }; onGpu = false; loadedPath = null }
    fun stop() = nativeStop()
    fun systemInfo(): String = nativeSystemInfo()

    /** Writes the next answer of a chat. Slow: run it off the main thread. */
    fun chat(messages: List<Pair<String, String>>, maxNew: Int, temp: Float, onText: (String) -> Boolean): ChatResult =
        marked(onGpu) { write(messages, maxNew, temp, onText) }

    private fun write(messages: List<Pair<String, String>>, maxNew: Int, temp: Float, onText: (String) -> Boolean): ChatResult {
        val r = nativeChat(
            messages.map { it.first }.toTypedArray(),
            messages.map { it.second.toByteArray(Charsets.UTF_8) }.toTypedArray(),
            maxNew, temp,
        ) { bytes -> onText(String(bytes, Charsets.UTF_8)) }
        return ChatResult(r[0].toInt(), r[1].toInt(), r[2].toInt(), r[3].toInt(), r[4], r[5]).also { Log.i("AiHelper", "answer: $it") }
    }
}
