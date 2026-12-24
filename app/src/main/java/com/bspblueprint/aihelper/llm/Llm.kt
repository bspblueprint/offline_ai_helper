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
    private external fun nativeLoad(slot: Int, path: String, nCtx: Int, nThreads: Int): Int
    private external fun nativeWarm(slot: Int, system: ByteArray, kept: String): Int
    private external fun nativeStop()
    private external fun nativeCancelLoad()
    private external fun nativeUnload(slot: Int)
    private external fun nativeSystemInfo(): String
    private external fun nativeChat(slot: Int, roles: Array<String>, texts: Array<ByteArray>, maxNew: Int, temp: Float, callback: Pieces): LongArray

    /** The model for everyday questions, and the place beside it for a bigger one. */
    const val EVERYDAY = 0
    const val BIG = 1

    private val paths = java.util.concurrent.atomic.AtomicReferenceArray<String?>(2)
    fun loadedPath(slot: Int = EVERYDAY): String? = paths.get(slot)
    fun init(nativeLibDir: String) = nativeInit(nativeLibDir)

    /** 0 when loaded; 1 the file isn't a model it can read; 2 not enough memory. Slow: run it off the main thread. */
    fun load(path: String, contextTokens: Int, threads: Int, slot: Int = EVERYDAY): Int {
        val r = nativeLoad(slot, path, contextTokens, threads)
        paths.set(slot, if (r == 0) path else null)
        return r
    }

    /** Reads the system text ahead of the first question, or takes over what was kept in [kept] when it was read before (1 then). Slow: run it off the main thread. */
    fun warm(system: String, slot: Int = EVERYDAY, kept: String = ""): Int = nativeWarm(slot, system.toByteArray(Charsets.UTF_8), kept)

    fun unload(slot: Int = EVERYDAY) { nativeUnload(slot); paths.set(slot, null) }
    fun stop() = nativeStop()
    /** Gives up a model that is being loaded, so that another one can be loaded at once. */
    fun cancelLoad() = nativeCancelLoad()
    fun systemInfo(): String = nativeSystemInfo()

    /** Writes the next answer of a chat. Slow: run it off the main thread. */
    fun chat(messages: List<Pair<String, String>>, maxNew: Int, temp: Float, slot: Int = EVERYDAY, onText: (String) -> Boolean): ChatResult {
        val r = nativeChat(
            slot,
            messages.map { it.first }.toTypedArray(),
            messages.map { it.second.toByteArray(Charsets.UTF_8) }.toTypedArray(),
            maxNew, temp,
        ) { bytes -> onText(String(bytes, Charsets.UTF_8)) }
        return ChatResult(r[0].toInt(), r[1].toInt(), r[2].toInt(), r[3].toInt(), r[4], r[5]).also { Log.i("AiHelper", "answer: $it") }
    }
}
