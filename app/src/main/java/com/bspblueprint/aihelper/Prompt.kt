package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.notes.Hit

/** What the model is told before each chat, and how notes and earlier messages are put in front of it. */
object Prompt {
    const val SYSTEM = """You are an offline helper on the phone of an embedded Linux and BSP engineer.
Topics: Linux kernel and drivers (I2C, SPI, GPIO, DMA, interrupts, clocks), device tree, U-Boot, Yocto and Buildroot, boot logs, cross compiling, debugging on boards.
Answer briefly and practically.
When a command helps, put each command in a ```sh code block and say in one line what it shows.
When debugging, give the next one or two checks, the most likely cause first.
Never invent register addresses, bit fields, values, file paths or kernel options. If you are not sure, say so and say which log, file or datasheet would settle it.
When notes from the user's files are given, answer from them first and name the file you used."""

    /** Added in a live voice chat, where answers are heard, not read. */
    const val SPOKEN = "\nThis is a live spoken conversation: answer in two to four short sentences, like talking. Use no lists, tables or code unless asked."

    /** About how many characters of earlier messages the model can keep in view next to a new question. */
    const val HISTORY_CHARS = 6000

    /** The new question with matching notes in front of it, as the model reads it. */
    fun withNotes(question: String, hits: List<Hit>): String {
        if (hits.isEmpty()) return question
        val notes = hits.mapIndexed { i, h -> "[${i + 1}] ${h.doc}, part ${h.part}:\n${h.text.take(900)}" }.joinToString("\n\n")
        return "Notes from my files that may help:\n$notes\n\nMy question: $question"
    }

    /** The chat as the model reads it: the system text, as many earlier messages as fit, then the new question. */
    fun build(history: List<Msg>, newQuestion: String, historyChars: Int = HISTORY_CHARS, system: String = SYSTEM): List<Pair<String, String>> {
        val kept = ArrayDeque<Pair<String, String>>()
        var used = 0
        for (m in history.asReversed()) {
            val t = (m.sent ?: m.text).trim()
            if (t.isEmpty()) continue
            if (used + t.length > historyChars) break
            used += t.length
            kept.addFirst(m.role to t)
        }
        // a chat starts with a question
        while (kept.isNotEmpty() && kept.first().first != "user") kept.removeFirst()
        return listOf("system" to system) + kept + ("user" to newQuestion)
    }
}
