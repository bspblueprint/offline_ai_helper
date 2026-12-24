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

/** The two language models, run by llama.cpp on the phone's processor. Everything stays on the phone. */
@Keep
object Llm {
    init {
        System.loadLibrary("aihelper")
    }

    private external fun nativeInit(libDir: String)
    private external fun nativeLoad(slot: Int, path: String, nCtx: Int, nThreads: Int, noThink: Boolean): Int
    private external fun nativeWarm(slot: Int, roles: Array<String>, texts: Array<ByteArray>, kept: String): Int
    private external fun nativeStop()
    private external fun nativeProgress(): Float
    private external fun nativeUnload(slot: Int)
    private external fun nativeSystemInfo(): String
    private external fun nativeChat(slot: Int, roles: Array<String>, texts: Array<ByteArray>, maxNew: Int, temp: Float, callback: Pieces): LongArray

    fun init(nativeLibDir: String) = nativeInit(nativeLibDir)

    /** 0 when loaded; 1 the file isn't a model it can read; 2 not enough memory. Slow: run it off the main thread. */
    fun load(slot: Int, path: String, contextTokens: Int, threads: Int, noThink: Boolean): Int = nativeLoad(slot, path, contextTokens, threads, noThink)

    /**
     * Reads what every question begins with ahead of the first one: the instructions, and examples if there are any. Or takes over what was
     * kept in [kept] when it was read before (1 then). Slow: run it off the main thread.
     */
    fun warm(slot: Int, start: List<Pair<String, String>>, kept: String = ""): Int =
        nativeWarm(slot, start.map { it.first }.toTypedArray(), start.map { it.second.toByteArray(Charsets.UTF_8) }.toTypedArray(), kept)

    fun warm(slot: Int, system: String, kept: String = ""): Int = warm(slot, listOf("system" to system), kept)

    fun unload(slot: Int) = nativeUnload(slot)
    fun stop() = nativeStop()
    /** How much of the model that is being loaded has been loaded, from 0 to 1. */
    fun progress(): Float = nativeProgress()
    fun systemInfo(): String = nativeSystemInfo()

    /** Writes the next answer of a chat, or with [maxNew] 0 only reads the chat. Slow: run it off the main thread. */
    fun chat(slot: Int, messages: List<Pair<String, String>>, maxNew: Int, temp: Float, onText: (String) -> Boolean): ChatResult {
        val r = nativeChat(
            slot,
            messages.map { it.first }.toTypedArray(),
            messages.map { it.second.toByteArray(Charsets.UTF_8) }.toTypedArray(),
            maxNew, temp,
        ) { bytes -> onText(String(bytes, Charsets.UTF_8)) }
        return ChatResult(r[0].toInt(), r[1].toInt(), r[2].toInt(), r[3].toInt(), r[4], r[5]).also { Log.i("AiHelper", "answer: $it") }
    }
}
