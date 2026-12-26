package com.bspblueprint.aihelper.voice

/**
 * Follows one spoken question: where the speech began, where it last was, and whether it is over.
 * It gets told for each [window] of samples whether that held speech.
 */
class Turn(val window: Int = 512, private val rate: Int = 16000) {
    /** Samples looked at so far. */
    var seen = 0; private set
    /** Where speech began, or -1 before there was any. */
    var began = -1; private set
    /** The end of the last window that held speech. */
    var lastSpeech = 0; private set
    private var run = 0

    val started get() = began >= 0
    val quietMs get() = if (started) (seen - lastSpeech) * 1000 / rate else 0

    fun feed(speech: Boolean) {
        seen += window
        if (!speech) { run = 0; return }
        run++
        // one window alone is a click or a knock
        if (!started && run >= 2) began = seen - run * window
        if (started) lastSpeech = seen
    }

    /** Whether the speaker is done: a pause ends the question, and a sentence that clearly isn't finished gets a longer one. */
    fun over(text: String): Boolean = started && quietMs >= if (unfinished(text)) LONG_PAUSE_MS else PAUSE_MS

    companion object {
        const val PAUSE_MS = 800
        const val LONG_PAUSE_MS = 1600
        private val HANGING = setOf(
            "a", "an", "the", "and", "or", "but", "so", "because", "if", "when", "to", "of", "for", "with", "in", "on", "at", "from", "by", "my", "your",
            "is", "are", "was", "does", "do", "did", "can", "should", "how", "what", "which", "why", "where", "open", "um", "uh", "like", "then", "between",
            "மற்றும்", "அல்லது", "ஆனால்", "ஆனா", "அப்புறம்", "அப்பறம்", "என்றால்", "ஒரு", "இந்த", "அந்த", "வந்து",
        )
        fun unfinished(text: String): Boolean {
            val t = text.trim()
            if (t.isEmpty() || t.last() in "?!") return false
            return t.split(Regex("\\s+")).last().lowercase().trim('.', ',') in HANGING
        }
    }
}
