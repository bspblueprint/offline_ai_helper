package com.bspblueprint.aihelper.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/** The voice stopped working before [unsaid], which another voice can go on from. */
class VoiceFailed(val unsaid: String, cause: Throwable?) : Exception(cause?.message, cause)

/** Something that says sentences aloud. */
interface Speaker {
    /** Whether the voice can read [word] by itself. Words it can't read are split up or spelled before they get to it. */
    fun knows(word: String): Boolean = true

    /** Says sentences as they arrive, until the channel closes or [stop] is called. [onFirst] runs when the voice starts. */
    suspend fun sayStream(sentences: ReceiveChannel<String>, onFirst: () -> Unit = {})

    fun stop()
}

/** Every sentence of [answer], ready for [Speaker.sayStream]. */
fun Speaker.sentences(answer: String): ReceiveChannel<String> = Channel<String>(Channel.UNLIMITED).also { ch ->
    SpokenText.sentences(answer, ::knows).forEach { ch.trySend(it) }
    ch.close()
}

/** What one answer took: how long until the first sound, how long it then stood still in the middle, and the seconds of speech. */
data class Said(val firstMs: Long, val stuckMs: Long, val speechMs: Long, val makingMs: Long) {
    /** Seconds of work for one second of speech. Over 1, the voice can't keep up and gets stuck between sentences. */
    val load get() = if (speechMs > 0) makingMs.toFloat() / speechMs else 0f
}

/** Piper or Kokoro, made on the phone by sherpa-onnx. Make, use and release it only through [make] and [release]. */
class SherpaSpeaker private constructor(val choice: VoiceChoice, dir: File, threads: Int, private val phonemes: Phonemes?, lively: Boolean) : Speaker {
    private val tts = OfflineTts(
        config = OfflineTtsConfig(
            model = if (choice.engine == Engine.Piper) OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(model = File(dir, choice.model).path, tokens = File(dir, "tokens.txt").path).also { if (!lively) { it.noiseScale = 0f; it.noiseScaleW = 0f } },
                numThreads = threads,
            ) else OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = File(dir, choice.model).path,
                    voices = File(dir, "voices.bin").path,
                    tokens = File(dir, "tokens.txt").path,
                    lexicon = File(dir, "lexicon-us-en.txt").path,
                    lang = "en-us",
                ),
                numThreads = threads,
            ),
        ),
    )
    /** Only Kokoro needs its own word list here; Piper gets its sounds from [phonemes]. */
    private val words: Set<String> = if (choice.engine == Engine.Piper) emptySet() else
        File(dir, "lexicon-us-en.txt").useLines { lines -> lines.mapNotNull { it.substringBefore(' ').lowercase().takeIf(String::isNotEmpty) }.toHashSet() }
    private val rate = tts.sampleRate()
    /** The sounds this voice knows. The lighter voices know fewer signs. */
    private val signs: Set<String> = if (choice.engine == Engine.Piper) File(dir, "tokens.txt").readLines().map { it.substringBeforeLast(' ') }.toSet() else emptySet()

    private class Run { @Volatile var stopped = false; @Volatile var track: AudioTrack? = null }
    @Volatile private var run: Run? = null

    /** The last thing it said, for Settings and the tests. */
    @Volatile var last: Said? = null; private set

    override fun knows(word: String) = phonemes != null || word in words

    /** The sound of one sentence. */
    private fun make(sentence: String): FloatArray {
        if (phonemes == null) return tts.generate(sentence, choice.speaker, 1f).samples
        val sounds = phonemes.sentence(sentence).map { if (it == 'g' && "g" !in signs) 'ɡ' else it }.filter { it.toString() in signs }.joinToString("")
        if (sounds.isEmpty()) return FloatArray(0)
        val made = tts.generateWithConfig(sentence, GenerationConfig(sid = choice.speaker, phonemeCodepoints = arrayOf(sounds.codePoints().toArray()))).samples
        if (made.isEmpty()) error("no sound for: $sentence")
        // a breath after a sentence, a shorter one after a comma
        return made.copyOf(made.size + rate * (if (sentence.last() in ".!?") 18 else 6) / 100)
    }

    /** The sound of some text, and its sample rate. */
    suspend fun synth(text: String): Pair<FloatArray, Int> = withContext(voiceThread) {
        SpokenText.sentences(text, ::knows).map { make(it) }.fold(FloatArray(0)) { a, b -> a + b } to rate
    }

    override fun stop() {
        val r = run ?: return
        r.stopped = true
        runCatching { r.track?.pause(); r.track?.flush() }
    }

    override suspend fun sayStream(sentences: ReceiveChannel<String>, onFirst: () -> Unit) {
        val r = Run().also { run = it }
        val began = SystemClock.elapsedRealtime()
        // Piper is ahead of the listener most of the time, so there is room for some sentences to wait
        val ready = Channel<FloatArray>(8)
        var failed: VoiceFailed? = null
        var firstAt = 0L; var soundEnds = 0L; var stuck = 0L; var speech = 0L; var making = 0L
        coroutineScope {
            launch(voiceThread) {
                for (s in sentences) {
                    if (r.stopped) break
                    val t = SystemClock.elapsedRealtime()
                    val samples = try { make(s) } catch (e: Throwable) { Log.w("AiHelper", "voice ${choice.id}", e); failed = VoiceFailed(s, e); break }
                    if (samples.isEmpty()) continue
                    val now = SystemClock.elapsedRealtime()
                    val ms = samples.size * 1000L / rate
                    if (firstAt == 0L) { firstAt = now; soundEnds = now } else if (now > soundEnds) { stuck += now - soundEnds; soundEnds = now }
                    making += now - t; speech += ms; soundEnds += ms
                    ready.send(samples)
                }
                ready.close()
            }
            withContext(Dispatchers.IO) { play(ready, r, onFirst) }
        }
        if (firstAt > 0) last = Said(firstAt - began, stuck, speech, making).also { Log.i("AiHelper", "voice ${choice.id}: $it") }
        failed?.let { if (!r.stopped) throw it }
    }

    private suspend fun play(ready: Channel<FloatArray>, r: Run, onFirst: () -> Unit) {
        val t = AudioTrack.Builder()
            .setAudioAttributes(speechAudio)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT) * 4)
            .build()
        r.track = t
        var written = 0L
        try {
            t.play()
            for (samples in ready) {
                if (r.stopped) break
                if (written == 0L) onFirst()
                var at = 0
                // in short pieces, so that stopping works at once
                while (at < samples.size && !r.stopped) {
                    val n = t.write(samples, at, minOf(rate / 5, samples.size - at), AudioTrack.WRITE_BLOCKING)
                    if (n <= 0) break
                    at += n; written += n
                }
            }
            if (!r.stopped && written > 0) {
                t.stop() // plays what is left in the buffer; releasing it before that would cut off the last word
                val longest = SystemClock.elapsedRealtime() + 2000
                while (!r.stopped && (t.playbackHeadPosition.toLong() and 0xffffffffL) < written && SystemClock.elapsedRealtime() < longest) delay(20)
            }
        } finally {
            r.track = null; t.release()
            ready.cancel()
        }
    }

    companion object {
        /**
         * One thread makes all the speech, at the priority Android gives to sound. The threads that sherpa-onnx starts from it get the
         * same priority, so the voice isn't left waiting while the model writes on every core.
         */
        private val voiceThread = Executors.newSingleThreadExecutor { work ->
            Thread({ runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }; work.run() }, "voice")
        }.asCoroutineDispatcher()

        /** One word list at a time: each takes 5 MB of memory. */
        private var phonemes: Pair<Boolean, Phonemes>? = null

        /** Piper says a sentence a little differently each time, as people do. Not when [lively] is off: the tests need the same recording every time. */
        suspend fun make(context: Context, choice: VoiceChoice, dir: File, threads: Int = 2, lively: Boolean = true): SherpaSpeaker = withContext(voiceThread) {
            val p = if (choice.engine == Engine.Piper) phonemes?.takeIf { it.first == choice.american }?.second
                ?: Phonemes(Words(context.assets.open(if (choice.american) "words-us.bin" else "words.bin")), choice.american).also { phonemes = choice.american to it } else null
            SherpaSpeaker(choice, dir, threads, p, lively).also { if (!isActive) it.tts.release() } // another voice was picked meanwhile
        }

        /** Frees a voice, once it has finished the sentence it is making. */
        suspend fun release(s: SherpaSpeaker) { s.stop(); withContext(voiceThread) { s.tts.release() } }
    }
}

