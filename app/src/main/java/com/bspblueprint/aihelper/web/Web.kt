package com.bspblueprint.aihelper.web

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL

/**
 * Small lookups for questions a small model can't know. Only the words in [Lookup.words] are sent: no chat, notes, name, place or
 * identifier of the phone. As with any website, the service sees the phone's internet address.
 */
object Web {
    /** Null when nothing was found in time. [brief] gives the model less to read, for a live chat. */
    suspend fun find(l: Lookup, brief: Boolean = false): Found? = withTimeoutOrNull(7000) {
        try { look(l, if (brief) 450 else 700) } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("AiHelper", "web lookup", e); null }
    }

    private suspend fun look(l: Lookup, max: Int): Found? = when (l) {
        is Lookup.Weather -> WebAnswers.readPlace(get(WebAnswers.place(l.place)))?.let { p ->
            val t = WebAnswers.readWeather(get(WebAnswers.weather(p.lat, p.lon)), p.name)
            Found(t, listOf("Open-Meteo"), l.place, direct = t)
        }
        is Lookup.Money -> WebAnswers.readRate(get(WebAnswers.rate(l.from, l.to)), l).let { Found(it, listOf("Frankfurter"), l.words, direct = it) }
        is Lookup.News -> news(l.words, 4)
        is Lookup.Fact -> coroutineScope {
            val words = WebAnswers.forWikipedia(l.words)
            val wiki = async { runCatching { WebAnswers.readWikipedia(get(WebAnswers.wikipedia(words)), max, l.words).take(if (l.recent) 1 else 2) }.getOrDefault(emptyList()) }
            val headlines = if (l.recent) runCatching { news(l.words, 3) }.getOrNull() else null
            var room = max * 3 / 2
            val pages = wiki.await().filter { (_, t) -> (room >= t.length || room == max * 3 / 2).also { room -= t.length } }
            if (pages.isEmpty()) headlines
            else Found(
                (pages.map { (title, t) -> "Wikipedia, $title: $t" } + listOfNotNull(headlines?.text)).joinToString("\n"),
                pages.map { "Wikipedia (${it.first})" } + (headlines?.from ?: emptyList()), if (headlines == null) words else l.words,
            )
        }
        Lookup.WhichPlace -> null
    }

    private suspend fun news(words: String, count: Int): Found? =
        WebAnswers.readNews(get(WebAnswers.news(words)), count).takeIf { it.isNotEmpty() }?.let { h -> Found("News headlines:\n" + h.joinToString("\n") { "- $it" }, listOf("Google News"), words) }

    private suspend fun get(url: String): String = runInterruptible(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 4000; c.readTimeout = 5000; c.useCaches = false
            c.setRequestProperty("User-Agent", "Thunai (https://github.com/bspblueprint/thunai)")
            if (c.responseCode != 200) throw java.io.IOException("${URL(url).host} answered ${c.responseCode}")
            c.inputStream.use { s -> val b = ByteArray(400_000); var n = 0; while (n < b.size) { val r = s.read(b, n, b.size - n); if (r < 0) break; n += r }; String(b, 0, n, Charsets.UTF_8) }
        } finally { c.disconnect() }
    }
}
