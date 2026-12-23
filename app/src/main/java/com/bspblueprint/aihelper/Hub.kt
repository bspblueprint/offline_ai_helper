package com.bspblueprint.aihelper

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bspblueprint.aihelper.llm.ChatResult
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.ModelChoice
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.notes.Hit
import com.bspblueprint.aihelper.notes.NoteDoc
import com.bspblueprint.aihelper.notes.Notes
import com.bspblueprint.aihelper.update.Updater
import com.bspblueprint.aihelper.voice.Listener
import com.bspblueprint.aihelper.voice.Recorder
import com.bspblueprint.aihelper.voice.Speaker
import com.bspblueprint.aihelper.voice.SpeechFeed
import com.bspblueprint.aihelper.voice.VoiceFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface ModelState {
    data object Missing : ModelState
    data object Loading : ModelState
    data object Ready : ModelState
    data class Problem(val message: String) : ModelState
}

sealed interface VoiceState {
    data object Off : VoiceState
    data class Downloading(val percent: Int, val paused: Boolean) : VoiceState
    data class Unpacking(val file: String) : VoiceState
    data object Loading : VoiceState
    data object Ready : VoiceState
    data class Problem(val message: String) : VoiceState
}

/** Everything the screens show, kept for as long as the app runs. */
class Hub(private val app: Application) {
    val store = Store(app)
    val fetcher = Fetcher(app)
    val notes = Notes(app)
    val chats = Chats(app.filesDir)
    private val scope = MainScope()
    private val main = Handler(Looper.getMainLooper())
    val updater = Updater(app, scope, store).also { Updater.current = it }

    var model by mutableStateOf<ModelState>(ModelState.Missing); private set
    var voice by mutableStateOf<VoiceState>(VoiceState.Off); private set
    val messages = mutableStateListOf<Msg>()
    var chatId: String = store.currentChat ?: chats.newId(); private set
    var busy by mutableStateOf(false); private set
    var listening by mutableStateOf(false); private set
    var transcribing by mutableStateOf(false); private set
    var speaking by mutableStateOf(false); private set
    var micLevel by mutableStateOf(0f); private set
    var docs by mutableStateOf<List<NoteDoc>>(emptyList()); private set
    var noteWork by mutableStateOf<String?>(null); private set
    var noteProblem by mutableStateOf<String?>(null); private set
    var theme by mutableStateOf(store.theme); private set
    fun chooseTheme(t: String) { store.theme = t; theme = t }

    private var modelJob: Job? = null
    private var voiceJob: Job? = null
    private var answerJob: Job? = null
    private var speakJob: Job? = null
    private var recorder: Recorder? = null
    private var listener: Listener? = null
    private var speaker: Speaker? = null

    val choice: ModelChoice get() = Models.byId(store.model)
    private fun modelFile(c: ModelChoice = choice) = File(fetcher.dir, c.file)


    // ---------- the models ----------
    // Several models can be downloaded; one is loaded at a time, because each needs about 1 to 2 GB of memory.

    /** Downloads that are running, by model id. */
    val downloads = mutableStateMapOf<String, Fetching>()
    private val watchers = mutableMapOf<String, Job>()
    /** Why the last download of a model stopped, by model id. */
    val downloadProblems = mutableStateMapOf<String, String>()

    fun isDownloaded(c: ModelChoice) = modelFile(c).isFile

    private fun resumeModels() {
        Models.all.forEach { c -> store.downloadId(c.id).takeIf { it >= 0 }?.let { watch(c, it) } }
        val c = choice
        model = if (isDownloaded(c)) ModelState.Loading.also { modelJob = scope.launch { load(modelFile(c)) } } else ModelState.Missing
    }

    fun download(c: ModelChoice) {
        if (downloads.containsKey(c.id) || isDownloaded(c)) return
        downloadProblems.remove(c.id)
        File(fetcher.dir, c.file + ".part").delete()
        val id = fetcher.start(c.url, c.file + ".part", "${c.name} model")
        store.setDownloadId(c.id, id)
        downloads[c.id] = Fetching(0, c.bytes, false, null, false)
        watch(c, id)
    }

