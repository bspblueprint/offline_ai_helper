package com.bspblueprint.aihelper.voice

import android.annotation.SuppressLint
import android.content.res.AssetManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.sqrt

/** The voice files the app downloads, and which of their files it keeps. */
object VoiceFiles {
    /** Parakeet 110M by NVIDIA and Suno (CC-BY-4.0). Why this one: see "Speech to text" in the README. */
    val parakeet = VoicePack(
        "parakeet", "Speech to text",
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet_tdt_transducer_110m-en-36000-int8.tar.bz2",
        bytes = 108_035_095, readTo = 107_800_000,
        files = mapOf("tokens.txt" to 9_953L, "joiner.int8.onnx" to 1_411_403L, "decoder.int8.onnx" to 3_955_863L, "encoder.int8.onnx" to 131_113_202L),
    )
    /** What the app used before Parakeet. It still works until Parakeet has arrived, and is then deleted. */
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

/** Where sound comes from: the microphone, or a recording in a test. 16 kHz, one channel. */
interface Sound {
    fun start()
    /** Waits for the next samples and says how many came. 0 or less when there are none. */
    fun read(into: ShortArray): Int
    fun stop()
}

@SuppressLint("MissingPermission") // asked for before recording starts
class Microphone : Sound {
    private val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    private val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 32000))
    override fun start() = rec.startRecording()
    override fun read(into: ShortArray) = rec.read(into, 0, into.size)
    override fun stop() { runCatching { rec.stop() }; rec.release() }
}

/** Brings soft speech up to the loudness the speech detector expects: it misses someone who whispers or holds the phone far away. */
class Louder {
    private var peak = 0f
    fun reset() { peak = 0f }

    fun of(window: FloatArray): FloatArray {
        val loud = sqrt(window.sumOf { it * it.toDouble() } / window.size).toFloat()
        // falls slowly, over seconds, so that a pause isn't blown up into noise
        peak = maxOf(loud, peak * 0.995f)
        val gain = (WANTED / maxOf(peak, 0.002f)).coerceIn(1f, 20f)
        return FloatArray(window.size) { (window[it] * gain).coerceIn(-1f, 1f) }
    }

    private companion object { const val WANTED = 0.08f }
}

/** Tells speech from other sound with Silero VAD (MIT), which hears soft speech and isn't fooled by a noisy room as a loudness check is. */
class SpeechDetector(assets: AssetManager) {
    private val vad = Vad(assets, VadModelConfig(SileroVadModelConfig(model = "silero_vad.onnx", threshold = 0.4f, minSilenceDuration = 0.1f, minSpeechDuration = 0.05f, windowSize = WINDOW, maxSpeechDuration = 100f)))

    private val louder = Louder()

    fun reset() { vad.reset(); louder.reset() }

    /** Whether there is speech at the end of what it has been given. [window] holds [WINDOW] samples. */
    fun hears(window: FloatArray): Boolean {
        vad.acceptWaveform(louder.of(window))
        val now = vad.isSpeechDetected()
        while (!vad.empty()) vad.pop() // the app keeps the sound itself
        return now
    }

    fun release() = vad.release()

    companion object { const val WINDOW = 512 }
}

/**
 * Takes down one spoken question while it is being said. The words so far are worked out again and again during the speech, so they show
 * at once, and by the time a pause has shown that the question is over its text is usually ready.
 */
class Hearing(private val listener: Listener, private val sound: Sound, private val maxSeconds: Int = 60) {
    @Volatile private var going = true
    @Volatile private var stopped = false
    @Volatile private var text = ""
    private val turn = Turn(SpeechDetector.WINDOW)
    private var samples = FloatArray(RATE * 10)
    private var size = 0

    /** How long the last words took after the recording had ended, and how often the words were worked out before that. For tests. */
    var waitedMs = 0L; private set
    var updates = 0; private set
    var firstWordsAt = -1; private set

    /** Ends the recording now; what was said is still turned into text. */
    fun stop() { stopped = true; going = false }

