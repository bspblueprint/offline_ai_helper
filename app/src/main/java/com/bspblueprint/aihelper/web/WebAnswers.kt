package com.bspblueprint.aihelper.web

import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/** What was found. [direct] is a full answer that doesn't need the model; otherwise the model answers from [text]. */
data class Found(val text: String, val from: List<String>, val sent: String, val direct: String? = null, /** Shown under the answer. */ val cards: List<StockCard> = emptyList())

/** The addresses that are asked, and what is taken from their answers. No network here, so it can be tested. */
object WebAnswers {
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    fun wikipedia(words: String) = "https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&generator=search&gsrsearch=${enc(words)}&gsrlimit=3&prop=extracts&exintro=1&explaintext=1&exlimit=3"
    fun news(words: String) = "https://news.google.com/rss/search?q=${enc(words)}&hl=en-IN&gl=IN&ceid=IN:en"
    fun place(name: String) = "https://geocoding-api.open-meteo.com/v1/search?name=${enc(name)}&count=1&language=en"
    fun weather(lat: Double, lon: Double) = "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f".format(Locale.ENGLISH, lat, lon) +
        "&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=2"
    fun rate(from: String, to: String) = "https://api.frankfurter.dev/v1/latest?base=$from&symbols=$to"

    /** The words for an encyclopedia, which has no page for "current" or "yesterday". */
    fun forWikipedia(words: String) = words.replace(Regex("\\b(?:current|currently|latest|recent|now|today|yesterday|new|still|this (?:week|month|year))\\b", RegexOption.IGNORE_CASE), " ").replace(Regex("\\s+"), " ").trim().ifEmpty { words }

    /** From a page's introduction: its first sentence, and those that fit the question best, in their order. */
    fun fitting(text: String, words: String, max: Int): String {
        val all = text.split(Regex("(?<=[a-z0-9)\\]\"]\\.)\\s+(?=[A-Z])"))
        val roots = words.lowercase().split(Regex("\\W+")).filter { it.length > 3 && it !in setOf("when", "where", "which", "what", "whose", "many", "much", "does", "tell", "about") }.map { it.take(6).removeSuffix("ed").removeSuffix("e") }
        val dated = Regex("\\b(?:when|year|won|died|born)\\b", RegexOption.IGNORE_CASE).containsMatchIn(words)
        val common = roots.associateWith { r -> all.count { r in it.lowercase() } }
        fun score(s: String): Double { val l = s.lowercase(); return roots.filter { it in l }.sumOf { 1.0 / common.getValue(it) } + (if (Regex("\\b(?:current|incumbent)").containsMatchIn(l)) 0.5 else 0.0) + (if (dated && Regex("\\b[12]\\d{3}\\b").containsMatchIn(l)) 0.3 else 0.0) }
        val picked = sortedSetOf(0); var room = max - all[0].length
        for (i in all.indices.drop(1).sortedByDescending { score(all[it]) }) if (score(all[i]) > 0 && all[i].length < room) { picked += i; room -= all[i].length + 1 }
        // what is left goes to the sentences that follow the first
        for (i in all.indices) if (i !in picked && all[i].length < room) { picked += i; room -= all[i].length + 1 }
        return shorten(picked.joinToString(" ") { all[it] }, max)
    }

    /** Titles and what their pages say about the question, best first. */
    fun readWikipedia(json: String, max: Int, words: String = ""): List<Pair<String, String>> {
        val pages = JSONObject(json).optJSONObject("query")?.optJSONArray("pages") ?: return emptyList()
        return (0 until pages.length()).map { pages.getJSONObject(it) }.sortedBy { it.optInt("index", 99) }
            // a page that only shares a word with the question is no answer
            .filter { fits(words, it.getString("title") + " " + it.optString("extract")) }
            .map { it.getString("title") to fitting(it.optString("extract").replace(Regex("\\s+"), " ").trim(), words, max) }
            .filter { (_, t) -> t.length > 40 && "may refer to" !in t.take(200) }
    }

    private val asking = "what when where which whose who whom name names many much does did tell about have from with that this there their your current currently latest recent today yesterday still mean search find online year date time".split(' ').toSet()
    private fun roots(words: String) = words.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { (it.length > 3 || it.any(Char::isDigit)) && it !in asking }.map { it.take(6).removeSuffix("ed").removeSuffix("e") }.distinct()

    /** Whether a page can answer a question with these [words]: it must hold every name in them, and most of the other words. */
    fun fits(words: String, page: String): Boolean {
        val p = page.lowercase()
        val names = Regex("(?<=\\s)\\p{Lu}[\\p{L}\\p{N}]+").findAll(words).map { it.value.lowercase() }.filter { it !in asking }
        if (!names.all { n -> n.take(6) in p }) return false
        val r = roots(words)
        return r.isEmpty() || r.count { it in p } * 3 >= r.size * 2
    }