    fun cancelDownload(c: ModelChoice) {
        watchers.remove(c.id)?.cancel()
        fetcher.cancel(store.downloadId(c.id)); store.setDownloadId(c.id, -1)
        File(fetcher.dir, c.file + ".part").delete()
        downloads.remove(c.id)
    }

    private fun watch(c: ModelChoice, id: Long) {
        watchers[c.id]?.cancel()
        watchers[c.id] = scope.launch {
            while (true) {
                val st = fetcher.state(id)
                if (st == null || st.failed != null) {
                    store.setDownloadId(c.id, -1); downloads.remove(c.id)
                    downloadProblems[c.id] = st?.failed ?: "The download was cancelled."
                    return@launch
                }
                if (st.finished) break
                downloads[c.id] = st
                delay(700)
            }
            store.setDownloadId(c.id, -1)
            val part = File(fetcher.dir, c.file + ".part")
            val ok = withContext(Dispatchers.IO) { Fetcher.looksLikeGguf(part) && part.renameTo(modelFile(c)) }
            downloads.remove(c.id)
            if (!ok) { part.delete(); downloadProblems[c.id] = "The downloaded file isn't a model. Download it again."; return@launch }
            // the first model downloaded, or the one picked, starts at once
            if (c.id == store.model || model == ModelState.Missing) use(c)
        }
    }

    /** Makes [c] the model that answers. Switching takes a few seconds. */
    fun use(c: ModelChoice) {
        if (busy) return
        store.model = c.id
        modelJob?.cancel()
        if (Llm.loadedPath != null) Llm.unload()
        model = if (isDownloaded(c)) ModelState.Loading.also { modelJob = scope.launch { load(modelFile(c)) } } else ModelState.Missing
    }

    private suspend fun load(f: File) {
        model = ModelState.Loading
        val r = withContext(Dispatchers.Default) { Llm.load(f.path, CONTEXT, store.threads).also { if (it == 0) Llm.warm(Prompt.SYSTEM) } }
        model = when (r) {
            0 -> ModelState.Ready
            1 -> ModelState.Problem("The model file couldn't be read. Delete it and download it again.")
            else -> ModelState.Problem("There wasn't enough memory for the model. Close other apps, or use a smaller model.")
        }
    }

    fun setThreads(n: Int) {
        if (n == store.threads) return
        store.threads = n
        if (model == ModelState.Ready && !busy) use(choice)
    }

    fun deleteModel(c: ModelChoice) {
        if (busy) return
        if (c.id == store.model) { modelJob?.cancel(); Llm.unload(); model = ModelState.Missing }
        modelFile(c).delete()
    }

    fun systemInfo(): String = runCatching { Llm.systemInfo() }.getOrDefault("")

    // ---------- chatting ----------

    fun send(text: String, spoken: Boolean = false) {
        val q = text.trim()
        if (q.isEmpty() || busy || model != ModelState.Ready) return
        stopSpeaking()
        answerJob = scope.launch {
            val (answer, ok) = answer(q, Prompt.SYSTEM, null)
            if (ok && (spoken || store.speak) && voice == VoiceState.Ready) speak(answer)
        }
    }

