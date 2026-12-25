package com.bspblueprint.aihelper.llm

import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager
import android.os.Process
import android.os.WorkDuration
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * The Pixel 9 phones, with the Tensor G4 chip. What is tuned for them is switched on by this alone: on every other phone the app works
 * as it did before.
 */
object Tensor {
    /** Changed only by tests, which have no such phone. */
    var here: Boolean = Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL.trim().equals("Tensor G4", ignoreCase = true)

    /** The processor part of llama.cpp with the i8mm instructions. On an ARM server it was faster than the one with SVE2, which llama.cpp would pick. */
    const val PROCESSOR_BUILD = "libggml-cpu-android_armv8.6_1.so"
}

/**
 * Tells Android that an answer is being made and is late, for as long as the work goes on. Android raises the clocks of the cores only slowly for
 * work it knows nothing about, and may put it on small ones. This is the way it offers to ask for more; it still keeps the phone from getting too hot.
 */
class Boost(context: Context) {
    private val manager = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(PerformanceHintManager::class.java) else null
    /** What came of it the last time, for the test. */
    var note = "not asked"; private set

    /** Does [work] with [threads] and the calling one hinted at. */
    fun <T> during(threads: IntArray, gpu: Boolean = false, work: () -> T): T {
        if (Build.VERSION.SDK_INT < 31) return work()
        val me = Process.myTid(); val all = (threads.toList() + me).distinct()
        val before = all.associateWith { runCatching { Process.getThreadPriority(it) }.getOrNull() }
        // the highest that Android lets an app give its own threads
        val raised = all.count { t -> runCatching { Process.setThreadPriority(t, Process.THREAD_PRIORITY_URGENT_DISPLAY) }.isSuccess }
        val session = runCatching { manager?.createHintSession(all.toIntArray(), TARGET) }.getOrNull()
        note = (if (session != null) "asked" else "not offered") + ", $raised of ${all.size} threads raised"
        val over = AtomicBoolean(false)
        val reporter = session?.let { s ->
            thread(name = "boost") {
                runCatching {
                    while (!over.get()) {
                        // always over the target: the work is as late as it can be until the answer is there
                        if (gpu && Build.VERSION.SDK_INT >= 35) s.reportActualWorkDuration(WorkDuration().apply {
                            setWorkPeriodStartTimestampNanos(System.nanoTime() - 2 * TARGET); setActualTotalDurationNanos(2 * TARGET); setActualCpuDurationNanos(TARGET); setActualGpuDurationNanos(2 * TARGET)
                        }) else s.reportActualWorkDuration(2 * TARGET)
                        Thread.sleep(TARGET / 1_000_000)
                    }
                }.onFailure { Log.w("AiHelper", "boost", it) }
            }
        }
        try { return work() } finally {
            over.set(true); reporter?.join(); runCatching { session?.close() }
            before.forEach { (t, p) -> if (p != null) runCatching { Process.setThreadPriority(t, p) } }
        }
    }

    private companion object { const val TARGET = 16_000_000L }
}
