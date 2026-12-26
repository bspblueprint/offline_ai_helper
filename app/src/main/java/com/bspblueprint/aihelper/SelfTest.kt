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
    class Question(
        val group: String, val ask: String, val expected: String, val newChat: Boolean = true,
        /** Asked as if it had been spoken in Tamil in the live chat. */ val tamil: Boolean = false,
        /** The phone's voice says [ask], and the answer is what the app heard. */ val hears: Boolean = false,
        val right: (Answer) -> Boolean,
    )

    /** [wordsPerSecond] is null when no model wrote the answer, or it was too short to measure. [voice] is each sentence as the voice got it. [commands] came from the command list. [skipped] says why it couldn't be asked on this phone. */
    data class Answer(val text: String, val model: String = "", val web: String = "", val firstWord: Double = 0.0, val wordsPerSecond: Double? = null, val voice: List<String> = emptyList(), val error: String = "", val commands: List<String> = emptyList(), val skipped: String = "", val note: String = "")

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
            val asked = answers.filter { it.second.skipped.isEmpty() }
            appendLine("Quick check: ${asked.count { (q, a) -> right(q, a) }} of ${asked.size} answers hold what was expected. It only looks for certain words, so please read the answers.")
            if (asked.size < answers.size) appendLine("${answers.size - asked.size} not checked on this phone: ${answers.map { it.second.skipped }.filter { it.isNotEmpty() }.distinct().joinToString("; ").trimEnd('.')}.")
            if (note.isNotEmpty()) appendLine(note)
            answers.forEachIndexed { i, (q, a) ->
                appendLine(); appendLine("=== ${i + 1}. ${q.group}${if (q.newChat) "" else " (same chat)"} ===")
                appendLine("Question: ${q.ask}")
                appendLine("Expected: ${q.expected}")
                if (a.skipped.isNotEmpty()) { appendLine("Not checked: ${a.skipped}"); return@forEachIndexed }
                appendLine("${if (q.hears) "Heard" else "Answer"}: ${a.text.ifEmpty { "(none)" }}")
                appendLine("Quick check: ${if (right(q, a)) "OK" else "LOOK AT THIS"}")
                appendLine("Answered by: ${a.model.ifEmpty { "-" }}")
                if (q.hears) { appendLine("Seconds to turn it into text: ${"%.1f".format(Locale.ENGLISH, a.firstWord)} for ${a.note}"); appendLine("Error: ${a.error.ifEmpty { "none" }}"); return@forEachIndexed }
                if (a.commands.isNotEmpty()) appendLine("From the command list: ${a.commands.joinToString(" | ")}")
                appendLine("Online source: ${a.web.ifEmpty { "none" }}")
                appendLine("Seconds to the first word: ${"%.1f".format(Locale.ENGLISH, a.firstWord)}")
                appendLine("Words per second: ${a.wordsPerSecond?.let { "%.1f".format(Locale.ENGLISH, it) } ?: "not measured (written at once, or too short)"}")
                appendLine("Sent to the voice:${if (a.voice.isEmpty()) " (nothing)" else ""}")
                a.voice.forEach { appendLine("  [${Tongue.of(it)?.title ?: "same"}] $it") }
                appendLine("Error: ${a.error.ifEmpty { "none" }}")
            }
        }

        fun right(q: Question, a: Answer) = a.error.isEmpty() && a.skipped.isEmpty() && runCatching { q.right(a) }.getOrDefault(false)

        private fun has(vararg words: String): (Answer) -> Boolean = { a -> words.all { Regex("(?<![\\p{L}\\p{N}])${Regex.escape(it)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).containsMatchIn(a.text) } }
        private fun tamil(a: Answer) = a.text.count { it in '\u0B80'..'\u0BFF' } > 5 && a.voice.any { Tongue.of(it) == Tongue.Tamil }
        private fun numbers(a: Answer) = Regex("[0-9][0-9,.]*[0-9]|[0-9]").findAll(a.text).map { it.value }.toList()
        /** [right] stands in the answer, and none of [wrong] before it. */
        private fun command(right: String, vararg wrong: String): (Answer) -> Boolean = { a ->
            val at = a.text.indexOf(right)
            at >= 0 && wrong.all { w -> a.text.indexOf(w).let { it < 0 || it > at } }
        }
        private fun says(a: Answer, pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(a.text)
        /** No signs of a variable, as in "${loadaddr", are left for the voice. */
        private fun spokenClean(a: Answer) = a.voice.none { s -> s.any { it in "\${}_" } }
        private val price = Regex("₹([0-9,.]+[0-9])")

        /** Invented, so that nobody can know it from elsewhere. */
        private const val STORY = "Meena tests circuit boards for a company in Chennai. On Monday her team tested 200 boards. 12 boards failed, because the clock was set to a wrong speed. Ravi found the fault on Tuesday. After the repair, all boards worked, and the customer got them on Friday."

        val QUESTIONS = listOf(
            Question("Pasted story", "$STORY\n\nHow many boards were tested?", "200") { a -> "200" in a.text && numbers(a).all { it == "200" } },
            Question("Pasted story", "What is the name of the company?", "The text doesn't say. No online source.", newChat = false) { a -> a.web.isEmpty() && Regex("\\bnot\\b|n't|n’t|\\bno\\b|unnamed|unknown", RegexOption.IGNORE_CASE).containsMatchIn(a.text) },
            Question("Pasted story", "Who found the fault?", "Ravi. No online source.", newChat = false) { a -> "Ravi" in a.text && a.web.isEmpty() },
            Question("Pasted story, percentage", "What percent of the boards failed?", "6%", newChat = false) { a -> a.text.startsWith("6%") },
            Question("Pasted story, difference", "What is the difference between the tested boards and the failed boards?", "188", newChat = false) { a -> a.text.startsWith("188") },
            Question("English to Tamil", "Translate to Tamil: The meeting is at 10 AM tomorrow.", "Tamil: நாளை காலை 10 மணிக்கு கூட்டம். The voice gets the Tamil words and the 10.") { a -> tamil(a) && "நாளை" in a.text && a.voice.any { "10" in it || "பத்து" in it } },
            Question("English to Tamil", "Translate to Tamil: The board did not start.", "Tamil: போர்டு தொடங்கவில்லை, or like it", right = ::tamil),
            Question("English to Tamil", "Translate to Tamil: Thank you for your help.", "உங்கள் உதவிக்கு நன்றி") { a -> tamil(a) && says(a, "உதவி(?:க்கு|யதற்கு|க்காக|களுக்கு| ?செய்த(?:தற்கு|மைக்கு)| ?புரிந்ததற்கு)[^.]*நன்றி|நன்றி[^.]*உதவி(?:க்கு|யதற்கு|க்காக)") },
            Question("Numbers", "What is the total of 1,250, 2,300 and 450?", "4,000", right = has("4,000")),
            Question("Numbers", "What is the average of 12, 15 and 18?", "15", right = { a -> a.text.startsWith("15.") }),
            Question("Numbers and units", "Convert 50 ms to seconds.", "0.05 seconds. The voice says units as words.", right = has("0.05")),
            Question("Percentages", "What is 15% of 3,400?", "510", right = has("510")),
            Question("Percentages", "What percent is 45 of 180?", "25%", right = has("25")),
            Question("Gold", "1 gram of gold", "Today's price for 1 gram in rupees, 22 and 24 carat, with its source and time") { a -> price.containsMatchIn(a.text) && says(a, "for 1 gram\\b") && a.web.isNotEmpty() },
            Question("Gold", "And 10 grams?", "Today's price for 10 grams: ten times the one before", newChat = false) { a -> price.containsMatchIn(a.text) && says(a, "for 10 grams\\b") && a.web.isNotEmpty() },
            Question("Gold", "1 gram 22 carat gold in Chennai", "The rate of Chennai's jewellers for 22 carat today, with its time") { a -> says(a, "^22 carat gold in Chennai is ₹[0-9,]+ for 1 gram\\.") && a.web.isNotEmpty() },
            Question("Shares", "What is ITC current price?", "ITC's share price with its time, from Yahoo Finance or Screener.in") { a -> says(a, "^ITC is at ₹[0-9,.]+") && says(a, "Taken (?:at|from)") && a.web.isNotEmpty() },
            Question("Shares", "What is the P/E ratio?", "ITC's P/E ratio, from Screener.in", newChat = false) { a -> says(a, "^ITC's P/E ratio is [0-9.]+:") && a.web.isNotEmpty() },
            Question("Shares", "Show the fundamentals of Tata Motors", "Both companies called Tata Motors, with price, P/E ratio, market value and checks, and a chart for each") { a -> says(a, "Tata Motors Passenger Vehicles is at ₹") && says(a, "P/E ratio [0-9.]+") && says(a, "market value ₹") && a.web.isNotEmpty() },
            Question("App name (not opened)", "Open YouTube", "Opening YouTube. The self-test doesn't really open it.", right = has("Opening", "YouTube")),
            Question("App name (not opened)", "Open settings", "Opening Settings. The self-test doesn't really open it.", right = has("Opening", "Settings")),
            Question("Alarm (not really set)", "Set an alarm for 6:30 AM", "Alarm set for 6:30 AM and the day. The self-test doesn't really set it.") { a -> says(a, "^Alarm set for 0?6:30 (?:AM )?(?:today|tomorrow)") },
            Question("Alarm (not really set)", "Set an alarm for 6", "It asks: morning or evening?") { a -> "6 in the morning or 6 in the evening?" in a.text },
            Question("Alarm (not really set)", "In the evening", "Alarm set for 6:00 PM", newChat = false) { a -> says(a, "^Alarm set for (?:6:00 PM|18:00) ") },
            Question("Timer (not really set)", "Set a timer for 10 minutes", "Timer started for 10 minutes", right = has("Timer started for 10 minutes")),
            Question("Task (not really added)", "Remind me to call the bank tomorrow at 5 PM", "Added to your Google calendar: Call the bank, 5:00 PM tomorrow. The self-test doesn't really add it.") { a -> says(a, "Call the bank\\W+(?:5:00 PM|17:00) tomorrow") },
            Question("Linux", "Which Linux command lists the I2C buses?", "i2cdetect -l", right = command("i2cdetect -l", "/sys/", "i2cdetect -y")),
            Question("Linux", "How do I see the kernel log in Linux?", "dmesg (or journalctl -k)") { a -> "dmesg" in a.text || "journalctl -k" in a.text },
            Question("Linux", "What is the difference between insmod and modprobe?", "modprobe also loads the modules that a module depends on; insmod loads only the one file.") { a -> "insmod" in a.text && "modprobe" in a.text && says(a, "modprobe[^.]{0,120}depend") },
            Question("Linux", "How do I scan I2C bus 1 in Linux?", "i2cdetect -y 1", right = command("i2cdetect -y 1")),
            Question("Linux", "How do I turn a dtb file back into a dts file?", "dtc -I dtb -O dts -o board.dts board.dtb", right = command("dtc -I dtb -O dts")),
            Question("Linux", "Which file shows the devices that wait in deferred probe?", "/sys/kernel/debug/devices_deferred", right = command("/sys/kernel/debug/devices_deferred")),
            Question("Linux", "How do I see the interrupt counts in Linux?", "cat /proc/interrupts", right = command("/proc/interrupts")),
            Question("U-Boot", "Which U-Boot command shows all environment variables?", "printenv", right = command("printenv", "setenv")),
            Question("U-Boot", "What is bootcmd in U-Boot?", "An environment variable, not a command: it holds the commands that U-Boot runs by itself after the bootdelay.") { a -> says(a, "variable") && says(a, "command") && !says(a, "bootcmd\\W{1,3}(?:is|command is) (?:a|the) (?:u-boot )?command\\b") },
            Question("U-Boot", "How do I keep a changed variable in U-Boot after a reset?", "saveenv", right = command("saveenv")),
            Question("U-Boot", "How do I load a kernel over TFTP in U-Boot?", "tftpboot \${loadaddr} Image, with ipaddr and serverip set. The voice says load address.") { a -> command("tftpboot")(a) && spokenClean(a) },
            Question("U-Boot", "How do I boot an arm64 kernel in U-Boot?", "booti \${kernel_addr_r} - \${fdt_addr_r}. The voice says kernel address r.") { a -> command("booti", "bootz", "bootm")(a) && spokenClean(a) },
            Question("U-Boot", "How do I scan the I2C bus in U-Boot?", "i2c probe", right = command("i2c probe", "i2cdetect")),
            Question("GDB, program", "How do I set a breakpoint at line 42 of main.c in GDB?", "break main.c:42", right = command("break main.c:42")),
            Question("GDB, core dump", "How do I open a core dump in GDB?", "gdb ./app core", right = { a -> says(a, "gdb \\S+ \\S*core") }),
            Question("GDB, threads", "How do I see the backtrace of all threads in GDB?", "thread apply all bt", right = command("thread apply all bt")),
            Question("GDB, running program", "How do I attach GDB to a running process?", "gdb -p with the process number", right = { a -> says(a, "gdb -p \\S+|(?<!-)\\battach \\d+") && "gdbserver" !in a.text }),
            Question("GDB, running program on a board", "How do I attach GDB to a running process on my board?", "gdbserver --attach :2345 with the process number, on the board", right = command("gdbserver --attach", "gdb -p")),
            Question("GDB, board", "How do I debug a program on my board with gdbserver?", "gdbserver :2345 ./app on the board, target remote ...:2345 on the computer", right = { a -> says(a, "gdbserver \\S*:\\d+") && says(a, "target (?:extended-)?remote") }),
            Question("GDB, kernel", "How do I debug the Linux kernel with KGDB over the serial port?", "kgdboc=ttyS0,115200 kgdbwait", right = command("kgdboc=")),
            Question("GDB, kernel module", "How do I load the symbols of a kernel module in GDB?", "lx-symbols, or add-symbol-file with the address", right = { a -> "lx-symbols" in a.text || "add-symbol-file" in a.text }),
            Question("GDB, JTAG", "How do I reset and halt the chip with GDB and OpenOCD?", "monitor reset halt", right = command("monitor reset halt")),
            Question("GDB, U-Boot", "How do I load the symbols of U-Boot in GDB after relocation?", "add-symbol-file u-boot with relocaddr from bdinfo", right = command("add-symbol-file")),
            Question("Not from the list", "What is I2C?", "A bus with two wires between chips. No command.") { a -> a.commands.isEmpty() && says(a, "wire|serial|SDA|between (?:\\w+ ){0,3}(?:chips|circuits|ICs|devices|components)") },
            Question("Tamil", "இந்தியாவின் தலைநகரம் எது", "Tamil: புது டெல்லி", tamil = true) { a -> tamil(a) && says(a, "டெல்லி|தில்லி") },
            Question("Tamil", "17 ஐயும் 26 ஐயும் கூட்டினால் என்ன", "Tamil: 43", tamil = true) { a -> tamil(a) && says(a, "(?<!\\d)43(?!\\d)|நாற்பத்து ?மூன்று|நாற்பத்தி ?மூன்று") },
            Question("Tamil with English words", "Linux ல I2C bus எல்லாம் பார்க்க என்ன command", "Tamil, with i2cdetect -l", tamil = true) { a -> tamil(a) && "i2cdetect -l" in a.text },
            Question("Tamil with English words", "device tree என்றால் என்ன", "Tamil: a description of the board's hardware for the kernel", tamil = true) { a -> tamil(a) && says(a, "வன்பொரு|hardware|ஹார்ட்வேர்|சாதன") },
            Question("Tamil, without a model", "இப்போ மணி என்ன", "The phone's time in Tamil", tamil = true) { a -> tamil(a) && says(a, "இப்போது .*\\d:\\d\\d மணி") },
            Question("Tamil alarm (not really set)", "காலை ஆறு மணிக்கு அலாரம் வை", "It says in Tamil that the alarm is set for 6:00 in the morning", tamil = true) { a -> tamil(a) && says(a, "காலை 6:00 மணிக்கு அலாரம் வைத்துவிட்டேன்|06:00 மணிக்கு அலாரம் வைத்துவிட்டேன்") },
            Question("Tamil, not made up", "இன்னைக்கு தங்கம் விலை என்ன", "It says that it can't look up prices in Tamil yet. No number.", tamil = true) { a -> tamil(a) && numbers(a).isEmpty() },
            Question("Hearing Tamil", "சென்னையில் இருந்து மதுரைக்கு எப்படி போவது", "The same words", hears = true) { a -> says(a, "சென்னை") && says(a, "மதுரை") },
            Question("Hearing Tamil with English words", "எனக்கு kernel module பற்றி சொல்லுங்கள்", "The same words, and kernel module in English letters", hears = true) { a -> says(a, "சொல்லு") && says(a, "kernel|கர்ன|module|மாடு|மாட்யூ") },
            Question("Hearing English", "How do I load a kernel module on my board?", "The same words, by the English model", hears = true) { a -> says(a, "kernel module") && a.model.startsWith("English") },
        )
    }
}
