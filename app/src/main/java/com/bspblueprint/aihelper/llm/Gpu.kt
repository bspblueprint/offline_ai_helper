package com.bspblueprint.aihelper.llm

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

sealed interface GpuState {
    data object Unknown : GpuState
    data object Looking : GpuState
    data class Able(val name: String) : GpuState
    data class Unable(val message: String) : GpuState
}

/**
 * The phone's graphics chip (GPU) as a place to run the model. Off until someone turns it on.
 * A graphics driver can close the whole app, so [guard] leaves a mark on the phone while the GPU works. If the mark is still
 * there at the next start, the app goes back to the processor (CPU) and says so.
 */
class Gpu(private val context: Context) {
    private val p = context.getSharedPreferences("gpu", Context.MODE_PRIVATE)

    /** The switch in Settings. */
    var on by mutableStateOf(p.getBoolean("on", false)); private set
    var state by mutableStateOf<GpuState>(GpuState.Unknown); private set
    /** Why the app went back to the CPU, until it is read. */
    var note by mutableStateOf(p.getString("note", null)); private set
    /** What the speed test is doing, or null when it isn't running. */
    var testing by mutableStateOf<String?>(null)
    var testProblem by mutableStateOf<String?>(null)
    var result by mutableStateOf(Speed.parse(p.getString("result", null))); private set
    @Volatile var testStopped = false
    /** True after the app closed while the GPU worked: the GPU is left alone until someone asks for it again. */
    var closedApp by mutableStateOf(p.getBoolean("closed", false)); private set

    init {
        if (p.getBoolean("working", false)) {
            p.edit().putBoolean("working", false).putBoolean("closed", true).commit()
            closedApp = true
            turnOff("Thunai closed while it was using the GPU, so answers are back on the CPU. You can turn the GPU on again in Settings.")
        }
    }

    fun turnOn() { on = true; clearNote(); p.edit().putBoolean("on", true).apply() }

    fun turnOff(why: String? = null) {
        on = false; note = why
        p.edit().putBoolean("on", false).putString("note", why).apply()
    }

    fun clearNote() { note = null; p.edit().remove("note").apply() }

    fun lookAgain() { closedApp = false; p.edit().putBoolean("closed", false).apply(); clearNote() }

    fun keep(s: Speed) { result = s; p.edit().putString("result", s.save()).apply() }

    /** Runs [work] on the GPU with the mark set. Off the main thread. */
    fun <T> guard(work: () -> T): T {
        p.edit().putBoolean("working", true).commit()
        try { return work() } finally { p.edit().putBoolean("working", false).commit() }
    }

    /** Finds out once whether this phone's GPU can run a model. Off the main thread, because it loads the graphics driver. */
    @Synchronized fun look(): GpuState {
        (state as? GpuState.Able)?.let { return it }
        (state as? GpuState.Unable)?.let { return it }
        state = GpuState.Looking
        val chip = chipVulkan()
        val found = if (chip in 1 until NEEDED) "old ${chip shr 22}.${chip shr 12 and 0x3ff}" else guard { Llm.gpu() }
        return when {
            found.startsWith("ok ") -> GpuState.Able(found.removePrefix("ok "))
            found.startsWith("old ") -> GpuState.Unable("This phone's GPU can't run the models. Its graphics software is Vulkan ${found.removePrefix("old ")}, and they need Vulkan 1.2 or newer. Answers stay on the CPU.")
            else -> GpuState.Unable("This phone's GPU can't run the models, so answers stay on the CPU.")
        }.also { state = it }
    }

    /** The Vulkan version of the graphics chip's driver as Android lists it, 0 if it lists none. */
    private fun chipVulkan(): Int =
        context.packageManager.systemAvailableFeatures.firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }?.version ?: 0

    companion object {
        /** Vulkan 1.2, the oldest that llama.cpp works with. */
        private const val NEEDED = (1 shl 22) or (2 shl 12)
    }
}
