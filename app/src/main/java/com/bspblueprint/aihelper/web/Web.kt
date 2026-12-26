package com.bspblueprint.aihelper.web

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.util.TimeZone

/**
 * Small lookups for questions a small model can't know. Only the words in [Lookup.words] are sent: no chat, notes, name, place or
 * identifier of the phone. As with any website, the service sees the phone's internet address.
 */
object Web {
    /** Null when nothing was found in time. [brief] gives the model less to read, for a live chat. */
    suspend fun find(l: Lookup, brief: Boolean = false, zone: TimeZone = TimeZone.getDefault(), clock24: Boolean = false): Found? = withTimeoutOrNull(if (l is Lookup.Share) 12_000 else 9000) {
        try { look(l, if (brief) 450 else 700, zone, clock24) } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("AiHelper", "web lookup", e); null }
    }

    private suspend fun look(l: Lookup, max: Int, zone: TimeZone, clock24: Boolean): Found? = when (l) {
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
        is Lookup.Prices -> coroutineScope {
            val (metals, others) = l.of.partition { it == Instrument.Gold || it == Instrument.Silver }
            val quotes = others.take(4).map { i -> i to async { price(i.symbol) } }
            val inShops = if (metals.isEmpty()) null else async { metals(l.copy(of = metals), zone, clock24) }
            val said = quotes.map { (i, q) -> if (i == Instrument.Nifty || i == Instrument.BankNifty || i == Instrument.Sensex) MarketAnswers.index(i, q.await(), zone, clock24) else MarketAnswers.plain(i, q.await(), zone, clock24) }
            val gold = inShops?.await()
            val text = (said + listOfNotNull(gold?.text)).joinToString("\n")
            Found(text, (gold?.from ?: emptyList()) + if (quotes.isEmpty()) emptyList() else listOf("Yahoo Finance"), l.words, direct = text)
        }
        is Lookup.Share -> shares(l, zone, clock24)
        is Lookup.Fund -> fund(l)
        is Lookup.MoneyNews -> WebAnswers.readNews(get(WebAnswers.news(l.words)), 4).takeIf { it.isNotEmpty() }?.let { h ->
            val t = "I have no source that gives ${l.about} as a number, so I won't guess. The newest headlines:\n" + h.joinToString("\n") { "- $it" }
            Found(t, listOf("Google News"), l.words, direct = t)
        }
        is Lookup.NoSource, Lookup.WhichPlace -> null
    }

    private suspend fun price(symbol: String) = MarketAnswers.readQuote(get(MarketAnswers.quote(symbol)))

    /** Null when [what] fails or takes too long, so that the rest of an answer can still be given. */
    private suspend fun <T> soon(ms: Long, what: suspend () -> T?): T? = withTimeoutOrNull(ms) { try { what() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("AiHelper", "web lookup", e); null } }

    /** Gold and silver: the city's jewellers first, then the rate for all of India, and the world price only when neither answers. */
    private suspend fun metals(l: Lookup.Prices, zone: TimeZone, clock24: Boolean): Found {
        val city = l.city ?: GoldRate.HOME
        val rate = soon(3500) { GoldRate.page(city)?.let { GoldRate.readCity(get(it), city) } } ?: soon(2500) { GoldRate.readIndia(get(GoldRate.ALL_INDIA)) }
        rate?.let { r -> GoldRate.say(r, l, l.city).takeIf { it.isNotEmpty() }?.let { return Found(it, listOf(if (r.board) "the jewellers' association of ${r.place}, by Bhavflow (bhavflow.com)" else "Bhavflow (bhavflow.com), CC BY 4.0"), l.words) } }
        return coroutineScope {
            val rupees = async { price("INR=X") }
            val said = l.of.map { i -> i to async { price(i.symbol) } }.map { (i, q) -> MarketAnswers.metal(i, q.await(), rupees.await(), zone, clock24, l.grams, l.carat) }
            Found(said.joinToString("\n"), listOf("Yahoo Finance"), l.words)
        }
    }

    /** The numbers of the companies that were asked about last. They change once a day, and "and its P/E ratio?" shouldn't fetch the page again. Gone when the app closes. */
    private val lately = object : LinkedHashMap<String, Pair<Long, Fundamentals>>() { override fun removeEldestEntry(e: Map.Entry<String, Pair<Long, Fundamentals>>) = size > 8 }

    private suspend fun fundamentals(c: Company): Fundamentals? {
        synchronized(lately) { lately[c.symbol] }?.let { (at, f) -> if (System.currentTimeMillis() - at < 10 * 60_000) return f }
        val today = Math.floorDiv(System.currentTimeMillis(), 86_400_000L).toInt()
        // the figures of the whole group; a company without one has only its own, and one that had a group once has only old ones there
        val group = if (c.index) null else soon(4500) { StockReader.fundamentals(get(StockReader.screener(c.symbol, true), 2_000_000)) }
        val alone = if (group == null || group.old(today) || group.pe == null && group.sales.isEmpty()) soon(3000) { StockReader.fundamentals(get(StockReader.screener(c.symbol, false), 2_000_000)) } else null
        // numbers of years ago are none: better to say that there are none
        val f = (alone ?: group)?.takeIf { !it.old(today) }
        if (f != null) synchronized(lately) { lately[c.symbol] = System.currentTimeMillis() to f }
        return f
    }

    private suspend fun stock(c: Company): StockAnswers.Stock = coroutineScope {
        val day = async { soon(6000) { StockReader.readHistory(get(StockReader.history(c.yahoo, false))) } }
        val week = async { soon(6000) { StockReader.readHistory(get(StockReader.history(c.yahoo, true))).prices } }
        val numbers = async { if (c.index || c.yahoo.endsWith(".NS") || c.yahoo.endsWith(".BO")) fundamentals(c) else null }
        StockAnswers.Stock(c, day.await(), week.await() ?: Prices.NONE, numbers.await())
    }

    /** The company called [name] on a stock exchange, Indian ones first. */
    private suspend fun company(name: String): Company? = soon(3000) { MarketAnswers.readSearch(get(MarketAnswers.search(name))) }?.let { (symbol, title) -> Company(symbol.removeSuffix(".NS").removeSuffix(".BO"), title, symbol) }

    private suspend fun shares(l: Lookup.Share, zone: TimeZone, clock24: Boolean): Found? = coroutineScope {
        val companies = (listOf(l.name) + l.others).flatMap { n -> Companies.of(n).ifEmpty { listOfNotNull(company(n)) } }.distinct().take(3)
        val stocks = companies.map { async { stock(it) } }.map { it.await() }.filter { it.price != null }
        if (stocks.isEmpty()) return@coroutineScope null
        val two = if (l.others.isEmpty() && stocks.size == 2) "${l.name.replaceFirstChar { it.uppercase() }} is now two companies on the stock exchange. " else ""
        val text = two + stocks.joinToString("\n") { StockAnswers.say(it, l.facts, zone, clock24) }
        Found(text, listOfNotNull("Yahoo Finance".takeIf { stocks.any { it.quote != null } }, "Screener.in".takeIf { stocks.any { it.numbers != null } }), l.words, direct = text, cards = stocks.mapNotNull { StockAnswers.card(it, zone, clock24) })
    }

    private suspend fun fund(l: Lookup.Fund): Found? = coroutineScope {
        val codes = StockAnswers.readFunds(get(StockAnswers.fundSearch(l.name)), l.name).take(3)
        // a scheme that was closed keeps its last value; the newest one is of a scheme that still runs
        val best = codes.map { c -> async { soon(3000) { StockAnswers.readFund(get(StockAnswers.fundLatest(c))) } } }.mapNotNull { it.await() }.let { all -> val newest = all.maxOfOrNull { it.second }; all.firstOrNull { it.second.take(7) == newest?.take(7) } }
        best?.let { (t, _) -> Found(t, listOf("MFapi.in, from AMFI's data"), l.name, direct = t) }
    }

    private suspend fun news(words: String, count: Int): Found? =
        WebAnswers.readNews(get(WebAnswers.news(words)), count).takeIf { it.isNotEmpty() }?.let { h -> Found("News headlines:\n" + h.joinToString("\n") { "- $it" }, listOf("Google News"), words) }

    /** A site that hangs keeps its own thread waiting, and not the answer. */
    private suspend fun get(url: String, most: Int = 400_000): String = suspendCancellableCoroutine { waiting -> Dispatchers.IO.asExecutor().execute { waiting.resumeWith(runCatching { read(url, most) }) } }

    private fun read(url: String, most: Int): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 4000; c.readTimeout = 5000; c.useCaches = false
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Thunai/1.0 (+https://github.com/bspblueprint/thunai)")
            if (c.responseCode != 200) throw java.io.IOException("${URL(url).host} answered ${c.responseCode}")
            return c.inputStream.use { s -> val b = ByteArray(most); var n = 0; while (n < b.size) { val r = s.read(b, n, b.size - n); if (r < 0) break; n += r }; String(b, 0, n, Charsets.UTF_8) }
        } finally { c.disconnect() }
    }
}
