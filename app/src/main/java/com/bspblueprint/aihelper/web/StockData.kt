package com.bspblueprint.aihelper.web

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/** Closing prices over time, oldest first. [days] are counted from 1 January 1970. */
class Prices(val days: IntArray, val close: DoubleArray) {
    val size get() = days.size
    /** The last [n] days of it. */
    fun last(n: Int): Prices { if (size == 0) return this; val from = days.last() - n; val i = days.indexOfFirst { it >= from }; return Prices(days.copyOfRange(i, size), close.copyOfRange(i, size)) }
    fun toJson() = JSONObject().put("d", JSONArray(days.toList())).put("c", JSONArray(close.map { (it * 100).roundToInt() / 100.0 }))
    companion object {
        val NONE = Prices(IntArray(0), DoubleArray(0))
        fun fromJson(o: JSONObject?): Prices { val d = o?.optJSONArray("d") ?: return NONE; val c = o.getJSONArray("c"); return Prices(IntArray(d.length()) { d.getInt(it) }, DoubleArray(d.length()) { c.getDouble(it) }) }
    }
}

/** What the chat shows under an answer about a company. Everything in it is ready to be shown. */
class StockCard(
    val name: String, val symbol: String, val price: String, /** Such as "▼ 2.44%". */ val change: String, val up: Boolean?, val time: String,
    val facts: List<Pair<String, String>>, val checks: List<Pair<Boolean, String>>, val growth: List<Pair<String, String>>, val years: List<Pair<String, String>>, val owners: List<Pair<String, String>>,
    val daily: Prices, val weekly: Prices, val from: String,
) {
    fun toJson(): JSONObject {
        fun pairs(l: List<Pair<String, String>>) = JSONArray().apply { l.forEach { put(JSONArray(listOf(it.first, it.second))) } }
        return JSONObject().put("name", name).put("symbol", symbol).put("price", price).put("change", change).put("up", up).put("time", time).put("facts", pairs(facts)).put("checks", pairs(checks.map { (ok, t) -> (if (ok) "+" else "-") to t }))
            .put("growth", pairs(growth)).put("years", pairs(years)).put("owners", pairs(owners)).put("daily", daily.toJson()).put("weekly", weekly.toJson()).put("from", from)
    }
    companion object {
        fun fromJson(o: JSONObject): StockCard {
            fun pairs(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } } }.orEmpty()
            return StockCard(o.getString("name"), o.optString("symbol"), o.optString("price"), o.optString("change"), if (o.has("up") && !o.isNull("up")) o.getBoolean("up") else null, o.optString("time"),
                pairs("facts"), pairs("checks").map { (it.first == "+") to it.second }, pairs("growth"), pairs("years"), pairs("owners"), Prices.fromJson(o.optJSONObject("daily")), Prices.fromJson(o.optJSONObject("weekly")), o.optString("from"))
        }
    }
}

/** A company's numbers, read from its page at Screener.in. Money is in crore rupees, percentages as they are said. Whatever the page doesn't have is null. */
class Fundamentals(
    val name: String, val price: Double?, val change: Double?, /** As the page has it: "24 Dec - close price". */ val time: String?,
    val cap: Double?, val high: Double?, val low: Double?, val pe: Double?, val book: Double?, val pb: Double?, val dividend: Double?, val roce: Double?, val roe: Double?,
    /** By year, "Mar 2026", oldest first. */ val sales: Map<String, Double>, val profit: Map<String, Double>, val eps: Map<String, Double>, val epsNow: Double?,
    val sales5: Double?, val sales3: Double?, val profit5: Double?, val profit3: Double?, val roe5: Double?, val price1: Double?, val price5: Double?,
    val debt: Double?, val debtToEquity: Double?, /** How many times the profit covers the interest. */ val cover: Double?,
    val owners: Map<String, Double>, /** In points, over a year. */ val promoterChange: Double?, val pledged: Double?,
    /** A bank or lender: its debts are its business. */ val lender: Boolean,
) {
    /**
     * A one-time gain or loss is in the year's profit, as when a company splits in two. The P/E ratio leaves it out and the profit per share doesn't, so the two no longer
     * fit together, and the return on equity says little.
     */
    val oneOff get() = pe != null && price != null && epsNow != null && (epsNow <= 0 || abs(price / epsNow / pe - 1) > 0.3)

    /** The page of a company that no longer has a group can end years ago, and its ratios with it. [today] is counted from 1 January 1970. */
    fun old(today: Int) = sales.keys.lastOrNull()?.let(StockReader::yearEnd)?.let { today - it > 550 } == true
}