    /** Asks the model, shows the answer as it is written, and keeps the chat. [onPiece] gets each new piece, off the main thread. */
    private suspend fun answer(q: String, system: String, onPiece: ((String) -> Unit)?): Pair<String, Boolean> {
        val history = messages.toList()
        val user = Msg("user", q)
        val reply = Msg("assistant", "")
        messages += user; messages += reply
        busy = true
        try {
            val hits: List<Hit> = if (store.useNotes) withContext(Dispatchers.IO) { runCatching { notes.search(q) }.getOrDefault(emptyList()) } else emptyList()
            val withNotes = Prompt.withNotes(q, hits)
            if (hits.isNotEmpty()) { user.sent = withNotes; reply.sources = hits.map { "${it.doc}, part ${it.part}" } }
            val written = StringBuilder()
            var shown = 0L
            val onText: (String) -> Boolean = { piece ->
                written.append(piece)
                onPiece?.invoke(piece)
                val now = SystemClock.uptimeMillis()
                if (now - shown > 80) { shown = now; val t = written.toString(); main.post { reply.text = t } }
                true
            }
            var r = withContext(Dispatchers.Default) { Llm.chat(Prompt.build(history, withNotes, system = system), MAX_ANSWER, TEMPERATURE, onText) }
            if (r.code == ChatResult.TOO_LONG) r = withContext(Dispatchers.Default) { Llm.chat(Prompt.build(emptyList(), withNotes, system = system), MAX_ANSWER, TEMPERATURE, onText) }
            if (r.code == ChatResult.TOO_LONG && hits.isNotEmpty()) {
                user.sent = null; reply.sources = emptyList()
                r = withContext(Dispatchers.Default) { Llm.chat(Prompt.build(emptyList(), q, system = system), MAX_ANSWER, TEMPERATURE, onText) }
            }
            main.removeCallbacksAndMessages(null)
            reply.text = written.toString().trim().ifEmpty {
                when (r.code) {
                    ChatResult.TOO_LONG -> "That question is too long for the model's memory. Try a shorter one."
                    ChatResult.FAILED, ChatResult.NO_MODEL -> "The model couldn't answer. Try again, or reload it in Settings."
                    else -> "(stopped)"
                }
            }
            reply.model = shortModelName()
            if (r.done && r.newTokens > 0) reply.stats = "%.1f words/s".format(r.tokensPerSecond * 0.75)
            return reply.text to (r.code == ChatResult.DONE)
        } finally {
            busy = false
            withContext(NonCancellable + Dispatchers.IO) { chats.save(chatId, messages.toList()); store.currentChat = chatId }
        }
    }

    private fun shortModelName() = choice.name.removeSuffix(" Instruct")

    // ---------- live voice chat ----------

    enum class CallPhase { Listening, Hearing, Thinking, Speaking }

    var callOn by mutableStateOf(false); private set
    var callPhase by mutableStateOf(CallPhase.Listening); private set
    /** What was last heard, and the answer as it is being said. */
    var callHeard by mutableStateOf(""); private set
    var callReply by mutableStateOf(""); private set
    private var callJob: Job? = null

    /** A hands-free conversation: it listens, answers aloud while it writes, then listens again, until [endCall]. */
    fun startCall() {
        val l = listener ?: return
        val s = speaker ?: return
        if (callOn || busy || model != ModelState.Ready) return
        stopSpeaking()
        callOn = true; callHeard = ""; callReply = ""
        callJob = scope.launch {
            try {
                while (callOn) callTurn(l, s)
            } finally {
                callOn = false; listening = false; micLevel = 0f
            }
        }
    }

    private suspend fun callTurn(l: Listener, s: Speaker) {
        callPhase = CallPhase.Listening
        val r = Recorder(maxSeconds = 25).also { recorder = it }
        listening = true
        val samples = try { r.record { lv -> main.post { micLevel = lv } } } finally { listening = false; main.post { micLevel = 0f } }
        if (!callOn || !r.heardSpeech) return
        callPhase = CallPhase.Hearing
        val text = try { withContext(Dispatchers.Default) { l.transcribe(samples) } } catch (e: Exception) { "" }
        val clean = text.replace(Regex("\\[[^]]*]|\\([^)]*\\)"), "").trim()
        if (!callOn || clean.isEmpty()) return
        callHeard = clean; callReply = ""
        callPhase = CallPhase.Thinking
        val feed = SpeechFeed(s::knows)
        val said = Channel<String>(Channel.UNLIMITED)
        val sb = StringBuilder()
        coroutineScope {
            val voiceJob = launch { s.sayStream(said, store.voice) { main.post { if (callOn) callPhase = CallPhase.Speaking } } }
            answer(clean, Prompt.SYSTEM + Prompt.SPOKEN) { piece ->
                sb.append(piece); val t = sb.toString(); main.post { callReply = t }
                feed.feed(piece).forEach { said.trySend(it) }
            }
            feed.finish().forEach { said.trySend(it) }
            said.close()
            voiceJob.join()
        }
    }

