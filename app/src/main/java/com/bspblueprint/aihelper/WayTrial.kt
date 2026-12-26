package com.bspblueprint.aihelper

import android.app.ActivityManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Binder
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.bspblueprint.aihelper.llm.Boost
import com.bspblueprint.aihelper.llm.ChatResult
import com.bspblueprint.aihelper.llm.Checks
import com.bspblueprint.aihelper.llm.Cores
import com.bspblueprint.aihelper.llm.Lite
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Speed
import com.bspblueprint.aihelper.llm.Team
import com.bspblueprint.aihelper.llm.Threads
import com.bspblueprint.aihelper.llm.Tried
import com.bspblueprint.aihelper.llm.Turn
import com.bspblueprint.aihelper.llm.Way
import com.bspblueprint.aihelper.llm.Ways
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/**
 * Tries one way to answer on this phone, in a process of its own: a driver that crashes or hangs doesn't reach Thunai, and each way begins afresh.
 * Used by the test APK on Pixel 9 phones, to compare them all when that is asked for. The app itself tries nothing: its way is fixed, see [Ways.LITE].
 */
class WayTrial : Service() {
    override fun onBind(intent: Intent): IBinder {
        val way = Way.of(intent.getStringExtra("way")!!)!!; val out = File(intent.getStringExtra("out")!!); val model = intent.getStringExtra("model")!!
        thread(name = "way") {
            // Android starts a service again when it ends while it is in use: once is enough
            if (File(out.path + ".begun").createNewFile()) {
                fun keep(t: Tried) { val part = File(out.path + ".part"); part.writeText(t.toJson().toString()); part.renameTo(out) }
                keep(Tried(way, problem = "it ended while it was being loaded"))
                val t = try { if (way.engine == Way.PROBE) probe(way) else attempt(way, model, ::keep) } catch (e: Throwable) { Log.w("AiHelper", "way ${way.id}", e); Tried(way, problem = Lite.reason(e)) }
                keep(t)
            }
            Process.killProcess(Process.myPid())
        }
        return Binder()
    }

    private fun attempt(way: Way, model: String, keep: (Tried) -> Unit): Tried {
        val boost = Boost(this); val system = Turn("system", Prompt.SYSTEM)
        val lite = way.engine == Way.LITE
        var t = Tried(way, problem = "it ended while it was working")
        val began = SystemClock.elapsedRealtime()
        if (lite) {
            Lite.counts = true
            Lite.load(model, cache(this), way, Hub.CONTEXT, photosOnGpu = way.build == Way.PHOTO_GPU)?.let { return t.copy(problem = "it could not be loaded: $it") }
            Lite.ready(listOf(system), ANSWER, 0f)
        } else {
            Llm.init(applicationInfo.nativeLibraryDir, way.build.ifEmpty { null } ?: com.bspblueprint.aihelper.llm.Tensor.PROCESSOR_BUILD)
            if (Llm.load(SLOT, model, Hub.CONTEXT, Threads(way.team, way.team), noThink = false) != 0) return t.copy(problem = "there wasn't enough memory")
            Llm.warm(SLOT, Prompt.SYSTEM)
        }
        t = t.copy(loadSeconds = (SystemClock.elapsedRealtime() - began) / 1000.0)
        keep(t)
        val tids = if (lite) Lite.tids else Llm.tids(SLOT)
        fun <T> work(f: () -> T): T = if (way.boost) boost.during(tids, way.gpu, f) else f()
        fun ask(turns: List<Turn>, max: Int): Pair<String, ChatResult> {
            val sb = StringBuilder()
            val r = work { if (lite) Lite.chat(turns, max, 0f) { sb.append(it); true } else Llm.chat(SLOT, turns.map { it.role to it.text }, max, 0f) { sb.append(it); true } }
            return sb.toString() to r
        }
        if (way.build == Way.PHOTO_GPU || way.build == Way.PHOTO_CPU) {
            val at = SystemClock.elapsedRealtime()
            val (a, r) = ask(listOf(system, Turn("user", "Which number is written on the board in this photo? Reply with the number only.", photo(this).path)), 24)
            val ok = r.code == ChatResult.DONE && PHOTO_NUMBER in a
            return t.copy(problem = if (r.code == ChatResult.FAILED) "it failed with a photo" else "", first = (SystemClock.elapsedRealtime() - at) / 1000.0, words = 1.0, right = if (ok) listOf(0) else emptyList(), asked = 1, answer = a.trim().take(60))
        }
        // a first answer, not counted: everything is in place after it
        ask(listOf(system, Turn("user", "Hello. Reply with one word.")), 8)
        // as in the app, which has read the instructions before a question comes
        if (lite) Lite.ready(listOf(system), ANSWER, 0f)
        val watch = Watch(this).also { it.start() }
        val (answer, r) = ask(listOf(system, Turn("user", Checks.SPEED)), ANSWER)
        val hardware = watch.end(if (way.boost) boost.note else "")
        if (!r.done || r.newTokens < 5) return t.copy(problem = "it gave no answer", hardware = hardware)
        val counted = if (lite) Lite.speed() else work { listOfNotNull(Llm.speed(SLOT, 48, 10), Llm.speed(SLOT, 48, 10)) }.let { l -> if (l.isEmpty()) null else Speed(l.maxOf { it.read }, l.maxOf { it.write }) }
        t = t.copy(first = r.readMs / 1000.0, words = Lite.words(answer) * 1000.0 / r.writeMs.coerceAtLeast(1), read = counted?.read ?: 0.0, write = counted?.write ?: 0.0, hardware = hardware, answer = answer.trim().replace(Regex("\\s+"), " ").take(300))
        keep(t)
        if (!lite) return t.copy(problem = "")
        // is it right? Short questions, and then a long text with many numbers, where faults show first
        val right = mutableListOf<Int>(); val wrong = StringBuilder()
        fun check(i: Int, a: String, must: String) { if (Checks.right(a, must)) right += i else if (wrong.length < 200) wrong.append("$must became ${a.trim().replace(Regex("\\s+"), " ").take(60).ifEmpty { "nothing" }}. ") }
        Checks.short.forEachIndexed { i, (q, must) -> check(i, ask(listOf(system, Turn("user", q)), 48).first, must) }
        var talk = listOf(system)
        Checks.long.forEachIndexed { i, (q, must) ->
            val asked = talk + Turn("user", if (i == 0) "The devices of a board:\n${Checks.table}\n\n$q" else q)
            val (a, x) = ask(asked, 24)
            if (i == 0) Lite.speed()?.let { t = t.copy(read = it.read) }
            check(Checks.short.size + i, a, must)
            talk = if (x.code == ChatResult.DONE) asked + Turn("assistant", a) else listOf(system)
        }
        Lite.unload()
        return t.copy(problem = "", right = right, asked = Checks.all.size, wrong = wrong.toString().trim())
    }