object StockReader {
    fun screener(symbol: String, groupFigures: Boolean) = "https://www.screener.in/company/${java.net.URLEncoder.encode(symbol, "UTF-8")}/" + if (groupFigures) "consolidated/" else ""
    fun history(yahoo: String, weekly: Boolean) = "https://query1.finance.yahoo.com/v8/finance/chart/${java.net.URLEncoder.encode(yahoo, "UTF-8")}?range=${if (weekly) "5y&interval=1wk" else "1y&interval=1d"}"

    /** Null when the page isn't one of a company. */
    fun fundamentals(html: String): Fundamentals? {
        val top = Page.part(html, "top-ratios", "</ul>") ?: return null
        val ratios = Regex("<li\\b[^>]*>([\\s\\S]*?)</li>").findAll(top).map { Page.text(it.groupValues[1]) }.toList()
        fun ratio(vararg names: String): List<Double> = names.firstNotNullOfOrNull { n -> ratios.firstOrNull { it.startsWith(n, true) }?.drop(n.length) }?.let(Page::numbers).orEmpty()
        fun one(vararg names: String) = ratio(*names).firstOrNull()
        val price = one("Current Price") ?: return null

        val h1 = Regex("<h1\\b[^>]*>([\\s\\S]*?)</h1>").find(html)
        val head = Page.text(html.substring(h1?.range?.last?.plus(1) ?: 0, html.indexOf("top-ratios")).take(60_000))
        val shown = Regex("₹\\s*[0-9,.]+\\s+(-?[0-9.]+)%\\s+(\\d{1,2} \\p{L}{3,4}(?: \\d{4})?(?:,? \\d{1,2}:\\d{2} ?[ap]\\.?m\\.?)?(?: - close price)?)").find(head)

        val pl = Page.part(html, "profit-loss", "</section>")?.let(Page::rows).orEmpty()
        val bs = Page.part(html, "balance-sheet", "</section>")?.let(Page::rows).orEmpty()
        val sh = Page.part(html, "shareholding", "</section>")?.let(Page::rows).orEmpty()
        fun label(s: String) = s.trimEnd('+', ' ')
        /** A row's numbers under their headings. An empty cell has none. */
        fun row(t: List<List<String>>, vararg names: String): Map<String, Double> {
            val headings = t.firstOrNull()?.drop(1) ?: return emptyMap()
            val cells = t.firstOrNull { r -> names.any { label(r[0]).equals(it, true) } }?.drop(1) ?: return emptyMap()
            return headings.zip(cells).mapNotNull { (h, c) -> Page.numbers(c).firstOrNull()?.let { h to it } }.toMap(LinkedHashMap())
        }
        fun yearly(t: List<List<String>>, vararg names: String) = row(t, *names).filterKeys { Regex("\\p{L}{3} \\d{4}").matches(it) }
        fun last(m: Map<String, Double>) = m.values.lastOrNull()

        // small tables such as "Compounded Sales Growth: 10 Years 7%, 5 Years 10%"
        val growth = Regex("<table\\b[^>]*ranges-table[^>]*>([\\s\\S]*?)</table>").findAll(html).map { Page.rows(it.groupValues[1]) }.filter { it.isNotEmpty() }.associate { t -> t[0][0] to t.drop(1).filter { it.size > 1 }.associate { it[0].trimEnd(':', ' ') to Page.numbers(it[1]).firstOrNull() } }
        fun grown(title: String, years: String) = growth.entries.firstOrNull { it.key.startsWith(title, true) }?.value?.get(years)

        val sales = yearly(pl, "Sales", "Revenue"); val profit = yearly(pl, "Net Profit"); val eps = yearly(pl, "EPS in Rs")
        val interest = yearly(pl, "Interest"); val before = yearly(pl, "Profit before tax")
        val debt = last(row(bs, "Borrowings", "Borrowing")); val equity = listOf(row(bs, "Equity Capital"), row(bs, "Reserves")).mapNotNull(::last).takeIf { it.size == 2 }?.sum()
        val lender = pl.any { label(it[0]).startsWith("Financing", true) }
        // quarterly numbers come first, and one year is four quarters
        val firstOwners = sh.drop(1).indexOfFirst { it.isNotEmpty() && it[0].isEmpty() }.let { if (it < 0) sh else sh.take(it + 1) }
        val owners = listOf("Promoters", "FIIs", "DIIs", "Government", "Public").mapNotNull { n -> last(row(firstOwners, n))?.let { n to it } }.toMap(LinkedHashMap())
        val promoters = row(firstOwners, "Promoters").values.toList()
        val book = one("Book Value")
        val year = interest.keys.lastOrNull { it in before }
        return Fundamentals(
            name = h1?.let { Page.text(it.groupValues[1]) }.orEmpty(), price = price, change = shown?.groupValues?.get(1)?.toDoubleOrNull(), time = shown?.groupValues?.get(2),
            cap = one("Market Cap"), high = ratio("High / Low").getOrNull(0), low = ratio("High / Low").getOrNull(1), pe = one("Stock P/E", "P/E"), book = book, pb = one("Price to Book value") ?: book?.takeIf { it > 0 }?.let { price / it },
            dividend = one("Dividend Yield"), roce = one("ROCE"), roe = one("ROE"), sales = sales, profit = profit, eps = eps, epsNow = row(pl, "EPS in Rs")["TTM"] ?: last(eps),
            sales5 = grown("Compounded Sales Growth", "5 Years"), sales3 = grown("Compounded Sales Growth", "3 Years"), profit5 = grown("Compounded Profit Growth", "5 Years"), profit3 = grown("Compounded Profit Growth", "3 Years"),
            roe5 = grown("Return on Equity", "5 Years"), price1 = grown("Stock Price CAGR", "1 Year") ?: one("CAGR 1Yr"), price5 = grown("Stock Price CAGR", "5 Years") ?: one("CAGR 5Yr"),
            debt = debt, debtToEquity = if (debt != null && equity != null && equity > 0) debt / equity else null,
            cover = year?.let { y -> interest.getValue(y).takeIf { it > 0 }?.let { i -> (before.getValue(y) + i) / i } },
            owners = owners, promoterChange = if (promoters.size >= 5) promoters.last() - promoters[promoters.size - 5] else null,
            pledged = Regex("pledged[^%<]{0,40}?([0-9]+(?:\\.[0-9]+)?)\\s*%", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.toDoubleOrNull(), lender = lender,
        )
    }

    /** What Yahoo's chart holds: the price now, the last close before that, and the closing prices. */
    class History(val quote: MarketAnswers.Quote, val prices: Prices)

    fun readHistory(json: String): History {
        val r = JSONObject(json).getJSONObject("chart").getJSONArray("result").getJSONObject(0); val m = r.getJSONObject("meta")
        val shift = m.optLong("gmtoffset", 19800)
        fun day(t: Long) = Math.floorDiv(t + shift, 86400L).toInt()
        val times = r.optJSONArray("timestamp"); val closes = r.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)?.optJSONArray("close")
        val points = if (times == null || closes == null) emptyList() else (0 until minOf(times.length(), closes.length())).mapNotNull { i -> closes.optDouble(i).takeIf { !it.isNaN() && it > 0 }?.let { day(times.getLong(i)) to it } }
        val time = m.getLong("regularMarketTime"); val price = m.getDouble("regularMarketPrice")
        // for a year of prices, "chartPreviousClose" is the close of a year ago
        val before = points.lastOrNull { it.first < day(time) }?.second
        val all = points.filter { it.first < day(time) } + (day(time) to price)
        return History(MarketAnswers.Quote(m.optString("longName").ifEmpty { m.optString("shortName") }.ifEmpty { m.getString("symbol") }, price, before, m.optString("currency"), time * 1000), Prices(all.map { it.first }.toIntArray(), all.map { it.second }.toDoubleArray()))
    }

