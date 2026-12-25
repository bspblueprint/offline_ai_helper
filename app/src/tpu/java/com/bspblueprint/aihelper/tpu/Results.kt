package com.bspblueprint.aihelper.tpu

import android.os.Build
import com.bspblueprint.aihelper.BuildConfig
import com.bspblueprint.aihelper.llm.Lite
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun d(x: Double, places: Int = 1) = "%.${places}f".format(Locale.ENGLISH, x)

/** Whether the TPU started. [way] is how: as a program of its own or inside the app. [problem] and [details] say what went wrong, for each way that was tried. */
data class Started(val ok: Boolean, val way: String = "", val problem: String = "", val details: String = "", val answer: String = "", val load: Double = 0.0, val first: Double = 0.0, val service: String = "") {
    fun json(): JSONObject = JSONObject().put("ok", ok).put("way", way).put("problem", problem).put("details", details).put("answer", answer).put("load", load).put("first", first).put("service", service)
    companion object {
        fun of(s: String?): Started? = runCatching { JSONObject(s!!).run { Started(getBoolean("ok"), getString("way"), getString("problem"), getString("details"), getString("answer"), getDouble("load"), getDouble("first"), getString("service")) } }.getOrNull()
    }
}

/** What one side answered to the question with this number. */
data class Given(val question: Int, val text: String, val first: Double, val writing: Double, val problem: String = "") {
    fun json(): JSONObject = JSONObject().put("q", question).put("text", text).put("first", first).put("writing", writing).put("problem", problem)
}

/** All that was measured on one side. [memory] is how much less free memory the phone had, [own] what the app's own process took of it, both in MB. */
data class Side(
    val name: String, val given: List<Given> = emptyList(), val load: Double = 0.0, val read: Double = 0.0, val write: Double = 0.0, val memory: Long = 0, val own: Long = 0, val leastFree: Long = 0,
    val watts: Double = 0.0, val idleWatts: Double = 0.0, val seconds: Double = 0.0, val warmer: Double = 0.0, val heat: String = "", val tpuShare: Double = 0.0, val problem: String = "",
) {
    private val counted get() = given.filter { it.problem.isEmpty() && Lite.words(it.text) >= 8 && it.writing > 0 }
    val words: Double get() = counted.let { l -> if (l.isEmpty()) 0.0 else l.sumOf { Lite.words(it.text) - 1 } / l.sumOf { it.writing } }
    /** Without the long text, which has a line of its own. */
    val first: Double get() = given.filter { it.problem.isEmpty() && it.question != LONG }.map { it.first }.let { if (it.isEmpty()) 0.0 else it.sorted()[it.size / 2] }
    val firstLong: Double get() = given.firstOrNull { it.question == LONG && it.problem.isEmpty() }?.first ?: 0.0
    val right: Int get() = given.count { g -> g.problem.isEmpty() && TpuQuestions.ALL[g.question].right?.invoke(g.text) == true }
    val joules get() = watts * seconds

    fun json(): JSONObject = JSONObject().put("name", name).put("given", JSONArray(given.map { it.json() })).put("load", load).put("read", read).put("write", write).put("memory", memory).put("own", own).put("leastFree", leastFree)
        .put("watts", watts).put("idle", idleWatts).put("seconds", seconds).put("warmer", warmer).put("heat", heat).put("tpu", tpuShare).put("problem", problem)

    companion object {
        val LONG = TpuQuestions.ALL.indexOfFirst { it.title == "Long text" }
        fun of(s: String?): Side? = runCatching {
            JSONObject(s!!).run {
                val a = getJSONArray("given")
                Side(getString("name"), (0 until a.length()).map { a.getJSONObject(it).run { Given(getInt("q"), getString("text"), getDouble("first"), getDouble("writing"), getString("problem")) } }, getDouble("load"), getDouble("read"), getDouble("write"),
                    getLong("memory"), getLong("own"), getLong("leastFree"), getDouble("watts"), getDouble("idle"), getDouble("seconds"), getDouble("warmer"), getString("heat"), getDouble("tpu"), getString("problem"))
            }
        }.getOrNull()
    }
}

/** What the screen and the shared text say about both sides. */
object TpuReport {
    data class Row(val what: String, val tpu: String, val today: String)