    /** Stops the answer that is being said, and listens again. */
    fun interrupt() { Llm.stop(); speaker?.stop(); recorder?.stop() }

    fun endCall() {
        callOn = false
        Llm.stop(); speaker?.stop(); recorder?.stop()
        callJob?.cancel()
        speaking = false
    }

    fun stop() { Llm.stop(); stopSpeaking(); recorder?.stop() }

    fun newChat() {
        if (busy) return
        stopSpeaking()
        chats.save(chatId, messages.toList())
        chatId = chats.newId(); store.currentChat = chatId
        messages.clear()
    }

    fun openChat(id: String) {
        if (busy) return
        stopSpeaking()
        chats.save(chatId, messages.toList())
        chatId = id; store.currentChat = id
        messages.clear(); messages.addAll(chats.load(id))
    }

    fun deleteChat(id: String) {
        chats.delete(id)
        if (id == chatId && !busy) { chatId = chats.newId(); store.currentChat = chatId; messages.clear() }
    }

    // ---------- notes ----------

    fun addNotes(uris: List<Uri>) {
        if (uris.isEmpty() || noteWork != null) return
        noteProblem = null
        scope.launch {
            for (u in uris) {
                noteWork = "Opening the file"
                try {
                    withContext(Dispatchers.IO) { notes.add(u) { p -> main.post { noteWork = p } } }
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    Log.w("AiHelper", "note not added", e)
                    noteProblem = e.message ?: "The file couldn't be read."
                }
            }
            docs = withContext(Dispatchers.IO) { notes.docs() }
            noteWork = null
        }
    }

    fun deleteNote(id: Long) = scope.launch {
        withContext(Dispatchers.IO) { notes.delete(id) }
        docs = withContext(Dispatchers.IO) { notes.docs() }
    }

    // ---------- voice ----------

    private val voiceDir get() = fetcher.dir
    private val whisperDir get() = File(voiceDir, "whisper").apply { mkdirs() }
    private val kokoroDir get() = File(voiceDir, "kokoro").apply { mkdirs() }

    private fun resumeVoice() {
        if (VoiceFiles.whisperReady(voiceDir) && VoiceFiles.kokoroReady(voiceDir)) { voiceJob = scope.launch { loadVoice() }; return }
        if (store.downloadId("whisper") >= 0 || store.downloadId("kokoro") >= 0) watchVoice()
    }

    /** Downloads Whisper and Kokoro, about 340 MB together. */
    fun enableVoice() {
        if (voice != VoiceState.Off && voice !is VoiceState.Problem) return
        if (!VoiceFiles.whisperReady(voiceDir)) store.setDownloadId("whisper", fetcher.start(VoiceFiles.WHISPER_URL, "whisper.tar.bz2", "Speech to text (Whisper)"))
        if (!VoiceFiles.kokoroReady(voiceDir)) store.setDownloadId("kokoro", fetcher.start(VoiceFiles.KOKORO_URL, "kokoro.tar.bz2", "Voice (Kokoro)"))
        watchVoice()
    }