    /**
     * What the P/E ratio was in the middle over the last five years: each week's price by the profit per share of the last full year at that time. An estimate,
     * and null with less than three years of profits.
     */
    fun usualPe(weekly: Prices, eps: Map<String, Double>): Double? {
        val years = eps.mapNotNull { (y, e) -> yearEnd(y)?.let { it to e } }.sortedBy { it.first }
        if (weekly.size < 100 || years.size < 3) return null
        // a year's result is out about two months after its end
        val all = weekly.days.indices.mapNotNull { i -> years.lastOrNull { it.first + 60 <= weekly.days[i] }?.second?.takeIf { it > 0 }?.let { weekly.close[i] / it } }.sorted()
        return if (all.size < weekly.size / 2) null else all[all.size / 2]
    }
    private val months = "jan feb mar apr may jun jul aug sep oct nov dec".split(' ')
    fun yearEnd(y: String): Int? {
        val m = months.indexOf(y.take(3).lowercase()); val n = y.takeLast(4).toIntOrNull()
        if (m < 0 || n == null) return null
        return (Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(n, m, 28) }.timeInMillis / 86_400_000).toInt()
    }
}

/** Puts a company's numbers in words and on a card. The numbers and all that is worked out from them come from here, never from a model. */
object StockAnswers {
    /** Everything that was found about one company. Either source can be missing. */
    class Stock(val company: Company, val history: StockReader.History?, val weekly: Prices, val numbers: Fundamentals?) {
        val quote get() = history?.quote
        val name get() = company.name
        val currency get() = quote?.currency ?: "INR"
        val price get() = quote?.price ?: numbers?.price
        val usualPe by lazy { numbers?.takeIf { !company.index && !it.oneOff }?.let { StockReader.usualPe(weekly, it.eps) } }
    }

