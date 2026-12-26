package com.bspblueprint.aihelper.web

/** What can be asked about a company. */
enum class StockFact { Price, Everything, Chart, Pe, Book, MarketCap, YearRange, Dividend, Roe, Roce, Eps, Debt, Sales, Profit, Owners, Returns, Advice }

/** Understands questions about companies on the stock market: "ITC current price", "What is the P/E ratio of Infosys?", "Tata Motors fundamentals", and what is asked after that. */
object StockQuestion {
    private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    /** The first ones are looked for first, and what they found is taken out of the question: "price to earnings" isn't a question for the price. */
    private val facts = listOf(
        StockFact.Advice to r("\\b(?:should|can|shall) (?:i|we|one) (?:still )?(?:buy|sell|hold|invest in|invest)\\b|\\b(?:is|are)(?= .*\\b(?:good|worth|right|safe)\\b)|\\ba?\\s?(?:good|right|safe) (?:buy|stock|share|investment|time) ?(?:to (?:buy|invest(?: in)?|sell))?\\b|\\bworth (?:buying|investing)(?: in)?\\b|\\b(?:buy|sell) or (?:sell|hold|buy|not)\\b"),
        StockFact.Pe to r("\\bp ?/ ?e\\b(?: ratio| multiple| value)?|\\bp\\.? ?e\\.? (?:ratio|multiple|value)\\b|\\bpe\\b|\\bp ratio\\b|\\bprice[ -](?:to[ -])?earnings?\\b(?: ratio| multiple)?"),
        StockFact.Book to r("\\bp ?/ ?b\\b(?: ratio)?|\\bp ?b ratio\\b|\\bprice[ -]to[ -]book\\b(?: ratio| value)?|\\bbook value\\b"),
        StockFact.MarketCap to r("\\bmarket ?cap(?:itali[sz]ation)?\\b|\\bmarket value\\b|\\bm ?cap\\b"),
        StockFact.YearRange to r("\\b(?:52|fifty[ -]two)[ -]?weeks?(?: (?:high|low|range))?(?:(?: and | or | ?/ ?| )(?:high|low))?\\b|\\b(?:year(?:ly)?|annual) (?:high|low|range)(?:(?: and | or | ?/ ?)(?:high|low))?\\b"),
        StockFact.Dividend to r("\\bdividends?(?: yield)?\\b"),
        StockFact.Roce to r("\\broce\\b|\\breturns? on capital(?: employed)?\\b"),
        StockFact.Roe to r("\\broe\\b|\\breturns? on equity\\b"),
        StockFact.Eps to r("\\beps\\b|\\b(?:earnings?|profit) per share\\b"),
        StockFact.Debt to r("\\bdebt[ -](?:to[ -])?equity(?: ratio)?\\b|\\bdebts?\\b|\\bborrowings?\\b"),
        StockFact.Owners to r("\\b(?:promoters?|share|fiis?|diis?)[ -]?holdings?(?: pattern)?\\b|\\bpromoters?\\b|\\bwho owns\\b|\\bpledged?\\b"),
        StockFact.Sales to r("\\bsales\\b(?: growth)?|\\brevenues?\\b(?: growth)?|\\bturnover\\b"),
        StockFact.Profit to r("\\b(?:net )?profits?\\b(?: growth)?|\\bearnings\\b|\\bquarterly results?\\b|\\bresults?\\b"),
        StockFact.Chart to r("\\b(?:price )?(?:charts?|graphs?)\\b"),
        StockFact.Returns to r("\\breturns?\\b|\\bcagr\\b|\\bgrowth\\b|\\bperform(?:ance|ed|ing)?\\b"),
        StockFact.Everything to r("\\bfundamentals?\\b(?: (?:details?|analysis|information|info|data|numbers|ratios))?|\\bfinancials?\\b(?: (?:details?|analysis|information|info|data|numbers|ratios|position|status))?|\\banaly[sz]e\\b|\\banaly(?:sis|tics?|tical)\\b|\\bdetails?\\b|\\binformations?\\b|\\binfo\\b|\\boverview\\b|\\bsummary\\b|\\bratios\\b|\\bvaluation\\b|\\breport\\b"),
        StockFact.Price to r("\\b(?:price|prices|rate|rates|value|worth|cost|quote|trading|how much)\\b"),
    )
    /** These are about the stock market whatever else is said. The others are also about soap, phones and people. */
    private val sure = setOf(StockFact.Advice, StockFact.Pe, StockFact.Book, StockFact.MarketCap, StockFact.YearRange, StockFact.Dividend, StockFact.Roe, StockFact.Roce, StockFact.Eps)
    /** With these, a company that isn't in the list is looked for by its name. */
    private val sureAlone = setOf(StockFact.Pe, StockFact.Book, StockFact.MarketCap, StockFact.YearRange, StockFact.Roe, StockFact.Roce)

