package com.bspblueprint.aihelper.tpu

import android.app.ActivityManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.bspblueprint.aihelper.Hub
import com.bspblueprint.aihelper.WayTrial
import com.bspblueprint.aihelper.llm.Boost
import com.bspblueprint.aihelper.llm.ChatResult
import com.bspblueprint.aihelper.llm.Lite
import com.bspblueprint.aihelper.llm.Team
import com.bspblueprint.aihelper.llm.Turn
import com.bspblueprint.aihelper.llm.Way
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** What an engine can't do, in words for the screen. [details] is what the phone said about it. */
class EngineProblem(message: String, val details: String = "") : IOException(message)

/** One answer. The times are in seconds; the tokens are the engine's own count, 0 when it has none. */
data class Reply(val text: String, val first: Double, val writing: Double, val readTokens: Double = 0.0, val writeTokens: Double = 0.0, val tpuShare: Double = 0.0, val cut: Boolean = false)

/**
 * A model that works in another process and is spoken to over a pipe: the TPU and Google's engine alike, so that both are measured in the same way.
 * Whatever happens there, a crash or a driver that hangs, comes out here as an [EngineProblem].
 */
class Engine private constructor(
    val name: String, private val from: InputStream, private val to: OutputStream,
    private val messages: () -> String, private val kill: () -> Unit, private val ending: () -> String,
) {
    /** What it said about itself when it was ready. */
    var facts: Map<String, String> = emptyMap(); private set
    val pid get() = facts["pid"]?.toIntOrNull() ?: 0
    var loadSeconds = 0.0; private set
    @Volatile private var closed = false
    /** What it is doing now, while it is being loaded. */
    @Volatile private var step = "starting"

    private fun line(): String {
        val b = ByteArrayOutputStream()
        while (true) { val c = from.read(); if (c < 0) throw IOException("gone"); if (c == '\n'.code) return b.toString("UTF-8"); b.write(c) }
    }

    /** Does [work] off the main thread. It is given up, and the process ended, when nothing has come for [patience] ms or when the caller is cancelled. */
    private suspend fun <T> talk(patience: Long, work: (heard: () -> Unit) -> T): T = coroutineScope {
        if (closed) throw EngineProblem("$name was closed")
        val last = AtomicLong(SystemClock.elapsedRealtime()); var hung = false; val over = AtomicBoolean(false)
        val watch = launch(Dispatchers.Default) { while (true) { delay(300); if (SystemClock.elapsedRealtime() - last.get() > patience) { hung = true; kill() } } }
        // a read can't be interrupted, but it ends when the process does
        val onCancel = launch(Dispatchers.Default) { try { awaitCancellation() } finally { if (!over.get()) kill() } }
        try {
            withContext(Dispatchers.IO) {
                try { work { last.set(SystemClock.elapsedRealtime()) } } catch (e: EngineProblem) { throw e } catch (e: IOException) {
                    closed = true
                    delay(300)
                    throw EngineProblem(if (hung) "$name said nothing for ${patience / 1000} seconds while it was $step" else "$name ended while it was $step${ending()}", messages())
                }
            }
        } finally { over.set(true); watch.cancel(); onCancel.cancel(); if (closed) kill() }
    }

    private fun values(l: String) = l.split(' ').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
    private fun failed(l: String): Nothing { closed = true; Thread.sleep(200); throw EngineProblem(l.removePrefix("failed ").replaceFirstChar { it.uppercase(Locale.ROOT) }, messages()) }

    private suspend fun awaitReady() {
        val began = SystemClock.elapsedRealtime()
        talk(LOADING) { heard ->
            while (true) {
                val l = line(); heard()
                when { l.startsWith("ready") -> { facts = values(l); break }; l.startsWith("failed ") -> failed(l); l.startsWith("step ") -> step = l.removePrefix("step ") }
            }
        }
        loadSeconds = (SystemClock.elapsedRealtime() - began) / 1000.0
        step = "waiting"
    }

    private fun send(head: String, text: String) { val b = text.toByteArray(); to.write("$head ${b.size}\n".toByteArray()); to.write(b); to.flush() }

    /** Reads the text that stands before every question, once. */
    suspend fun start(instructions: String) = talk(READING) {
        step = "reading its instructions"; send("start", instructions)
        while (true) { val l = line(); if (l.startsWith("started")) break; if (l.startsWith("failed ")) failed(l) }
        step = "waiting"
    }

    suspend fun ask(question: String, most: Int, onText: (String) -> Unit = {}): Reply = talk(READING) { heard ->
        step = "answering"; val began = SystemClock.elapsedRealtimeNanos(); send("ask $most", question)
        val text = ByteArrayOutputStream(); var first = 0L; var last = 0L
        fun soFar() = text.toString("UTF-8").trimEnd('\uFFFD')
        var reply: Reply? = null
        while (reply == null) {
            val l = line(); heard()
            when {
                l.startsWith("piece ") -> {
                    val b = ByteArray(l.removePrefix("piece ").toInt()); var at = 0
                    while (at < b.size) { val n = from.read(b, at, b.size - at); if (n < 0) throw IOException("gone"); at += n }
                    from.read(); text.write(b); last = SystemClock.elapsedRealtimeNanos(); if (first == 0L && soFar().isNotBlank()) first = last
                    onText(soFar())
                }
                l.startsWith("done") -> {
                    val v = values(l); fun n(k: String) = v[k]?.toDoubleOrNull() ?: 0.0
                    val read = n("read_ms"); val write = n("write_ms"); step = "waiting"
                    val said = soFar().trim(); if (said.isEmpty()) throw EngineProblem("$name gave an empty answer")
                    reply = Reply(said, (first - began) / 1e9, (last - first) / 1e9,
                        if (read > 0) n("prompt") * 1000 / read else n("read"), if (write > 0) n("tokens") * 1000 / write else n("write"),
                        if (read + write > 0) n("tpu_ms") / (read + write) else 0.0, v["end"] == "long")
                }
                // this question can't be answered, the next one can
                l.startsWith("error ") -> { step = "waiting"; throw EngineProblem(l.removePrefix("error ").replaceFirstChar { it.uppercase(Locale.ROOT) }) }
                l.startsWith("failed ") -> failed(l)
            }
        }
        checkNotNull(reply)
    }

    /** Ends the answer that is being written. */
    fun stop() { thread { runCatching { to.write("stop\n".toByteArray()); to.flush() } } }

    val isClosed get() = closed
    suspend fun close() = withContext(NonCancellable + Dispatchers.IO) { closed = true; runCatching { to.close() }; delay(300); kill() }

    /** What it printed: the TPU's code says there which way it went. */
    fun said() = messages()

    companion object {
        private const val LOADING = 180_000L
        private const val READING = 60_000L
        /** The file has a name like a library, so that Android unpacks it with the app. */
        const val PROGRAM = "libthunaitpu.so"

        private suspend fun begin(e: Engine): Engine { try { e.awaitReady() } catch (t: Throwable) { e.close(); throw t }; return e }

        private fun collect(s: InputStream): () -> String {
            val lines = ArrayDeque<String>()
            thread(name = "messages") { runCatching { s.bufferedReader().forEachLine { l -> Log.i("AiHelper", "tpu: $l"); synchronized(lines) { lines += l.take(300); if (lines.size > 40) lines.removeFirst() } } } }
            return { synchronized(lines) { lines.joinToString("\n") } }
        }

        /** The TPU's code as a program of its own. [pretend] is for the test phones on GitHub, which have no TPU. */
        suspend fun tpuProgram(context: Context, model: File, pretend: String = ""): Engine {
            val file = File(context.applicationInfo.nativeLibraryDir, PROGRAM)
            val p = try {
                withContext(Dispatchers.IO) {
                    ProcessBuilder(file.path, model.path, tokenizer(context).path, pretend).directory(context.filesDir).apply {
                        // Google's library is found only by a process that was started with this, in this order
                        environment()["LD_LIBRARY_PATH"] = "/system/lib64:/vendor/lib64"
                        environment()["G4_TRANSPORT"] = "tachyon"; environment()["G4_VERBOSE"] = "1"
                    }.start()
                }
            } catch (e: IOException) { throw EngineProblem("Android didn't start the TPU program", e.message.orEmpty()) }
            return begin(Engine("The TPU program", BufferedInputStream(p.inputStream), BufferedOutputStream(p.outputStream), collect(p.errorStream), { p.destroyForcibly() }) {
                val code = if (p.waitFor(1, TimeUnit.SECONDS)) p.exitValue() else 0
                if (code > 128) " (signal ${code - 128})" else if (code > 0) " (code $code)" else ""
            })
        }

        /** The same code inside a process of the app. */
        suspend fun tpuInside(context: Context, model: File, pretend: String = "") = inService(context, "The TPU inside the app", TpuInside::class.java, model, pretend)

        /** Gemma 4 as Thunai uses it today, on the processor. */
        suspend fun gemmaToday(context: Context, model: File) = inService(context, "Gemma 4", GemmaToday::class.java, model, "")

        fun tokenizer(context: Context) = File(context.cacheDir, "gemma3.spm")

        private suspend fun inService(context: Context, name: String, service: Class<out PipeService>, model: File, pretend: String): Engine {
            val app = context.applicationContext
            val (childIn, to) = ParcelFileDescriptor.createPipe().let { it[0] to it[1] }
            val (from, childOut) = ParcelFileDescriptor.createPipe().let { it[0] to it[1] }
            val (errors, childErr) = ParcelFileDescriptor.createPipe().let { it[0] to it[1] }
            val connected = CompletableDeferred<IBinder>(); val pid = CompletableDeferred<Int>(); val began = System.currentTimeMillis()
            val line = object : ServiceConnection {
                override fun onServiceConnected(n: ComponentName, b: IBinder) { connected.complete(b) }
                override fun onServiceDisconnected(n: ComponentName) {}
            }
            fun all() = listOf(childIn, childOut, childErr)
            if (!app.bindService(Intent(app, service), line, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)) throw EngineProblem("$name could not be started")
            fun end() { runCatching { app.unbindService(line) }; processes(app, service).forEach { Process.killProcess(it) } }
            val binder = withTimeoutOrNull(20_000) { connected.await() } ?: run { end(); all().forEach { it.close() }; throw EngineProblem("$name could not be started") }
            val answer = Messenger(Handler(Looper.getMainLooper()) { m -> pid.complete(m.arg1); true })
            val sent = runCatching {
                Messenger(binder).send(Message.obtain().apply {
                    replyTo = answer
                    data = Bundle().apply { putParcelable("in", childIn); putParcelable("out", childOut); putParcelable("err", childErr); putString("model", model.path); putString("pretend", pretend) }
                })
                withTimeoutOrNull(10_000) { pid.await() }
            }.getOrNull()
            // the other process has its own copies now; with these open here, its end would never be noticed
            all().forEach { runCatching { it.close() } }
            if (sent == null) { end(); throw EngineProblem("$name could not be started") }
            return begin(Engine(name, BufferedInputStream(ParcelFileDescriptor.AutoCloseInputStream(from)), BufferedOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(to)), collect(ParcelFileDescriptor.AutoCloseInputStream(errors)), ::end) { whyEnded(app, sent, began) })
        }

        private fun processes(context: Context, service: Class<out PipeService>): List<Int> {
            val suffix = if (service == TpuInside::class.java) TpuInside.PROCESS else GemmaToday.PROCESS
            return context.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty().filter { it.processName.endsWith(suffix) }.map { it.pid }
        }

        /** Android's own word for how a process ended. */
        private fun whyEnded(context: Context, pid: Int, since: Long): String {
            if (Build.VERSION.SDK_INT < 30) return ""
            Thread.sleep(500)
            val info = runCatching { context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, pid, 1).firstOrNull { it.timestamp >= since } }.getOrNull() ?: return ""
            return " (Android: ${when (info.reason) { 3 -> "too little memory"; 4 -> "it crashed"; 5 -> "it crashed in native code"; 2 -> "signal ${info.status}"; else -> "reason ${info.reason}" }}${info.description?.let { ", $it" }.orEmpty()})"
        }
    }
}