    private fun n(v: Double, digits: Int = 2) = MarketAnswers.number(v, true, digits)
    /** Three digits are enough: 19.7, 1.20, 2,340. */
    private fun short(v: Double) = n(v, if (abs(v) >= 100) 0 else if (abs(v) >= 10) 1 else 2)
    private fun pc(v: Double) = (if (abs(v) >= 10) String.format(Locale.ENGLISH, "%.1f", v).removeSuffix(".0") else String.format(Locale.ENGLISH, "%.2f", v).trimEnd('0').trimEnd('.')) + "%"
    private fun crore(v: Double) = if (v >= 100_000) "₹${String.format(Locale.ENGLISH, "%.2f", v / 100_000)} lakh crore" else if (v < 0) "-₹${n(-v, 0)} crore" else "₹${n(v, 0)} crore"
    private const val ONE_OFF = "A one-time gain or loss is in the profit"
    private fun rupees(v: Double, s: Stock) = if (s.company.index) n(v) else MarketAnswers.sign(s.currency) + n(v)

    /** The usual questions about a business, answered from its numbers with common rules of thumb. A question whose number is missing is left out. */
    fun checks(s: Stock): List<Pair<Boolean, String>> {
        val f = s.numbers ?: return emptyList(); if (s.company.index) return emptyList()
        val out = mutableListOf<Pair<Boolean, String>>()
        fun check(v: Double?, ok: (Double) -> Boolean, text: (Double, Boolean) -> String) { if (v != null) ok(v).let { out += it to text(v, it) } }
        if (f.oneOff) out += false to "$ONE_OFF, so the return on equity and the profit per share say little"
        if (!f.oneOff) check(f.roe, { it >= if (f.lender) 12.0 else 15.0 }) { v, _ -> "Return on equity is ${pc(v)} (good from ${if (f.lender) 12 else 15}%)" }
        if (!f.lender) check(f.roce, { it >= 15 }) { v, _ -> "Return on capital is ${pc(v)} (good from 15%)" }
        check(f.sales5 ?: f.sales3, { it >= 10 }) { v, _ -> "Sales grew ${pc(v)} a year over ${if (f.sales5 != null) 5 else 3} years (good from 10%)" }
        if (!f.oneOff) check(f.profit5 ?: f.profit3, { it >= 10 }) { v, _ -> "Profit grew ${pc(v)} a year over ${if (f.profit5 != null) 5 else 3} years (good from 10%)" }
        if (!f.lender) check(f.debtToEquity, { it <= 0.5 }) { v, _ -> if (v < 0.01) "Almost no debt" else "Debt is ${String.format(Locale.ENGLISH, "%.2f", v)} times the owners' money (good up to 0.5)" }
        if (!f.lender) check(f.cover?.takeIf { (f.debtToEquity ?: 0.0) >= 0.01 }, { it >= 3 }) { v, _ -> "Profit covers the interest ${if (v > 99) "more than 99" else short(v)} times (good from 3)" }
        val pe = f.pe; val usual = s.usualPe
        if (pe != null && usual != null) out += (pe <= usual) to "P/E is ${short(pe)}; about ${short(usual)} was usual over 5 years"
        check(f.pledged, { it < 5 }) { v, _ -> "The promoters have pledged ${pc(v)} of their shares" }
        check(f.promoterChange?.takeIf { abs(it) >= 1 }, { it > 0 }) { v, up -> "The promoters' share ${if (up) "rose" else "fell"} by ${pc(abs(v))} in a year" }
        return out
    }

