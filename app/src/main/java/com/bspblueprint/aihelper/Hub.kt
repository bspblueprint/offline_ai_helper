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
import com.bspblueprint.aihelper.commands.CommandList
import com.bspblueprint.aihelper.llm.ChatResult
import com.bspblueprint.aihelper.llm.Cores
import com.bspblueprint.aihelper.llm.Measured
import com.bspblueprint.aihelper.llm.Speed
import com.bspblueprint.aihelper.llm.Team
import com.bspblueprint.aihelper.llm.Threads
import com.bspblueprint.aihelper.llm.Boost
import com.bspblueprint.aihelper.llm.Lite
import com.bspblueprint.aihelper.llm.Tensor
import com.bspblueprint.aihelper.llm.Tried
import com.bspblueprint.aihelper.llm.Turn
import com.bspblueprint.aihelper.llm.Way
import com.bspblueprint.aihelper.llm.Ways
import com.bspblueprint.aihelper.llm.GpuResult
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.ModelChoice
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.maths.Sums
import com.bspblueprint.aihelper.notes.Hit
import com.bspblueprint.aihelper.notes.NoteDoc
import com.bspblueprint.aihelper.notes.Notes
import com.bspblueprint.aihelper.phone.AppName
import com.bspblueprint.aihelper.phone.AppNames
import com.bspblueprint.aihelper.phone.Apps
import com.bspblueprint.aihelper.phone.Clock
import com.bspblueprint.aihelper.phone.ClockTalk
import com.bspblueprint.aihelper.phone.Phone
import com.bspblueprint.aihelper.phone.PhoneFacts
import com.bspblueprint.aihelper.phone.TaskCalendar
import com.bspblueprint.aihelper.phone.TamilTalk
import com.bspblueprint.aihelper.route.Route
import com.bspblueprint.aihelper.ui.Bubble
import com.bspblueprint.aihelper.update.Updater
import com.bspblueprint.aihelper.voice.DamagedPack
import com.bspblueprint.aihelper.voice.Ears
import com.bspblueprint.aihelper.voice.Hearing
import com.bspblueprint.aihelper.voice.Listener
import com.bspblueprint.aihelper.voice.Microphone
import com.bspblueprint.aihelper.voice.PhoneVoice
import com.bspblueprint.aihelper.voice.TamilVoice
import com.bspblueprint.aihelper.voice.TamilVoices
import com.bspblueprint.aihelper.voice.Recording
import com.bspblueprint.aihelper.voice.Speaks
import com.bspblueprint.aihelper.voice.Sound
import com.bspblueprint.aihelper.voice.SpeechFeed
import com.bspblueprint.aihelper.voice.SpokenText
import com.bspblueprint.aihelper.voice.TamilFiles
import com.bspblueprint.aihelper.voice.TamilListener
import com.bspblueprint.aihelper.voice.TamilRoom
import com.bspblueprint.aihelper.voice.Tongue
import com.bspblueprint.aihelper.voice.TwoTongues
import com.bspblueprint.aihelper.voice.VoiceFailed
import com.bspblueprint.aihelper.voice.VoiceFiles
import com.bspblueprint.aihelper.voice.VoicePack
import com.bspblueprint.aihelper.voice.WhichTongue
import com.bspblueprint.aihelper.web.Found
import com.bspblueprint.aihelper.web.Lookup
import com.bspblueprint.aihelper.web.StockCard
import com.bspblueprint.aihelper.web.Web
import com.bspblueprint.aihelper.web.WebAnswers
import com.bspblueprint.aihelper.web.WebQuestion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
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
    private val clock = Clock(app)
    private val calendar = TaskCalendar(app)
    val photos = Photos(app)
    /** The commands of assets/commands.tsv. Read when the first question comes, which takes a few milliseconds. */
    private val commands by lazy { app.assets.open("commands.tsv").bufferedReader().useLines { CommandList(it) } }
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

    // ---------- the models ----------
    // Two models at a time, loaded once in the background when the app opens: the small one, and the picked one of the big ones.
    // They stay in memory for as long as the app runs, see ReadyService.

    /** The model that answers what isn't a short correction. */
    var big by mutableStateOf(Models.big.firstOrNull { it.id == store.bigModel } ?: Models.big.first()); private set
    /** The models that must be there to answer. */
    val inUse get() = listOf(Models.LFM, big)
    /** Why another model than the picked one is in use. */
    var pickProblem by mutableStateOf<String?>(null); private set

    /** Lets [m] answer from now on. It takes the place of the other big model in memory. */
    fun pick(m: ModelChoice) {
        if (m == big || m !in Models.big || m.id !in haveModels) { if (m == big && Tensor.here) store.bigModel = m.id; return }
        pickProblem = null; store.loadsCutShort = 0
        scope.launch {
            // not in the middle of an answer
            while (busy || model == ModelState.Loading || callOn) delay(200)
            if (m == big || m.id !in haveModels) return@launch
            big = m; store.bigModel = m.id
            if (haveAll()) startModels()
        }
    }

    private fun haveAll() = inUse.all { it.id in haveModels }

    /** Frees the space of a big model that isn't needed to answer. */
    fun delete(m: ModelChoice) {
        if (busy || model == ModelState.Loading || m == big || m !in Models.big) return
        haveModels = haveModels - m.id; store.setMeasured(m.id, null)
        if (m == Models.GEMMA_LITE) { keepTried(tried.filter { it.way.engine != Way.LITE }); scope.launch(Dispatchers.IO) { WayTrial.cache(app).deleteRecursively() } }
        scope.launch(Dispatchers.IO) { File(fetcher.dir, m.file).delete() }
    }

    private fun fileOf(m: ModelChoice) = File(fetcher.dir, m.file)

    /** The downloads that are running, by model. */
    val downloads = mutableStateMapOf<String, Fetching>()
    /** What is on the phone. */
    var haveModels by mutableStateOf<Set<String>>(emptySet()); private set
    var downloadProblem by mutableStateOf<String?>(null); private set
    private val watchers = mutableMapOf<String, Job>()
    /** How much of both models has been loaded, 0 to 1, while [model] is Loading. */
    var loadPart by mutableStateOf(0f); private set
    /** How long the last load took, until both models could answer, and the memory the app then used. */
    var loadedInMs by mutableStateOf<Long?>(null); private set
    var memoryUsed by mutableStateOf<Long?>(null); private set

    /** Downloads those of [models] that are missing. */
    fun download(models: List<ModelChoice> = inUse) {
        downloadProblem = null
        models.filter { it.id !in haveModels && downloads[it.id] == null }.forEach { m ->
            downloads[m.id] = Fetching(0, m.bytes, false, null, false)
            split(m)
        }
    }

    /** True while a model comes in parts. */
    val splitting get() = splits.isNotEmpty()
    private val splits = mutableStateMapOf<String, Job>()
    private fun splitFile(m: ModelChoice) = File(fetcher.dir, m.file + ".split")

    /** Downloads [m] over several connections at once, or goes on with that. */
    private fun split(m: ModelChoice) {
        val file = splitFile(m)
        splits[m.id] = scope.launch {
            try {
                leaving.remove(m.id)?.join()
                SplitDownload(m.url, file, if (m.bytes > 500_000_000) 8 else 4, fetcher::awaitNetwork) { p ->
                    main.post { if (splits[m.id]?.isActive == true) downloads[m.id] = Fetching(p.done, p.total, false, null, p.waiting && p.speed == 0L, p.speed, p.parts, p.checking) }
                }.run()
                arrived(m, file)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w("AiHelper", "download ${m.id}", e)
                downloads.remove(m.id)
                downloadProblem = "${m.name}: " + ((e as? DownloadStopped)?.message ?: "The download stopped (${e.message}). Try again.")
            } finally { if (splits[m.id] === coroutineContext[Job]) splits.remove(m.id) }
        }
        keepDownloading()
    }

    /** Lets a running model download go on when the app isn't on the screen. Android allows that to begin only while it is. */
    fun keepDownloading() { if (splitting) DownloadService.start(app) }

    /** Takes a model that has come completely into use. */
    private suspend fun arrived(m: ModelChoice, file: File) {
        val ok = withContext(Dispatchers.IO) { (Fetcher.looksLikeModel(file, m.file) && file.renameTo(File(fetcher.dir, m.file))).also { if (!it) SplitDownload.delete(file) } }
        downloads.remove(m.id)
        if (ok) {
            haveModels = haveModels + m.id
            if (m == Models.GEMMA_LITE) { if (haveAll() && model == ModelState.Missing) startModels() }
            // whoever downloads another big model wants to use it
            else if (m in Models.big && m != big) pick(m) else if (haveAll() && model != ModelState.Loading) startModels()
        }
        else downloadProblem = "The downloaded file of ${m.name} isn't a model. Download it again."
    }

    fun cancelDownload(models: List<ModelChoice> = Models.all) {
        models.filter { downloads[it.id] != null }.forEach { m ->
            watchers.remove(m.id)?.cancel(); downloads.remove(m.id)
            val id = store.downloadId(m.id); store.setDownloadId(m.id, -1)
            val job = splits.remove(m.id)
            job?.cancel()
            // not before it has stopped writing
            leaving[m.id] = scope.launch(Dispatchers.IO) { job?.join(); fetcher.cancel(id); File(fetcher.dir, m.file + ".part").delete(); SplitDownload.delete(splitFile(m)) }
        }
    }

    /** Cancelled downloads that are still being cleaned up. */
    private val leaving = mutableMapOf<String, Job>()

    /** A download that an older version of the app began with Android's download service. */
    private fun watch(m: ModelChoice, id: Long) {
        watchers[m.id]?.cancel()
        watchers[m.id] = scope.launch {
            while (true) {
                val st = withContext(Dispatchers.IO) { fetcher.state(id) }
                if (st == null || st.failed != null) {
                    store.setDownloadId(m.id, -1); downloads.remove(m.id)
                    downloadProblem = "${m.name}: " + (st?.failed ?: "The download was cancelled.")
                    return@launch
                }
                if (st.finished) break
                downloads[m.id] = st
                delay(700)
            }
            store.setDownloadId(m.id, -1)
            arrived(m, File(fetcher.dir, m.file + ".part"))
        }
    }

    private fun startModels() {
        aheadJob?.cancel()
        model = ModelState.Loading; loadPart = 0f; loadedInMs = null; memoryUsed = null
        modelJob = scope.launch { load() }
        readAhead()
    }

    /** A model reads its instructions once, not at every start: what it made of them is kept in a small file. */
    private fun warm(m: ModelChoice, vararg starts: List<Pair<String, String>>) {
        val dir = File(app.cacheDir, "read").apply { mkdirs() }
        val end = "-${BuildConfig.VERSION_CODE}"
        // those of older versions of the app don't fit any more
        dir.listFiles()?.forEach { if (!it.name.endsWith(end)) it.delete() }
        starts.forEach { Llm.warm(m.slot, it, kept = File(dir, "${m.id}-${fileOf(m).length()}-${it.hashCode()}$end").path) }
    }

    private suspend fun load(): Unit = coroutineScope {
        stopMeasuring()
        // Android ended the app twice while it was loading this model: another try would end it again
        if (store.loadsCutShort >= 2) {
            store.loadsCutShort = 0
            if (big != Models.GEMMA_LITE) { model = ModelState.Problem("Android closed Thunai twice while ${big.name} was being loaded, because the phone's memory was too full. Close other apps, then tap Try again."); return@coroutineScope }
            wayFailed("Thunai ended twice while it was being loaded")
        }
        if (!haveAll()) { model = ModelState.Missing; return@coroutineScope }
        val began = SystemClock.elapsedRealtime()
        val two = inUse
        val all = two.sumOf { it.bytes }.toFloat()
        val before = MutableStateFlow(0f); val share = MutableStateFlow(0f)
        val showing = launch(Dispatchers.Default) { while (true) { val p = before.value + share.value * Llm.progress(); main.post { if (p > loadPart) loadPart = p }; delay(100) } }
        val r = withContext(Dispatchers.Default) {
            Llm.init(app.applicationInfo.nativeLibraryDir)
            store.loadsCutShort++
            // first the room that the model before it took
            Llm.unload(big.slot)
            if (Tensor.here) Lite.unload()
            var bad = 0
            for (m in two) {
                share.value = 0f; before.value = two.takeWhile { it != m }.sumOf { it.bytes } / all
                val showShare = launch { delay(60); share.value = m.bytes / all }
                bad = if (m == Models.GEMMA_LITE) (if (Lite.load(fileOf(m).path, WayTrial.cache(app), way(), CONTEXT, photosOnGpu = false) == null) 0 else 2) else Llm.load(m.slot, fileOf(m).path, if (m == Models.LFM) SMALL_CONTEXT else CONTEXT, threads(), noThink = m.noThink)
                showShare.cancel()
                if (bad != 0) break
                if (m == Models.LFM) warm(m, Route.START, listOf("system" to Prompt.SMALL)) else if (m != Models.GEMMA_LITE) warm(m, listOf("system" to Prompt.SYSTEM))
            }
            bad
        }
        showing.cancel()
        store.loadsCutShort = 0
        if (r != 0 && big == Models.GEMMA_LITE) { wayFailed("it couldn't be loaded"); return@coroutineScope load() }
        loadedInMs = SystemClock.elapsedRealtime() - began
        memoryUsed = withContext(Dispatchers.Default) { android.os.Debug.getPss() * 1024 }
        Log.i("AiHelper", "models loaded ($r) in $loadedInMs ms, the app uses ${memoryUsed!! / 1_000_000} MB")
        model = when (r) {
            0 -> ModelState.Ready
            1 -> ModelState.Problem("A model file couldn't be read. Delete the models and download them again.")
            else -> ModelState.Problem("There wasn't enough memory for both models. Close other apps, then tap Try again.")
        }
        if (onScreen) stayReady()
    }

    /** After "Close other apps": loads the models once more. */
    fun tryAgain() { if (model is ModelState.Problem && haveAll()) startModels() }

    /** Google's engine doesn't work on this phone: Gemma then answers with llama.cpp, for which it is another file. */
    private fun useOtherForm() {
        big = Models.GEMMA; store.bigModel = null; store.loadsCutShort = 0
        pickProblem = "Google's engine for this Pixel doesn't work here, so ${big.name} answers in another form, without photos."
        Log.w("AiHelper", pickProblem!!)
        if (big.id !in haveModels) model = ModelState.Missing
    }

    // ---------- the fastest way on a Pixel 9 phone ----------
    // It is fixed, see Ways.LITE, and nothing is tried by itself. Settings picks the graphics chip or the processor.
    // On other phones nothing here is used: the processor answers there.

    /** What failed on this phone, or what the test APK's comparison gave. */
    var tried by mutableStateOf(if (Tensor.here) Tried.listOf(store.tried) else emptyList()); private set
    private fun keepTried(l: List<Tried>) { tried = l; store.tried = Tried.text(l) }

    /** How [big] works now. */
    fun way(m: ModelChoice = big): Way =
        if (m == Models.GEMMA_LITE) liteWay() ?: Ways.LITE.last()
        else Way(Way.LLAMA, team = threads().write, boost = Tensor.here && Ways.usable(tried, Way.LLAMA).firstOrNull()?.way?.boost == true)
    /** The best way of Google's engine that hasn't failed here. Null when none is left. */
    private fun liteWay(): Way? = Ways.next(tried, useChip, forPhoto)
    /** Picked in Settings: Gemma answers on the graphics chip, or on the processor only. */
    var useChip by mutableStateOf(store.useChip); private set
    /** True while the open chat has a photo: a chip that failed with one then leaves it to the processor, and goes on with everything else. */
    private var forPhoto = false

    /** Takes [on] into use at once. The graphics chip gets a new chance with it, also after it failed here. */
    fun chooseChip(on: Boolean) {
        if (busy || model == ModelState.Loading || callOn || testing) return
        store.useChip = on; useChip = on
        if (on) keepTried(tried.filter { !it.way.gpu })
        if (Models.GEMMA_LITE.id !in haveModels) return
        pickProblem = null; big = usual()
        if (haveAll()) startModels()
    }
    /** Why the graphics chip doesn't answer although it was picked, or null. */
    val chipProblem: String? get() = if (useChip && liteWay()?.gpu != true) tried.firstOrNull { it.way == Ways.LITE.first() }?.let { it.problem.ifEmpty { "it gave wrong answers" } } else null

    /** The model that answers: the one picked in Settings, or else the usual one, if it works here. */
    private fun usual(): ModelChoice {
        store.bigModel?.let { id -> Models.big.firstOrNull { it.id == id }?.let { return it } }
        return if (Tensor.here && liteWay() == null) Models.GEMMA else Models.big.first()
    }

    /** The way at work can't be used on this phone: the next one takes its place, in the end llama.cpp. */
    private fun wayFailed(why: String, photo: Boolean = false) {
        val w = asUsed(way(), photo)
        Log.w("AiHelper", "way ${w.id} no longer used: $why")
        keepTried(if (tried.any { it.way == w }) tried.map { if (it.way == w) it.copy(problem = why) else it } else tried + Tried(w, problem = why))
        store.wayCutShort = 0; store.wayAtWork = null
        if (liteWay() == null) useOtherForm()
    }

    /** One answer of the big model, on whatever it works. */
    private fun bigChat(turns: List<Turn>, max: Int, temp: Float = TEMPERATURE, onText: (String) -> Boolean): ChatResult {
        val w = way()
        if (big != Models.GEMMA_LITE) {
            fun go() = Llm.chat(big.slot, turns.map { it.role to it.text }, max, temp, onText)
            return if (w.boost) boost.during(Llm.tids(big.slot), work = ::go) else go()
        }
        return liteAtWork(w, turns) { boost.during(Lite.tids, w.gpu) { Lite.chat(turns, max, temp, onText) } }.also { if (it.done) store.wayCutShort = 0 }
    }
    private val working = java.util.concurrent.atomic.AtomicInteger()
    /** Lets Google's engine work. If it ends the app meanwhile, the next start knows what was at work. An answer can begin before reading ahead has ended. */
    private fun <T> liteAtWork(w: Way, turns: List<Turn>, work: () -> T): T {
        synchronized(working) { working.incrementAndGet(); store.wayAtWork = asUsed(w, turns.any { it.photo != null }).id }
        try { return work() } finally { synchronized(working) { if (working.decrementAndGet() == 0) store.wayAtWork = null } }
    }
    private val boost by lazy { Boost(app) }
    /** What a failure of the graphics chip is written down for: with a photo it says nothing about answers without one. */
    private fun asUsed(w: Way, photo: Boolean) = if (photo && w.gpu) w.copy(build = Way.PHOTO_CPU) else w

    /** How far trying is: the step, how many there are, and what is being tried. */
    data class Trying(val step: Int, val of: Int, val name: String)
    var tryingWay by mutableStateOf<Trying?>(null); private set

    /** The test APK's comparison, only when it is asked for there: tries every way by itself, each in a process of its own, and all that shows why this phone is as fast as it is. */
    fun tryWays() {
        if (!Tensor.here || trialJob?.isActive == true || !idle(true) || store.threads > 0) return
        val lite = fileOf(Models.GEMMA_LITE).takeIf { it.isFile } ?: return; val other = fileOf(Models.GEMMA).takeIf { it.isFile }
        val now = if (other != null) way(Models.GEMMA) else null
        val had = if (store.comparison == 0) emptyList() else tried
        store.comparison = 1
        trying = true; model = ModelState.Loading; loadPart = 0f
        trialJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                withContext(Dispatchers.Default) { inUse.forEach { Llm.unload(it.slot) }; Lite.unload() }
                keepTried(had)
                val steps = WayTrial.fullPlan(cores, now, true)
                val more = 2; val vulkan = other != null
                suspend fun step(i: Int, w: Way) {
                    if (tried.any { it.way == w }) return
                    tryingWay = Trying(i, steps.size + more + if (vulkan) 1 else 0, w.name)
                    if (i > 1) WayTrial.rest(app)
                    keepTried(tried + WayTrial.run(app, w, if (w.engine == Way.LITE) lite else other ?: lite))
                }
                steps.forEachIndexed { i, w -> step(i + 1, w) }
                // the photo part, with the way that will answer
                WayTrial.photoWays(tried).forEachIndexed { i, w -> if (i == 0 || tried.none { it.way.build == Way.PHOTO_GPU && it.problem.isEmpty() && it.right.isNotEmpty() }) step(steps.size + 1 + i, w) }
                if (other != null && GpuTrial.possible(app) && store.gpu(Models.GEMMA.id) == null) {
                    tryingWay = Trying(steps.size + more + 1, steps.size + more + 1, "Gemma 4 with llama.cpp, graphics chip (Vulkan)")
                    WayTrial.rest(app)
                    store.setGpu(Models.GEMMA.id, GpuTrial.run(app, other, threads(), noThink = Models.GEMMA.noThink, careful = true).toString()); measuredNow++
                }
                store.comparison = 2
                pickProblem = null
            } finally {
                trying = false; tryingWay = null
                big = usual()
                startModels()
            }
        }
    }

    // ---------- photos ----------

    /** The photo that goes with the next question. */
    var photo by mutableStateOf<String?>(null); private set
    var photoProblem by mutableStateOf<String?>(null); private set
    fun photoFile(name: String): String = photos.file(name).path
    /** False when the model that reads photos isn't here. The chat offers its download then. */
    fun mayAddPhoto(): Boolean { val here = Models.GEMMA_LITE.id in haveModels; photoProblem = if (here) null else "Photos need ${Models.GEMMA_LITE.name}. Download it first."; return here }

    fun addPhoto(uri: Uri?) { if (uri != null) take { photos.add(uri) } }
    fun addShot(taken: Boolean) { if (taken) take { photos.fromCamera() } }
    private fun take(make: () -> String?) {
        photoProblem = null
        scope.launch {
            val name = withContext(Dispatchers.IO) { make() }
            if (name == null) photoProblem = "That picture couldn't be opened." else { removePhoto(); photo = name }
        }
    }
    fun removePhoto() { photo?.let { old -> scope.launch(Dispatchers.IO) { photos.delete(listOf(old)) } }; photo = null }

    /** Photos need Gemma in Google's form. When another model answers here, it takes over for the chat that has the photo. */
    private suspend fun rightModelFor(withPhoto: Boolean) {
        if (!Tensor.here) return
        val had = way()
        forPhoto = withPhoto
        val works = Models.GEMMA_LITE.id in haveModels && liteWay() != null
        val want = if (withPhoto && works) Models.GEMMA_LITE else usual()
        if (want == big && way() == had || want.id !in haveModels) return
        big = want
        loadNow()
    }

    /** Loads the models in the middle of an answer. That goes on when the answer or the self-test is stopped meanwhile, or no model would be there afterwards. */
    private suspend fun loadNow() {
        model = ModelState.Loading; loadPart = 0f
        scope.launch { load() }.also { modelJob = it }.join()
    }

    // ---------- the test APK's comparison ----------

    /** What llama.cpp did on the graphics chip there. It never answers with it. */
    val gpuResult: GpuResult? get() { measuredNow; return GpuResult.of(store.gpu(big.id)) }
    /** True while something is being tried. The models are out of memory for that time. */
    var trying by mutableStateOf(false); private set
    private var trialJob: Job? = null

    // ---------- another app in front ----------

    var onScreen = false; private set
    /** True while the models have been put out of memory until the app is opened again. */
    private var resting = false

    /** Called when the app comes to the screen, and when it leaves it. */
    fun shown(yes: Boolean) {
        onScreen = yes
        TalkService.now?.behind(!yes)
        if (yes) bubbleAllowed = Bubble.allowed(app)
        // in the background it would be measured slower than it is
        if (!yes) { trialJob?.cancel(); if (!store.keepReady) stopSelfTest(); return }
        // a voice may have been installed meanwhile
        if (tamilMissing || lookAgain) { lookAgain = false; startVoice() }
        if (resting) { resting = false; startModels() }
        stayReady()
        measureWhenIdle()
    }

    /** Android ends apps that aren't on the screen when it needs memory, the biggest first. This asks it not to; it is allowed only from the screen. */
    private fun stayReady() { if (store.keepReady && model == ModelState.Ready) ReadyService.start(app) }

    fun chooseKeepReady(on: Boolean) { store.keepReady = on; if (on) stayReady() else ReadyService.stop(app) }

    /** Gives the memory back until the app is opened again. */
    fun rest() {
        ReadyService.stop(app)
        if (onScreen || busy || callOn || testing || model != ModelState.Ready) return
        resting = true; model = ModelState.Loading; loadPart = 0f
        aheadJob?.cancel(); leaveTamil(0)
        scope.launch(Dispatchers.Default) { stopMeasuring(); if (resting) { inUse.forEach { Llm.unload(it.slot) }; if (Tensor.here) Lite.unload() } }
    }

    fun deleteModels() {
        if (busy || model == ModelState.Loading) return
        model = ModelState.Missing; loadedInMs = null; memoryUsed = null; haveModels = emptySet()
        store.bigModel = null; big = Models.big.first(); pickProblem = null
        ReadyService.stop(app)
        aheadJob?.cancel(); modelJob?.cancel()
        scope.launch(Dispatchers.Default) { stopMeasuring(); Models.all.forEach { Llm.unload(it.slot); File(fetcher.dir, it.file).delete() }; if (Tensor.here) { Lite.unload(); WayTrial.cache(app).deleteRecursively() } }
    }

    // ---------- models of older versions ----------

    /** How much room the models take that older versions downloaded and this one doesn't use. */
    var oldModelBytes by mutableStateOf(0L); private set
    /** True when Qwen3.5, which answered until version 1.0.96, is still on the phone. */
    var oldQwen by mutableStateOf(false); private set
    /** The models themselves, and what is left of downloads that were begun. */
    private fun oldFiles() = Models.OLD.values.flatMap { listOf(it, "$it.part", "$it.split", "$it.split.parts") }.map { File(fetcher.dir, it) }.filter { it.isFile }

    private suspend fun lookForOldModels() {
        val old = withContext(Dispatchers.IO) {
            // a download that an older version began is of no use any more
            Models.OLD.keys.forEach { id -> store.downloadId(id).takeIf { it >= 0 }?.let { fetcher.cancel(it); store.setDownloadId(id, -1) } }
            oldFiles().map { it.name to it.length() }
        }
        oldModelBytes = old.sumOf { it.second }
        oldQwen = old.any { "Qwen3.5" in it.first }
    }

    fun deleteOldModels() { scope.launch { withContext(Dispatchers.IO) { oldFiles().forEach { it.delete() } }; lookForOldModels() } }

    // ---------- processor cores ----------

    val cores = Cores.ofThisPhone()

    /** The threads that answer: the number picked in Settings, or what was fastest when it was measured, or else as many as the phone has fast cores. */
    private fun threads(): Threads = store.threads.takeIf { it > 0 }?.let { Threads(Team(it), Team(it)) }
        ?: (if (Tensor.here) Ways.usable(tried, Way.LLAMA).firstOrNull()?.way?.team else null)?.let { Threads(it, Measured.of(store.measured(Models.GEMMA.id))?.threads?.read ?: it) }
        ?: Measured.of(store.measured(big.id))?.threads ?: Threads(cores.usual, cores.usual)

    /** What was measured on this phone with the model in use. Read [measuredNow] with it, so that the screen follows. */
    val measured: Measured? get() { measuredNow; return Measured.of(store.measured(big.id)) }
    private var measuredNow by mutableStateOf(0)
    /** How far a measurement is, 0 to 1. */
    var measuring by mutableStateOf<Float?>(null); private set
    private var measureJob: Job? = null
    private var idleJob: Job? = null

    private fun idle(compares: Boolean = false) = (compares || !comparing) && model == ModelState.Ready && !busy && !checking && waiting == null && !listening && !transcribing && !speaking && !callOn && !testing && !splitting && noteWork == null && aheadJob?.isActive != true

    /** Measures once for each model, while the app is open and has nothing to do. A question ends it; it then begins again later. */
    private fun measureWhenIdle() {
        if (idleJob?.isActive == true) return
        idleJob = scope.launch {
            var quiet = 0
            while (onScreen && (store.threads > 0 || unmeasured())) {
                delay(1000)
                quiet = if (idle() && !phone.savesPower()) quiet + 1 else 0
                if (quiet >= 6 && store.threads == 0 && measureJob?.isActive != true) { if (unmeasured()) measureSpeed(); quiet = 0 }
            }
        }
    }

    /** The thread counts are for llama.cpp. How Gemma works on a Pixel is fixed. */
    private fun unmeasured() = big != Models.GEMMA_LITE && store.measured(big.id) == null
    /** True while the test APK's comparison is open: it decides itself what runs when. */
    var comparing by mutableStateOf(false); private set
    fun leaveComparison() { store.comparison = 2; trialJob?.cancel(); comparing = false; if (onScreen) measureWhenIdle() }
    fun compareAgain() { store.comparison = 0; store.clearGpu(Models.GEMMA.id); comparing = true }

    /** Tries the thread counts that fit this phone, in turns, and keeps the fastest for writing and for reading. */
    fun measureSpeed() {
        if (big == Models.GEMMA_LITE || measureJob?.isActive == true || !idle() || store.threads > 0) return
        val m = big; val usual = cores.usual
        // begun at once, so that the screen shows it and its end is always reached
        measureJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var picked: Threads? = null
            try {
                measuring = 0f
                val steps = cores.teams.size * 2 + 4; var step = 0
                suspend fun speed(t: Threads): Speed {
                    if (big != m || model != ModelState.Ready) throw CancellationException()
                    val s = withContext(Dispatchers.Default) { Llm.use(m.slot, t); Llm.speed(m.slot, 48, 10) } ?: throw CancellationException()
                    measuring = ++step / steps.toFloat()
                    return s
                }
                val best = mutableMapOf<Team, Speed>()
                repeat(2) { for (t in cores.teams) { val s = speed(Threads(t, t)); val had = best[t]; best[t] = if (had == null) s else Speed(maxOf(s.read, had.read), maxOf(s.write, had.write)) } }
                var choice = Cores.best(usual, best)
                // the fastest of many can be so by chance: once more, in turns with what was used before
                val old = mutableListOf<Speed>(); val new = mutableListOf<Speed>()
                repeat(2) { old += speed(Threads(usual, usual)); new += speed(choice) }
                fun List<Speed>.mean() = Speed(sumOf { it.read } / size, sumOf { it.write } / size)
                val before = old.mean(); var now = new.mean()
                if (now.read < before.read || now.write < before.write) {
                    choice = Threads(if (now.write < before.write) usual else choice.write, if (now.read < before.read) usual else choice.read)
                    now = Speed(maxOf(now.read, before.read), maxOf(now.write, before.write))
                }
                if (choice == Threads(usual, usual)) now = before
                picked = choice
                store.setMeasured(m.id, Measured(choice, before, now).toString()); measuredNow++
                Log.i("AiHelper", "measured ${m.id}: $best; $choice; before $before, now $now")
            } finally {
                // one block for all: coming back from another thread, a cancelled job would not get to the last line
                withContext(NonCancellable) {
                    withContext(Dispatchers.Default) { if (big == m) { val t = picked ?: threads(); Llm.use(m.slot, t); Llm.use(Models.LFM.slot, t) } }
                    measuring = null
                }
            }
        }
    }

    /** A question goes first. */
    private suspend fun stopMeasuring() {
        val job = measureJob?.takeIf { !it.isCompleted } ?: return
        job.cancel()
        while (!job.isCompleted) { Llm.stop(); delay(20) }
    }

    fun setThreads(n: Int) {
        if (n == store.threads) return
        store.threads = n
        if (model == ModelState.Ready && !busy) startModels()
        if (n == 0 && onScreen) measureWhenIdle()
    }

    fun systemInfo(): String = runCatching { Llm.systemInfo() }.getOrDefault("")

    // ---------- chatting ----------

    private var aheadJob: Job? = null

    /**
     * Lets the model read the open chat before the next question. After the app starts, or another chat or model is picked, the first
     * answer would otherwise wait until the whole chat has been read. A question that comes earlier uses what has been read so far.
     */
    private fun readAhead() {
        if (aheadJob?.isActive == true) { aheadJob?.cancel(); halt() }
        aheadJob = scope.launch {
            while (model == ModelState.Loading) delay(100)
            if (model != ModelState.Ready || busy) return@launch
            val history = messages.toList()
            withContext(Dispatchers.Default) {
                if (big == Models.GEMMA_LITE) { val turns = Prompt.turns(history, "", photoFile = ::photoFile); liteAtWork(way(), turns) { Lite.ready(turns, MAX_ANSWER, TEMPERATURE) } }
                else Llm.chat(big.slot, Prompt.build(history, ""), 0, 0f) { false }
            }
        }
    }

    /** Ends what the models are writing. */
    private fun halt() { Llm.stop(); if (Tensor.here) Lite.stop() }

    fun send(text: String, spoken: Boolean = false) {
        val with = photo
        val q = text.trim().ifEmpty { if (with != null) "What is in this photo?" else "" }
        if (q.isEmpty() || busy || waiting != null || checking || testing) return
        stopSpeaking()
        askedAt = SystemClock.elapsedRealtime()
        val aloud = spoken || store.speak
        answerJob = scope.launch {
            opening?.join()
            if (with == null && act(q, aloud)) return@launch
            if (with != null) photo = null
            if (model == ModelState.Loading) {
                waiting = q
                trialJob?.cancel()
                try { while (model == ModelState.Loading) delay(100) } finally { waiting = null }
            }
            if (busy) return@launch
            if (model != ModelState.Ready) { reply(q, "I need the model for that, and it isn't ready. Opening apps, the time and live prices work without it.", aloud); return@launch }
            if (aloud) answerAloud(q, with = with) else answer(q, with = with)
        }
    }

    /** Has the big model answer the last question, when the small one's answer wasn't good enough. */
    fun askBig() {
        val last = messages.lastOrNull() ?: return
        val q = messages.getOrNull(messages.size - 2)?.takeIf { it.role == "user" && last.model == Models.LFM.short } ?: return
        if (busy || waiting != null || checking || model != ModelState.Ready) return
        stopSpeaking()
        askedAt = SystemClock.elapsedRealtime()
        answerJob = scope.launch { if (store.speak) answerAloud(q.text, again = true) else answer(q.text, again = true) }
    }

    /** A question that was asked while the model was still being loaded. */
    var waiting by mutableStateOf<String?>(null); private set

    // ---------- things done without the model ----------

    /** The apps that were asked about: "Which one, Maps or Google Maps?" */
    private var whichApp: List<AppName>? = null

    /** The model for [q]: the small one, only for a short correction or rewording that it calls SIMPLE itself. */
    private suspend fun route(q: String): ModelChoice {
        if (!Route.maybeSimple(q)) return big
        val began = SystemClock.elapsedRealtime()
        val label = StringBuilder()
        withContext(Dispatchers.Default) { Llm.chat(Models.LFM.slot, Route.question(q), 4, 0f) { label.append(it); true } }
        Log.i("AiHelper", "label '$label' in ${SystemClock.elapsedRealtime() - began} ms")
        return if (Route.isSimple(label.toString())) Models.LFM else big
    }

    /** Does what [q] asks for, if the app can do that itself. False when it is a question for the model. */
    private suspend fun act(q: String, aloud: Boolean): Boolean {
        if (setClock(q, aloud)) return true
        // "correct this sentence: open the YouTube" is about the sentence
        if (WebQuestion.isWriting(q) || Prompt.wantsTamil(q)) { whichApp = null; whichTown = false; return false }
        val town = whichTown; whichTown = false
        // a sum whose numbers are all in the question
        Sums.direct(q)?.let { reply(q, it, aloud); return true }
        if (openApp(q, aloud)) return true
        val lookup = WebQuestion.of(q, asked()) ?: if (town && q.length < 40 && q.split(' ').size <= 3) Lookup.Weather(q.trimEnd('.', '?', '!')) else null
        if (lookup != null && lookup.live) { live(q, lookup, aloud); return true }
        if (q.length > 100) return false
        if (PhoneFacts.asks(q)) { reply(q, PhoneFacts.answer(q, withContext(Dispatchers.IO) { phone.now() }), aloud); return true }
        if (askForNotes.containsMatchIn(q) && store.useNotes && docs.isEmpty() && noteWork == null) {
            reply(q, "You haven't added any notes yet. Add files under Notes in the side menu, and I can answer from them.", aloud); return true
        }
        return false
    }

    /** What an alarm, a timer or a task still needs: "6 in the morning or 6 in the evening?" */
    private var clockAsked: ClockTalk.Pending? = null
    /** Shows Android's question about the calendar, and tells the answer. Set by the screen while there is one. */
    var askForCalendar: (((Boolean) -> Unit) -> Unit)? = null

    /** Alarms, timers and tasks. In a live chat the microphone stays on: the Clock app and the calendar take them without coming to the front. */
    private suspend fun setClock(q: String, aloud: Boolean): Boolean {
        // only right after the question: not in another chat, and not after something else was said
        val asked = clockAsked?.takeIf { it.asked == messages.lastOrNull()?.text }; clockAsked = null
        if (asked == null && !ClockTalk.mayBe(q)) return false
        val now = withContext(Dispatchers.IO) { phone.now() }
        when (val step = ClockTalk.step(q, now, asked) ?: return false) {
            is ClockTalk.Step.Ask -> { clockAsked = step.next; reply(q, step.text, aloud) }
            is ClockTalk.Step.Say -> reply(q, step.text, aloud)
            is ClockTalk.Step.Do -> { val how = doIt(step.act); val said = ClockTalk.done(step.act, how, now, step.tamil); clockAsked = ClockTalk.after(step, how, said); reply(q, said, aloud) }
        }
        return true
    }

    private suspend fun doIt(act: ClockTalk.Act): ClockTalk.Result = when {
        // the self-test only wants to know what it would be
        testing -> if (act is ClockTalk.Act.Timer) ClockTalk.Result.Taken else ClockTalk.Result.Set
        // the microphone doesn't work behind another app
        act is ClockTalk.SyncPage || act is ClockTalk.CalendarApp -> (if (act is ClockTalk.SyncPage) calendar.openSync() else calendar.openApp()).also { if (it == ClockTalk.Result.Taken && callOn) endCall() }
        act !is ClockTalk.Act.Task -> clock.set(act, onScreen)
        calendar.allowed() -> withContext(Dispatchers.IO) { calendar.add(act) }
        // the first time, Android asks
        !onScreen || askForCalendar == null -> ClockTalk.Result.Behind
        else -> { val yes = CompletableDeferred<Boolean>(); askForCalendar?.invoke { yes.complete(it) }; if (yes.await()) withContext(Dispatchers.IO) { calendar.add(act) } else ClockTalk.Result.NotAllowed }
    }

    /** The same for a question that was spoken in Tamil. */
    private suspend fun actInTamil(q: String, aloud: Boolean): Boolean {
        TamilTalk.clock(q, withContext(Dispatchers.IO) { phone.now() })?.let { reply(q, it, aloud); return true }
        TamilTalk.app(q)?.let { if (openApp("open $it", aloud, said = q)) return true }
        if (act(q, aloud)) return true
        if (TamilTalk.wantsLive(q)) { reply(q, TamilTalk.NOT_LIVE, aloud); return true }
        return false
    }

    /** What the user wrote in this chat, up to now. */
    private fun asked(history: List<Msg> = messages.toList()) = history.filter { it.role == "user" }.map { it.text }

    private val askForNotes = Regex("\\b(?:my|the) (?:notes?|datasheet|data sheet|pdf|manual|document)\\b", RegexOption.IGNORE_CASE)

    /** True after "Which town?", so that the next message can be just its name. */
    private var whichTown = false
    /** True while a live number is being fetched. */
    var checking by mutableStateOf(false); private set

    /** Weather and prices come straight from their source, with the time they were taken. When there is no source to ask, the app says so and gives no number. */
    private suspend fun live(q: String, asked: Lookup, aloud: Boolean) {
        val l = if (asked == Lookup.WhichPlace) store.town?.let { Lookup.Weather(it) } ?: asked else asked
        val now = withContext(Dispatchers.IO) { phone.now() }
        val problem = when {
            l is Lookup.NoSource -> "I have no free source for ${l.what} prices, so I can't tell you, and I won't guess."
            !store.useWeb -> "Live numbers need the internet, and looking things up is switched off in Settings, under Internet."
            now.network == null -> "That is not available offline. Connect to the internet and ask me again."
            l == Lookup.WhichPlace -> { whichTown = true; "Which town? I will remember it for next time." }
            else -> null
        }
        if (problem != null) return reply(q, problem, aloud)
        checking = true
        val f = try { Web.find(l, zone = now.zone, clock24 = now.clock24) } finally { checking = false }
        if (f != null && l is Lookup.Weather) store.town = l.place
        if (f == null) reply(q, "I couldn't get that from ${if (l is Lookup.Weather) "the weather service" else if (l is Lookup.Share) "the stock price services for \u201c${l.words}\u201d" else if (l is Lookup.Fund) "the mutual fund service for \u201c${l.name}\u201d" else "the price service"} just now, so I won't guess. Please try again in a moment.", aloud)
        else reply(q, f.text, aloud, web = from(f), cards = f.cards)
    }

    private fun from(f: Found) = f.from.joinToString(", ") + ". Sent: \u201c${f.sent}\u201d"

    /** [said] is what the chat shows as the question. */
    private suspend fun open(q: String, a: AppName, aloud: Boolean, said: String) {
        // from behind another app, Android lets only an app open one that may show over others
        if (!testing && callOn && !onScreen && !Bubble.allowed(app)) return reply(said, if (WhichTongue.isTamil(said)) "துணை திரையில் இருக்கும்போது மட்டுமே என்னால் ${a.label} திறக்க முடியும்." else "I can open ${a.label} only while Thunai is on the screen.", aloud)
        // the self-test only wants to know which app it would be
        val opened = testing || apps.open(a)
        // the live chat goes on behind the other app. Without its service the microphone gives nothing there
        if (opened && callOn && TalkService.now == null) endCall()
        reply(said, if (opened && WhichTongue.isTamil(said)) "${a.label} திறக்கிறேன்." else if (opened) "Opening ${a.label}." else "Android didn't let me open ${a.label}.", aloud)
    }

    private suspend fun openApp(q: String, aloud: Boolean, said: String = q): Boolean {
        val asked = whichApp; whichApp = null
        val chosen = asked?.let { AppNames.answer(q, it) }
        val request = AppNames.request(q)
        if (chosen == null && request == null) return false
        val found = chosen?.let { AppNames.Found.One(it) } ?: withContext(Dispatchers.IO) { AppNames.find(request!!.name, apps.all()) }
        when (found) {
            is AppNames.Found.One -> open(q, found.app, aloud, said)
            is AppNames.Found.Ask -> {
                whichApp = found.apps
                val names = found.apps.map { it.label }
                reply(said, if (names.size == 1) "Do you mean ${names[0]}? Say yes to open it." else "Which one: ${names.dropLast(1).joinToString(", ")} or ${names.last()}?", aloud)
            }
            AppNames.Found.None -> if (request?.sure == true) reply(said, "I can't find an app called ${request.name} on this phone.", aloud) else return false
        }
        return true
    }

    /** Puts an answer that didn't need the model in the chat, and says it. In a live chat it waits until it has been said. */
    private suspend fun reply(q: String, text: String, aloud: Boolean, web: String = "", cards: List<StockCard> = emptyList()) {
        messages += Msg("user", q); messages += Msg("assistant", text, web = web, cards = cards)
        keepChat()
        if (!aloud) return
        speakJob = scope.launch { sayAloud(PhoneVoice.sentences(text), answers = true) }
        if (callOn) { callReply = text; callPhase = CallPhase.Speaking; speakJob?.join() }
    }

    /** Saves the open chat. What the self-test asks isn't one. */
    private suspend fun keepChat() {
        if (testing) return
        val saved = messages.toList()
        withContext(NonCancellable + Dispatchers.IO) { chats.save(chatId, saved); store.currentChat = chatId }
    }

    /** Asks the model and says the answer while it is being written, starting with its first words. */
    private suspend fun answerAloud(q: String, inCall: Boolean = false, again: Boolean = false, with: String? = null, tamil: Boolean = false, onPiece: (String) -> Unit = {}, onFirst: () -> Unit = {}) = coroutineScope {
        val feed = SpeechFeed()
        val said = Channel<String>(Channel.UNLIMITED)
        speakJob = launch { sayAloud(said, answers = true, onFirst = onFirst) }
        try {
            val (_, ok) = answer(q, inCall, again, with, tamil) { piece -> onPiece(piece); feed.feed(piece).forEach { said.trySend(it) } }
            if (ok) feed.finish().forEach { said.trySend(it) }
        } finally { said.close() }
    }

    /** Asks a model, shows the answer as it is written, and keeps the chat. With [again], the big model answers the last question once more. [onPiece] gets each new piece, off the main thread. */
    private suspend fun answer(q: String, inCall: Boolean = false, again: Boolean = false, with: String? = null, tamil: Boolean = false, onPiece: ((String) -> Unit)? = null): Pair<String, Boolean> {
        val asked = SystemClock.uptimeMillis()
        val system = Prompt.SYSTEM
        val history = if (again) messages.dropLast(2) else messages.toList()
        val user = if (again) messages[messages.size - 2] else Msg("user", q, photo = with)
        val reply = Msg("assistant", "")
        if (!again) messages += user
        messages += reply
        busy = true
        try {
            stopMeasuring()
            rightModelFor(withPhoto = with != null || history.any { it.photo != null })
            if (with != null && (big != Models.GEMMA_LITE || model != ModelState.Ready)) {
                reply.text = "The photo couldn't be read on this phone just now."
                return reply.text to false
            }
            val by = if (again || with != null || tamil) big else route(q)
            reply.model = by.short
            val small = by == Models.LFM
            // what is to be translated is a text, not something to look up or to work out
            val toTamil = !small && !tamil && Prompt.wantsTamil(q)
            val found: List<Hit> = if (store.useNotes && !testing && !small && !toTamil && with == null && !WebQuestion.isWriting(q)) withContext(Dispatchers.IO) { runCatching { notes.search(q) }.getOrDefault(emptyList()) } else emptyList()
            // someone who is waiting in a live chat gets the best part of the notes; reading three takes the model three times as long
            val hits = if (inCall) found.take(1) else found
            // what is added goes with the question, and stays with it: a changed earlier text would have to be read again
            val added = (if (toTamil || WebQuestion.isWriting(q)) "" else PhoneFacts.forQuestion(q, withContext(Dispatchers.IO) { phone.now() })) + if (tamil) Prompt.spokenTamil(q) else if (inCall) Prompt.spoken(q, lite = big == Models.GEMMA_LITE) else ""
            val listed = if (small || toTamil || with != null) emptyList() else withContext(Dispatchers.Default) { commands.find(q, asked(history).lastOrNull()) }
            // small things that a small model can't know are looked up, when the phone is online; the notes come first
            val lookup = if (!store.useWeb || small || tamil || toTamil || with != null || hits.isNotEmpty() || listed.isNotEmpty()) null else WebQuestion.of(q, asked(history))?.takeIf { !it.live }
            val web = if (lookup != null && withContext(Dispatchers.IO) { phone.network() } != null) Web.find(lookup, brief = inCall) else null
            if (web == null && lookup is Lookup.News) {
                val said = "News isn't available right now, because I can't reach it on the internet."
                onPiece?.invoke(said); reply.text = said
                return said to true
            }
            // a percentage, total, difference or average: the model finds the numbers, the code does the sum
            val given = WebQuestion.given(asked(history))
            val sum = if (small || tamil || toTamil || with != null || hits.isNotEmpty() || listed.isNotEmpty()) null else Sums.needed(q, given)
            if (sum != null) {
                val wanted = StringBuilder(); var enough = false
                val r = withContext(Dispatchers.Default) {
                    // one line is enough; it takes no part in the chance that other answers have
                    bigChat(Sums.chat(q, sum, given).map { (role, words) -> Turn(role, words) }, 60, temp = 0f) { wanted.append(it); enough = '\n' in wanted.trimStart(); !enough }
                }
                val said = if (r.done) Sums.answer(sum, wanted.toString(), (given + q).joinToString("\n")) else null
                // the model has read something else than the chat now: it reads that again before the next question comes
                if (said != null && !testing) scope.launch { while (busy) delay(50); if (!callOn && model == ModelState.Ready) readAhead() }
                Log.i("AiHelper", "sum: '${wanted.toString().trim().replace("\n", " / ")}' gives $said")
                if (said != null) {
                    onPiece?.invoke(said); reply.text = said
                    reply.stats = "first word %.1f s".format((SystemClock.uptimeMillis() - asked) / 1000f)
                    return said to true
                }
                if (r.code == ChatResult.STOPPED && !enough) { reply.text = "(stopped)"; return reply.text to false }
                // the numbers weren't there, or not where the model looked: an ordinary answer then
            }
            val withNotes = Prompt.withNotes(q, hits) + Prompt.fromList(listed) + Prompt.fromWeb(web?.text, missing = lookup != null && web == null) + (if (inCall || tamil) "" else if (listed.isNotEmpty()) Prompt.listHint(q) else if (hits.isEmpty() && web == null) (if (sum != null) Prompt.SUM else Prompt.hint(q, lite = big == Models.GEMMA_LITE)) else "") + added
            user.sent = withNotes
            reply.commands = listed.map { it.text }
            if (hits.isNotEmpty()) { reply.sources = hits.map { "${it.doc}, part ${it.part}" } }
            val written = StringBuilder()
            var shown = 0L
            var firstAt = 0L
            // a translation to Tamil shows, and is said, from its first Tamil letter on: without one it isn't a translation, see below
            var held = toTamil
            val onText: (String) -> Boolean = onText@{ whole ->
                val piece = if (tamil) Prompt.onlyTamil(whole) else whole
                written.append(piece)
                if (held && Tongue.of(written.toString()) != Tongue.Tamil) return@onText true
                onPiece?.invoke(if (held) written.toString() else piece); held = false
                val now = SystemClock.uptimeMillis()
                if (firstAt == 0L) firstAt = now
                if (now - shown > 80) { shown = now; val t = written.toString(); main.post { reply.text = t } }
                true
            }
            suspend fun ask(chat: List<Turn>) = withContext(Dispatchers.Default) {
                val wrong = wrongFirst; wrongFirst = null
                if (wrong != null) { onText(wrong); ChatResult(ChatResult.DONE, 0, 0, 1, 0, 0) }
                else if (small) Llm.chat(by.slot, chat.map { it.role to it.text }, MAX_SMALL, 0f, onText) else bigChat(chat, MAX_ANSWER, onText = onText)
            }
            fun turns(before: List<Msg>, words: String) = Prompt.turns(before, words, system = system, newPhoto = with ?: user.photo, photoFile = ::photoFile)
            // a short correction needs nothing that was said before
            var r = ask(if (small) listOf(Turn("system", Prompt.SMALL), Turn("user", q)) else turns(history, withNotes))
            if (r.code == ChatResult.TOO_LONG) r = ask(turns(emptyList(), withNotes))
            if (r.code == ChatResult.TOO_LONG && hits.isNotEmpty()) {
                user.sent = q + added; reply.sources = emptyList()
                r = ask(turns(emptyList(), q + added))
            }
            // Gemma's way of working failed in the middle: the same question once more, with the next one that works here
            while (r.code == ChatResult.FAILED && !small && big == Models.GEMMA_LITE) {
                wayFailed("it stopped in an answer", photo = forPhoto)
                loadNow()
                written.clear(); firstAt = 0L
                if (model != ModelState.Ready || with != null && big != Models.GEMMA_LITE) break
                reply.model = big.short
                r = ask(turns(history, user.sent ?: q))
            }
            // the model has repeated the English words, as it did on a phone: it is asked once more
            if (held && r.code == ChatResult.DONE) {
                Log.i("AiHelper", "no Tamil in '$written': asked again")
                val first = written.toString(); val sentFirst = user.sent; val asFirst = r
                written.clear(); user.sent = q + Prompt.AGAIN_IN_TAMIL
                r = ask(turns(history, user.sent ?: q))
                if (!r.done) { written.clear(); written.append(first); user.sent = sentFirst; if (r.code != ChatResult.STOPPED) r = asFirst }
            }
            if (held && r.code == ChatResult.DONE) { firstAt = SystemClock.uptimeMillis(); onPiece?.invoke(written.toString()) }
            main.removeCallbacksAndMessages(null)
            if (r.done) reply.sent = written.toString()
            reply.text = written.toString().trim().ifEmpty {
                when (r.code) {
                    ChatResult.TOO_LONG -> "That question is too long for the model's memory. Try a shorter one."
                    ChatResult.FAILED, ChatResult.NO_MODEL -> if (with != null) "The photo couldn't be read on this phone just now." else "The model couldn't answer. Try again, or reload it in Settings."
                    else -> "(stopped)"
                }
            }
            // one or two words come at once from Gemma: that says nothing about its speed
            if (r.done && r.newTokens in 1..7 && by == Models.GEMMA_LITE) reply.stats = "first word %.1f s".format((firstAt - asked) / 1000f)
            else if (r.done && r.newTokens > 0) reply.stats = "first word %.1f s · %.1f words/s".format((firstAt - asked) / 1000f, r.tokensPerSecond * 0.75)
            // a source is named only when the answer came from it; what was sent is always shown
            if (web != null) reply.web = if (lookup is Lookup.News || WebAnswers.used(reply.text, web.text, q)) from(web) else "nothing that answers this. Sent: \u201c${web.sent}\u201d"
            return reply.text to (r.code == ChatResult.DONE)
        } finally {
            busy = false
            keepChat()
        }
    }

    /** For the tests on a phone: taken for the model's first answer to the next question, to see what is made of a wrong one. */
    internal var wrongFirst: String? = null

    // ---------- the self-test ----------

    val selfTest = SelfTest(File(app.filesDir, "self-test"))
    /** True while it asks its questions, through the same code as the chat. The open chat waits meanwhile, and nothing is saved in it. */
    var testing by mutableStateOf(false); private set
    private var testJob: Job? = null
    val canSelfTest get() = model == ModelState.Ready && !busy && !testing && waiting == null && !checking && !listening && !transcribing && !callOn

    fun startSelfTest() {
        if (!canSelfTest) return
        stopSpeaking(); testing = true
        testJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            opening?.join(); aheadJob?.cancel()
            val before = messages.toList()
            messages.clear()
            var problem = "stopped"
            try {
                // the open chat may have a photo, which keeps Gemma: the questions go to the model that answers without one
                rightModelFor(withPhoto = false)
                selfTest.run(listOf(Models.LFM.name, big.name), voices = Tongue.entries.filter(phoneVoice::has), ask = ::testOne)
                problem = ""
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("AiHelper", "self-test", e); problem = "stopped: ${e.message}" } finally {
                withContext(NonCancellable) {
                    while (busy) delay(20)
                    messages.clear(); messages.addAll(before)
                    whichApp = null; whichTown = false
                    selfTest.end(problem)
                    leaveTamil(0)
                    testing = false
                    readAhead()
                }
            }
        }
    }

    fun stopSelfTest() { if (testing) { testJob?.cancel(); halt() } }

    /** For the tests on a phone: one question by itself. */
    internal suspend fun testOneNow(t: SelfTest.Question): SelfTest.Answer = withContext(Dispatchers.Main) { testing = true; try { testOne(t) } finally { testing = false } }

    /** One question of the self-test, and all that is worth knowing about its answer. */
    private suspend fun testOne(t: SelfTest.Question): SelfTest.Answer {
        if (t.newChat) messages.clear()
        if (model != ModelState.Ready) return SelfTest.Answer("", error = "The model wasn't loaded")
        if (t.hears) return testHearing(t)
        val began = SystemClock.elapsedRealtime()
        val first = java.util.concurrent.atomic.AtomicLong(0); val last = java.util.concurrent.atomic.AtomicLong(0)
        val feed = SpeechFeed(); val said = mutableListOf<String>()
        var late = false
        val watch = scope.launch { delay(SelfTest.LONGEST_MS); late = true; halt() }
        try {
            if (if (t.tamil) actInTamil(t.ask, aloud = false) else act(t.ask, aloud = false)) said += SpokenText.sentences(messages.last().text)
            else {
                val (_, ok) = answer(t.ask, tamil = t.tamil) { piece -> val n = SystemClock.elapsedRealtime(); first.compareAndSet(0, n); last.set(n); said += feed.feed(piece) }
                if (ok) said += feed.finish()
            }
        } finally { watch.cancel() }
        val a = messages.last(); val end = SystemClock.elapsedRealtime()
        val writing = last.get() - first.get(); val words = a.text.split(Regex("\\s+")).count { it.isNotEmpty() }
        // the voice makes the sound of each sentence without playing it, so that a sentence it can't say shows here
        val voiceProblem = said.firstNotNullOfOrNull { s -> phoneVoice.toFile(s, File(app.cacheDir, "self-test.wav"))?.let { "$it: \u201c$s\u201d" } }
        return SelfTest.Answer(
            a.text, a.model.ifEmpty { "no model" }, a.web, ((if (first.get() > 0) first.get() else end) - began) / 1000.0,
            if (writing > 300 && words > 2) (words - 1) * 1000.0 / writing else null, said.toList(),
            listOfNotNull(if (late) "No full answer in ${SelfTest.LONGEST_MS / 1000} seconds" else null, if (a.text.startsWith("The model couldn't answer") || a.text.startsWith("That question is too long")) a.text else null, voiceProblem).joinToString("; "),
            commands = a.commands,
        )
    }

    /** The phone's voice says the sentence into a file, and the app listens to that, as in the live chat. So the microphone and the room aren't tested. */
    private suspend fun testHearing(t: SelfTest.Question): SelfTest.Answer {
        val l = listener
        val missing = when {
            l == null || !l.live -> "Speech to text isn't on this phone"
            !tamilReady -> "Tamil for the live chat isn't on this phone"
            !phoneVoice.has(Tongue.of(t.ask) ?: Tongue.English) -> "The ${(Tongue.of(t.ask) ?: Tongue.English).title} voice isn't on this phone"
            else -> null
        }
        if (missing != null || l == null) return SelfTest.Answer("", skipped = missing.orEmpty())
        val file = File(app.cacheDir, "self-test.wav")
        phoneVoice.toFile(t.ask, file)?.let { return SelfTest.Answer("", error = it) }
        loadTamil()
        val tamil = tamilEars?.await()
        try {
            if (tamil == null) return SelfTest.Answer("", skipped = tamilProblem ?: "Tamil couldn't be loaded")
            return withContext(Dispatchers.Default) {
                val sound = Recording.read(file)
                val began = SystemClock.elapsedRealtime()
                val heard = TwoTongues({ Speaks.Auto }, l::transcribe) { tamil::transcribe }.hear(sound, pause = true)
                SelfTest.Answer(heard, if (WhichTongue.isTamil(heard)) "Tamil speech to text" else "English speech to text", firstWord = (SystemClock.elapsedRealtime() - began) / 1000.0, note = "%.1f seconds of speech. Tamil was loaded $tamilHow".format(sound.size / 16000f))
            }
        } finally { leaveTamil() }
    }

    // ---------- live voice chat ----------

    enum class CallPhase { Listening, Hearing, Thinking, Speaking }

    var callOn by mutableStateOf(false); private set
    var callPhase by mutableStateOf(CallPhase.Listening); private set
    /** What was last heard, and the answer as it is being said. */
    var callHeard by mutableStateOf(""); private set
    var callReply by mutableStateOf(""); private set
    private var callJob: Job? = null
    /** True while the live chat doesn't listen, because another app plays sound that it would take for a question. */
    var callWaits by mutableStateOf(false); private set
    /** When something was last said, or the live chat was last on the screen. */
    private var callUsedAt = 0L

    /** Whether the bubble may float over other apps. */
    var bubbleAllowed by mutableStateOf(Bubble.allowed(app)); private set
    /** Whether the live chat offers the bubble while it isn't allowed. */
    var offersBubble by mutableStateOf(!store.bubbleTurnedDown); private set
    fun offerBubble(yes: Boolean) { offersBubble = yes; store.bubbleTurnedDown = !yes }
    /** True once Android's page for it was opened. */
    var askedForBubble by mutableStateOf(false)

    /** A hands-free conversation: it listens, answers aloud while it writes, then listens again, until [endCall]. */
    fun startCall() {
        val l = listener ?: return
        if (callOn || busy || model != ModelState.Ready) return
        stopSpeaking()
        callOn = true; callHeard = ""; callReply = ""
        if (speaks != Speaks.English) loadTamil()
        callUsedAt = SystemClock.elapsedRealtime()
        TalkService.start(app)
        callJob = scope.launch {
            try {
                while (callOn) callTurn(l)
            } finally {
                callOn = false; callWaits = false; listening = false; micLevel = 0f
                TalkService.stop()
                leaveTamil()
            }
        }
    }

    private suspend fun callTurn(l: Listener) {
        callPhase = CallPhase.Listening
        if (onScreen) callUsedAt = SystemClock.elapsedRealtime()
        // forgotten behind another app: it doesn't listen for the rest of the day
        else if (SystemClock.elapsedRealtime() - callUsedAt > FORGOTTEN_MS) { callOn = false; return }
        callWaits = othersAreHeard()
        if (callWaits) { delay(500); return }
        val both = TwoTongues({ if (tamilReady) speaks else Speaks.English }, l::transcribe) { wait -> tamilEars?.let { if (wait || it.isCompleted) it.await()?.let { t -> t::transcribe } else null } }
        val ears = object : Ears by l { override suspend fun hear(sound: FloatArray, pause: Boolean) = if (l.live) both.hear(sound, pause) else l.transcribe(sound) }
        // a video that begins meanwhile isn't a question
        val watch = scope.launch { while (!othersAreHeard()) delay(500); callWaits = true; hearing?.stop() }
        val clean = try { hear(ears, 30, onEnd = { if (callOn) callPhase = CallPhase.Hearing }) { callHeard = it; callReply = "" } } finally { watch.cancel() }
        if (!callOn || callWaits) return
        if (clean.isEmpty()) { delay(100); return }
        callHeard = clean; callReply = ""
        callPhase = CallPhase.Thinking
        callUsedAt = SystemClock.elapsedRealtime()
        askedAt = SystemClock.elapsedRealtime()
        val tamil = tamilReady && (speaks == Speaks.Tamil || WhichTongue.isTamil(clean))
        if (if (tamil) actInTamil(clean, aloud = true) else act(clean, aloud = true)) return
        val sb = StringBuilder()
        answerAloud(
            clean, inCall = true, tamil = tamil,
            onPiece = { piece -> sb.append(piece); val t = sb.toString(); main.post { callReply = t } },
            onFirst = { scope.launch { if (callOn && callPhase == CallPhase.Thinking) callPhase = CallPhase.Speaking } },
        )
    }

    /** Only behind another app: with Thunai on the screen it listens in any case. */
    private fun othersAreHeard() = !onScreen && phone.othersAreHeard()

    // ---------- Tamil in the live chat ----------

    var speaks by mutableStateOf(Speaks.of(store.speaks)); private set
    /** The button in the live chat: Auto, Tamil, English. It counts from the next words on. */
    fun nextSpeaks() { speaks = speaks.next; store.speaks = speaks.id; if (callOn && speaks != Speaks.English) loadTamil() }

    private val tamilDir get() = File(voiceDir, TamilFiles.KEY).apply { mkdirs() }
    /** Whether its files are on the phone. */
    var tamilReady by mutableStateOf(false); private set
    /** How its download stands, or null. */
    val tamilDownload get() = downloads[TamilFiles.KEY]
    /** Why it isn't there, in words for the screen. */
    var tamilProblem by mutableStateOf<String?>(null); private set
    /** The model, or null after it couldn't be loaded. */
    private var tamilEars: Deferred<TamilListener?>? = null
    private var tamilLeaves: Job? = null
    /** How it was last loaded, for the self-test's report. */
    private var tamilHow = ""

    /** Loads the Tamil model for the live chat. What is said meanwhile isn't lost: it waits. */
    private fun loadTamil() {
        tamilLeaves?.cancel()
        if (!tamilReady || tamilEars != null) return
        tamilProblem = null
        val memory = phone.memory(); val free = "${memory.availMem / 1_000_000} MB"
        val room = TamilRoom.of(memory.availMem, memory.threshold, TAMIL_MEMORY)
        Log.i("AiHelper", "Tamil: $free free, low at ${memory.threshold / 1_000_000} MB: $room")
        tamilHow = "with $free of memory free" + if (room == TamilRoom.Small) ", in the small form" else ""
        if (room == null) { tamilProblem = "There isn't enough free memory for Tamil just now: Android has $free left. Close other apps and start the live chat again. English works."; return }
        val dir = tamilDir
        tamilEars = scope.async(Dispatchers.Default) {
            val began = SystemClock.elapsedRealtime()
            try { TamilListener(dir, cores.count, room).also { Log.i("AiHelper", "Tamil loaded in ${SystemClock.elapsedRealtime() - began} ms") } } catch (e: Throwable) {
                Log.w("AiHelper", "Tamil", e); main.post { tamilProblem = "Tamil couldn't be started: ${e.message ?: "unknown reason"}" }; null
            }
        }
    }

    /** Gives its memory back a little after the live chat, in case that is begun again. */
    private fun leaveTamil(afterMs: Long = 90_000) {
        tamilLeaves?.cancel()
        tamilLeaves = scope.launch {
            delay(afterMs)
            val ears = tamilEars ?: return@launch
            if (callOn) return@launch
            while (hearing != null) delay(50)
            tamilEars = null
            withContext(Dispatchers.Default + NonCancellable) { ears.await()?.release() }
        }
    }

    /** Downloads the Tamil model, or goes on with that. */
    fun downloadTamil() {
        if (tamilReady || splits[TamilFiles.KEY] != null) return
        tamilProblem = null
        val dir = tamilDir
        downloads[TamilFiles.KEY] = Fetching(0, TamilFiles.bytes, false, null, false)
        splits[TamilFiles.KEY] = scope.launch {
            try {
                for (name in TamilFiles.missing(dir)) {
                    val before = TamilFiles.files.filter { (n, size) -> n != name && File(dir, n).length() == size }.values.sum()
                    val part = File(dir, "$name.split")
                    SplitDownload(TamilFiles.url(name), part, 8, fetcher::awaitNetwork) { p ->
                        main.post { if (splits[TamilFiles.KEY]?.isActive == true) downloads[TamilFiles.KEY] = Fetching(before + p.done, TamilFiles.bytes, false, null, p.waiting && p.speed == 0L, p.speed, checking = p.checking) }
                    }.run()
                    if (part.length() != TamilFiles.files[name] || !withContext(Dispatchers.IO) { part.renameTo(File(dir, name)) }) { SplitDownload.delete(part); throw IOException("$name came incomplete") }
                }
                tamilReady = TamilFiles.ready(dir)
                if (callOn && speaks != Speaks.English) loadTamil()
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w("AiHelper", "Tamil download", e)
                tamilProblem = (e as? DownloadStopped)?.message ?: "The download stopped (${e.message}). Try again."
            } finally { downloads.remove(TamilFiles.KEY); splits.remove(TamilFiles.KEY) }
        }
        keepDownloading()
    }

    /** Ends the download, or frees the space of the model. */
    fun deleteTamil() {
        val job = splits.remove(TamilFiles.KEY); downloads.remove(TamilFiles.KEY)
        tamilReady = false; tamilProblem = null
        leaveTamil(0)
        scope.launch(Dispatchers.IO) { job?.cancel(); job?.join(); if (!tamilReady) tamilDir.deleteRecursively() }
    }

    /** Stops the answer that is being said, and listens again. */
    fun interrupt() { halt(); quiet(); hearing?.stop() }

    fun endCall() {
        callOn = false
        TalkService.stop()
        halt(); quiet(); hearing?.stop()
        callJob?.cancel()
        speaking = false
    }

    fun stop() { if (waiting != null) answerJob?.cancel(); halt(); stopSpeaking(); hearing?.stop() }

    /** The chat that is being read from its file. A question waits for that, or its answer would be saved over the earlier messages. */
    private var opening: Job? = null

    fun newChat() {
        if (busy) return
        stopSpeaking()
        val id = chatId; val old = messages.toList()
        scope.launch(Dispatchers.IO) { chats.save(id, old) }
        chatId = chats.newId(); store.currentChat = chatId
        messages.clear()
        readAhead()
    }

    fun openChat(id: String) {
        if (busy) return
        stopSpeaking()
        val before = chatId; val old = messages.toList()
        chatId = id; store.currentChat = id
        messages.clear()
        opening = scope.launch {
            val l = withContext(Dispatchers.IO) { chats.save(before, old); chats.load(id) }
            if (chatId == id) { messages.addAll(0, l); readAhead() }
        }
    }

    fun deleteChat(id: String) {
        photos.delete(chats.load(id).mapNotNull { it.photo })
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
        VoiceFiles.parakeet.let { p -> if (p.ready(dirOf(p)) && archiveOf(p).exists()) forgetDownload(p) }
        deleteOldVoices()
        fun waiting(p: VoicePack) = !p.ready(dirOf(p)) && (store.downloadId(p.key) >= 0 || isDownloaded(p))
        val w = VoiceFiles.parakeet; val old = VoiceFiles.whisper
        // Whisper is from an older version. Parakeet, which is much faster, comes by itself over Wi-Fi; until then Whisper goes on working.
        if (old.ready(dirOf(old)) && !w.ready(dirOf(w)) && !waiting(w)) startDownload(w, wifiOnly = true)
        if (w.ready(dirOf(w)) || waiting(w)) watchListener()
    }

    /** Frees the space of the voices that earlier versions downloaded, and ends what is left of their downloads. */
    private fun deleteOldVoices() {
        scope.launch(Dispatchers.IO) {
            PhoneVoice.OLD_PACKS.forEach { key ->
                store.downloadId(key).takeIf { it >= 0 }?.let { fetcher.cancel(it); store.setDownloadId(key, -1) }
                File(voiceDir, key).takeIf { it.exists() }?.let { it.deleteRecursively(); Log.i("AiHelper", "old voice $key deleted") }
                File(voiceDir, "$key.tar.bz2").delete()
            }
        }
    }

    // ---------- speech to text ----------

    /** Downloads what is needed to speak to the app. */
    fun enableVoice() {
        if (voice != VoiceState.Off && voice !is VoiceState.Problem) return
        startDownload(VoiceFiles.parakeet)
        watchListener()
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

    /** Android's own voice, for English and Tamil. */
    private val phoneVoice = PhoneVoice(app) { phone.network() != null }.apply { chosen = store.tamilVoice }
    /** The Tamil voices of the phone, and the name of the one that speaks. */
    var tamilVoices by mutableStateOf<List<TamilVoice>>(emptyList()); private set
    var tamilVoice by mutableStateOf<String?>(null); private set

    /** From now on [v] reads Tamil. It says a sentence at once, so that it is heard who that is. */
    fun chooseTamil(v: TamilVoice) {
        store.tamilVoice = v.name; phoneVoice.chosen = v.name; tamilVoice = v.name
        tryTamil(v)
    }

    /** Lets a Tamil voice speak without choosing it. */
    fun tryTamil(v: TamilVoice) {
        stopSpeaking(); speakerNote = null
        if (v.online && phone.network() == null) { speakerNote = "This voice needs the internet, and there is none now."; return }
        speakJob = scope.launch { sayAloud(PhoneVoice.sentences(TRY_TAMIL), with = v.name) }
    }
    /** The name of the voice once it can speak, or null while it starts or when the phone has none. */
    var speakingAs by mutableStateOf<String?>(null); private set
    /** Why nothing speaks. */
    var speakerNote by mutableStateOf<String?>(null); private set
    /** The languages it can read on this phone. Null while it is still looking. */
    var tongues by mutableStateOf<Set<Tongue>?>(null); private set
    val tamilMissing get() = tongues?.contains(Tongue.Tamil) == false
    /** True when there was Tamil to read and no voice for it: the chat then offers to get one. */
    var askForTamil by mutableStateOf(false); private set
    /** Seconds from the last question to the first word that was said. */
    var spokeAfter by mutableStateOf<Float?>(null); private set
    private var askedAt = 0L
    private var speakerJob: Job? = null

    private fun startVoice() {
        speakerJob?.cancel()
        speakerJob = scope.launch {
            val can = phoneVoice.look()
            tongues = Tongue.entries.filter(phoneVoice::has).toSet()
            tamilVoices = TamilVoices.sorted(phoneVoice.tamil); tamilVoice = TamilVoices.inUse(tamilVoices, store.tamilVoice)?.name
            speakingAs = if (can) "Phone's own voice" else null
            speakerNote = if (can) null else NO_PHONE_VOICE
            if (!tamilMissing) askForTamil = false
        }
    }

    /** Opens Android's screen for downloading voices. When Thunai comes back to the screen, it looks again. */
    fun getVoices() {
        askForTamil = false; lookAgain = true
        if (!phoneVoice.openDownloads()) speakerNote = "This phone doesn't show its voices. Look for text-to-speech in the phone's settings."
    }
    private var voicesOpened = false
    /** True after Android's voice screen was opened: there may be other voices now. */
    private var lookAgain = false

    /** Counts what is said aloud, so that an answer that was stopped can't switch off the sign for the next one. */
    private var sayings = 0

    /** Says sentences as they come. With [answers], they are the answer to the last question, and how long it took is shown with it. */
    private suspend fun sayAloud(sentences: ReceiveChannel<String>, answers: Boolean = false, with: String? = null, onFirst: () -> Unit = {}) {
        val me = ++sayings; val from = if (answers) askedAt else SystemClock.elapsedRealtime()
        val first: () -> Unit = {
            val after = (SystemClock.elapsedRealtime() - from) / 1000f
            scope.launch {
                if (me != sayings) return@launch
                speaking = true; spokeAfter = after
                if (answers) messages.lastOrNull()?.takeIf { it.role == "assistant" }?.voice = "voice after %.1f s".format(after)
            }
            onFirst()
        }
        var tamil = false
        try { phoneVoice.sayStream(sentences, first, with) { tamil = true } } catch (e: VoiceFailed) {
            Log.w("AiHelper", "voice", e); speakerNote = if (tongues.isNullOrEmpty()) NO_PHONE_VOICE else e.message
            for (s in sentences) Unit // nobody can say them
        } finally { if (me == sayings) speaking = false }
        if (tamil) {
            askForTamil = true
            // once by itself, and not in the middle of a live chat
            if (!voicesOpened && onScreen && !callOn) { voicesOpened = true; phoneVoice.openDownloads() }
        }
    }

    fun speak(text: String) {
        stopSpeaking()
        speakJob = scope.launch { sayAloud(PhoneVoice.sentences(text)) }
    }

    private fun quiet() { phoneVoice.stop() }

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

    /** Where the sound comes from. A test on a phone puts a recording here. */
    internal var sound: () -> Sound = ::Microphone

    /** Records one question and gives its text. [onText] gets the words while they are being said. */
    private suspend fun hear(l: Ears, maxSeconds: Int, onEnd: () -> Unit, onText: (String) -> Unit): String {
        hearingText = ""
        listening = true
        // what the recording's own threads report about a question that is over must not show for the next one
        val h = try { Hearing(l, sound(), maxSeconds) } catch (e: Exception) { Log.w("AiHelper", "microphone", e); listening = false; return "" }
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
        // nothing slow happens here: this runs while the screen is being drawn
        Models.all.forEach { m -> store.downloadId(m.id).takeIf { it >= 0 }?.let { downloads[m.id] = Fetching(0, m.bytes, false, null, false); watch(m, it) } }
        // the app ended in the middle of an answer, twice in a row: most likely the way it worked, and not whoever closed it
        store.wayAtWork?.let { id ->
            store.wayAtWork = null; store.wayCutShort++
            if (Tensor.here && store.wayCutShort >= 2) { store.wayCutShort = 0; Way.of(id)?.let { w -> keepTried(tried.filter { it.way != w } + Tried(w, problem = "Thunai ended twice while it was working")) } }
        }
        if (Tensor.here) big = usual()
        haveModels = Models.all.filter { fileOf(it).isFile }.map { it.id }.toSet()
        if (haveAll()) model = ModelState.Loading
        // a download in parts goes on where it was when the app was closed
        Models.all.filter { it.id !in haveModels && downloads[it.id] == null && SplitDownload.begun(splitFile(it)) }.forEach { m -> downloads[m.id] = Fetching(0, m.bytes, false, null, false); split(m) }
        tamilReady = TamilFiles.ready(tamilDir)
        if (!tamilReady && TamilFiles.files.keys.any { SplitDownload.begun(File(tamilDir, "$it.split")) }) downloadTamil()
        val last = chatId
        val open = scope.launch {
            val old = withContext(Dispatchers.IO) { chats.load(last) }
            // someone may have begun a new chat meanwhile
            if (chatId == last) messages.addAll(0, old)
        }
        opening = open
        scope.launch {
            open.join()
            if (model == ModelState.Loading) startModels()
            lookForOldModels()
        }
        resumeVoice()
        startVoice()
        scope.launch { docs = withContext(Dispatchers.IO) { notes.docs() } }
        updater.checkQuietly()
    }

    companion object {
        /** Tokens the model keeps in view: the question, notes, earlier messages and the answer. */
        const val CONTEXT = 4096
        const val MAX_ANSWER = 768
        /** The small model works on one sentence at a time. */
        const val SMALL_CONTEXT = 1024
        const val MAX_SMALL = 120
        const val TEMPERATURE = 0.3f
        /** Space left free on the phone when the voice is unpacked. */
        private const val SPARE_SPACE = 50_000_000L
        /** So long without a word, the live chat ends behind another app. */
        private const val FORGOTTEN_MS = 10 * 60_000L
        /** Free memory from which the Tamil model is loaded in its quick form, see [TamilRoom]: that takes about 460 MB, and 700 MB during a sentence of 28 seconds. */
        private const val TAMIL_MEMORY = 1_200_000_000L
        const val TRY_TAMIL = "வணக்கம். உங்கள் பதில்களை நான் இப்படித்தான் படிப்பேன்."
        private const val NO_PHONE_VOICE = "The phone has no English voice that works offline. Add one with the button in Settings, under Voice."
    }
}
