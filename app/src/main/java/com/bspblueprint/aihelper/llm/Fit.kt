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
            modelBytes > 2_200_000_000 && fastCores <= 2 -> "Heavy for this phone: only $fastCores fast processor cores, so expect slow answers. Needs about $gb of free memory."
            need > memory * 4 / 10 -> "Runs on this phone, but tight: needs about $gb of free memory, so close other apps first."
            else -> null
        }
    }
}