    fun card(s: Stock, zone: TimeZone, clock24: Boolean): StockCard? {
        val f = s.numbers; val q = s.quote; val price = s.price ?: return null
        val change = q?.before?.let { (q.price - it) / it * 100 } ?: if (q == null) f?.change else null
        val facts = mutableListOf<Pair<String, String>>()
        fun fact(name: String, v: String?) { if (v != null) facts += name to v }
        val year = s.history?.prices?.takeIf { it.size > 200 }
        fact("P/E ratio", f?.pe?.let(::short)); fact("Usual P/E, 5 years", s.usualPe?.let { "about " + short(it) })
        fact("Market value", f?.cap?.let(::crore)); fact("P/B ratio", f?.pb?.let(::short))
        fact("Return on equity", f?.roe?.let(::pc)); fact("Return on capital", f?.roce?.let(::pc))
        fact("Profit per share", f?.epsNow?.let { (if (it < 0) "-₹" else "₹") + n(abs(it)) }); fact("Book value per share", f?.book?.let { "₹" + short(it) })
        fact("Dividend yield", f?.dividend?.let(::pc)); fact("Debt to equity", f?.takeIf { !it.lender }?.debtToEquity?.let { String.format(Locale.ENGLISH, "%.2f", it) })
        fact("52-week high", (f?.high ?: year?.close?.max())?.let { rupees(it, s).removeSuffix(".00") }); fact("52-week low", (f?.low ?: year?.close?.min())?.let { rupees(it, s).removeSuffix(".00") })
        val growth = listOf("Sales, 5 years" to f?.sales5, "Sales, 3 years" to f?.sales3, "Profit, 5 years" to f?.profit5, "Profit, 3 years" to f?.profit3, "Share price, 5 years" to f?.price5, "Share price, 1 year" to f?.price1).mapNotNull { (k, v) -> v?.let { k to pc(it) + if (k.endsWith("1 year")) "" else " a year" } }
        val years = f?.sales?.keys?.toList()?.takeLast(5).orEmpty().map { y -> y to listOf(f!!.sales[y], f.profit[y]).joinToString(" | ") { v -> v?.let { n(it, 0) } ?: "–" } }
        return StockCard(
            s.name, if (s.company.index) "" else s.company.symbol.removeSuffix(".BO"), rupees(price, s), change?.let { (if (it > 0) "▲ " else if (it < 0) "▼ " else "") + String.format(Locale.ENGLISH, "%.2f%%", abs(it)) }.orEmpty(), change?.takeIf { abs(it) >= 0.005 }?.let { it > 0 },
            q?.let { MarketAnswers.taken(it.time, zone, clock24) } ?: f?.time.orEmpty(), facts, checks(s), growth, years, f?.owners.orEmpty().map { (k, v) -> k to pc(v) },
            s.history?.prices ?: Prices.NONE, s.weekly, listOfNotNull(q?.let { "Price: Yahoo Finance" }, f?.let { "Numbers: Screener.in" }).joinToString(". "),
        )
    }

    private fun price(s: Stock, zone: TimeZone, clock24: Boolean): String? {
        val q = s.quote; val f = s.numbers
        if (q != null) return (if (s.company.index) "${s.name} is at ${n(q.price)}" else "${s.name} is at ${MarketAnswers.sign(q.currency)}${MarketAnswers.number(q.price, q.currency == "INR")}") + MarketAnswers.change(q) + ". Taken at ${MarketAnswers.taken(q.time, zone, clock24)}."
        return f?.price?.let { p -> "${s.name} is at ${if (s.company.index) "" else "₹"}${n(p, if (p % 1.0 == 0.0) 0 else 2)}" + (f.change?.let { ", ${if (it < 0) "down" else "up"} ${pc(abs(it))} from the last close" } ?: "") + (f.time?.let { ". Taken from Screener.in: ${it.replace(" - ", ", ")}." } ?: ".") }
    }

