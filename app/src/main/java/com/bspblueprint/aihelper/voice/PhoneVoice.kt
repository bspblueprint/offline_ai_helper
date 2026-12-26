package com.bspblueprint.aihelper.voice

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** The voice couldn't say something. */
class VoiceFailed(why: String) : Exception(why)

/**
 * Android's own text-to-speech, the only voice of the app. It reads English and Tamil, each sentence in its own language, with voices that are on
 * the phone: nothing is sent out, unless a Tamil voice that needs the internet was [chosen]. [online] tells whether there is internet now. Make it on
 * the main thread.
 */
class PhoneVoice(context: Context, private val online: () -> Boolean = { false }) {
    private val app = context.applicationContext
    private val started = CompletableDeferred<Boolean>()
    private val finished = MutableStateFlow(0)
    private val files = ConcurrentHashMap<String, CompletableDeferred<String?>>()
    @Volatile private var onFirst: (() -> Unit)? = null
    @Volatile private var stopped = false
    @Volatile private var problem: String? = null
    @Volatile private var answer = 0
    @Volatile private var fileCount = 0
    private val tts: TextToSpeech = TextToSpeech(app) { started.complete(it == TextToSpeech.SUCCESS) }

    /** The voice of each language that is on the phone. */
    @Volatile private var voices: Map<Tongue, Pick> = emptyMap()
    /** A voice, or only its language with an engine that doesn't list its voices. */
    private class Pick(val voice: Voice?, val locale: Locale)
    /** Every Tamil voice the engine has. [chosen] is the name of the one that was picked in the app; without one, a woman's voice speaks. */
    @Volatile var tamil: List<TamilVoice> = emptyList(); private set
    @Volatile var chosen: String? = null
        set(v) { field = v; picks[TamilVoices.offline(tamil, v)?.name]?.let { voices = voices + (Tongue.Tamil to it) } }
    @Volatile private var picks: Map<String, Pick> = emptyMap()
    /** Voices whose name doesn't tell who speaks, and what listening to them told. */
    private val heard = ConcurrentHashMap<String, Sex>()
    /** Sentences that an online voice couldn't say, by the id they had. */
    private val lost = ConcurrentHashMap<String, String>()
    @Volatile private var using: Pick? = null

    fun has(t: Tongue) = t in voices

    /** Waits until Android's voice has started, and looks which languages it has offline. Call it again after a voice was installed. */
    suspend fun look(): Boolean = withContext(Dispatchers.Default) {
        if (withTimeoutOrNull(10_000) { started.await() } != true) return@withContext false
        val before = voices.keys
        runCatching {
            listen(); findTamil()
            voices = Tongue.entries.mapNotNull { t -> find(t)?.let { t to it } }.toMap(); using = null
        }.onFailure { Log.w("AiHelper", "voices", it) }
        Log.i("AiHelper", "voices on this phone: ${voices.map { (t, p) -> "${t.title} ${p.voice?.name ?: p.locale}" }}")
        Log.i("AiHelper", "Tamil voices: ${tamil.joinToString { "${it.name} ${it.sex}${if (it.online) " online" else if (!it.here) " not downloaded" else ""}" }}")
        // loads each voice into the engine's memory, so that the first answer doesn't wait for that
        (voices.keys - before).forEach { t -> toFile(if (t == Tongue.Tamil) "வணக்கம்." else "Hello.", File(app.cacheDir, "voice-warm.wav")) }
        voices.isNotEmpty()
    }

