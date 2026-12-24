package com.bspblueprint.aihelper

import android.app.Application
import android.media.AudioAttributes
import android.media.MediaPlayer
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
import com.bspblueprint.aihelper.llm.Cores
import com.bspblueprint.aihelper.llm.Fit
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.ModelChoice
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.notes.Hit
import com.bspblueprint.aihelper.notes.NoteDoc
import com.bspblueprint.aihelper.notes.Notes
import com.bspblueprint.aihelper.phone.AppName
import com.bspblueprint.aihelper.phone.AppNames
import com.bspblueprint.aihelper.phone.Apps
import com.bspblueprint.aihelper.phone.Phone
import com.bspblueprint.aihelper.phone.PhoneFacts
import com.bspblueprint.aihelper.route.Guess
import com.bspblueprint.aihelper.route.Kind
import com.bspblueprint.aihelper.route.Router
import com.bspblueprint.aihelper.update.Updater
import com.bspblueprint.aihelper.voice.DamagedPack
import com.bspblueprint.aihelper.voice.Engine
import com.bspblueprint.aihelper.voice.Hearing
import com.bspblueprint.aihelper.voice.Listener
import com.bspblueprint.aihelper.voice.Microphone
import com.bspblueprint.aihelper.voice.PhoneSpeaker
import com.bspblueprint.aihelper.voice.SherpaSpeaker
import com.bspblueprint.aihelper.voice.Speaker
import com.bspblueprint.aihelper.voice.SpeechFeed
import com.bspblueprint.aihelper.voice.VoiceChoice
import com.bspblueprint.aihelper.voice.VoiceFailed
import com.bspblueprint.aihelper.voice.VoiceFiles
import com.bspblueprint.aihelper.voice.VoicePack
import com.bspblueprint.aihelper.voice.Voices
import com.bspblueprint.aihelper.voice.sentences
import com.bspblueprint.aihelper.web.Lookup
import com.bspblueprint.aihelper.web.Web
import com.bspblueprint.aihelper.web.WebQuestion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

sealed interface ModelState {
    data object Missing : ModelState
    data object Loading : ModelState
    data object Ready : ModelState
    data class Problem(val message: String) : ModelState
}

sealed interface VoiceState {
    data object Off : VoiceState
    data class Downloading(val percent: Int, val paused: Boolean) : VoiceState
    data class Unpacking(val percent: Int) : VoiceState
    data object Loading : VoiceState
    data object Ready : VoiceState
    data class Problem(val message: String) : VoiceState
}

/** Everything the screens show, kept for as long as the app runs. */
class Hub(private val app: Application) {
    val store = Store(app)
    val fetcher = Fetcher(app)
    val notes = Notes(app)
    val phone = Phone(app)
    val apps = Apps(app)
    val chats = Chats(app.filesDir)
    private val scope = MainScope()
    private val main = Handler(Looper.getMainLooper())
    val updater = Updater(app, scope, store).also { Updater.current = it }

    var model by mutableStateOf<ModelState>(ModelState.Missing); private set
    /** Speech to text: the part of the voice that has to be downloaded before someone can speak to the app. */
    var voice by mutableStateOf<VoiceState>(VoiceState.Off); private set
    val messages = mutableStateListOf<Msg>()
    var chatId: String = store.currentChat ?: chats.newId(); private set
    var busy by mutableStateOf(false); private set
    var listening by mutableStateOf(false); private set
    var transcribing by mutableStateOf(false); private set
    /** The words of a spoken question, as they are being said. */
    var hearingText by mutableStateOf(""); private set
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
    private var hearing: Hearing? = null
    private var listener: Listener? = null