private val speechAudio: AudioAttributes get() =
    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

/** Android's own text-to-speech, with a voice that is on the phone: nothing is sent out. Make it on the main thread. */
class PhoneSpeaker(context: Context) : Speaker {
    private val started = CompletableDeferred<Boolean>()
    private val finished = MutableStateFlow(0)
    @Volatile private var onFirst: (() -> Unit)? = null
    @Volatile private var stopped = false
    @Volatile private var answer = 0
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { started.complete(it == TextToSpeech.SUCCESS) }

    /** Waits until Android's voice has started. False when the phone has no English voice that works offline. */
    suspend fun ready(): Boolean = usable ?: withContext(Dispatchers.Default) {
        (withTimeoutOrNull(10_000) { started.await() } == true && runCatching { choose() }.getOrDefault(false)).also { usable = it }
    }
    @Volatile private var usable: Boolean? = null

    private fun choose(): Boolean {
        tts.setAudioAttributes(speechAudio)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { onFirst?.let { onFirst = null; it() } }
            override fun onDone(id: String?) = over(id)
            @Deprecated("Deprecated in Java") override fun onError(id: String?) = over(id)
            override fun onError(id: String?, code: Int) = over(id)
            // a sentence of an answer that was stopped can still report back
            private fun over(id: String?) { if (id?.startsWith("$answer-") == true) finished.value++ }
        })
        val offline = runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet()).filter {
            it.locale.language == "en" && !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        }
        val best = offline.maxWithOrNull(compareBy({ listOf("US", "GB", "IN").indexOf(it.locale.country) }, { it.quality }))
        if (best != null) return tts.setVoice(best) == TextToSpeech.SUCCESS
        // some engines don't list their voices
        return tts.setLanguage(Locale.UK) >= TextToSpeech.LANG_AVAILABLE || tts.setLanguage(Locale.US) >= TextToSpeech.LANG_AVAILABLE
    }

    override fun stop() { stopped = true; runCatching { tts.stop() }; finished.value = Int.MAX_VALUE / 2 }

    override suspend fun sayStream(sentences: ReceiveChannel<String>, onFirst: () -> Unit) {
        if (!ready()) throw VoiceFailed("", IllegalStateException("The phone has no English voice that works offline."))
        stopped = false; answer++; finished.value = 0; this.onFirst = onFirst
        var asked = 0
        try {
            for (s in sentences) {
                if (stopped) break
                if (tts.speak(s, TextToSpeech.QUEUE_ADD, Bundle(), "$answer-$asked") == TextToSpeech.SUCCESS) asked++
            }
            finished.first { stopped || it >= asked }
        } finally {
            if (!stopped && finished.value < asked) tts.stop()
        }
    }
}