    private fun watchVoice() {
        voiceJob?.cancel()
        voiceJob = scope.launch {
            val keys = listOf("whisper", "kokoro")
            while (true) {
                val states = keys.associateWith { k -> store.downloadId(k).let { if (it >= 0) fetcher.state(it) else null } }
                val failed = states.values.firstOrNull { it?.failed != null }?.failed
                if (failed != null) { keys.forEach { fetcher.cancel(store.downloadId(it)); store.setDownloadId(it, -1) }; voice = VoiceState.Problem(failed); return@launch }
                val running = states.filter { (k, s) -> store.downloadId(k) >= 0 && (s == null || !s.finished) }
                if (running.any { it.value == null }) { keys.forEach { store.setDownloadId(it, -1) }; voice = VoiceState.Problem("A voice download was cancelled."); return@launch }
                if (running.isEmpty()) break
                val done = states.values.sumOf { it?.done ?: 0L }
                val total = states.values.sumOf { it?.total?.coerceAtLeast(0) ?: 0L }.coerceAtLeast(1)
                voice = VoiceState.Downloading((done * 100 / total).toInt(), running.values.any { it?.paused == true })
                delay(700)
            }
            try {
                unpack("whisper.tar.bz2", whisperDir, VoiceFiles.whisperKeep)
                unpack("kokoro.tar.bz2", kokoroDir, VoiceFiles.kokoroKeep)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w("AiHelper", "voice unpack", e); voice = VoiceState.Problem("The voice files couldn't be unpacked. Try again."); return@launch
            }
            keys.forEach { store.setDownloadId(it, -1) }
            loadVoice()
        }
    }

    private suspend fun unpack(archive: String, into: File, keep: Set<String>) {
        val a = File(voiceDir, archive)
        if (!a.isFile) return
        withContext(Dispatchers.IO) {
            Fetcher.untarBz2(a, into, { it.substringAfterLast('/') in keep }) { name -> main.post { voice = VoiceState.Unpacking(name) } }
            a.delete()
        }
    }

    private suspend fun loadVoice() {
        voice = VoiceState.Loading
        try {
            val (l, s) = withContext(Dispatchers.Default) { Listener(whisperDir, 2) to Speaker(kokoroDir, 4) }
            listener = l; speaker = s
            voice = VoiceState.Ready
        } catch (e: CancellationException) { throw e } catch (e: Throwable) {
            Log.w("AiHelper", "voice load", e); voice = VoiceState.Problem("The voice couldn't start: ${e.message ?: "unknown reason"}")
        }
    }

    fun deleteVoice() {
        stopSpeaking(); recorder?.stop()
        listener?.release(); speaker?.release(); listener = null; speaker = null
        whisperDir.deleteRecursively(); kokoroDir.deleteRecursively()
        voice = VoiceState.Off
    }

    /** Records a question, turns it into text and asks it. Needs the microphone permission first. */
    fun listen() {
        val l = listener ?: return
        if (busy || listening || transcribing) return
        stopSpeaking()
        val r = Recorder().also { recorder = it }
        listening = true
        scope.launch {
            val samples = try { r.record { lv -> main.post { micLevel = lv } } } finally { listening = false; micLevel = 0f }
            if (samples.size < 16000 / 2) return@launch
            transcribing = true
            val text = try { withContext(Dispatchers.Default) { l.transcribe(samples) } } catch (e: Exception) { "" } finally { transcribing = false }
            val clean = text.replace(Regex("\\[[^]]*]|\\([^)]*\\)"), "").trim()
            if (clean.isNotEmpty()) send(clean, spoken = true)
        }
    }

    fun stopListening() { recorder?.stop() }

    fun speak(text: String) {
        val s = speaker ?: return
        stopSpeaking()
        speakJob = scope.launch {
            speaking = true
            try { s.say(text, store.voice) } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("AiHelper", "speak", e) } finally { speaking = false }
        }
    }

    fun stopSpeaking() { speaker?.stop(); speakJob?.cancel(); speaking = false }

    // last, so that every property above is set before it runs
    init {
        Llm.init(app.applicationInfo.nativeLibraryDir)
        messages.addAll(chats.load(chatId))
        resumeModels()
        resumeVoice()
        scope.launch { docs = withContext(Dispatchers.IO) { notes.docs() } }
        updater.checkQuietly()
    }

    companion object {
        /** Tokens the model keeps in view: the question, notes, earlier messages and the answer. */
        const val CONTEXT = 4096
        const val MAX_ANSWER = 768
        const val TEMPERATURE = 0.3f
    }
}