    private fun listen() {
        tts.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { if (mine(id)) onFirst?.let { onFirst = null; it() } }
            override fun onDone(id: String?) = over(id, null)
            @Deprecated("Deprecated in Java") override fun onError(id: String?) = over(id, "Android's voice stopped with an error")
            override fun onError(id: String?, code: Int) = over(id, "Android's voice stopped with error $code")
            override fun onStop(id: String?, interrupted: Boolean) = over(id, null)
            // a sentence of an answer that was stopped can still report back
            private fun mine(id: String?) = id?.startsWith("$answer-") == true
            private fun over(id: String?, error: String?) {
                if (id == null) return
                val text = said.remove(id)
                if (error != null && text != null && mine(id)) { lost[id] = text; finished.value++; return }
                files.remove(id)?.let { it.complete(error); return }
                if (mine(id)) { if (error != null) problem = error; finished.value++ }
            }
        })
    }

    /** What an online voice was given to say, by id: if the internet fails, the voice on the phone says it. */
    private val said = ConcurrentHashMap<String, String>()

    private fun listed(t: Tongue): List<Voice> {
        fun fits(l: Locale) = l.language == t.code || runCatching { l.isO3Language }.getOrNull() == t.code3
        return runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet()).filter { fits(it.locale) }
    }
    private fun here(v: Voice) = TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in v.features.orEmpty()

    /** Looks which Tamil voices there are, and whose. A voice with a name that doesn't tell is listened to once. */
    private suspend fun findTamil() {
        val all = listed(Tongue.Tamil).associateBy { it.name }
        val names = TamilVoices.worthListing(all.keys.toList())
        picks = names.associateWith { n -> all.getValue(n).let { Pick(it, it.locale) } }
        val unknown = names.filter { n -> TamilVoices.sexByName(n) == null && !heard.containsKey(n) && all.getValue(n).let { !it.isNetworkConnectionRequired && here(it) } }
        if (names.size > 1) for (n in unknown) {
            val f = File(app.cacheDir, "voice-tone.wav")
            if (record("வணக்கம். இன்று எப்படி இருக்கிறீர்கள்?", picks.getValue(n), f) == null) TamilVoices.sexByTone(runCatching { Tone.of(Recording.read(f)) }.getOrNull())?.let { heard[n] = it }
            f.delete()
        }
        tamil = names.map { n -> all.getValue(n).let { TamilVoice(n, TamilVoices.sexByName(n) ?: heard[n], it.quality, it.isNetworkConnectionRequired, here(it)) } }
    }

    private fun find(t: Tongue): Pick? {
        if (t == Tongue.Tamil) TamilVoices.offline(tamil, chosen)?.let { return picks[it.name] }
        val offline = listed(t).filter { !it.isNetworkConnectionRequired && here(it) }
        offline.maxWithOrNull(compareBy({ listOf("US", "GB", "IN").indexOf(it.locale.country) }, { it.quality }, { it.name }))?.let { return Pick(it, it.locale) }
        // some engines don't list their voices. One that does, and has none for Tamil here, would need the internet for it
        if (t == Tongue.Tamil && runCatching { tts.voices }.getOrNull().orEmpty().isNotEmpty()) return null
        return (if (t == Tongue.Tamil) listOf(Locale("ta", "IN")) else listOf(Locale.UK, Locale.US)).firstOrNull { tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }?.let { Pick(null, it) }
    }

    private fun use(p: Pick) {
        if (using === p) return
        if (p.voice != null) tts.voice = p.voice else tts.language = p.locale
        using = p
    }

    /** The voice for [t]. The Tamil one also reads English, when there is no English one. */
    private fun pick(t: Tongue) = voices[t] ?: if (t == Tongue.English) voices[Tongue.Tamil] else null

    /** The same, for speaking aloud: [with] is a Tamil voice to try, and a chosen online voice speaks while there is internet. */
    private fun aloud(t: Tongue, with: String?): Pick? = if (t != Tongue.Tamil) pick(t) else
        picks[with] ?: TamilVoices.online(tamil, chosen)?.takeIf { online() }?.let { picks[it.name] } ?: pick(t)

    fun stop() { stopped = true; runCatching { tts.stop() }; finished.value = Int.MAX_VALUE / 2 }

    /**
     * Says sentences as they arrive, until the channel closes or [stop] is called. [onFirst] runs when the voice starts, [noTamil] when there is
     * Tamil to read and no voice for it; the app says so aloud in its place. [with] is the name of a Tamil voice to try instead of the usual one.
     */
    suspend fun sayStream(sentences: ReceiveChannel<String>, onFirst: () -> Unit = {}, with: String? = null, noTamil: () -> Unit = {}) {
        if (voices.isEmpty() && !look()) throw VoiceFailed("This phone has no English voice that works offline.")
        stopped = false; problem = null; answer++; finished.value = 0; this.onFirst = onFirst; said.clear(); lost.clear()
        var asked = 0; var tongue = Tongue.English; var told = false
        suspend fun say(s: String, p: Pick) {
            use(p)
            if (p.voice?.isNetworkConnectionRequired == true) said["$answer-$asked"] = s
            if (tts.speak(s, TextToSpeech.QUEUE_ADD, Bundle(), "$answer-$asked") != TextToSpeech.SUCCESS) throw VoiceFailed("Android's voice didn't take the text.")
            asked++
        }
        try {
            for (s in sentences) {
                if (stopped) break
                tongue = Tongue.of(s) ?: tongue
                val p = aloud(tongue, with)
                if (p != null) say(s, p)
                else if (!told) { told = true; noTamil(); pick(Tongue.English)?.let { say(NO_TAMIL, it) } }
            }
            finished.first { stopped || it >= asked }
            // the internet failed on the way: the voice on the phone says what is missing
            if (!stopped && lost.isNotEmpty()) {
                if (with != null) throw VoiceFailed("This voice couldn't speak. It needs the internet.")
                val p = pick(Tongue.Tamil) ?: throw VoiceFailed("The Tamil voice needs the internet.")
                lost.entries.sortedBy { it.key.substringAfter('-').toInt() }.map { it.value }.also { lost.clear() }.forEach { say(it, p) }
                finished.first { stopped || it >= asked }
            }
            problem?.let { if (!stopped) throw VoiceFailed("$it.") }
        } finally {
            if (!stopped && finished.value < asked) tts.stop()
        }
    }

    /** Has the voice make the sound of one sentence as a file, without playing it. Gives what went wrong, or null. */
    suspend fun toFile(sentence: String, file: File): String? {
        val t = Tongue.of(sentence) ?: Tongue.English
        return record(sentence, pick(t) ?: return "The ${t.title} voice isn't on this phone", file)
    }

    private suspend fun record(sentence: String, p: Pick, file: File): String? {
        val id = "file-${++fileCount}"; val done = CompletableDeferred<String?>()
        files[id] = done
        return try {
            use(p)
            if (tts.synthesizeToFile(sentence, Bundle(), file, id) != TextToSpeech.SUCCESS) "Android's voice didn't take the text"
            else withTimeoutOrNull(30_000) { done.await() ?: "" }?.ifEmpty { if (file.length() > 1000) null else "The voice made no sound" }.let { if (it == null && !done.isCompleted) "The voice took longer than 30 seconds" else it }
        } finally { files.remove(id) }
    }

    /** Opens Android's screen where voices are downloaded: the engine's own, or the phone's text-to-speech settings. */
    fun openDownloads(): Boolean {
        val go = listOf(
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage(runCatching { tts.defaultEngine }.getOrNull()),
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA), Intent("com.android.settings.TTS_SETTINGS"),
        )
        return go.any { i ->
            try { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: ActivityNotFoundException) { false } catch (e: SecurityException) { false }
        }
    }

    companion object {
        const val NO_TAMIL = "This part is in Tamil, and the Tamil voice isn't on this phone yet."

        /** Every sentence of [answer], ready for [sayStream]. */
        fun sentences(answer: String): ReceiveChannel<String> = Channel<String>(Channel.UNLIMITED).also { ch -> SpokenText.sentences(answer).forEach { ch.trySend(it) }; ch.close() }

        /** The packs of the voices that earlier versions downloaded: Piper's and Kokoro. */
        val OLD_PACKS = listOf("cori", "kristin", "linda", "norman", "john", "bryce", "kathleen", "danny").map { "piper-$it" } + "kokoro"
    }
}
