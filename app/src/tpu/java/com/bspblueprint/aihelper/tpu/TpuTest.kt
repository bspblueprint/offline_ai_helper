package com.bspblueprint.aihelper.tpu

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.bspblueprint.aihelper.DownloadStopped
import com.bspblueprint.aihelper.Fetcher
import com.bspblueprint.aihelper.Fetching
import com.bspblueprint.aihelper.Prompt
import com.bspblueprint.aihelper.SplitDownload
import com.bspblueprint.aihelper.WayTrial
import com.bspblueprint.aihelper.llm.ModelChoice
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.llm.Tensor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The test of the TPU of a Pixel 9: does it start for this app, is it faster than Gemma 4 on the processor, and are its answers any good. It lives in the
 * test APK only, in a process of its own, and changes nothing in Thunai. Whenever the TPU can't answer, the processor does.
 */
class TpuTest(private val app: Context) {
    private val scope = MainScope()
    private val fetcher = Fetcher(app)
    private val kept = app.getSharedPreferences("tpu", Context.MODE_PRIVATE)

    /** Changed only by tests, which have no TPU. */
    var pretend = ""
    var questions = TpuQuestions.ALL.indices.toList()
    var rest: suspend () -> Unit = { WayTrial.rest(app) }

    val possible get() = Tensor.here || pretend.isNotEmpty()
    var started by mutableStateOf(Started.of(kept.getString("started", null))); private set
    var tpu by mutableStateOf(Side.of(kept.getString("tpu", null))); private set
    var today by mutableStateOf(Side.of(kept.getString("today", null))); private set
    /** What is being done, in words, or null. */
    var doing by mutableStateOf<String?>(null); private set
    var part by mutableStateOf(0f); private set
    var download by mutableStateOf<Fetching?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    /** The answer to a question of one's own, and who gave it. */
    var own by mutableStateOf(""); private set
    var ownBy by mutableStateOf(""); private set

    private var job: Job? = null
    private var engine: Engine? = null

    fun file(m: ModelChoice) = File(fetcher.dir, m.file)
    fun have(m: ModelChoice) = file(m).isFile

