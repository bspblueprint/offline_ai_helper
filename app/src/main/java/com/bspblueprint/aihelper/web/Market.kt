package com.bspblueprint.aihelper.web

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Something with a price that can be looked up by its [symbol] at Yahoo Finance. */
enum class Instrument(val symbol: String, val label: String) {
    Nifty("^NSEI", "NIFTY 50"), BankNifty("^NSEBANK", "NIFTY Bank"), Sensex("^BSESN", "SENSEX"),
    Gold("GC=F", "Gold"), Silver("SI=F", "Silver"), Crude("BZ=F", "Brent crude oil"), Bitcoin("BTC-INR", "Bitcoin"), Ethereum("ETH-INR", "Ethereum"),
}

/** Understands questions about market prices, so that the number comes from a source and never from the model. */
object MarketQuestion {
    private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    private val price = r("\\b(?:price|prices|rate|rates|value|worth|cost|quote|trading|level|how much|closing|closed?|today|today's|now|current|currently|live|latest|up|down|doing)\\b")
    private val things = listOf(
        r("\\b(?:nifty bank|bank ?nifty)\\b") to Instrument.BankNifty, r("(?<!bank )\\bnifty\\b(?! bank)") to Instrument.Nifty, r("\\bsensex\\b") to Instrument.Sensex,
        r("\\bgold\\b") to Instrument.Gold, r("\\bsilver\\b") to Instrument.Silver, r("\\b(?:crude|brent)(?: oil)?\\b|\\boil price\\b") to Instrument.Crude,
        r("\\b(?:bitcoin|btc)\\b") to Instrument.Bitcoin, r("\\b(?:ethereum|eth)\\b") to Instrument.Ethereum,
    )
    private val indices = setOf(Instrument.Nifty, Instrument.BankNifty, Instrument.Sensex)
    private val wholeMarket = r("\\b(?:stock|share|indian) markets?\\b|\\bmarkets? (?:today|now|status|update|info|information|summary|price|prices|closing)\\b|\\bhow (?:is|was) the market\\b|^markets?$")
    private val noSource = r("\\b(petrol|diesel|lpg|gas cylinder|vegetable|tomato|onion)s?\\b")
    private val metal = r("\\b(gold|silver)\\b")
    /** All that may stand around a weight of gold: "how much is 1 gram of gold in rupees", "and for 8 grams". "Melt 1 gram of gold" has another word. */
    private val aroundWeight = ("how much is does cost for of a an the one per what what's whats about and or also then please tell me show give today today's now current currently latest live price prices rate rates value worth " +
        "in india rupees rs inr carat karat ct k pure hallmark jewellery jewelry ornament ornaments buy will be are if i want to know with including gst without gold silver same ok okay only it's its").split(' ').toSet()
    private val withGst = r("\\b(?:with|including|incl|plus|after) (?:3 ?% )?(?:gst|tax)\\b")

    private fun onlyWeights(q: String): Boolean = Weight.without(GoldRate.withoutCarat(GoldRate.withoutCity(q))).lowercase().split(Regex("[^\\p{L}\\p{N}']+")).all { it.isEmpty() || it in aroundWeight }
    private fun metals(of: List<Instrument>, q: String, grams: List<Double>) = Lookup.Prices(of, grams, GoldRate.carat(q).takeIf { Instrument.Gold in of }, GoldRate.city(q), withGst.containsMatchIn(q))
    private val metalOf = setOf(Instrument.Gold, Instrument.Silver)

    /** "And for 8 grams?", "24 carat?" or "In Madurai?" after a price of [before]. */
    fun followUp(question: String, before: Lookup.Prices?): Lookup.Prices? {
        val q = GoldRate.digits(question.trim())
        if (before == null || q.length > 90 || metal.containsMatchIn(q) || r("^what(?: is|'s) an? \\p{L}+\\W*$").matches(q) || !onlyWeights(q)) return null
        val grams = Weight.all(q); val new = metals(before.of, q, grams)
        if (grams.isEmpty() && new.carat == null && new.city == null && !new.gst) return null
        return new.copy(grams = grams.ifEmpty { before.grams }, carat = new.carat ?: before.carat, city = new.city ?: before.city, gst = new.gst || before.gst)
    }

    /** The question for gold or silver that the last of the [earlier] ones was, also when that was a follow-up itself. */
    fun metalBefore(earlier: List<String>): Lookup.Prices? = earlier.takeLast(8).fold(null as Lookup.Prices?) { before, q ->
        (of(q) as? Lookup.Prices)?.let { l -> l.of.lastOrNull { it in metalOf }?.let { l.copy(of = listOf(it)) } } ?: before?.let { followUp(q, it) }
    }

    fun of(question: String): Lookup? {
        StockQuestion.fund(question)?.let { return it }
        StockQuestion.headlines(question)?.let { return it }
        val q = GoldRate.digits(question.trim().trimEnd('?', '.', '!', ' '))
        StockQuestion.of(question)?.let { return it }
        if (q.length > 90) return null
        // "1 gram of gold" asks for its price, without saying so
        val grams = if (metal.containsMatchIn(q)) Weight.all(q) else emptyList()
        if ((grams.isNotEmpty() || metal.containsMatchIn(q) && GoldRate.carat(q) != null) && onlyWeights(q)) return metals(things.filter { (p, i) -> i in metalOf && p.containsMatchIn(q) }.map { it.second }, q, grams)
        val asksPrice = price.containsMatchIn(q); val short = q.split(' ').size <= 4
        val asked = things.filter { it.first.containsMatchIn(q) }.map { it.second }.filter { asksPrice || (it in indices && short) }
        if (asked.isNotEmpty()) return if (asked.any { it in metalOf }) metals(asked, q, grams) else Lookup.Prices(asked)
        if (asksPrice) noSource.find(q)?.let { return Lookup.NoSource(it.value.lowercase()) }
        if (wholeMarket.containsMatchIn(q) && (asksPrice || short || r("how (?:is|was)|info|status|summary").containsMatchIn(q))) return Lookup.Prices(listOf(Instrument.Nifty, Instrument.Sensex))
        return null
    }
}