    private fun oneOff(f: Fundamentals?) = if (f?.oneOff == true) "$ONE_OFF, so this number says little." else null

    /** What was asked about [s], in words that can also be said aloud. A number that wasn't found is said to be missing. */
    fun say(s: Stock, asked: List<StockFact>, zone: TimeZone, clock24: Boolean): String {
        val f = s.numbers; val whose = if (s.name.endsWith("s")) "${s.name}'" else "${s.name}'s"
        val missing = mutableListOf<String>()
        fun <T> or(v: T?, name: String, say: (T) -> String): String? = if (v == null) { missing += name; null } else say(v)
        val out = asked.flatMap { a ->
            when (a) {
                StockFact.Price -> listOf(or(price(s, zone, clock24), "price") { it })
                StockFact.Pe -> listOf(or(f?.pe, "P/E ratio") { "$whose P/E ratio is ${short(it)}: the price is ${short(it)} times the profit of a year." }, s.usualPe?.let { "About ${short(it)} was usual over the last 5 years." })
                StockFact.Book -> listOf(or(f?.pb, "price to book ratio") { pb -> "$whose price is ${short(pb)} times its book value" + (f?.book?.let { " of ₹${short(it)} a share" } ?: "") + "." })
                StockFact.MarketCap -> listOf(or(f?.cap, "market value") { "$whose market value is ${crore(it)}." })
                StockFact.YearRange -> listOf(or(f?.high, "52-week high and low") { h -> "In the last 52 weeks, ${s.name} was between ${if (s.company.index) "" else "₹"}${short(f?.low ?: 0.0)} and ${if (s.company.index) "" else "₹"}${short(h)}." })
                StockFact.Dividend -> listOf(or(f?.dividend, "dividend yield") { if (it == 0.0) "${s.name} paid no dividend in the last year." else "$whose dividend yield is ${pc(it)}: that much of the price comes back as dividend in a year." })
                StockFact.Roe -> listOf(or(f?.roe, "return on equity") { r -> "$whose return on equity is ${pc(r)}" + (f?.roe5?.let { ", and ${pc(it)} over 5 years" } ?: "") + "." }, oneOff(f))
                StockFact.Roce -> listOf(or(f?.roce, "return on capital") { "$whose return on capital employed is ${pc(it)}." })
                StockFact.Eps -> listOf(or(f?.epsNow, "earnings per share") { "${s.name} earned ${if (it < 0) "-₹" else "₹"}${n(abs(it))} a share in the last 12 months." }, oneOff(f))
                StockFact.Debt -> listOf(or(f?.debt, "debt") { d -> "${s.name} has ${if (f!!.lender) "borrowed" else "debts of"} ${crore(d)}" + (f.debtToEquity?.takeIf { !f.lender }?.let { ", ${String.format(Locale.ENGLISH, "%.2f", it)} times the owners' money" } ?: "") + "." })
                StockFact.Sales -> listOf(or(f?.sales?.entries?.lastOrNull(), "sales") { (y, v) -> "$whose sales in the year to $y were ${crore(v)}" + ((f?.sales5 ?: f?.sales3)?.let { ". They grew ${pc(it)} a year over ${if (f?.sales5 != null) 5 else 3} years" } ?: "") + "." })
                StockFact.Profit -> listOf(or(f?.profit?.entries?.lastOrNull(), "profit") { (y, v) -> "$whose net profit in the year to $y was ${crore(v)}" + ((f?.profit5 ?: f?.profit3)?.let { ". It grew ${pc(it)} a year over ${if (f?.profit5 != null) 5 else 3} years" } ?: "") + "." })
                StockFact.Owners -> listOf(or(f?.owners?.takeIf { it.isNotEmpty() }, "shareholding") { o -> "$whose shares are held by: " + o.entries.joinToString(", ") { (k, v) -> "${if (k == "FIIs") "foreign funds" else if (k == "DIIs") "Indian funds" else k.lowercase()} ${pc(v)}" } + "." })
                StockFact.Returns -> listOf(or(f?.price1 ?: f?.price5, "returns") { "$whose share price ${listOfNotNull(f?.price1?.let { v -> "${if (v < 0) "fell" else "rose"} ${pc(abs(v))} in a year" }, f?.price5?.let { v -> "${if (v < 0) "fell" else "rose"} ${pc(abs(v))} a year over 5 years" }).joinToString(", and ")}." })
                StockFact.Chart -> listOf(price(s, zone, clock24), if ((s.history?.prices?.size ?: 0) > 2) "The chart is on the screen." else { missing += "chart"; null })
                StockFact.Everything, StockFact.Advice -> summary(s, a == StockFact.Advice, zone, clock24, missing)
            }
        }.filterNotNull().distinct().toMutableList()
        if (missing.isNotEmpty()) out += "I couldn't get $whose ${missing.distinct().let { if (it.size == 1) it[0] else it.dropLast(1).joinToString(", ") + " and " + it.last() }} just now, so I won't guess."
        // someone who asks for one number also wants to know the price it belongs to
        if (asked.none { it == StockFact.Price || it == StockFact.Chart || it == StockFact.Everything || it == StockFact.Advice }) price(s, zone, clock24)?.let { out += it }
        return out.joinToString(" ")
    }

