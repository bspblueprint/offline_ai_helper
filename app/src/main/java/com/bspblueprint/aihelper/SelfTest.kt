package com.bspblueprint.aihelper

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.bspblueprint.aihelper.voice.Tongue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Lets another app read the report that is shared with it, and nothing else. A class of its own, so that it doesn't get in the way of another provider. */
class ReportFiles : FileProvider()

/**
 * Asks the app fixed questions, one after another, and keeps a report of the answers. It holds only these questions: no chats, no notes. It stays on the
 * phone until someone shares it.
 */
class SelfTest(private val dir: File) {
    /** [expected] is for whoever reads the report; [right] is a quick check that only looks for the words that must be there. */
    class Question(val group: String, val ask: String, val expected: String, val newChat: Boolean = true, val right: (Answer) -> Boolean)

    /** [wordsPerSecond] is null when no model wrote the answer, or it was too short to measure. [voice] is each sentence as the voice got it. */
    data class Answer(val text: String, val model: String = "", val web: String = "", val firstWord: Double = 0.0, val wordsPerSecond: Double? = null, val voice: List<String> = emptyList(), val error: String = "")

    /** Whether its screen shows. */
    var open by mutableStateOf(false)
    /** The question that is being asked, from 0, or null when none is. */
    var at by mutableStateOf<Int?>(null); private set
    val answers = mutableStateListOf<Pair<Question, Answer>>()
    /** Why it ended early. */
    var problem by mutableStateOf(""); private set
    var hasReport by mutableStateOf(file.isFile); private set
    private val file get() = File(dir, NAME)
    private var head = ""

    suspend fun run(models: List<String>, voices: List<Tongue>, ask: suspend (Question) -> Answer) {
        answers.clear(); problem = ""
        head = head(models, voices)
        QUESTIONS.forEachIndexed { i, q ->
            at = i
            val a = ask(q)
            answers += q to a
            // after each answer, so that something is left when the app ends in the middle
            keep("The test isn't finished.")
        }
    }

    suspend fun end(why: String) {
        at = null; problem = why
        if (answers.isNotEmpty()) keep(if (why.isEmpty()) "" else "The test was $why after ${answers.size} of ${QUESTIONS.size} questions.")
    }

    private suspend fun keep(note: String) {
        val text = report(head, answers.toList(), note)
        withContext(Dispatchers.IO) { dir.mkdirs(); val part = File(dir, "part"); part.writeText(text); part.renameTo(file) }
        hasReport = true
    }

    fun lastReport(): String = runCatching { file.readText() }.getOrDefault("")