    /** True when the app chooses the model for each question. */
    var auto by mutableStateOf(store.auto); private set
    /** The model that is loaded, or being loaded: the picked one, or with Auto the one for everyday questions. */
    var choice by mutableStateOf(Models.byId(store.model)); private set
    private fun onPhone() = Models.all.filter(::isDownloaded)
    private fun everyday() = Fit.everyday(Models.byId(store.model), onPhone(), autoThreads)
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
        val c = if (auto) everyday() ?: choice else choice
        choice = c
        model = if (isDownloaded(c)) ModelState.Loading.also { modelJob = scope.launch { load(modelFile(c)) } } else ModelState.Missing
        readAhead()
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
            if (auto) { while (busy) delay(300); if (model == ModelState.Missing || everyday() != choice) useAuto() }
            else if (c.id == store.model || model == ModelState.Missing) use(c)
        }
    }

    /** Makes [c] the model that answers. Switching takes a few seconds. */
    fun use(c: ModelChoice) {
        if (busy) return
        store.auto = false; auto = false
        store.model = c.id
        start(c)
    }

    /** Lets the app choose: a small model stays loaded, and a bigger one answers hard questions if the phone can run it. */
    fun useAuto() {
        if (busy) return
        store.auto = true; auto = true
        val c = everyday() ?: choice
        if (c == choice && (model == ModelState.Ready || model == ModelState.Loading)) return
        start(c)
    }

    private fun start(c: ModelChoice) {
        freeBig()
        choice = c
        modelJob?.cancel()
        // someone who switches while a big model is still loading doesn't have to wait for it
        Llm.cancelLoad()
        aheadJob?.cancel()
        // loading frees the old model first; that waits for the words being read, so it isn't done here on the main thread
        Llm.stop()
        model = if (isDownloaded(c)) ModelState.Loading.also { modelJob = scope.launch { load(modelFile(c)) } }
        else ModelState.Missing.also { modelJob = scope.launch(Dispatchers.Default) { Llm.unload() } }
        readAhead()
    }

    /** The model reads its instructions once, not at every start: what it made of them is kept in a small file for each model. */
    private fun warm(f: File) {
        val dir = File(app.cacheDir, "read").apply { mkdirs() }
        val name = "${f.name}-${f.length()}-${Prompt.SYSTEM.hashCode()}-${BuildConfig.VERSION_CODE}"
        // those of older versions of the app don't fit any more
        dir.listFiles()?.forEach { if (!it.name.contains("-${Prompt.SYSTEM.hashCode()}-${BuildConfig.VERSION_CODE}")) it.delete() }
        val began = SystemClock.elapsedRealtime()
        val r = Llm.warm(Prompt.SYSTEM, kept = File(dir, name).path)
        Log.i("AiHelper", "instructions ${if (r == 1) "taken over" else "read ($r)"} in ${SystemClock.elapsedRealtime() - began} ms")
    }

    private suspend fun load(f: File) {
        model = ModelState.Loading
        val r = withContext(Dispatchers.Default) { Llm.load(f.path, CONTEXT, threads()).also { if (it == 0) warm(f) } }
        model = when (r) {
            0 -> ModelState.Ready
            1 -> ModelState.Problem("The model file couldn't be read. Delete it and download it again.")
            else -> ModelState.Problem("There wasn't enough memory for the model. Close other apps, or use a smaller model.")
        }
    }

    // ---------- processor cores ----------

    /** How many cores answer: what was picked in Settings, or else the phone's fast ones. */
    fun threads(): Int = store.threads.takeIf { it > 0 } ?: autoThreads

    val autoThreads = Cores.fast()

    fun setThreads(n: Int) {
        if (n == store.threads) return
        store.threads = n
        if (model == ModelState.Ready && !busy) start(choice)
    }

    fun deleteModel(c: ModelChoice) {
        if (busy) return
        if (c == bigChoice) freeBig()
        modelFile(c).delete()
        if (c != choice) return
        val next = if (auto) everyday() else null
        if (next != null) start(next) else { modelJob?.cancel(); Llm.unload(); model = ModelState.Missing }
    }

    private val phoneMemory by lazy { phone.memory().totalMem }

    /** What to expect of [c] on this phone, or null when it should run well. */
    fun fitNote(c: ModelChoice): String? = Fit.note(c.bytes, phoneMemory, autoThreads)

    fun systemInfo(): String = runCatching { Llm.systemInfo() }.getOrDefault("")

    // ---------- chatting ----------

    private var aheadJob: Job? = null

    /**
     * Lets the model read the open chat before the next question. After the app starts, or another chat or model is picked, the first
     * answer would otherwise wait until the whole chat has been read. A question that comes earlier uses what has been read so far.
     */
    private fun readAhead() {
        if (aheadJob?.isActive == true) { aheadJob?.cancel(); Llm.stop() }
        aheadJob = scope.launch {
            while (model == ModelState.Loading) delay(100)
            if (model != ModelState.Ready || busy) return@launch
            val history = messages.toList()
            withContext(Dispatchers.Default) {
                if (history.isEmpty()) Llm.warm(Prompt.SYSTEM) else Llm.chat(Prompt.build(history, ""), 0, 0f) { false }
            }
        }
    }

    fun send(text: String, spoken: Boolean = false) {
        val q = text.trim()
        if (q.isEmpty() || busy || waiting != null) return
        stopSpeaking()
        val aloud = spoken || store.speak
        answerJob = scope.launch {
            if (act(q, aloud)) return@launch
            if (model == ModelState.Loading) {
                waiting = q
                try { while (model == ModelState.Loading) delay(100) } finally { waiting = null }
            }
            if (model != ModelState.Ready || busy) return@launch
            if (aloud) answerAloud(q) else answer(q)
        }
    }

    /** A question that was asked while the model was still being loaded. */
    var waiting by mutableStateOf<String?>(null); private set

    // ---------- things done without the model ----------

    /** The apps that were asked about: "Which one, Maps or Google Maps?" */
    private var whichApp: List<AppName>? = null

    private val router by lazy { Router(app.assets.open("router.bin")) }

    /** What kind of request [q] is. If the router can't work, nothing is sure and everything goes the ordinary way. */
    private suspend fun route(q: String): Guess = withContext(Dispatchers.Default) {
        val began = SystemClock.elapsedRealtimeNanos()
        runCatching { router.guess(q) }.getOrElse { Log.w("AiHelper", "router", it); Guess(Kind.Chat, 0f) }
            .also { Log.i("AiHelper", "router: ${it.kind} %.2f in ${(SystemClock.elapsedRealtimeNanos() - began) / 1000} us".format(it.chance)) }
    }

    /** Does what [q] asks for, if the app can do that itself. False when it is a question for the model. */
    private suspend fun act(q: String, aloud: Boolean): Boolean {
        if (openApp(q, aloud)) return true
        if (q.length > 100) return false
        val guess = route(q)
        if (guess.surely(Kind.App)) withContext(Dispatchers.IO) { AppNames.namedIn(q, apps.all()) }?.let { open(q, it, aloud); return true }
        if (guess.surely(Kind.Phone)) { reply(q, PhoneFacts.answer(q, withContext(Dispatchers.IO) { phone.now() }), aloud); return true }
        if (guess.surely(Kind.Notes) && store.useNotes && docs.isEmpty() && noteWork == null) {
            reply(q, "You haven't added any notes yet. Add files under Notes in the side menu, and I can answer from them.", aloud); return true
        }
        return false
    }

    private suspend fun open(q: String, a: AppName, aloud: Boolean) {
        val opened = apps.open(a)
        // the microphone doesn't work behind another app
        if (opened && callOn) endCall()
        reply(q, if (opened) "Opening ${a.label}." else "Android didn't let me open ${a.label}.", aloud)
    }

    private suspend fun openApp(q: String, aloud: Boolean): Boolean {
        val asked = whichApp; whichApp = null
        val chosen = asked?.let { AppNames.answer(q, it) }
        val request = AppNames.request(q)
        if (chosen == null && request == null) return false
        val found = chosen?.let { AppNames.Found.One(it) } ?: withContext(Dispatchers.IO) { AppNames.find(request!!.name, apps.all()) }
        when (found) {
            is AppNames.Found.One -> open(q, found.app, aloud)
            is AppNames.Found.Ask -> {
                whichApp = found.apps
                val names = found.apps.map { it.label }
                reply(q, if (names.size == 1) "Do you mean ${names[0]}? Say yes to open it." else "Which one: ${names.dropLast(1).joinToString(", ")} or ${names.last()}?", aloud)
            }
            AppNames.Found.None -> if (request?.sure == true) reply(q, "I can't find an app called ${request.name} on this phone.", aloud) else return false
        }
        return true
    }

    /** Puts an answer that didn't need the model in the chat, and says it. In a live chat it waits until it has been said. */
    private suspend fun reply(q: String, text: String, aloud: Boolean) {
        messages += Msg("user", q); messages += Msg("assistant", text)
        val saved = messages.toList()
        withContext(NonCancellable + Dispatchers.IO) { chats.save(chatId, saved); store.currentChat = chatId }
        if (!aloud) return
        speakJob = scope.launch { sayAloud(speaker.sentences(text)) }
        if (callOn) { callReply = text; callPhase = CallPhase.Speaking; speakJob?.join() }
    }

    /** Asks the model and says the answer while it is being written, starting with its first words. */
    private suspend fun answerAloud(q: String, inCall: Boolean = false, onPiece: (String) -> Unit = {}, onFirst: () -> Unit = {}) = coroutineScope {
        val feed = SpeechFeed(speaker::knows)
        val said = Channel<String>(Channel.UNLIMITED)
        speakJob = launch { sayAloud(said, onFirst) }
        try {
            val (_, ok) = answer(q, inCall) { piece -> onPiece(piece); feed.feed(piece).forEach { said.trySend(it) } }
            if (ok) feed.finish().forEach { said.trySend(it) }
        } finally { said.close() }
    }

    /** Asks the model, shows the answer as it is written, and keeps the chat. [onPiece] gets each new piece, off the main thread. */
    private suspend fun answer(q: String, inCall: Boolean = false, onPiece: ((String) -> Unit)? = null): Pair<String, Boolean> {
        val system = Prompt.SYSTEM
        val history = messages.toList()
        val user = Msg("user", q)
        val reply = Msg("assistant", "")
        messages += user; messages += reply
        busy = true
        try {
            val found: List<Hit> = if (store.useNotes) withContext(Dispatchers.IO) { runCatching { notes.search(q) }.getOrDefault(emptyList()) } else emptyList()
            // someone who is waiting in a live chat gets the best part of the notes; reading three takes the model three times as long
            val hits = if (inCall) found.take(1) else found
            // what is added goes with the question, and stays with it: a changed earlier text would have to be read again
            val added = PhoneFacts.forQuestion(q, withContext(Dispatchers.IO) { phone.now() }) + if (inCall) Prompt.SPOKEN else ""
            // small things that a small model can't know are looked up, when the phone is online; the notes come first
            val guess = route(q)
            val lookup = if (!store.useWeb || hits.isNotEmpty() || (guess.surely(Kind.Chat, Kind.Hard, Kind.Notes) && !WebQuestion.asks(q))) null else WebQuestion.of(q, likely = guess.surely(Kind.Web))
            val online = lookup != null && withContext(Dispatchers.IO) { phone.network() } != null
            val web = if (online && lookup != Lookup.WhichPlace) Web.find(lookup!!, brief = inCall) else null
            web?.let { reply.web = it.from.joinToString(", ") + ". Sent: \u201c${it.sent}\u201d" }
            val said = web?.direct ?: if (online && lookup == Lookup.WhichPlace) "Which town do you want the weather for? Ask it like this: weather in Chennai." else null
            if (said != null) {
                onPiece?.invoke(said); reply.text = said
                return said to true
            }
            val withNotes = Prompt.withNotes(q, hits) + Prompt.fromWeb(web?.text, missing = lookup != null && web == null) + added
            user.sent = withNotes
            if (hits.isNotEmpty()) { reply.sources = hits.map { "${it.doc}, part ${it.part}" } }
            val written = StringBuilder()
            var shown = 0L
            val onText: (String) -> Boolean = { piece ->
                written.append(piece)
                onPiece?.invoke(piece)
                val now = SystemClock.uptimeMillis()
                if (now - shown > 80) { shown = now; val t = written.toString(); main.post { reply.text = t } }
                true
            }
            val big = if (guess.surely(Kind.Hard) && !inCall) bigModel() else null
            val slot = if (big != null) Llm.BIG else Llm.EVERYDAY
            suspend fun ask(chat: List<Pair<String, String>>) = withContext(Dispatchers.Default) {
                Llm.chat(chat, MAX_ANSWER, TEMPERATURE, slot, onText)
            }
            // the bigger model reads slowly, so it gets only the last messages
            var r = ask(Prompt.build(history, withNotes, if (big != null) 1500 else Prompt.HISTORY_CHARS, system))
            if (r.code == ChatResult.TOO_LONG) r = ask(Prompt.build(emptyList(), withNotes, system = system))
            if (r.code == ChatResult.TOO_LONG && hits.isNotEmpty()) {
                user.sent = q + added; reply.sources = emptyList()
                r = ask(Prompt.build(emptyList(), q + added, system = system))
            }
            main.removeCallbacksAndMessages(null)
            reply.text = written.toString().trim().ifEmpty {
                when (r.code) {
                    ChatResult.TOO_LONG -> "That question is too long for the model's memory. Try a shorter one."
                    ChatResult.FAILED, ChatResult.NO_MODEL -> "The model couldn't answer. Try again, or reload it in Settings."
                    else -> "(stopped)"
                }
            }
            reply.model = shortModelName(big ?: choice)
            if (r.done && r.newTokens > 0) reply.stats = "%.1f words/s".format(r.tokensPerSecond * 0.75)
            return reply.text to (r.code == ChatResult.DONE)
        } finally {
            busy = false
            withContext(NonCancellable + Dispatchers.IO) { chats.save(chatId, messages.toList()); store.currentChat = chatId }
        }
    }

    private fun shortModelName(c: ModelChoice) = c.name.removeSuffix(" Instruct")

    // ---------- a bigger model for hard questions ----------

    private var bigChoice: ModelChoice? = null
    private var bigRest: Job? = null
    /** True while the bigger model is being loaded. */
    var loadingBig by mutableStateOf(false); private set

    /** Loads the bigger model beside the everyday one, if there is one on the phone and memory for both. Null when the everyday one should answer. */
    private suspend fun bigModel(): ModelChoice? {
        bigRest?.cancel()
        if (!auto) return null
        val loaded = bigChoice
        val c = Fit.bigger(choice, onPhone(), phone.memory().availMem, loaded, autoThreads)
        if (c != null && c != loaded) {
            loadingBig = true
            val r = try { withContext(Dispatchers.Default) { if (loaded != null) Llm.unload(Llm.BIG); Llm.load(modelFile(c).path, CONTEXT, threads(), Llm.BIG) } } finally { loadingBig = false }
            bigChoice = if (r == 0) c else null
        }
        if (bigChoice == null) return null
        // its memory is given back when no hard question has come for a while
        bigRest = scope.launch { delay(BIG_REST_MS); while (busy) delay(1000); freeBig() }
        return bigChoice
    }

    /** Gives the memory of the bigger model back. The everyday one stays. */
    fun freeBig() {
        if (bigChoice == null || busy) return
        bigChoice = null; bigRest?.cancel()
        scope.launch(Dispatchers.Default) { Llm.unload(Llm.BIG) }
    }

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
        if (callOn || busy || model != ModelState.Ready) return
        stopSpeaking()
        callOn = true; callHeard = ""; callReply = ""
        callJob = scope.launch {
            try {
                while (callOn) callTurn(l)
            } finally {
                callOn = false; listening = false; micLevel = 0f
            }
        }
    }

    private suspend fun callTurn(l: Listener) {
        callPhase = CallPhase.Listening
        val clean = hear(l, 30, onEnd = { if (callOn) callPhase = CallPhase.Hearing }) { callHeard = it; callReply = "" }
        if (!callOn) return
        if (clean.isEmpty()) { delay(100); return }
        callHeard = clean; callReply = ""
        callPhase = CallPhase.Thinking
        if (act(clean, aloud = true)) return
        val sb = StringBuilder()
        answerAloud(
            clean, inCall = true,
            onPiece = { piece -> sb.append(piece); val t = sb.toString(); main.post { callReply = t } },
            onFirst = { scope.launch { if (callOn && callPhase == CallPhase.Thinking) callPhase = CallPhase.Speaking } },
        )
    }

    /** Stops the answer that is being said, and listens again. */
    fun interrupt() { Llm.stop(); quiet(); hearing?.stop() }

    fun endCall() {
        callOn = false
        Llm.stop(); quiet(); hearing?.stop()
        callJob?.cancel()
        speaking = false
    }

    fun stop() { if (waiting != null) answerJob?.cancel(); Llm.stop(); stopSpeaking(); hearing?.stop() }

    fun newChat() {
        if (busy) return
        stopSpeaking()
        chats.save(chatId, messages.toList())
        chatId = chats.newId(); store.currentChat = chatId
        messages.clear()
        readAhead()
    }

    fun openChat(id: String) {
        if (busy) return
        stopSpeaking()
        chats.save(chatId, messages.toList())
        chatId = id; store.currentChat = id
        messages.clear(); messages.addAll(chats.load(id))
        readAhead()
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
    private fun dirOf(p: VoicePack) = File(voiceDir, p.key).apply { mkdirs() }
    private fun archiveOf(p: VoicePack) = File(voiceDir, p.archiveName)

    /** True once the whole pack is on the phone. Goes by the file, because Android can forget a download that has finished. */
    private fun isDownloaded(p: VoicePack, st: Fetching? = downloadOf(p)): Boolean =
        (st == null || (st.finished && st.failed == null)) && archiveOf(p).length() == p.bytes

    private fun downloadOf(p: VoicePack) = fetcher.state(store.downloadId(p.key))

    /** Starts the download of [p], unless it is on the phone or on its way. */
    private fun startDownload(p: VoicePack, wifiOnly: Boolean = false) {
        if (p.ready(dirOf(p)) || isDownloaded(p) || downloadOf(p)?.finished == false) return
        store.setDownloadId(p.key, fetcher.start(p.url, p.archiveName, p.title, wifiOnly))
    }

    /** Waits until [p] has arrived, and unpacks it. False if that didn't work, with the reason in what [show] gets. */
    private suspend fun fetch(p: VoicePack, show: (VoiceState) -> Unit): Boolean {
        while (true) {
            val st = downloadOf(p)
            if (isDownloaded(p, st)) break
            if (st == null || st.finished) {
                forgetDownload(p)
                show(VoiceState.Problem(st?.failed ?: if (st == null) "The voice download was cancelled." else "The voice download came incomplete. Try again."))
                return false
            }
            show(VoiceState.Downloading((st.done * 100 / p.bytes).toInt(), st.paused))
            delay(700)
        }
        show(VoiceState.Unpacking(0))
        val dir = dirOf(p)
        val short = p.missing(dir).sumOf { p.files.getValue(it) - File(dir, it).length() } + SPARE_SPACE - voiceDir.usableSpace
        if (short > 0) { show(VoiceState.Problem(noSpace(short))); return false }
        try {
            withContext(Dispatchers.IO) {
                var shown = 0L
                p.unpack(archiveOf(p), dir) { part ->
                    ensureActive()
                    val now = SystemClock.uptimeMillis()
                    if (now - shown > 200) { shown = now; scope.launch { if (!p.ready(dir)) show(VoiceState.Unpacking((part * 100).toInt())) } }
                }
            }
            forgetDownload(p)
            return true
        } catch (e: CancellationException) { throw e } catch (e: DamagedPack) {
            Log.w("AiHelper", "voice unpack ${p.key}", e)
            forgetDownload(p)
            show(VoiceState.Problem("The voice download was damaged. Tap Try again to download it again."))
        } catch (e: IOException) {
            Log.w("AiHelper", "voice unpack ${p.key}", e)
            show(VoiceState.Problem(if (voiceDir.usableSpace < SPARE_SPACE) noSpace(SPARE_SPACE) else "The voice files couldn't be saved (${e.message}). The download is kept: tap Try again."))
        }
        return false
    }

    private fun noSpace(bytes: Long) = "The phone is short of space. Free about ${bytes / 1_000_000 + 1} MB, then tap Try again. The download is kept."

    /** Removes the downloaded pack, and Android's record of it. */
    private fun forgetDownload(p: VoicePack) {
        fetcher.cancel(store.downloadId(p.key)); store.setDownloadId(p.key, -1)
        archiveOf(p).delete()
    }

    /** After the app was closed: goes on with the downloads or the unpacking where they were. */
    private fun resumeVoice() {
        (listOf(VoiceFiles.parakeet) + Voices.all.mapNotNull { it.pack }.distinct()).forEach { p -> if (p.ready(dirOf(p)) && archiveOf(p).exists()) forgetDownload(p) }
        fun waiting(p: VoicePack) = !p.ready(dirOf(p)) && (store.downloadId(p.key) >= 0 || isDownloaded(p))
        val w = VoiceFiles.parakeet; val old = VoiceFiles.whisper
        // Whisper is from an older version. Parakeet, which is much faster, comes by itself over Wi-Fi; until then Whisper goes on working.
        if (old.ready(dirOf(old)) && !w.ready(dirOf(w)) && !waiting(w)) startDownload(w, wifiOnly = true)
        if (w.ready(dirOf(w)) || waiting(w)) watchListener()
        // someone who switched voice on before Piper was here gets the new main voice by itself, over Wi-Fi
        if (w.ready(dirOf(w)) && !store.mainVoiceFetched) { store.mainVoiceFetched = true; Voices.DEFAULT.pack?.let { startDownload(it, wifiOnly = true) } }
        Voices.all.distinctBy { it.pack }.filter { v -> v.pack?.let(::waiting) == true }.forEach { watchVoice(it) }
    }

    // ---------- speech to text ----------

    /** Downloads what is needed to speak to the app: Parakeet, and the picked voice if it isn't on the phone yet. */
    fun enableVoice() {
        if (voice != VoiceState.Off && voice !is VoiceState.Problem) return
        store.mainVoiceFetched = true
        startDownload(VoiceFiles.parakeet)
        watchListener()
        if (!isOnPhone(speakerChoice)) getVoice(speakerChoice)
    }

    /** True while the older, slower speech to text still does the work. */
    var oldListener by mutableStateOf(false); private set
    /** How the download of the faster speech to text stands, while the older one works. */
    var newListener by mutableStateOf<VoiceState?>(null); private set

    private fun watchListener() {
        val p = VoiceFiles.parakeet; val old = VoiceFiles.whisper
        voiceJob?.cancel()
        // set at once, so that the download button doesn't come back while the app is still looking
        oldListener = !p.ready(dirOf(p)) && old.ready(dirOf(old))
        voice = if (p.ready(dirOf(p)) || oldListener) VoiceState.Loading else VoiceState.Downloading(0, false)
        voiceJob = scope.launch {
            if (oldListener) { startListener(old); newListener = VoiceState.Downloading(0, false) }
            if (!p.ready(dirOf(p)) && !fetch(p) { if (oldListener) newListener = it else voice = it }) return@launch
            // not in the middle of a question
            while (listening || transcribing || callOn) delay(300)
            startListener(p)
            if (voice == VoiceState.Ready) { oldListener = false; newListener = null; withContext(Dispatchers.IO) { dirOf(old).deleteRecursively() } }
        }
    }

    private suspend fun startListener(p: VoicePack) {
        voice = VoiceState.Loading
        voice = try {
            val made = withContext(Dispatchers.Default) { Listener(dirOf(p), 2, app.assets) }
            val before = listener
            listener = made; before?.release()
            VoiceState.Ready
        } catch (e: CancellationException) { throw e } catch (e: Throwable) {
            Log.w("AiHelper", "listener load", e); VoiceState.Problem("Speech to text couldn't start: ${e.message ?: "unknown reason"}")
        }
    }

    /** Asks again for the faster speech to text, now also over mobile data. */
    fun getNewListener() {
        forgetDownload(VoiceFiles.parakeet)
        startDownload(VoiceFiles.parakeet)
        watchListener()
    }

    fun deleteListener() {
        hearing?.stop(); endCall()
        voiceJob?.cancel()
        val l = listener; listener = null
        voice = VoiceState.Off; oldListener = false; newListener = null
        forgetDownload(VoiceFiles.parakeet)
        scope.launch {
            while (hearing != null) delay(50)
            l?.release()
        }
        dirOf(VoiceFiles.whisper).deleteRecursively(); dirOf(VoiceFiles.parakeet).deleteRecursively()
    }

    // ---------- the voice that speaks ----------

    /** Android's own voice: the backup, and what speaks until another voice is on the phone. */
    private val phoneSpeaker = PhoneSpeaker(app)
    private var sherpa: SherpaSpeaker? = null
    private val speaker: Speaker get() = sherpa ?: phoneSpeaker

    /** The voice that is picked in Settings. */
    var speakerChoice by mutableStateOf(Voices.byId(store.voiceId)); private set
    /** The voice that really speaks now, by name, or null while it starts. */
    var speakingAs by mutableStateOf<String?>(null); private set
    /** Why the backup speaks instead of the picked voice, or why nothing speaks. */
    var speakerNote by mutableStateOf<String?>(null); private set
    /** How the voice packs stand that are being fetched, by pack. */
    val voiceDownloads = mutableStateMapOf<String, VoiceState>()
    private val voiceWatchers = mutableMapOf<String, Job>()
    private var speakerJob: Job? = null
    /** Counts up when a voice arrives or is deleted, so the list on the screen looks again. */
    var voicesChanged by mutableStateOf(0); private set

    fun isOnPhone(v: VoiceChoice) = v.pack?.let { it.ready(dirOf(it)) } ?: true

    fun pickVoice(v: VoiceChoice) {
        if (!isOnPhone(v)) return getVoice(v)
        stopSpeaking()
        store.voiceId = v.id; speakerChoice = v
        startSpeaker()
    }

    /** Downloads [v], and picks it. The voice in use goes on until it has arrived. */
    fun getVoice(v: VoiceChoice) {
        val p = v.pack ?: return
        store.voiceId = v.id; speakerChoice = v
        // a download that waits for Wi-Fi is asked for again without that
        if (downloadOf(p)?.paused == true) forgetDownload(p)
        startDownload(p)
        watchVoice(v)
    }

    private fun watchVoice(v: VoiceChoice) {
        val p = v.pack ?: return
        voiceWatchers[p.key]?.cancel()
        voiceDownloads[p.key] = VoiceState.Downloading(0, false)
        voiceWatchers[p.key] = scope.launch {
            if (!fetch(p) { voiceDownloads[p.key] = it }) return@launch
            voiceDownloads.remove(p.key); voicesChanged++
            if (speakerChoice.pack == p) startSpeaker()
        }
    }

    fun cancelVoice(v: VoiceChoice) {
        val p = v.pack ?: return
        voiceWatchers.remove(p.key)?.cancel(); voiceDownloads.remove(p.key)
        forgetDownload(p)
    }

    fun deleteVoice(v: VoiceChoice) {
        val p = v.pack ?: return
        stopSpeaking()
        cancelVoice(v)
        dirOf(p).deleteRecursively(); voicesChanged++
        if (speakerChoice.pack == p) startSpeaker()
    }

    /** Starts the picked voice. If it isn't there or doesn't start, Android's voice speaks. */
    private fun startSpeaker() {
        val v = speakerChoice
        speakerJob?.cancel()
        speakerJob = scope.launch {
            speakingAs = null; speakerNote = null
            var problem: String? = null
            var made: SherpaSpeaker? = null
            if (v.engine != Engine.Phone) {
                if (!isOnPhone(v)) problem = "${v.name} isn't on this phone yet, so the phone's own voice speaks."
                else try { made = SherpaSpeaker.make(app, v, dirOf(v.pack!!)) } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                    Log.w("AiHelper", "voice load ${v.id}", e); problem = "${v.name} couldn't start, so the phone's own voice speaks."
                }
            }
            val old = sherpa
            sherpa = made
            old?.let { SherpaSpeaker.release(it) }
            if (made != null) { speakingAs = v.name; return@launch }
            if (phoneSpeaker.ready()) { speakingAs = Voices.PHONE.name; speakerNote = problem }
            else speakerNote = if (v.engine == Engine.Phone || problem == null) NO_PHONE_VOICE else "${v.name} can't speak yet. $NO_PHONE_VOICE"
        }
    }

    /** Counts what is said aloud, so that an answer that was stopped can't switch off the sign for the next one. */
    private var sayings = 0

    /** Says sentences as they come, with the picked voice. If that voice stops working, Android's says the rest. */
    private suspend fun sayAloud(sentences: ReceiveChannel<String>, onFirst: () -> Unit = {}) {
        val me = ++sayings
        val first: () -> Unit = { scope.launch { if (me == sayings) speaking = true }; onFirst() }
        try {
            try { speaker.sayStream(sentences, first) } catch (e: VoiceFailed) {
                if (speaker === phoneSpeaker) throw e
                speakerNote = "${speakerChoice.name} stopped working, so the phone's own voice speaks."
                val rest = Channel<String>(Channel.UNLIMITED)
                coroutineScope {
                    launch { rest.send(e.unsaid); for (s in sentences) rest.send(s); rest.close() }
                    phoneSpeaker.sayStream(rest, first)
                }
            }
        } catch (e: VoiceFailed) {
            Log.w("AiHelper", "nothing can speak", e); speakerNote = NO_PHONE_VOICE
            for (s in sentences) Unit // nobody can say them
        } finally { if (me == sayings) speaking = false }
    }

    fun speak(text: String) {
        stopSpeaking()
        speakJob = scope.launch { speaker.let { sayAloud(it.sentences(text)) } }
    }

    /** The voice whose sample is being played, by its id. */
    var sampling by mutableStateOf<String?>(null); private set
    private var player: MediaPlayer? = null

    /** Plays how [v] sounds, from a short recording in the app, so it needs no download. Android's own voice speaks it itself. */
    fun sample(v: VoiceChoice) {
        val again = sampling == v.id
        stopSpeaking()
        if (again) return
        if (v.engine == Engine.Phone) {
            sampling = v.id
            speakJob = scope.launch {
                try { phoneSpeaker.sayStream(phoneSpeaker.sentences(SAMPLE)) } catch (e: VoiceFailed) { speakerNote = NO_PHONE_VOICE } finally { if (sampling == v.id) sampling = null }
            }
            return
        }
        player = try {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                app.assets.openFd("samples/${v.id}.ogg").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                setOnCompletionListener { endSample() }
                prepare(); start()
                sampling = v.id
            }
        } catch (e: IOException) { Log.w("AiHelper", "sample ${v.id}", e); null }
    }

    private fun endSample() { player?.release(); player = null; sampling = null }

    /** How hard the voice had to work for the last thing it said: seconds of work for a second of speech. */
    fun speakerLoad(): Float? = sherpa?.last?.load

    private fun quiet() { sherpa?.stop(); phoneSpeaker.stop(); endSample() }

    fun stopSpeaking() { quiet(); speakJob?.cancel(); speaking = false }

    /** Records a question, turns it into text and asks it. Needs the microphone permission first. */
    fun listen() {
        val l = listener ?: return
        if (busy || listening || transcribing) return
        stopSpeaking()
        scope.launch {
            val text = hear(l, 60, onEnd = { transcribing = true }) { hearingText = it }
            if (text.isNotEmpty()) send(text, spoken = true)
        }
    }

    /** Records one question and gives its text. [onText] gets the words while they are being said. */
    private suspend fun hear(l: Listener, maxSeconds: Int, onEnd: () -> Unit, onText: (String) -> Unit): String {
        hearingText = ""
        listening = true
        // what the recording's own threads report about a question that is over must not show for the next one
        val h = try { Hearing(l, Microphone(), maxSeconds) } catch (e: Exception) { Log.w("AiHelper", "microphone", e); listening = false; return "" }
        hearing = h
        fun show(what: () -> Unit) { main.post { if (hearing === h) what() } }
        return try {
            h.run(
                onLevel = { lv -> show { micLevel = lv } },
                onEnd = { show { listening = false; micLevel = 0f; onEnd() } },
                onText = { t -> show { onText(t) } },
            )
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("AiHelper", "speech to text", e); "" } finally {
            hearing = null; listening = false; transcribing = false; micLevel = 0f; hearingText = ""
        }
    }

    fun stopListening() { hearing?.stop() }

    // last, so that every property above is set before it runs
    init {
        Llm.init(app.applicationInfo.nativeLibraryDir)
        messages.addAll(chats.load(chatId))
        resumeModels()
        resumeVoice()
        startSpeaker()
        scope.launch { docs = withContext(Dispatchers.IO) { notes.docs() } }
        updater.checkQuietly()
    }

    companion object {
        /** Tokens the model keeps in view: the question, notes, earlier messages and the answer. */
        const val CONTEXT = 4096
        const val MAX_ANSWER = 768
        /** How long the bigger model stays in memory after its last answer. */
        private const val BIG_REST_MS = 180_000L
        const val TEMPERATURE = 0.3f
        /** Space left free on the phone when the voice is unpacked. */
        private const val SPARE_SPACE = 50_000_000L
        private const val SAMPLE = "Hello. I can read your answers aloud, any time you like."
        private const val NO_PHONE_VOICE = "The phone has no English voice that works offline. Add one in the phone's settings under text-to-speech, or get one of the voices here."
    }
}