/** A process that speaks the engine's words over the pipes it is given. It works once, and then ends. */
abstract class PipeService : Service() {
    override fun onBind(intent: Intent): IBinder = Messenger(Handler(Looper.getMainLooper()) { m ->
        // the bundle came from this app itself; the service isn't open to others
        @Suppress("DEPRECATION") fun pipe(k: String) = m.data.apply { classLoader = ParcelFileDescriptor::class.java.classLoader }.getParcelable<ParcelFileDescriptor>(k)!!
        val a = pipe("in"); val b = pipe("out"); val c = pipe("err"); val model = m.data.getString("model")!!; val pretend = m.data.getString("pretend").orEmpty()
        m.replyTo.send(Message.obtain().apply { arg1 = Process.myPid() })
        thread(name = "engine") {
            try { serve(a, b, c, model, pretend) } catch (e: Throwable) { Log.w("AiHelper", "engine", e) }
            Process.killProcess(Process.myPid())
        }
        true
    }).binder

    abstract fun serve(from: ParcelFileDescriptor, to: ParcelFileDescriptor, errors: ParcelFileDescriptor, model: String, pretend: String)
}

/** The TPU's code inside a process of the app, for when a separate program isn't answered. */
class TpuInside : PipeService() {
    override fun serve(from: ParcelFileDescriptor, to: ParcelFileDescriptor, errors: ParcelFileDescriptor, model: String, pretend: String) {
        android.system.Os.setenv("G4_VERBOSE", "1", true)
        System.loadLibrary("thunaitpuinside")
        tpuChat(from.fd, to.fd, errors.fd, model, Engine.tokenizer(this).path, pretend)
        // before the process is killed: everything has been written
        to.close(); Thread.sleep(300)
    }