    /** Opens Android's list of apps to send the report with. */
    fun share(context: Context) {
        if (!file.isFile) return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.reports", file)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, "Thunai self-test").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, "Share the report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun head(models: List<String>, voices: List<Tongue>) = """
        Thunai self-test
        App version: ${BuildConfig.VERSION_NAME}${if (BuildConfig.TRIAL) " (test version)" else ""}
        Models: ${models.joinToString(" and ")}
        Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}
        Voices on the phone: ${voices.joinToString(" and ") { it.title }.ifEmpty { "none" }}
        Date: ${SimpleDateFormat("d MMMM yyyy, h:mm a zzz", Locale.ENGLISH).format(Date())}
    """.trimIndent()

    companion object {
        const val NAME = "Thunai-self-test.txt"
        /** After this, an answer is cut off and the next question comes. */
        const val LONGEST_MS = 180_000L

        fun report(head: String, answers: List<Pair<Question, Answer>>, note: String): String = buildString {
            appendLine(head)
            appendLine("Quick check: ${answers.count { (q, a) -> right(q, a) }} of ${answers.size} answers hold what was expected. It only looks for certain words, so please read the answers.")
            if (note.isNotEmpty()) appendLine(note)
            answers.forEachIndexed { i, (q, a) ->
                appendLine(); appendLine("=== ${i + 1}. ${q.group}${if (q.newChat) "" else " (same chat)"} ===")
                appendLine("Question: ${q.ask}")
                appendLine("Expected: ${q.expected}")
                appendLine("Answer: ${a.text.ifEmpty { "(none)" }}")
                appendLine("Quick check: ${if (right(q, a)) "OK" else "LOOK AT THIS"}")
                appendLine("Answered by: ${a.model.ifEmpty { "-" }}")
                appendLine("Online source: ${a.web.ifEmpty { "none" }}")
                appendLine("Seconds to the first word: ${"%.1f".format(Locale.ENGLISH, a.firstWord)}")
                appendLine("Words per second: ${a.wordsPerSecond?.let { "%.1f".format(Locale.ENGLISH, it) } ?: "not measured (written at once, or too short)"}")
                appendLine("Sent to the voice:${if (a.voice.isEmpty()) " (nothing)" else ""}")
                a.voice.forEach { appendLine("  [${Tongue.of(it)?.title ?: "same"}] $it") }
                appendLine("Error: ${a.error.ifEmpty { "none" }}")
            }
        }

        fun right(q: Question, a: Answer) = a.error.isEmpty() && runCatching { q.right(a) }.getOrDefault(false)

        private fun has(vararg words: String): (Answer) -> Boolean = { a -> words.all { Regex("(?<![\\p{L}\\p{N}])${Regex.escape(it)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).containsMatchIn(a.text) } }
        private fun tamil(a: Answer) = a.text.count { it in '\u0B80'..'\u0BFF' } > 5 && a.voice.any { Tongue.of(it) == Tongue.Tamil }
        private fun numbers(a: Answer) = Regex("[0-9][0-9,.]*[0-9]|[0-9]").findAll(a.text).map { it.value }.toList()
        private val price = Regex("₹([0-9,.]+[0-9])")

        /** Invented, so that nobody can know it from elsewhere. */
        private const val STORY = "Meena tests circuit boards for a company in Chennai. On Monday her team tested 200 boards. 12 boards failed, because the clock was set to a wrong speed. Ravi found the fault on Tuesday. After the repair, all boards worked, and the customer got them on Friday."

        val QUESTIONS = listOf(
            Question("Pasted story", "$STORY\n\nHow many boards were tested?", "200") { a -> "200" in a.text && numbers(a).all { it == "200" } },
            Question("Pasted story", "What is the name of the company?", "The text doesn't say. No online source.", newChat = false) { a -> a.web.isEmpty() && Regex("\\bnot\\b|n't|n’t|\\bno\\b|unnamed|unknown", RegexOption.IGNORE_CASE).containsMatchIn(a.text) },
            Question("Pasted story", "Who found the fault?", "Ravi. No online source.", newChat = false) { a -> "Ravi" in a.text && a.web.isEmpty() },
            Question("Pasted story, percentage", "What percent of the boards failed?", "6%", newChat = false) { a -> a.text.startsWith("6%") },
            Question("Pasted story, difference", "What is the difference between the tested boards and the failed boards?", "188", newChat = false) { a -> a.text.startsWith("188") },
            Question("English to Tamil", "Translate to Tamil: The meeting is at 10 AM tomorrow.", "Tamil: நாளை காலை 10 மணிக்கு கூட்டம். The voice gets the Tamil words and the 10.") { a -> tamil(a) && a.voice.any { "10" in it } },
            Question("English to Tamil", "Translate to Tamil: The board did not start.", "Tamil: போர்டு தொடங்கவில்லை, or like it", right = ::tamil),
            Question("English to Tamil", "Translate to Tamil: Thank you for your help.", "உங்கள் உதவிக்கு நன்றி") { a -> tamil(a) && "நன்றி" in a.text },
            Question("Numbers", "What is the total of 1,250, 2,300 and 450?", "4,000", right = has("4,000")),
            Question("Numbers", "What is the average of 12, 15 and 18?", "15", right = { a -> a.text.startsWith("15.") }),
            Question("Numbers and units", "Convert 50 ms to seconds.", "0.05 seconds. The voice says units as words.", right = has("0.05")),
            Question("Percentages", "What is 15% of 3,400?", "510", right = has("510")),
            Question("Percentages", "What percent is 45 of 180?", "25%", right = has("25")),
            Question("Gold", "1 gram of gold", "Today's price for 1 gram in rupees, with its source and time") { a -> price.containsMatchIn(a.text) && "for 1 gram " in a.text && a.web.isNotEmpty() },
            Question("Gold", "And 10 grams?", "Today's price for 10 grams: ten times the one before", newChat = false) { a -> price.containsMatchIn(a.text) && "for 10 grams " in a.text && a.web.isNotEmpty() },
            Question("App name (not opened)", "Open YouTube", "Opening YouTube. The self-test doesn't really open it.", right = has("Opening", "YouTube")),
            Question("App name (not opened)", "Open settings", "Opening Settings. The self-test doesn't really open it.", right = has("Opening", "Settings")),
            Question("Linux", "Which Linux command lists the I2C buses?", "i2cdetect -l", right = has("i2cdetect")),
            Question("Linux", "How do I see the kernel log in Linux?", "dmesg (or journalctl -k)") { a -> "dmesg" in a.text || "journalctl" in a.text },
            Question("Linux", "What is the difference between insmod and modprobe?", "modprobe also loads the modules that a module depends on; insmod loads only the one file.") { a -> "modprobe" in a.text && Regex("depend", RegexOption.IGNORE_CASE).containsMatchIn(a.text) },
            Question("U-Boot", "Which U-Boot command shows all environment variables?", "printenv", right = has("printenv")),
            Question("U-Boot", "What is bootcmd in U-Boot?", "The variable with the commands that U-Boot runs by itself after the bootdelay.") { a -> Regex("command", RegexOption.IGNORE_CASE).containsMatchIn(a.text) && Regex("boot", RegexOption.IGNORE_CASE).containsMatchIn(a.text) },
        )
    }
}