/** Reads Yahoo Finance's answers and puts them in words, always with the time of the price. */
object MarketAnswers {
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
    fun quote(symbol: String) = "https://query1.finance.yahoo.com/v8/finance/chart/${enc(symbol)}?range=1d&interval=1d"
    fun search(name: String) = "https://query1.finance.yahoo.com/v1/finance/search?q=${enc(name)}&quotesCount=8&newsCount=0"

    /** [time] is when the price was taken, in milliseconds. */
    data class Quote(val name: String, val price: Double, val before: Double?, val currency: String, val time: Long)

    fun readQuote(json: String): Quote {
        val m = JSONObject(json).getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta")
        val before = listOf("chartPreviousClose", "previousClose").firstNotNullOfOrNull { k -> m.optDouble(k).takeIf { !it.isNaN() && it > 0 } }
        return Quote(m.optString("longName").ifEmpty { m.optString("shortName") }.ifEmpty { m.getString("symbol") }, m.getDouble("regularMarketPrice"), before, m.optString("currency"), m.getLong("regularMarketTime") * 1000)
    }

    /** The share that fits best, and its company's name: listed in India first, then anywhere. */
    fun readSearch(json: String): Pair<String, String>? {
        val l = JSONObject(json).optJSONArray("quotes") ?: return null
        val all = (0 until l.length()).map { l.getJSONObject(it) }.filter { it.optString("quoteType") == "EQUITY" && it.optString("symbol").isNotEmpty() }.map { it.getString("symbol") to it.optString("longname").ifEmpty { it.optString("shortname") }.ifEmpty { it.getString("symbol") } }
        return all.firstOrNull { it.first.endsWith(".NS") } ?: all.firstOrNull { it.first.endsWith(".BO") } ?: all.firstOrNull()
    }

    fun taken(time: Long, zone: TimeZone, clock24: Boolean): String =
        SimpleDateFormat(if (clock24) "HH:mm, d MMMM" else "h:mm a, d MMMM", Locale.ENGLISH).apply { timeZone = zone }.format(Date(time)).replace("am", "AM").replace("pm", "PM")

    internal fun change(q: Quote): String {
        val p = q.before?.let { (q.price - it) / it * 100 } ?: return ""
        return if (kotlin.math.abs(p) < 0.005) ", unchanged from the last close" else String.format(Locale.ENGLISH, ", %s %.2f%% from the last close", if (p > 0) "up" else "down", kotlin.math.abs(p))
    }

    internal fun sign(currency: String) = when (currency) { "INR" -> "₹"; "USD" -> "$"; "EUR" -> "€"; "GBP" -> "£"; "" -> ""; else -> "$currency " }

    /** 1234567.8 as 12,34,567.80 for rupees, as 1,234,567.80 for the rest. */
    fun number(v: Double, indian: Boolean, digits: Int = 2): String {
        val plain = String.format(Locale.ENGLISH, "%.${digits}f", v)
        if (!indian) return String.format(Locale.ENGLISH, "%,.${digits}f", v)
        val whole = plain.substringBefore('.'); val rest = if (digits > 0) "." + plain.substringAfter('.') else ""
        if (whole.length <= 3) return whole + rest
        return whole.dropLast(3).reversed().chunked(2).joinToString(",").reversed() + "," + whole.takeLast(3) + rest
    }

    fun index(i: Instrument, q: Quote, zone: TimeZone, clock24: Boolean) = "${i.label} is at ${number(q.price, true)}${change(q)}. Taken at ${taken(q.time, zone, clock24)}."

    fun share(q: Quote, zone: TimeZone, clock24: Boolean) = "${q.name} is at ${sign(q.currency)}${number(q.price, q.currency == "INR")}${change(q)}. Taken at ${taken(q.time, zone, clock24)}."

    fun plain(i: Instrument, q: Quote, zone: TimeZone, clock24: Boolean) =
        "${i.label} is at ${sign(q.currency)}${number(q.price, q.currency == "INR")}${if (i == Instrument.Crude) " a barrel" else ""}${change(q)}. Taken at ${taken(q.time, zone, clock24)}."

    /** Metal is traded in dollars an ounce (31.1035 g). [grams] are the weights that were asked for; without any, gold is given for 10 g and silver for a kilo, as they are quoted in India. This is only for when [GoldRate] can't be reached. */
    fun metal(i: Instrument, q: Quote, rupees: Quote, zone: TimeZone, clock24: Boolean, grams: List<Double> = emptyList(), carat: Int? = null): String {
        val gold = i == Instrument.Gold
        val prices = grams.ifEmpty { listOf(if (gold) 10.0 else 1000.0) }.map { g ->
            val inr = q.price * rupees.price / 31.1035 * g * (if (gold) (carat ?: 24) / 24.0 else 1.0)
            "₹${number(inr, true, if (inr < 1000) 2 else 0)} for ${Weight.name(g, gold)}"
        }
        return "${i.label} is about ${if (prices.size == 1) prices[0] else prices.dropLast(1).joinToString(", ") + " and " + prices.last()}${if (gold) " (${carat ?: 24} carat)" else ""}${change(q)}. I couldn't get the jewellers' rate just now. This is the international price ($${number(q.price, false)} an ounce) in rupees; shops in India charge more, for duty and GST. " +
            "Taken at ${taken(q.time, zone, clock24)}."
    }
}