    private fun summary(s: Stock, advice: Boolean, zone: TimeZone, clock24: Boolean, missing: MutableList<String>): List<String?> {
        val f = s.numbers; val c = checks(s)
        if (f == null) missing += "fundamentals"
        val main = f?.let { listOfNotNull(it.pe?.let { v -> "P/E ratio ${short(v)}" }, it.cap?.let { v -> "market value ${crore(v)}" }, it.roe?.takeIf { _ -> !it.oneOff }?.let { v -> "return on equity ${pc(v)}" }, it.dividend?.let { v -> "dividend yield ${pc(v)}" }) }.orEmpty()
        return listOf(
            if (advice) "Whether to buy or sell is your decision; I can only show the numbers." else null,
            price(s, zone, clock24),
            if (main.isEmpty()) null else main.joinToString(", ").replaceFirstChar { it.uppercase() } + ".",
            if (c.size < 3) null else "${c.count { it.first }} of ${c.size} common checks look good." + (c.filter { !it.first }.takeIf { it.isNotEmpty() }?.let { l -> " To watch: " + l.take(2).joinToString("; ") { it.second.substringBefore(" (").replaceFirstChar { ch -> if (it.second.startsWith("P/E")) ch else ch.lowercaseChar() } } + "." } ?: ""),
            if (f != null) "The chart and the details are on the screen." else null,
        )
    }

    // ---- mutual funds ----
    fun fundSearch(name: String) = "https://api.mfapi.in/mf/search?q=${java.net.URLEncoder.encode(name, "UTF-8")}"
    fun fundLatest(code: Int) = "https://api.mfapi.in/mf/$code/latest"

    /** The schemes that fit [name], best first. Without another wish, the growth plan bought directly is meant. */
    fun readFunds(json: String, name: String): List<Int> {
        val a = JSONArray(json); val words = name.lowercase().split(' ').filter { it.length > 1 }
        return (0 until a.length()).map { a.getJSONObject(it) }.map { it.getInt("schemeCode") to it.getString("schemeName").lowercase() }.filter { (_, n) -> words.all { it in n } }
            .sortedBy { (_, n) -> (if ("direct" in n == ("regular" !in words)) 0 else 1000) + (if ("growth" in n) 0 else 500) + (if (Regex("idcw|dividend|bonus|segregated|payout").containsMatchIn(n) && words.none { it in "idcw dividend" }) 2000 else 0) + n.length }.map { it.first }
    }

    /** The answer, and the day of the value, "2026-12-24". */
    fun readFund(json: String): Pair<String, String>? {
        val o = JSONObject(json); val d = o.optJSONArray("data")?.optJSONObject(0) ?: return null
        val nav = d.optString("nav").toDoubleOrNull() ?: return null; val (day, month, year) = d.getString("date").split('-').also { if (it.size != 3) return null }
        val date = java.text.SimpleDateFormat("d MMMM yyyy", Locale.ENGLISH).format(java.text.SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).parse("$day-$month-$year")!!)
        return "The NAV of ${o.getJSONObject("meta").getString("scheme_name")} is ₹${n(nav, 4).trimEnd('0').let { if (it.substringAfter('.').length < 2) n(nav) else it }}. It is the value of $date." to "$year-$month-$day"
    }
}