    suspend fun run(onLevel: (Float) -> Unit = {}, onEnd: () -> Unit = {}, onText: (String) -> Unit = {}): String = coroutineScope {
        val recording = async(Dispatchers.IO) { record(onLevel); ended = System.nanoTime(); onEnd() }
        withContext(Dispatchers.Default) {
            var kept = ""      // text of the part before a pause in a long question; it isn't worked out again
            var from = -1      // where the part that is still worked out begins
            var done = 0       // how far the text goes
            while (true) {
                ensureActive()
                val over = recording.isCompleted
                val part = synchronized(turn) {
                    // someone who presses stop meant to say something, however soft
                    if (from < 0) { if (turn.started) from = maxOf(0, turn.began - RATE * 3 / 10) else if (over && stopped && size > RATE / 2) from = 0 }
                    val end = if (turn.started) minOf(size, turn.lastSpeech + RATE / 4) else size
                    val fresh = end - done
                    val quiet = turn.quietMs
                    if (from < 0 || fresh <= 0 || !(over || listener.live && (fresh >= RATE * 3 / 10 || quiet >= 250))) null
                    else Triple(samples.copyOfRange(from, end), end, quiet)
                }
                if (part == null) { if (over) break; delay(30); continue }
                val (sound, end, quiet) = part
                val new = listener.transcribe(sound)
                done = end
                text = (kept + " " + new).trim()
                if (text.isNotEmpty() && firstWordsAt < 0) firstWordsAt = synchronized(turn) { size } * 1000 / RATE
                if (!over) updates++
                onText(text)
                if (!over && end - from > RATE * 8 && quiet >= 250) { kept = text; from = end }
            }
            recording.await()
        }
        waitedMs = (System.nanoTime() - ended) / 1_000_000
        text
    }

    @Volatile private var ended = 0L

    private suspend fun record(onLevel: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val buf = ShortArray(SpeechDetector.WINDOW)
        val window = FloatArray(SpeechDetector.WINDOW)
        var filled = 0; var frame = 0
        listener.detector.reset()
        sound.start()
        try {
            while (going && size < RATE * maxSeconds) {
                ensureActive()
                val n = sound.read(buf)
                if (n <= 0) { delay(5); continue }
                var sum = 0.0
                for (i in 0 until n) {
                    val v = buf[i] / 32768f
                    sum += v * v.toDouble()
                    window[filled++] = v
                    if (filled < window.size) continue
                    filled = 0
                    val speech = listener.detector.hears(window)
                    synchronized(turn) {
                        if (size + window.size > samples.size) samples = samples.copyOf(samples.size * 2)
                        window.copyInto(samples, size); size += window.size
                        turn.feed(speech)
                    }
                }
                if (frame++ % 3 == 0) onLevel(sqrt(sum / n).toFloat())
                if (synchronized(turn) { turn.over(text) }) break
            }
        } finally { sound.stop(); going = false }
    }

    private companion object { const val RATE = 16000 }
}

/** Offline speech to text, run by sherpa-onnx: Parakeet, or Whisper where an older version of the app left it. */
class Listener(dir: File, threads: Int, assets: AssetManager) {
    val detector = SpeechDetector(assets)
    private val whisper = !VoiceFiles.parakeet.ready(dir)
    /** Whether it is quick enough to show words during the speech. */
    val live get() = !whisper

    private val recognizer = OfflineRecognizer(
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
            modelConfig = if (whisper) OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = File(dir, "base.en-encoder.int8.onnx").path,
                    decoder = File(dir, "base.en-decoder.int8.onnx").path,
                    language = "en",
                ),
                tokens = File(dir, "base.en-tokens.txt").path,
                modelType = "whisper",
                numThreads = threads,
            ) else OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = File(dir, "encoder.int8.onnx").path,
                    decoder = File(dir, "decoder.int8.onnx").path,
                    joiner = File(dir, "joiner.int8.onnx").path,
                ),
                tokens = File(dir, "tokens.txt").path,
                modelType = "nemo_transducer",
                numThreads = threads,
            ),
        ),
    )

    fun transcribe(samples: FloatArray): String {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, 16000)
            recognizer.decode(stream)
            return HeardText.fix(recognizer.getResult(stream).text)
        } finally { stream.release() }
    }

    fun release() { recognizer.release(); detector.release() }
}
