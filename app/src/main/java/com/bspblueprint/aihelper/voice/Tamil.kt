package com.bspblueprint.aihelper.voice

import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import java.io.File

/** What is spoken in the live chat: picked with the button there, or heard. */
enum class Speaks(val id: String, val label: String) {
    Auto("auto", "Auto"), Tamil("ta", "தமிழ்"), English("en", "English");

    val next get() = entries[(ordinal + 1) % entries.size]

    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: Auto }
}

/**
 * SraVaani 1.5 by ARTPARK at IISc (MIT), in the form for sherpa-onnx. It hears Tamil with the English words in it, and writes those in English letters.
 * Why this one: see "Speech to text" in the README.
 */
object TamilFiles {
    const val KEY = "tamil"
    private const val FROM = "https://huggingface.co/SumanthBolle/SraVaani-1.5-sherpa-onnx-int8/resolve/871128932345eabad1e0510a98e61f3cc154f896/"
    /** Name to size, the biggest first. */
    val files = mapOf("encoder.int8.onnx" to 476_457_212L, "decoder.int8.onnx" to 13_785_942L, "joiner.int8.onnx" to 11_630_107L, "tokens.txt" to 294_083L)
    val bytes = files.values.sum()
    fun url(name: String) = FROM + name
    fun missing(dir: File): List<String> = files.filter { (name, size) -> File(dir, name).length() != size }.keys.toList()
    fun ready(dir: File) = missing(dir).isEmpty()
}

/** Tells Tamil from English by what was heard. */
object WhichTongue {
    /** True when enough of the letters are Tamil ones: a Tamil sentence can hold many English words, an English one has no Tamil letters. */
    fun isTamil(text: String): Boolean {
        val tamil = text.count { it in '\u0B80'..'\u0BFF' }; val latin = text.count { it in 'a'..'z' || it in 'A'..'Z' }
        return tamil > 0 && tamil * 5 >= tamil + latin
    }
    fun hasWords(text: String) = text.any(Char::isLetter)
}

/** Turns speech into text. [pause] is true when the speaker has paused or is done. */
interface Ears {
    val detector: SpeechDetector
    /** Whether it is quick enough to show words during the speech. */
    val live: Boolean
    suspend fun hear(sound: FloatArray, pause: Boolean): String
}

/**
 * Hears English and Tamil. The Tamil model writes both, each in its own letters, so what it writes also tells the language. English goes to the English model
 * all the same, because that one is right more often and four times as fast: the Tamil model only looks at the first seconds, and once more at the end. That
 * matters: more than a third of 270 Tamil questions sounded English for a moment, and 268 were Tamil when they ended. All 270 English ones stayed English.
 */
class TwoTongues(
    private val speaks: () -> Speaks,
    private val english: (FloatArray) -> String,
    /** Null when it isn't loaded. With true it is waited for. */
    private val tamil: suspend (Boolean) -> ((FloatArray) -> String)?,
) {
    private var isTamil: Boolean? = null
    private var checked = 0

    suspend fun hear(sound: FloatArray, pause: Boolean): String {
        // a new sentence
        if (sound.size < checked) { isTamil = null; checked = 0 }
        val how = speaks()
        if (how == Speaks.English) return english(sound)
        val look = how == Speaks.Tamil || when (isTamil) {
            true -> true
            null -> pause || sound.size >= checked + FIRST
            false -> pause && checked * 4 < sound.size * 3 || checked < SURE && sound.size >= checked + AGAIN
        }
        val t = if (look) tamil(pause) else null
        if (t != null) {
            if (how == Speaks.Tamil) return HeardText.fix(t(sound))
            // the last seconds are enough to tell the language of a long sentence, and don't keep someone waiting who speaks English
            val part = if (isTamil == false && sound.size > TAIL) sound.copyOfRange(sound.size - TAIL, sound.size) else sound
            var text = t(part)
            checked = sound.size
            if (WhichTongue.hasWords(text)) isTamil = WhichTongue.isTamil(text)
            if (isTamil == true) { if (part.size < sound.size) text = t(sound); return HeardText.fix(text) }
        }
        // rather nothing for a moment than English words made of Tamil sounds
        if (isTamil == null && !pause && tamil(false) != null) return ""
        return english(sound)
    }

    companion object {
        private const val RATE = 16000
        /** The language is told from this much speech. When that sounded English, it is looked at again each [AGAIN], until [SURE]. */
        const val FIRST = RATE * 6 / 5
        private const val AGAIN = RATE * 9 / 10
        private const val SURE = RATE * 27 / 10
        private const val TAIL = RATE * 4
    }
}