    private val stockWord = r("\\b(?:shares?|stocks?|equity|scrips?|nse|bse|share market|stock market)\\b")
    private val basic = r("\\bfundamentals?\\b|\\bfinancials?\\b")
    private val now = r("\\b(?:today|now|current|currently|latest|live|doing|closed?|closing)\\b")
    private val filler = ("a an the of for in on at to is are was were be what what's whats how how's which and or with also then so please can could would will you we me my i tell show give get check find say know want need see let us " +
        "current currently latest live today today's now right just exactly its it's it this that these those same company company's limited ltd india indian rupees rs inr details about like something give me ok okay hey hi thunai " +
        "do does did has have much many doing going up down high low trading traded market markets level number numbers figure figures ratio ratios screen display full complete all some any their them they there one real time present yesterday last closing closed close open").split(' ').toSet()
    private val pointing = "it its it's this that same company stock share they their".split(' ').toSet()
    /** Then the question is what a word means, or about companies in general. */
    private val general = r("\\b(?:what does|meaning|means?|definition|define|explain|formula|calculated?|calculation|difference|ideal|average|normal|companies|industry|sector|high or low|why is it called|how (?:do|to)|which (?:stock|share|company)|best|top)\\b")

    private class Read(val facts: List<StockFact>, val companies: List<Companies.Mention>, val stock: Boolean, /** What is left without the companies, the facts and small words. */ val rest: List<String>, /** The same, but only without the facts and stock words, in one piece. */ val name: String)

    private fun words(s: String) = s.lowercase().replace('’', '\'').split(Regex("[^\\p{L}\\p{N}'&]+")).map { it.trim('\'') }.filter { it.isNotEmpty() }

    private fun read(q: String): Read {
        val companies = Companies.inside(q)
        // a sign that no pattern takes marks the place of a company
        var s = q; companies.asReversed().forEach { s = s.replaceRange(it.at, "\u0001") }
        val stock = stockWord.containsMatchIn(s); val found = mutableListOf<StockFact>()
        for ((f, p) in facts) if (p.containsMatchIn(s)) { found += f; s = p.replace(s, " \u0002 ") }
        s = stockWord.replace(s, " \u0002 ")
        // "about the price": Everything is only meant when nothing else is
        if (found.size > 1) found -= StockFact.Everything.takeIf { !basic.containsMatchIn(q) } ?: StockFact.Price
        if (StockFact.Advice in found) found.retainAll { it == StockFact.Advice }
        val rest = words(s.replace("\u0001", " ").replace("\u0002", " ")).filter { it !in filler && it != "s" }
        val name = s.split('\u0002').map { part -> part.trim(' ', ',', '?', '.').split(' ').filter { it.isNotEmpty() }.dropWhile { it.lowercase() in filler }.dropLastWhile { it.lowercase() in filler }.joinToString(" ") }.filter { it.isNotEmpty() }
        return Read(found, companies, stock, rest, name.singleOrNull().orEmpty())
    }

    private fun share(m: List<Companies.Mention>, facts: List<StockFact>) = Lookup.Share(m[0].name, facts.ifEmpty { listOf(StockFact.Price) }, m.drop(1).map { it.name }.distinct().take(2))

    fun of(question: String): Lookup.Share? {
        val q = question.trim().trimEnd('?', '.', '!', ' ')
        if (q.length > 110) return null
        val x = read(q)
        val sureFact = x.facts.any { it in sure } || basic.containsMatchIn(q)
        if (x.companies.isNotEmpty()) {
            if (x.companies.all { m -> m.of.all { it.index } }) return if (x.rest.isEmpty() && x.facts.any { it != StockFact.Price && it != StockFact.Advice && it != StockFact.Everything } || basic.containsMatchIn(q)) share(x.companies, x.facts) else null
            // "Nifty and ITC" is two questions, answered for the company
            val m = x.companies.filter { c -> c.of.none { it.index } }
            return when {
                general.containsMatchIn(q) && !x.stock && x.rest.isNotEmpty() -> null
                sureFact || x.stock -> share(m, x.facts).takeIf { x.rest.size <= 3 }
                x.facts.isNotEmpty() || now.containsMatchIn(q) -> share(m, x.facts).takeIf { x.rest.isEmpty() }
                // only the name, in capitals: "ITC"
                else -> share(m, x.facts).takeIf { q == m[0].name && q.length <= 10 && q == q.uppercase() && q.any(Char::isLetter) }
            }
        }
        val named = x.name.trim('\'', '"', ' ').removeSuffix("'s").removeSuffix("’s")
        if (general.containsMatchIn(q) || named.length !in 2..40 || words(named).let { w -> w.isEmpty() || w.size > 5 || w.any { it in generalNames } }) return null
        if (x.facts.any { it in sureAlone } || x.stock && x.facts.isNotEmpty()) return Lookup.Share(named, x.facts)
        return null
    }
    private val generalNames = "nifty sensex gold silver market markets good bad best any each every my your our his her their it this that company companies portfolio holdings holding mutual fund funds option options future futures how why when where who if not".split(' ').toSet()