    companion object {
        const val PROCESS = ":tpu_inside"
        @JvmStatic external fun tpuChat(from: Int, to: Int, errors: Int, model: String, tokenizer: String, pretend: String): Int
    }
}

/** Gemma 4 E2B on the processor with Google's engine, in the fastest way that Thunai has for it there: four threads, guessing ahead when that helps, and the full clock asked. */
class GemmaToday : PipeService() {
    override fun serve(from: ParcelFileDescriptor, to: ParcelFileDescriptor, errors: ParcelFileDescriptor, model: String, pretend: String) {
        val input = BufferedInputStream(ParcelFileDescriptor.AutoCloseInputStream(from)); val output = BufferedOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(to))
        fun say(s: String) { synchronized(output) { output.write((s.replace('\n', ' ') + "\n").toByteArray()); output.flush() } }
        fun line(): String? { val b = ByteArrayOutputStream(); while (true) { val c = input.read(); if (c < 0) return null; if (c == '\n'.code) return b.toString("UTF-8"); b.write(c) } }
        fun text(n: Int): String { val b = ByteArray(n); var at = 0; while (at < n) { val k = input.read(b, at, n - at); if (k < 0) throw IOException("gone"); at += k }; return String(b) }
        Lite.counts = true
        Lite.load(model, WayTrial.cache(this), WAY, Hub.CONTEXT, photosOnGpu = false)?.let { say("failed it could not be loaded: $it"); output.close(); Thread.sleep(300); return }
        say("ready pid=${Process.myPid()}")
        val boost = Boost(this); var system = Turn("system", "")
        val lines = java.util.concurrent.LinkedBlockingQueue<Pair<String, String>>()
        // read by itself, so that "stop" is heard while an answer is written
        thread(name = "requests") {
            try { while (true) { val l = line() ?: break; if (l == "stop") Lite.stop() else lines.put(l to text(l.substringAfterLast(' ').toInt())) } } catch (e: IOException) { Log.i("AiHelper", "requests: $e") }
            Lite.stop(); lines.put("end" to "")
        }
        while (true) {
            val (l, t) = lines.take()
            when {
                l == "end" -> return
                l.startsWith("start") -> { system = Turn("system", t); Lite.ready(listOf(system), MOST, 0f); say("started") }
                l.startsWith("ask") -> {
                    val most = l.split(' ')[1].toInt()
                    // as in Thunai, which has read the instructions before a question comes
                    val r = boost.during(Lite.tids) { Lite.chat(listOf(system, Turn("user", t)), most, 0f) { p -> val b = p.toByteArray(); synchronized(output) { output.write("piece ${b.size}\n".toByteArray()); output.write(b); output.write('\n'.code); output.flush() }; true } }
                    val s = Lite.speed()
                    // before it says that it is done, so that the next question doesn't wait for this
                    Lite.ready(listOf(system), MOST, 0f)
                    when (r.code) {
                        ChatResult.DONE, ChatResult.STOPPED -> say("done read=${s?.read ?: 0.0} write=${s?.write ?: 0.0} end=${if (r.code == ChatResult.STOPPED) "stopped" else "end"}")
                        ChatResult.TOO_LONG -> say("error too long")
                        else -> say("error it gave no answer")
                    }
                }
            }
        }
    }

    companion object {
        const val PROCESS = ":tpu_gemma"
        /** The most tokens of an answer, on both sides. Google's engine takes this once for a whole chat. */
        const val MOST = 220
        val WAY = Way(Way.LITE, gpu = false, draft = true, team = Team(4), boost = true)
    }
}