    fun rows(a: Side, b: Side): List<Row> {
        fun row(what: String, of: (Side) -> String) = Row(what, of(a), of(b))
        fun or(x: Double, text: () -> String) = if (x > 0) text() else "–"
        val checked = TpuQuestions.ALL.count { it.right != null }
        return listOf(
            row("First word") { s -> or(s.first) { "${d(s.first)} s" } },
            row("First word after a long text") { s -> or(s.firstLong) { "${d(s.firstLong)} s" } },
            row("Words a second") { s -> or(s.words) { d(s.words) } },
            row("Tokens a second, reading / writing") { s -> or(s.write) { "${d(s.read, 0)} / ${d(s.write)}" } },
            row("Right answers, of $checked checked") { s -> "${s.right}" },
            row("Memory taken from the phone") { s -> or(s.memory.toDouble()) { "${s.memory} MB" } },
            row("Battery for all questions") { s -> or(s.joules) { "${d(s.joules, 0)} J (${d(s.watts)} W)" } },
            row("Battery got warmer by") { s -> or(s.seconds) { "${d(s.warmer)} °C" } },
            row("Time for all questions") { s -> or(s.seconds) { "${d(s.seconds, 0)} s" } },
            row("Loading") { s -> or(s.load) { "${d(s.load)} s" } },
        )
    }

    /** The result in a sentence, without deciding anything: the TPU has the smaller model. */
    fun verdict(a: Side, b: Side): String {
        if (a.words <= 0) return "The TPU gave no answer that could be timed."
        if (b.words <= 0) return "Only the TPU could be measured."
        val times = a.words / b.words
        val speed = if (times >= 1.1) "The TPU wrote ${d(times)} times as fast" else if (times <= 0.9) "The TPU was slower: ${d(times * 100, 0)}% of today's speed" else "Both wrote about equally fast"
        return "$speed. The TPU got ${a.right} of the checked answers right, and today's Gemma 4 got ${b.right}. Please read the answers too: the TPU has a smaller model."
    }

    fun text(started: Started?, a: Side?, b: Side?): String = buildString {
        appendLine("Thunai TPU test")
        appendLine("App version: ${BuildConfig.VERSION_NAME} (test version)")
        appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, ${if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else "?"}, Android ${Build.VERSION.RELEASE}, build ${Build.ID}")
        appendLine("Date: ${SimpleDateFormat("d MMMM yyyy, h:mm a zzz", Locale.ENGLISH).format(Date())}")
        started?.let { s ->
            appendLine()
            if (s.ok) appendLine("TPU STARTED: yes, ${s.way}. Model loaded in ${d(s.load)} s, first word after ${d(s.first)} s. Answer to the first question: ${s.answer}")
            else appendLine("TPU STARTED: no")
            if (s.service.isNotEmpty()) appendLine("It said: ${s.service}")
            if (s.problem.isNotEmpty()) appendLine("Problem: ${s.problem}")
            if (s.details.isNotEmpty()) { appendLine("Details:"); appendLine(s.details) }
        }
        if (a != null && b != null) {
            appendLine(); appendLine(verdict(a, b))
            appendLine(); appendLine("What | ${a.name} | ${b.name}")
            rows(a, b).forEach { appendLine("${it.what} | ${it.tpu} | ${it.today}") }
        }
        listOfNotNull(a, b).forEach { s ->
            appendLine(); appendLine("${s.name}: least free memory ${s.leastFree} MB, own process ${s.own} MB, phone idle ${d(s.idleWatts)} W, heat ${s.heat}${if (s.tpuShare > 0) ", TPU busy ${d(s.tpuShare * 100, 0)}% of the time" else ""}")
            if (s.problem.isNotEmpty()) appendLine("Problem: ${s.problem}")
        }
        if (a != null || b != null) TpuQuestions.ALL.forEachIndexed { i, q ->
            appendLine(); appendLine("=== ${i + 1}. ${q.title} ===")
            appendLine("Question: ${if (q.ask.length > 400) "(a list of 60 devices) " + q.ask.substringAfterLast("\n") else q.ask}"); appendLine("Expected: ${q.expected}")
            listOfNotNull(a, b).forEach { s ->
                s.given.firstOrNull { it.question == i }?.let { g ->
                    appendLine("${s.name}${q.right?.let { r -> if (g.problem.isEmpty() && r(g.text)) " [OK]" else " [LOOK AT THIS]" }.orEmpty()}: ${g.problem.ifEmpty { g.text }}")
                    if (g.problem.isEmpty()) appendLine("  first word ${d(g.first)} s, ${if (g.writing > 0) d((Lite.words(g.text) - 1) / g.writing) else "–"} words a second")
                }
            }
        }
    }.trim()
}