    /** The voice hears "ITC" as "I2C". A bus between chips has no share price. */
    private val bus = r("\\bi ?2 ?c\\b|\\bi t c\\b")
    private val ofAShare = r("\\b(?:shares?|stocks?|p ?/ ?e|p\\.? ?e ratio|pe|p ratio|market ?cap|dividends?|roe|roce|fundamentals?|price|nse|bse|company|promoters?)\\b")
    fun heard(question: String): String = if (!bus.containsMatchIn(question) || !ofAShare.containsMatchIn(question)) question else bus.replace(question, "ITC").let { q -> if (of(q) != null) q else question }

    /** "And its P/E ratio?", "Show the chart" or "What about TCS?" after a question about [before]. */
    fun followUp(question: String, before: Lookup.Share?): Lookup.Share? {
        val q = heard(question).trim().trimEnd('?', '.', '!', ' ')
        if (before == null || q.length > 90) return null
        val x = read(q)
        if (general.containsMatchIn(q) || x.rest.any { it !in pointing }) return null
        if (x.companies.isNotEmpty()) return if (x.companies.all { m -> m.of.none { it.index } } && (x.facts.isNotEmpty() || Regex("^(?:and|what about|how about|then|also|now)\\b", RegexOption.IGNORE_CASE).containsMatchIn(q) || words(q).size <= 3)) share(x.companies, x.facts.ifEmpty { before.facts }) else null
        return if (x.facts.isEmpty()) null else before.copy(facts = x.facts)
    }

    /** The share that the last of the [earlier] questions was about, also when that was a follow-up itself. */
    fun before(earlier: List<String>): Lookup.Share? = earlier.takeLast(8).fold(null as Lookup.Share?) { b, q -> (WebQuestion.of(q) as? Lookup.Share) ?: followUp(q, b) }

    // ---- other questions about money ----
    private val fund = r("\\bnav\\b|\\bnet asset value\\b|\\bmutual funds? (?:nav|price|value|rate)\\b")
    private val fundWords = r("\\b(?:nav|net asset value|mutual funds?|price|value|rate|today|today's|current|latest|now|what|is|the|of|for|tell|show|give|me|please|in|check)\\b|'s\\b")
    /** "NAV of Parag Parikh Flexi Cap". */
    fun fund(question: String): Lookup.Fund? {
        val q = question.trim().trimEnd('?', '.', '!', ' ')
        if (q.length > 110 || !fund.containsMatchIn(q)) return null
        val name = fundWords.replace(q, " ").replace(Regex("[^\\p{L}\\p{N}& ]+"), " ").replace(Regex("\\s+"), " ").trim()
        return Lookup.Fund(name).takeIf { name.length in 4..80 && !general.containsMatchIn(q) }
    }

    /** Numbers of the day that no free source gives as a number. A small model would make one up, so the newest headlines are shown instead. */
    private val headline = listOf(
        r("\\brepo rate\\b") to "the repo rate", r("\\b(?:home|car|personal|gold|education) loans? (?:interest )?rates?\\b") to "loan rates", r("\\b(?:fd|fixed deposit)s? (?:interest )?rates?\\b") to "deposit rates",
        r("\\binflation(?: rate)?\\b") to "inflation", r("\\bgdp(?: growth)?(?: rate)?\\b") to "GDP growth", r("\\b(?:fiis?|diis?|fpis?)\\b") to "what foreign and Indian funds bought and sold",
        r("\\bipos?\\b|\\bgmp\\b") to "IPOs", r("\\b(?:top |biggest )?(?:gainers?|losers?)\\b") to "the day's gainers and losers",
    )
    private val current = r("\\b(?:today|today's|now|current|currently|latest|this (?:week|month|year)|yesterday|right now|new|upcoming|gmp|gainers?|losers?)\\b")
    private val moved = r("\\bwhy\\b.*\\b(?:down|up|fall(?:ing|en|s)?|fell|ris(?:ing|en|es)|rose|drop(?:ping|ped|s)?|crash(?:ed|ing)?|gain(?:ed|ing)?|los(?:t|ing)|jump(?:ed|ing)?)\\b")
    fun headlines(question: String): Lookup.MoneyNews? {
        val q = question.trim().trimEnd('?', '.', '!', ' ')
        if (q.length > 110) return null
        if (moved.containsMatchIn(q)) {
            Companies.inside(q).firstOrNull()?.let { c -> if (stockWord.containsMatchIn(q) || current.containsMatchIn(q) || words(q).size <= 7) return Lookup.MoneyNews(c.of[0].let { if (it.index) it.name else it.name + " share" }, "why ${c.name} moved") }
            if (r("\\b(?:stock |share )?markets?\\b|\\bsensex\\b").containsMatchIn(q)) return Lookup.MoneyNews("Sensex Nifty today", "why the market moved")
        }
        if (!current.containsMatchIn(q) || general.containsMatchIn(q.replace(r("\\btop\\b"), ""))) return null
        return headline.firstOrNull { it.first.containsMatchIn(q) }?.let { (_, what) -> Lookup.MoneyNews(when (what) { "the day's gainers and losers" -> "top gainers losers Nifty today"; "the repo rate" -> "RBI repo rate"; "what foreign and Indian funds bought and sold" -> "FII DII net buy sell today"; else -> words(q).filter { it !in filler }.joinToString(" ") + " India" }, what) }
    }
}