/**
 * How the Tamil model is loaded. Its weights are 475 MB. [Quick] keeps them in the order that the processor likes best, as a copy in the app's memory.
 * [Small] uses them as they stand in the file. Android counts those pages as free, because it can take them back and read them again, so the app doesn't
 * become big enough to be ended for it. Both write the same words. Measured on an ARM server: see "Tamil" in the README.
 */
enum class TamilRoom {
    Quick, Small;

    companion object {
        /** For [Small]: it takes 75 MB, for a moment 150 MB while it works on a usual sentence, and 340 MB on one of 28 seconds. */
        const val SMALL = 300_000_000L

        /** [free] is what Android has free, and below [low] it begins to end apps, those behind others first. From [plenty] on it may be [Quick]. Null when there isn't room for either. */
        fun of(free: Long, low: Long, plenty: Long): TamilRoom? = if (free >= plenty) Quick else if (free >= SMALL + low) Small else null
    }
}

/** The Tamil model. It takes a moment to load, and memory, so it is only there during a live chat. */
class TamilListener(dir: File, threads: Int, room: TamilRoom) {
    private val recognizer = OfflineRecognizer(
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 128),
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(encoder = encoder(dir, room).path, decoder = File(dir, "decoder.int8.onnx").path, joiner = File(dir, "joiner.int8.onnx").path),
                tokens = File(dir, "tokens.txt").path, modelType = "nemo_transducer", numThreads = threads,
                provider = "cpu:${settings(dir, room).path}",
            ),
            // without it the model leaves words out: 283 of 2,532 in a test with read Tamil, with it 101
            blankPenalty = 2f,
        ),
    )

    fun transcribe(samples: FloatArray): String {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, 16000)
            recognizer.decode(stream)
            return recognizer.getResult(stream).text.trim()
        } finally { stream.release() }
    }

    fun release() = recognizer.release()

    // the first sentence then doesn't wait until the weights have been read from the file
    init { if (room == TamilRoom.Small) transcribe(FloatArray(16000)) }

    private companion object {
        /** The model's biggest file in the form that leaves its weights where they are. It is made once, in less than a second. */
        fun encoder(dir: File, room: TamilRoom): File {
            val whole = File(dir, "encoder.int8.onnx"); val slim = File(dir, SLIM)
            if (!slim.isFile) try { SlimModel.write(whole, slim) } catch (e: Exception) {
                Log.w("AiHelper", "slim Tamil model", e)
                // whole it takes about 660 MB
                if (room == TamilRoom.Quick) return whole
                throw e
            }
            return slim
        }

        /** What sherpa-onnx passes on to ONNX Runtime. Without an arena the memory for a long sentence is given back after it: with one it stayed, up to 1.3 GB. */
        fun settings(dir: File, room: TamilRoom) = File(dir, "${room.name}.txt").apply { writeText("EnableCpuMemArena=0\nEnableMemPattern=0\n" + if (room == TamilRoom.Small) "SessionConfig.session.disable_prepacking=1\n" else "") }

        /** Belongs to this very file of the model, see [TamilFiles]: with another one it needs another name. */
        const val SLIM = "encoder.slim-1.5.onnx"
    }
}
