package com.bspblueprint.aihelper

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.util.Log
import com.bspblueprint.aihelper.llm.GpuResult
import com.bspblueprint.aihelper.llm.GpuTry
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Speed
import com.bspblueprint.aihelper.llm.Team
import com.bspblueprint.aihelper.llm.Threads
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.concurrent.thread

/**
 * Tries llama.cpp on the phone's graphics chip, for the test APK's comparison only, in a process of its own. Drivers for it are often broken for this kind of work: they crash, hang, or give
 * wrong words. None of that reaches Thunai here, and the processor goes on answering.
 */
class GpuTrial : Service() {
    override fun onBind(intent: Intent): IBinder {
        val model = intent.getStringExtra("model")!!; val out = File(intent.getStringExtra("out")!!)
        val threads = Threads(Team(intent.getIntExtra("write", 4), intent.getLongExtra("writeCores", 0)), Team(intent.getIntExtra("read", 4), intent.getLongExtra("readCores", 0)))
        val noThink = intent.getBooleanExtra("noThink", false)
        val careful = intent.getBooleanExtra("careful", false)
        if (careful) beCareful()
        thread(name = "trial") {
            // Android starts a service again when it ends while it is in use: once is enough
            if (File(out.path + ".begun").createNewFile()) runCatching { attempt(model, threads, noThink, careful, out) }.onFailure { Log.w("AiHelper", "graphics chip", it) }
            // so that nothing of a driver stays behind, and the next try begins afresh
            Process.killProcess(Process.myPid())
        }
        return Binder()
    }

    private fun attempt(model: String, threads: Threads, noThink: Boolean, careful: Boolean, out: File) {
        var r = GpuResult("", null, emptyList())
        fun keep(x: GpuResult) { r = x.copy(careful = careful); val part = File(out.path + ".part"); part.writeText(r.toString()); part.renameTo(out) }
        keep(r.copy(problem = "it stopped while it was being started"))
        Llm.init(applicationInfo.nativeLibraryDir)
        val name = Llm.gpu(File(applicationInfo.nativeLibraryDir, LIBRARY).path)
        if (name == null) { keep(GpuResult("", null, emptyList(), "its driver is too old or missing")); return }
        keep(GpuResult(name, null, emptyList(), "it stopped before the first try"))
        val slot = 1
        fun load(layers: Int) = Llm.load(slot, model, 1024, threads, noThink, layers)
        fun speed(): Speed? { Llm.speed(slot, 8, 2); val a = listOfNotNull(Llm.speed(slot, 48, 16), Llm.speed(slot, 48, 16)); return if (a.size < 2) null else Speed(a.maxOf { it.read }, a.maxOf { it.write }) }
        if (load(0) != 0) { keep(r.copy(problem = "there wasn't enough memory")); return }
        val right = CHECKS.map { Llm.likely(slot, it, n = 32) }
        val cpu = speed()
        keep(GpuResult(name, cpu, emptyList(), "it stopped in the first try"))
        for (layers in listOf(999, 12)) {
            val tried = r.tries
            keep(r.copy(tries = tried + GpuTry(layers, null, 0.0, "it crashed or hung"), problem = ""))
            val t = if (load(layers) != 0) GpuTry(layers, null, 0.0, "not enough memory") else {
                val same = CHECKS.zip(right).map { (c, w) -> GpuResult.same(w, Llm.likely(slot, c, given = w)) }
                // the worst of the texts counts: a fault can show only with a long one
                GpuTry(layers, speed(), same.min())
            }
            keep(r.copy(tries = tried + t))
        }
        Llm.unload(slot)
    }

    companion object {
        /** Not one of the names that llama.cpp loads by itself. */
        const val LIBRARY = "libthunaigpu.so"
        private const val LIMIT = 6 * 60_000L

        /** A short, a middle and a long text. Known faults of phone chips begin at about 32 tokens. */
        private val CHECKS = listOf(
            listOf("user" to "What is the capital of France?"),
            listOf("system" to Prompt.SYSTEM, "user" to "Explain the difference between a mutex and a spinlock, and when to use each."),
            listOf("system" to Prompt.SYSTEM, "user" to ("Notes: The board starts from ROM code, which loads the first stage into internal memory. That stage sets up the clocks and the external memory, " +
                "then loads U-Boot. U-Boot reads the kernel and the device tree from flash, passes the boot arguments, and starts the kernel. The kernel mounts the root file system and starts the first program. ").repeat(2) +
                "\n\nWhich step sets up the external memory, and what happens after it?"),
        )

        /** Leaves out the quick way for questions of up to 32 tokens at a time, which gave wrong words on the Mali chips of Pixel phones. Before the library is loaded. */
        fun beCareful() = Os.setenv("GGML_VK_DISABLE_NARROW_MUL_MAT", "1", true)

        fun possible(context: Context) = File(context.applicationInfo.nativeLibraryDir, LIBRARY).isFile

        /** Runs the trial and gives what came of it, also when it crashed. Ending the job that waits for it ends the trial. */
        suspend fun run(context: Context, model: File, threads: Threads, noThink: Boolean, careful: Boolean): GpuResult {
            val out = File(context.cacheDir, "gpu-trial").apply { delete(); File("$path.begun").delete() }
            val gone = CompletableDeferred<Unit>()
            val line = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) { runCatching { binder.linkToDeath({ gone.complete(Unit) }, 0) }.onFailure { gone.complete(Unit) } }
                override fun onServiceDisconnected(name: ComponentName) { gone.complete(Unit) }
            }
            val began = SystemClock.elapsedRealtime()
            val go = Intent(context, GpuTrial::class.java).putExtra("model", model.path).putExtra("out", out.path).putExtra("noThink", noThink).putExtra("careful", careful)
                .putExtra("write", threads.write.count).putExtra("writeCores", threads.write.cores).putExtra("read", threads.read.count).putExtra("readCores", threads.read.cores)
            var late = false
            try {
                if (!context.bindService(go, line, Context.BIND_AUTO_CREATE)) return GpuResult("", null, emptyList(), "it could not be tried")
                late = withTimeoutOrNull(LIMIT) { gone.await() } == null
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { runCatching { context.unbindService(line) }; end(context) }
            }
            val r = withContext(Dispatchers.IO) { GpuResult.of(runCatching { out.readText() }.getOrNull()) } ?: GpuResult("", null, emptyList(), "it crashed at once")
            Log.i("AiHelper", "graphics chip${if (careful) ", careful" else ""}: ${r.toString().replace('\n', '|')} in ${SystemClock.elapsedRealtime() - began} ms${if (late) ", stopped" else ""}")
            return r
        }

        /** Ends the trial's process, also one that hangs. */
        private fun end(context: Context) {
            val am = context.getSystemService(android.app.ActivityManager::class.java)
            am.runningAppProcesses.orEmpty().filter { it.processName.endsWith(PROCESS) }.forEach { Process.killProcess(it.pid) }
        }

        private const val PROCESS = ":trial"
        /** True in the trial's process, which must not start the rest of the app. */
        fun isHere(): Boolean = runCatching { File("/proc/self/cmdline").readText().trimEnd('\u0000').endsWith(PROCESS) }.getOrDefault(false)
    }
}