    /** Looks at the cores without any model: how fast they really run, alone and all together, and how fast they read memory. */
    private fun probe(way: Way): Tried {
        Llm.init(applicationInfo.nativeLibraryDir)
        val top = Watch.topSpeeds(); val all = top.indices.toList(); val slowest = top.minOrNull() ?: 0
        val fast = all.filter { top[it] > slowest }.ifEmpty { all }
        val watch = Watch(this).also { it.start() }
        val alone = all.map { Llm.clocks(listOf(it), 250).first() }
        val together = Llm.clocks(fast, 3000)
        val boosted = Boost(this).during(IntArray(0)) { Llm.clocks(fast, 1500) }
        val memory = Llm.memory(fast); val one = Llm.memory(listOf(fast.last()))
        val hw = watch.end("")
        fun ghz(l: List<Int>) = l.joinToString(" ") { if (it == 0) "off" else "%.1f".format(it / 1000.0) }
        return Tried(way, hardware = hw, answer = JSONObject()
            .put("top", ghz(top.map { (it / 1000).toInt() })).put("alone", ghz(alone)).put("fast", fast.joinToString(" ")).put("together", ghz(together)).put("asked", ghz(boosted))
            .put("memory", "%.0f GB/s together, %.0f alone".format(memory, one)).put("allowed", Watch.allowed()).put("features", Watch.features()).put("system", Llm.systemInfo().take(400)).toString())
    }

    companion object {
        private const val PROCESS = ":way"
        private const val SLOT = 1
        private const val ANSWER = 100
        private const val PHOTO_NUMBER = "4729"
        private const val LIMIT = 8 * 60_000L

        /** True in the trial's process, which must not start the rest of the app. */
        fun isHere(): Boolean = runCatching { File("/proc/self/cmdline").readText().trimEnd('\u0000').endsWith(PROCESS) }.getOrDefault(false)

        /** Where Google's engine keeps what it has prepared for this phone. */
        fun cache(context: Context) = File(context.cacheDir, "lite")

        /** A photo with one number on it, to see whether photos are read right. */
        private fun photo(context: Context): File {
            val b = Bitmap.createBitmap(768, 576, Bitmap.Config.ARGB_8888); val c = Canvas(b)
            c.drawColor(Color.rgb(190, 200, 205))
            c.drawRoundRect(90f, 110f, 678f, 466f, 24f, 24f, Paint().apply { color = Color.rgb(25, 95, 60) })
            c.drawText(PHOTO_NUMBER, 384f, 340f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 170f; isFakeBoldText = true; textAlign = Paint.Align.CENTER })
            return File(context.cacheDir, "check-photo.png").also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }

        /** Tries [way], also when it crashes or hangs. Ending the job that waits for it ends the trial. */
        suspend fun run(context: Context, way: Way, model: File): Tried {
            val out = File(context.cacheDir, "way-trial").apply { delete(); File("$path.begun").delete() }
            val gone = CompletableDeferred<Unit>()
            val line = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) { runCatching { binder.linkToDeath({ gone.complete(Unit) }, 0) }.onFailure { gone.complete(Unit) } }
                override fun onServiceDisconnected(name: ComponentName) { gone.complete(Unit) }
            }
            val go = Intent(context, WayTrial::class.java).putExtra("way", way.id).putExtra("model", model.path).putExtra("out", out.path)
            var late = false
            try {
                // important: Android then gives it the same cores as the app on the screen
                if (!context.bindService(go, line, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)) return Tried(way, problem = "it could not be tried")
                late = withTimeoutOrNull(LIMIT) { gone.await() } == null
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { runCatching { context.unbindService(line) }; end(context) }
            }
            val r = withContext(Dispatchers.IO) { runCatching { Tried.of(JSONObject(out.readText())) }.getOrNull() } ?: Tried(way, problem = "it crashed at once")
            return (if (late) r.copy(problem = "it hung") else r).also { Log.i("AiHelper", "way ${it.toJson()}") }
        }

        private fun end(context: Context) {
            context.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty().filter { it.processName.endsWith(PROCESS) }.forEach { Process.killProcess(it.pid) }
        }

        /** Lets the phone cool down after a way, so that the next one isn't slower only because of the one before. */
        suspend fun rest(context: Context) {
            val power = context.getSystemService(PowerManager::class.java); val began = SystemClock.elapsedRealtime()
            delay(6000)
            while (SystemClock.elapsedRealtime() - began < 60_000 && Watch.heat(power).let { !it.isNaN() && it > 0.75f }) delay(3000)
        }

        /** The ways that could answer. [now] is how llama.cpp works here, or null when its file isn't on the phone. */
        fun plan(now: Way?, lite: Boolean): List<Way> = buildList {
            if (now != null) { add(now.copy(boost = false)); add(now.copy(boost = true)) }
            if (lite) for (gpu in listOf(false, true)) for (draft in listOf(false, true)) add(Way(Way.LITE, gpu = gpu, draft = draft, team = Team(4), boost = true))
        }

        /** What the test APK compares: also each possible reason for a slow phone by itself. */
        fun fullPlan(cores: Cores, now: Way?, lite: Boolean): List<Way> {
            val today = Way(Way.LLAMA, team = cores.usual)
            val top = cores.speeds; val slowest = top.minOrNull() ?: 0; val fast = top.indices.filter { top[it] > slowest }
            fun mask(l: List<Int>) = l.fold(0L) { m, i -> m or (1L shl i) }
            return buildList {
                add(Way(Way.PROBE)); if (now != null) add(today)
                if (now != null && fast.size in 2 until top.size) {
                    val best = top.max(); val middle = fast.filter { top[it] < best }
                    val pinned = Way(Way.LLAMA, team = Team(minOf(fast.size, 4), mask(fast)))
                    add(pinned); add(pinned.copy(boost = true))
                    if (middle.size >= 2) add(Way(Way.LLAMA, team = Team(middle.size, mask(middle)), boost = true))
                    add(Way(Way.LLAMA, team = Team(1, mask(listOf(fast.last { top[it] == best }))), boost = true))
                    add(pinned.copy(boost = true, build = "libggml-cpu-android_armv8.2_2.so")); add(pinned.copy(boost = true, build = "libggml-cpu-android_armv9.0_1.so"))
                }
                addAll(plan(now, lite))
            }.distinct()
        }

        /** The photo part follows the way that answers: on the graphics chip if it reads right there, or else on the processor. */
        fun photoWays(tried: List<Tried>): List<Way> = Ways.usable(tried, Way.LITE).firstOrNull()?.way?.let { listOf(it.copy(build = Way.PHOTO_GPU), it.copy(build = Way.PHOTO_CPU)) }.orEmpty()
    }
}
