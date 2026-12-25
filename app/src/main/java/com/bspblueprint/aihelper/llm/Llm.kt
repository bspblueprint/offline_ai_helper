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

/** The language models, two at a time, run by llama.cpp on the phone's processor. Everything stays on the phone. */
@Keep
object Llm {
    init {
        System.loadLibrary("aihelper")
    }

    private external fun nativeInit(libDir: String, only: String)
    private external fun nativeLoad(slot: Int, path: String, nCtx: Int, write: Int, read: Int, writeCores: Long, readCores: Long, noThink: Boolean, gpuLayers: Int): Int
    private external fun nativeGpu(path: String): String
    private external fun nativeLikely(slot: Int, roles: Array<String>, texts: Array<ByteArray>, given: IntArray, n: Int): IntArray
    private external fun nativeThreads(slot: Int, write: Int, read: Int, writeCores: Long, readCores: Long)
    private external fun nativeSpeed(slot: Int, read: Int, write: Int): LongArray
    private external fun nativeWarm(slot: Int, roles: Array<String>, texts: Array<ByteArray>, kept: String): Int
    private external fun nativeStop()
    private external fun nativeTids(slot: Int): IntArray
    private external fun nativeClocks(cores: IntArray, ms: Int): DoubleArray
    private external fun nativeMemory(cores: IntArray, ms: Int): Double
    private external fun nativeProgress(): Float
    private external fun nativeUnload(slot: Int)
    private external fun nativeSystemInfo(): String
    private external fun nativeChat(slot: Int, roles: Array<String>, texts: Array<ByteArray>, maxNew: Int, temp: Float, callback: Pieces): LongArray

    /** Only the first call counts. [build] is the file of the processor part to use; without it llama.cpp picks the best one for this processor. */
    fun init(nativeLibDir: String, build: String? = Tensor.PROCESSOR_BUILD.takeIf { Tensor.here && java.io.File(nativeLibDir, it).isFile }) = nativeInit(nativeLibDir, build ?: "")

    /** The threads that do the sums for the model in [slot]. */
    fun tids(slot: Int): IntArray = nativeTids(slot)
    /** The real clock of [cores] in MHz, while all of them work. */
    fun clocks(cores: List<Int>, ms: Int = 400): List<Int> = nativeClocks(cores.toIntArray(), ms).map { it.toInt() }
    /** How fast [cores] read memory together, in GB a second. */
    fun memory(cores: List<Int>, ms: Int = 600): Double = nativeMemory(cores.toIntArray(), ms)

    /** 0 when loaded; 1 the file isn't a model it can read; 2 not enough memory. Slow: run it off the main thread. */
    fun load(slot: Int, path: String, contextTokens: Int, threads: Threads, noThink: Boolean, gpuLayers: Int = 0): Int =
        nativeLoad(slot, path, contextTokens, threads.write.count, threads.read.count, threads.write.cores, threads.read.cores, noThink, gpuLayers)

    fun load(slot: Int, path: String, contextTokens: Int, threads: Int, noThink: Boolean): Int = load(slot, path, contextTokens, Threads(Team(threads), Team(threads)), noThink)

    /** Makes the graphics chip usable, with the library [path]. Its name, or null when the phone's chip or driver can't do it. */
    fun gpu(path: String): String? = nativeGpu(path).ifEmpty { null }

    /** The most likely words of an answer, as numbers, to compare two ways to run a model. With [given], each step goes on from the given word. */
    fun likely(slot: Int, chat: List<Pair<String, String>>, given: IntArray = IntArray(0), n: Int = 24): IntArray =
        nativeLikely(slot, chat.map { it.first }.toTypedArray(), chat.map { it.second.toByteArray(Charsets.UTF_8) }.toTypedArray(), given, n)

    /** Changes the threads of a loaded model. */
    fun use(slot: Int, t: Threads) = nativeThreads(slot, t.write.count, t.read.count, t.write.cores, t.read.cores)

    /** Tokens a second, read and written, as the model is set now. Null when it was stopped. The open chat stays read. Slow. */
    fun speed(slot: Int, read: Int, write: Int): Speed? = nativeSpeed(slot, read, write).takeIf { it.size == 2 && it[0] > 0 && it[1] > 0 }?.let { Speed(read * 1e6 / it[0], write * 1e6 / it[1]) }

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
