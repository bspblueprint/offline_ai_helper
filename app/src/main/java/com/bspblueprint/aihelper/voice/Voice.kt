package com.bspblueprint.aihelper.voice

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.sqrt

/** The voice files the app downloads, and which of their files it keeps. */
object VoiceFiles {
    val whisper = VoicePack(
        "whisper", "Speech to text (Whisper)",
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-base.en.tar.bz2",
        bytes = 208_576_005, readTo = 122_028_032,
        files = mapOf("base.en-encoder.int8.onnx" to 29_120_534L, "base.en-decoder.int8.onnx" to 130_669_978L, "base.en-tokens.txt" to 835_554L),
    )
    val kokoro = VoicePack(
        "kokoro", "Voice (Kokoro)",
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-multi-lang-v1_0.tar.bz2",
        bytes = 132_353_410, readTo = 121_110_528,
        files = mapOf("model.int8.onnx" to 114_202_993L, "voices.bin" to 28_200_960L, "tokens.txt" to 687L, "lexicon-us-en.txt" to 5_956_885L, "LICENSE" to 11_358L),
    )
    val packs = listOf(whisper, kokoro)
    const val WHISPER_MB = 209
    const val KOKORO_MB = 132

    /** Kokoro voices that speak English, with their speaker numbers. */
    val voices = listOf(3 to "Heart (US, woman)", 21 to "Emma (UK, woman)", 16 to "Michael (US, man)", 26 to "George (UK, man)", 6 to "Nicole (US, woman, soft)")
}

/** Records from the microphone at 16 kHz until [stop] is called, a pause after speech, or 30 seconds. */
class Recorder(private val maxSeconds: Int = 30) {
    @Volatile private var going = false
    @Volatile var level = 0f; private set
    /** True once the recording held some speech, not only background sound. */
    @Volatile var heardSpeech = false; private set

    fun stop() { going = false }

    @SuppressLint("MissingPermission") // asked for before recording starts
    suspend fun record(onLevel: (Float) -> Unit = {}): FloatArray = withContext(Dispatchers.IO) {
        val rate = 16000
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate))
        val all = ArrayList<Short>(rate * 10)
        val buf = ShortArray(rate / 10) // a tenth of a second
        var heard = 0; var quiet = 0; var frames = 0; var floor = 0f
        going = true
        rec.startRecording()
        try {
            while (going && all.size < rate * maxSeconds) {
                ensureActive()
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                var sum = 0.0
                for (i in 0 until n) { all.add(buf[i]); sum += buf[i] * buf[i].toDouble() }
                val rms = sqrt(sum / n).toFloat() / 32768f
                level = rms; onLevel(rms)
                // the room's own noise, from the first third of a second, sets how loud speech must be
                frames++
                if (frames <= 3) { floor = maxOf(floor, rms); continue }
                if (rms > maxOf(0.015f, minOf(floor * 2.5f, 0.05f))) { heard++; quiet = 0 } else quiet++
                if (heard >= 4) heardSpeech = true
                if (heardSpeech && quiet >= 12) break // 1.2 seconds of quiet after some speech
            }
        } finally {
            rec.stop(); rec.release(); going = false
        }
        FloatArray(all.size) { all[it] / 32768f }
    }
}

/** Offline speech to text with Whisper base.en (MIT), run by sherpa-onnx. */
class Listener(dir: File, threads: Int) {
    private val recognizer = OfflineRecognizer(
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
            modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = File(dir, "base.en-encoder.int8.onnx").path,
                    decoder = File(dir, "base.en-decoder.int8.onnx").path,
                    language = "en",
                ),
                tokens = File(dir, "base.en-tokens.txt").path,
                modelType = "whisper",
                numThreads = threads,
            ),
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
}

/** Offline text to speech with Kokoro (Apache-2.0), run by sherpa-onnx. */
class Speaker(dir: File, threads: Int) {
    private val tts = OfflineTts(
        config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = File(dir, "model.int8.onnx").path,
                    voices = File(dir, "voices.bin").path,
                    tokens = File(dir, "tokens.txt").path,
                    lexicon = File(dir, "lexicon-us-en.txt").path,
                    lang = "en-us",
                ),
                numThreads = threads,
            ),
        ),
    )
    private val words: Set<String> = File(dir, "lexicon-us-en.txt").useLines { lines -> lines.mapNotNull { it.substringBefore(' ').lowercase().takeIf(String::isNotEmpty) }.toHashSet() }
    @Volatile private var track: AudioTrack? = null
    @Volatile private var stopped = false

    fun knows(word: String) = word in words

    /** The sound of one sentence, and its sample rate. */
    fun synth(sentence: String, voice: Int, speed: Float = 1.0f): Pair<FloatArray, Int> =
        tts.generate(SpokenText.sentences(sentence, ::knows).joinToString(" "), voice, speed).let { it.samples to it.sampleRate }

    fun stop() {
        stopped = true
        runCatching { track?.pause(); track?.flush() }
    }

    /** Says the answer: makes the next sentence while the current one plays. */
    suspend fun say(answer: String, voice: Int, speed: Float = 1.0f) {
        val sentences = SpokenText.sentences(answer, ::knows)
        if (sentences.isEmpty()) return
        val ch = Channel<String>(Channel.UNLIMITED)
        sentences.forEach { ch.trySend(it) }
        ch.close()
        sayStream(ch, voice, speed)
    }

    /** Says sentences as they arrive, until the channel closes or [stop] is called. [onFirst] runs when the voice starts. */
    suspend fun sayStream(sentences: ReceiveChannel<String>, voice: Int, speed: Float = 1.0f, onFirst: () -> Unit = {}) = coroutineScope {
        stopped = false
        val ready = Channel<FloatArray>(2)
        val rate = tts.sampleRate()
        launch(Dispatchers.Default) {
            for (s in sentences) {
                if (stopped) break
                val audio = tts.generate(s, voice, speed)
                if (audio.samples.isNotEmpty()) ready.send(audio.samples)
            }
            ready.close()
        }
        withContext(Dispatchers.IO) {
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT) * 4)
                .build()
            track = t
            var first = true
            try {
                t.play()
                for (samples in ready) {
                    if (stopped) break
                    if (first) { first = false; onFirst() }
                    t.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                }
                if (!stopped && !first) {
                    // let the last sentence finish before the track is released
                    val pad = FloatArray(rate / 4); t.write(pad, 0, pad.size, AudioTrack.WRITE_BLOCKING)
                    t.stop()
                }
            } finally {
                track = null; t.release()
                ready.cancel()
            }
        }
    }

    fun release() = tts.release()
}
