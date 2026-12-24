package com.bspblueprint.aihelper.llm

/** Whether a model suits a phone. Says what to expect, and never forbids anything. */
object Fit {
    /** About how much memory a model takes while it answers: itself, a copy arranged for the processor's fast routines, and the chat. */
    fun needs(modelBytes: Long): Long = modelBytes * 5 / 4 + 400_000_000

    /** A line for the model list, or null when the phone should have no trouble. [memory] is all of the phone's memory, [fastCores] how many cores answer. */
    fun note(modelBytes: Long, memory: Long, fastCores: Int): String? {
        val need = needs(modelBytes)
        val gb = "%.1f GB".format(java.util.Locale.ENGLISH, need / 1e9)
        // Android and the other apps keep about half of the memory for themselves
        return when {
            need > memory * 6 / 10 -> "Not for this phone: it needs about $gb of free memory."
            heavy(modelBytes, fastCores) -> "Heavy for this phone: only $fastCores fast processor cores, so expect slow answers. Needs about $gb of free memory."
            need > memory * 4 / 10 -> "Runs on this phone, but tight: needs about $gb of free memory, so close other apps first."
            else -> null
        }
    }

    private fun heavy(modelBytes: Long, fastCores: Int) = modelBytes > 2_200_000_000 && fastCores <= 2

    /**
     * The model that Auto keeps loaded for everyday questions: [picked], if it is a small one, or else the best small one on the phone. A big one
     * only when there is nothing else, because it takes long to load. Null when there is none at all.
     */
    fun everyday(picked: ModelChoice, onPhone: List<ModelChoice>, fastCores: Int = 4): ModelChoice? {
        val small = onPhone.filter(::isSmall)
        return picked.takeIf { it in small } ?: small(fastCores).firstOrNull { it in small } ?: onPhone.minByOrNull { it.bytes }
    }

    fun isSmall(m: ModelChoice) = m.bytes < 1_500_000_000

    /** On a phone with few fast cores the 1B comes first: it is a good quarter smaller, and so quicker, than the 1.5B. */
    private fun small(fastCores: Int) =
        if (fastCores <= 2) listOf(Models.LLAMA_1B, Models.QWEN_15B, Models.CODER_15B, Models.QWEN_05B) else listOf(Models.QWEN_15B, Models.LLAMA_1B, Models.CODER_15B, Models.QWEN_05B)

    /** The model to get for quick answers on this phone. */
    fun quick(fastCores: Int): ModelChoice = small(fastCores).first()

    /**
     * The model for a hard question, or null when the everyday one should answer it: the strongest that is on the phone, clearly bigger than
     * [everyday], and that fits in [free] memory while the everyday one stays loaded. What is [loaded] already has its memory.
     * One that is too heavy for a phone with [fastCores] fast cores is left out: its answer would take minutes.
     */
    fun bigger(everyday: ModelChoice, onPhone: List<ModelChoice>, free: Long, loaded: ModelChoice?, fastCores: Int = 4): ModelChoice? =
        STRONGEST.firstOrNull { it in onPhone && !heavy(it.bytes, fastCores) && it.bytes > everyday.bytes * 3 / 2 && (it == loaded || needs(it.bytes) + SPARE < free) }

    private val STRONGEST = listOf(Models.PHI_4_MINI, Models.LLAMA_3B)
    /** Left over for Android, so that it doesn't close other apps or this one. */
    private const val SPARE = 500_000_000L
}
