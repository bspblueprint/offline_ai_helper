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

/** The small language model, run by llama.cpp on the phone's processor. Everything stays on the phone. */
@Keep
object Llm {
    init {
        System.loadLibrary("aihelper")
    }

    private external fun nativeInit(libDir: String)
    private external fun nativeLoad(path: String, nCtx: Int, nThreads: Int): Int
    private external fun nativeWarm(system: ByteArray): Int
    private external fun nativeStop()
    private external fun nativeUnload()
    private external fun nativeSystemInfo(): String
    private external fun nativeChat(roles: Array<String>, texts: Array<ByteArray>, maxNew: Int, temp: Float, callback: Pieces): LongArray

    @Volatile var loadedPath: String? = null; private set

    fun init(nativeLibDir: String) = nativeInit(nativeLibDir)

    /** 0 when loaded; 1 the file isn't a model it can read; 2 not enough memory. Slow: run it off the main thread. */
    fun load(path: String, contextTokens: Int, threads: Int): Int {
        val r = nativeLoad(path, contextTokens, threads)
        loadedPath = if (r == 0) path else null
        return r
    }

    /** Reads the system text ahead of the first question. Slow: run it off the main thread. */
    fun warm(system: String): Int = nativeWarm(system.toByteArray(Charsets.UTF_8))

    fun unload() { nativeUnload(); loadedPath = null }
    fun stop() = nativeStop()
    fun systemInfo(): String = nativeSystemInfo()

    /** Writes the next answer of a chat. Slow: run it off the main thread. */
    fun chat(messages: List<Pair<String, String>>, maxNew: Int, temp: Float, onText: (String) -> Boolean): ChatResult {
        val r = nativeChat(
            messages.map { it.first }.toTypedArray(),
            messages.map { it.second.toByteArray(Charsets.UTF_8) }.toTypedArray(),
            maxNew, temp,
        ) { bytes -> onText(String(bytes, Charsets.UTF_8)) }
        return ChatResult(r[0].toInt(), r[1].toInt(), r[2].toInt(), r[3].toInt(), r[4], r[5]).also { Log.i("AiHelper", "answer: $it") }
    }
}