    private val unknown = Regex("\\b(?:(?:does|do|did|is|was|are)(?:n't|n’t| not) (?:\\w+ )?(?:say|mention|state|specif\\w+|give|given|name|named|provide\\w*|contain|include|tell|know|available|clear|sure)|(?:don't|don’t|do not) know|not sure|no (?:information|mention)|(?:couldn't|couldn’t|could not|cannot|can't|can’t) (?:find|tell|say))\\b", RegexOption.IGNORE_CASE)

    /** Whether the [answer] to [question] really took something from the [page] that was looked up: a word or number that wasn't in the question. */
    fun used(answer: String, page: String, question: String): Boolean {
        if (unknown.containsMatchIn(answer)) return false
        val p = page.lowercase(); val q = question.lowercase()
        return Regex("[\\p{L}]{5,}|\\d[\\d.,]*\\d").findAll(answer.lowercase()).map { it.value }.any { it !in q && it !in common && Regex("(?<![\\p{L}\\p{N}])${Regex.escape(it)}(?![\\p{L}\\p{N}])").containsMatchIn(p) }
    }
    private val common = "which their there these those where about after before other called known first while would could should being because between through under using".split(' ').toSet()

    /** The newest headlines with their day and paper. */
    fun readNews(xml: String, count: Int): List<String> = Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL).findAll(xml).take(count).mapNotNull { m ->
        fun tag(n: String) = Regex("<$n[^>]*>(.*?)</$n>", RegexOption.DOT_MATCHES_ALL).find(m.value)?.groupValues?.get(1)?.let(::plain)
        val day = tag("pubDate")?.split(' ')?.drop(1)?.take(3)?.joinToString(" ")
        tag("title")?.let { t -> (if (day.isNullOrEmpty()) "" else "$day: ") + shorten(t, 180) }
    }.toList()

    private fun plain(s: String) = s.removePrefix("<![CDATA[").removeSuffix("]]>").replace(Regex("<[^>]+>"), "")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ").replace("&amp;", "&").trim()

    data class Place(val name: String, val lat: Double, val lon: Double)

    fun readPlace(json: String): Place? = JSONObject(json).optJSONArray("results")?.optJSONObject(0)?.let { o ->
        Place(listOf(o.getString("name"), o.optString("country")).filter { it.isNotEmpty() }.joinToString(", "), o.getDouble("latitude"), o.getDouble("longitude"))
    }

    fun readWeather(json: String, place: String): String {
        val o = JSONObject(json); val now = o.getJSONObject("current"); val days = o.getJSONObject("daily")
        fun day(i: Int): String {
            val rain = days.getJSONArray("precipitation_probability_max").optInt(i, -1)
            return "${sky(days.getJSONArray("weather_code").getInt(i))}, ${days.getJSONArray("temperature_2m_min").getDouble(i).roundToInt()} to ${days.getJSONArray("temperature_2m_max").getDouble(i).roundToInt()} °C" + if (rain >= 0) ", $rain% chance of rain" else ""
        }
        return "In $place it is ${now.getDouble("temperature_2m").roundToInt()} °C now, ${sky(now.getInt("weather_code"))}, with ${now.getInt("relative_humidity_2m")}% humidity. Today: ${day(0)}. Tomorrow: ${day(1)}." + taken(now.optString("time"))
    }

    /** The town's own time of the measurement, "2026-12-24T21:30". */
    private fun taken(time: String): String = runCatching {
        val at = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ENGLISH).parse(time)!!
        " Taken at " + java.text.SimpleDateFormat("h:mm a, d MMMM", Locale.ENGLISH).format(at).replace("am", "AM").replace("pm", "PM") + "."
    }.getOrDefault("")

    fun readRate(json: String, l: Lookup.Money): String {
        val o = JSONObject(json); val rate = o.getJSONObject("rates").getDouble(l.to)
        fun f(v: Double) = String.format(Locale.ENGLISH, if (v < 0.1) "%.4f" else if (v % 1.0 == 0.0) "%,.0f" else "%,.2f", v)
        return "${f(l.amount)} ${l.from} is ${f(l.amount * rate)} ${l.to}. The rate is the European Central Bank's, taken on ${o.getString("date")}."
    }

    private fun sky(code: Int) = when (code) {
        0 -> "clear"; 1, 2 -> "partly cloudy"; 3 -> "cloudy"; 45, 48 -> "foggy"; in 51..57 -> "drizzle"; in 61..67 -> "rain"; in 71..77 -> "snow"; in 80..82 -> "showers"; in 95..99 -> "thunderstorms"; else -> "mixed"
    }

    /** Cuts at the end of a sentence when there is one. */
    private fun shorten(s: String, max: Int): String {
        if (s.length <= max) return s
        val cut = s.take(max); val end = cut.lastIndexOf(". ")
        return if (end > max / 2) cut.take(end + 1) else cut.substringBeforeLast(' ') + "…"
    }
}