    private fun work(what: suspend () -> Unit) {
        if (job?.isActive == true) return
        problem = null; own = ""; ownBy = ""
        // from the first moment on, so that the button answers at once
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            doing = "Getting ready"
            try { what() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w("AiHelper", "tpu test", e); problem = e.message ?: e.javaClass.simpleName
            } finally { doing = null; download = null; part = 0f }
        }
    }

    fun stop() { scope.launch { job?.cancel(); letGo() } }
    private suspend fun letGo() { engine?.let { engine = null; it.close() } }
    /** The screen was closed: nothing may stay in memory. */
    fun leave() = stop()

    private suspend fun get(m: ModelChoice) {
        if (have(m)) return
        doing = "Downloading ${m.name}"
        val part = File(fetcher.dir, m.file + ".tpu")
        try {
            SplitDownload(m.url, part, 8, fetcher::awaitNetwork) { p -> scope.launch { if (job?.isActive == true && doing?.startsWith("Downloading") == true) download = Fetching(p.done, p.total, false, null, p.waiting && p.speed == 0L, p.speed, p.parts, p.checking) } }.run()
        } catch (e: DownloadStopped) {
            throw if (Regex("answered 40[13]").containsMatchIn(e.message.orEmpty())) DownloadStopped("Hugging Face didn't give the file without a login. Please send this message, so that another way can be found. (${e.message})") else e
        }
        withContext(Dispatchers.IO) { if (!Fetcher.looksLikeModel(part, m.file) || !part.renameTo(file(m))) { SplitDownload.delete(part); throw DownloadStopped("The downloaded file of ${m.name} isn't a model. Download it again.") } }
        download = null
    }

    // ---------- 1. does it start? ----------

    fun begin() = work { get(GEMMA3); tryStart() }

    private suspend fun open(way: String): Engine = if (way == INSIDE) Engine.tpuInside(app, file(GEMMA3), pretend) else Engine.tpuProgram(app, file(GEMMA3), pretend)

    private suspend fun tryStart() {
        letGo()
        val problems = StringBuilder(); val details = StringBuilder(); val since = Date()
        for (way in listOf(PROGRAM, INSIDE)) {
            doing = if (way == PROGRAM) "Starting the TPU" else "Trying the other way to start the TPU"
            var e: Engine? = null
            try {
                e = open(way); e.start(Prompt.SYSTEM)
                val r = e.ask("What is the capital of France? Reply with one word.", GemmaToday.MOST)
                val s = Started(true, way, if ("Paris" in r.text || pretend.isNotEmpty()) "" else "It works, but the first answer is wrong.", "", r.text, e.loadSeconds, r.first, e.said().lines().firstOrNull { "Tachyon" in it }.orEmpty())
                engine = e; keep(s.copy(problem = listOf(s.problem, if (problems.isEmpty()) "" else "Before that: $problems").filter { it.isNotEmpty() }.joinToString(" "), details = details.toString().trim()))
                return
            } catch (x: EngineProblem) {
                e?.close()
                problems.append("${way.replaceFirstChar { it.uppercase(Locale.ROOT) }}: ${x.message}. "); if (x.details.isNotEmpty()) details.append("[$way]\n${x.details}\n")
            }
        }
        val log = withContext(Dispatchers.IO) { log(since) }
        if (log.isNotEmpty()) details.append("[Android's messages]\n$log")
        keep(Started(false, problem = problems.toString().trim(), details = details.toString().trim()))
    }

    private fun keep(s: Started) { started = s; tpu = null; today = null; kept.edit().putString("started", s.json().toString()).remove("tpu").remove("today").apply(); write() }

    /** What Android wrote about this app's own processes since then, only the lines about the TPU. An app can't see those of others. */
    private fun log(since: Date): String = runCatching {
        val p = ProcessBuilder("logcat", "-d", "-v", "brief", "-T", SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT).format(since)).redirectErrorStream(true).start()
        p.inputStream.bufferedReader().useLines { l -> l.filter { (it.startsWith("W/") || it.startsWith("E/") || it.startsWith("F/")) && Regex("tachyon|edgetpu|darwinn|tpu|npu|hetero|linker|avc:|DEBUG|libc ", RegexOption.IGNORE_CASE).containsMatchIn(it) }.map { it.take(220) }.toList().takeLast(30).joinToString("\n") }
    }.getOrDefault("")

    // ---------- 2. is it better? ----------

    fun compare() = work {
        get(Models.GEMMA_LITE)
        letGo(); tpu = null; today = null
        val s = started ?: return@work
        val a = side("TPU, Gemma 3 1B", 0) { open(s.way) }
        tpu = a; kept.edit().putString("tpu", a.json().toString()).apply()
        doing = "Letting the phone cool down"; rest()
        val b = side("Today, Gemma 4 E2B on the processor", 1) { Engine.gemmaToday(app, file(Models.GEMMA_LITE)) }
        today = b; kept.edit().putString("today", b.json().toString()).apply()
        write()
    }

    private suspend fun side(name: String, turn: Int, open: suspend () -> Engine): Side {
        val all = questions.size * 2f
        doing = "$name: getting ready"; part = turn / 2f
        delay(1000); val before = Meter.freeMb(); val idle = Meter(app).start(); delay(IDLE); val still = idle.end()
        val given = mutableListOf<Given>(); val read = mutableListOf<Double>(); val write = mutableListOf<Double>(); val share = mutableListOf<Double>()
        var e: Engine? = null; var load = 0.0; var problem = ""; var ownMemory = 0L
        suspend fun ready(): Engine = open().also { x -> if (load == 0.0) load = x.loadSeconds; e = x; x.start(Prompt.SYSTEM) }
        try {
            ready()
            val meter = Meter(app).start()
            try {
                for ((n, i) in questions.withIndex()) {
                    val q = TpuQuestions.ALL[i]
                    doing = "$name: question ${n + 1} of ${questions.size}"; part = (turn * questions.size + n) / all
                    given += try {
                        val r = (e?.takeIf { !it.isClosed } ?: ready()).ask(q.ask, GemmaToday.MOST)
                        // the long text shows best how fast it reads; the short answers say little about writing
                        if (r.readTokens > 0 && i == Side.LONG) read += r.readTokens
                        if (r.writeTokens > 0 && r.writing > 0.5) write += r.writeTokens
                        if (r.tpuShare > 0) share += r.tpuShare
                        Given(i, r.text, r.first, r.writing)
                    } catch (x: EngineProblem) {
                        Log.w("AiHelper", "$name: $i", x); problem = "question ${i + 1}: ${x.message}${if (x.details.isEmpty()) "" else "\n" + x.details}"
                        Given(i, "", 0.0, 0.0, x.message.orEmpty())
                    }
                    withContext(Dispatchers.IO) { ownMemory = maxOf(ownMemory, Meter.ofProcess(e?.pid ?: 0)) }
                    delay(700)
                }
            } finally { last = meter.end() }
        } catch (x: EngineProblem) { problem = x.message + if (x.details.isEmpty()) "" else "\n" + x.details } finally { e?.close() }
        val u = last; last = null
        fun avg(l: List<Double>) = if (l.isEmpty()) 0.0 else l.average()
        return Side(name, given, load, avg(read), avg(write), if (u == null) 0 else (before - u.leastFreeMb).coerceAtLeast(0), ownMemory, u?.leastFreeMb ?: 0, u?.watts ?: 0.0, still.watts, u?.seconds ?: 0.0, u?.warmer ?: 0.0,
            u?.let { "%.0f%% to %.0f%% of the limit".format(Locale.ENGLISH, it.heatFrom * 100, it.heatTo * 100) + if (it.charging) ", CHARGING (no battery numbers)" else "" }.orEmpty(), avg(share), problem)
    }
    private var last: Used? = null

    // ---------- 3. a question of one's own ----------

    /** Asks the TPU, and the processor when the TPU can't answer. */
    fun ask(question: String) = work {
        val s = started; var why = if (s?.ok == true) "" else "the TPU didn't start"
        if (s?.ok == true) try {
            doing = "The TPU is answering"
            val e = engine?.takeIf { !it.isClosed } ?: run { letGo(); open(s.way).also { engine = it; it.start(Prompt.SYSTEM) } }
            val r = e.ask(question, GemmaToday.MOST) { own = it }
            own = r.text; ownBy = by("the TPU, Gemma 3 1B", r); return@work
        } catch (x: EngineProblem) { why = x.message.orEmpty(); own = ""; letGo() }
        if (!have(Models.GEMMA_LITE)) { problem = "No answer: $why. Download Gemma 4 with the comparison above, and the processor answers instead."; return@work }
        doing = "The TPU can't answer, so the processor does"
        val e = Engine.gemmaToday(app, file(Models.GEMMA_LITE))
        try { e.start(Prompt.SYSTEM); val r = e.ask(question, GemmaToday.MOST) { own = it }; own = r.text; ownBy = by("the processor, Gemma 4 E2B, because $why", r) } finally { e.close() }
    }

    private fun by(who: String, r: Reply): String {
        val words = com.bspblueprint.aihelper.llm.Lite.words(r.text)
        return "Answered by $who. First word after ${"%.1f".format(Locale.ENGLISH, r.first)} s" + if (words > 8 && r.writing > 0) ", ${"%.1f".format(Locale.ENGLISH, (words - 1) / r.writing)} words a second" else ""
    }

    // ---------- the report ----------

    /** In the one folder of the app that can be shared from. */
    private val report = File(app.filesDir, "self-test/Thunai-TPU-test.txt")
    fun reportText() = TpuReport.text(started, tpu, today)
    private fun write() { runCatching { report.parentFile?.mkdirs(); report.writeText(reportText()) }.onFailure { Log.w("AiHelper", "tpu report", it) } }

    fun share(context: Context) {
        write()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.reports", report)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, "Thunai TPU test").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, "Share the report"))
    }

    companion object {
        const val PROGRAM = "as a program of its own"
        const val INSIDE = "inside the app"
        private const val IDLE = 5000L

        /**
         * Google's Gemma 3 1B, compiled for the TPU of the Tensor G4 by xThr45hx and offered by LiteRT's community on Hugging Face. Gemma terms of use. A file is made for
         * one chip: those for the G5 and G6 don't run on a G4, and there is none of Gemma 4 E2B for the G4. The size is what its page says; the right one comes with the download.
         */
        val GEMMA3 = ModelChoice(
            "gemma-3-1b-tpu", "Gemma 3 1B", "Gemma 3", "Gemma3-1B-IT_w4a16_int8kv_aot_ekv4096_G4.litertlm",
            "https://huggingface.co/litert-community/Gemma3-1B-IT-Tensor-NPU/resolve/main/Gemma3-1B-IT_w4a16_int8kv_aot_ekv4096_G4.litertlm", 756_000_000L, 0, "Answers on the TPU of a Pixel 9.",
        )
        const val TERMS = "https://ai.google.dev/gemma/terms"

        @SuppressLint("StaticFieldLeak") private var one: TpuTest? = null
        fun of(context: Context) = one ?: TpuTest(context.applicationContext).also { one = it }
    }
}
