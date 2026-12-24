package com.bspblueprint.aihelper.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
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
