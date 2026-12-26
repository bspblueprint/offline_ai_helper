package com.bspblueprint.aihelper.web

/** What to look up. [words] is all that is sent. */
sealed interface Lookup {
    val words: String
    /** Numbers that change all the time. They are answered straight from the source: the model never sees or says them. */
    val live get() = this is Weather || this is WhichPlace || this is Money || this is Prices || this is Share || this is NoSource || this is Fund || this is MoneyNews
    data class Weather(val place: String) : Lookup { override val words get() = place }
    data class Money(val amount: Double, val from: String, val to: String) : Lookup { override val words get() = "$from to $to" }
    data class News(override val words: String) : Lookup
    data class Fact(override val words: String, val recent: Boolean = false) : Lookup
    /** Market prices, and the price of one company's share. */
    data class Prices(val of: List<Instrument>, /** The weights that were asked for, in grams. */ val grams: List<Double> = emptyList(), /** Of gold, when it was said. */ val carat: Int? = null, /** For gold and silver, see [GoldRate.city]. */ val city: String? = null, val gst: Boolean = false) : Lookup {
        override val words get() = (listOf(of.joinToString(", ") { it.label }) + listOfNotNull((city ?: GoldRate.HOME).takeIf { of.any { i -> i == Instrument.Gold || i == Instrument.Silver } })).joinToString(", ")
    }
    /** [others] are asked about in the same question: "Compare ITC and TCS". */
    data class Share(val name: String, val facts: List<StockFact> = listOf(StockFact.Price), val others: List<String> = emptyList()) : Lookup { override val words get() = (listOf(name) + others).joinToString(", ") }
    /** The value of a mutual fund. */
    data class Fund(val name: String) : Lookup { override val words get() = name }
    /** A number of the day that only the newspapers have. The headlines are shown as they are. */
    data class MoneyNews(override val words: String, val about: String) : Lookup
    /** A price that no free source without a key has. */
    data class NoSource(val what: String) : Lookup { override val words get() = "" }
    /** The weather was asked for, but not where. */
    data object WhichPlace : Lookup { override val words get() = "" }
}

/** Decides whether a question is a small thing to look up online, and with which words. Anything long, private or about the user's own work stays on the phone. */
object WebQuestion {
    private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private val asksToSearch = r("^(?:(?:please|can you|could you|just|hey|ok|okay|thunai)[ ,]+)*(?:search(?: (?:the web|online|the internet|google|on google|in google))?(?: for)?|google|look up|find online|check online)\\s+(.+)$")
    private val own = r("\\b(my|mine|our|i|me|we|this|these|attached|above|following)\\b")
    private val work = r("\\b(kernel|driver|device tree|dts|dtsi|u-?boot|yocto|bitbake|buildroot|i2c|spi|uart|gpio|dma|irq|interrupt|probe|dmesg|register|regmap|compile|gcc|makefile|defconfig|kconfig|rootfs|initramfs|bootargs|datasheet|jtag|function|code|script|command|error|log)\\b")
    private val weather = r("\\b(weather|temperature|rain(?:ing|y)?|forecast|humidity|umbrella|hot|cold)\\b")
    private val weatherSure = r("\\b(weather|forecast|raining|umbrella|will it rain|humidity)\\b|\\btemperature (?:in|at|today|outside|now)\\b")
    private val place = r("\\b(?:in|at|for|of)\\s+([\\p{L}][\\p{L} .'-]{1,40}?)(?=\\s+(?:today|tomorrow|now|right now|tonight|this|currently|please)\\b|[?.!,]|$)")
    private val news = r("\\b(news|headlines|score|who won|match (?:result|today|yesterday)|latest on|what happened|breaking)\\b")
    private val recent = r("\\b(current|currently|latest|now|today|yesterday|this (?:week|month|year)|new|recent|still|price|cost)\\b")
    private val fact = r("^(?:(?:please|can you|could you|tell me|do you know|hey|ok|okay)[ ,]+)*(?:who (?:is|was|are|were|won|invented|wrote|founded|discovered|made|directed)|whose|when (?:is|was|did|does|will)|where (?:is|was|are|did)|how (?:tall|old|far|big|high|long|deep|many people|much does)|what (?:is|are|was|were) the (?:capital|population|currency|height|distance|price|cost|name|meaning|biggest|largest|highest|longest|smallest|tallest|national)|which (?:is|country|city|state|river|planet|team|movie|film)|what year|tell me about|(?:capital|population|height|currency) of)\\b")
    private val codes = mapOf(
        "dollar" to "USD", "dollars" to "USD", "usd" to "USD", "\$" to "USD", "rupee" to "INR", "rupees" to "INR", "inr" to "INR", "rs" to "INR", "₹" to "INR", "euro" to "EUR", "euros" to "EUR", "eur" to "EUR", "€" to "EUR",
        "pound" to "GBP", "pounds" to "GBP", "gbp" to "GBP", "£" to "GBP", "yen" to "JPY", "jpy" to "JPY", "singapore dollar" to "SGD", "singapore dollars" to "SGD", "sgd" to "SGD", "australian dollar" to "AUD", "australian dollars" to "AUD", "aud" to "AUD",
        "canadian dollar" to "CAD", "canadian dollars" to "CAD", "cad" to "CAD", "ringgit" to "MYR", "myr" to "MYR", "franc" to "CHF", "francs" to "CHF", "chf" to "CHF", "yuan" to "CNY", "cny" to "CNY",
    )
    private val coin = codes.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private val money = r("(?:^|\\s|\\b)([0-9][0-9,.]*)?\\s*($coin)(?:\\s+rate)?\\s*(?:to|in|into|is how many|equals how many|equal to how many)\\s+(?:indian |us )?($coin)(?![\\p{L}])")
    private val moneyBefore = r("(\\$|€|£|₹)\\s?([0-9][0-9,.]*)\\s*(?:to|in|into)\\s+(?:indian |us )?($coin)(?![\\p{L}])")

    private val writing = r("\\b(?:correct|grammar|grammatical(?:ly)?|re-?phrase|paraphrase|rewrite|reword|proof-?read|professional(?:ly)?|polish|translate|translation|sentence|formal(?:ly)?|polite(?:ly)?|draft|write|improve|make (?:this|it|that))\\b")

    /** Whether [question] is about wording. Then what is in it is a text to work on, not something to look up or do: "correct this: open the YouTube". */
    fun isWriting(question: String) = writing.containsMatchIn(question) && !asks(question)

    private val justTemperature = r("^(?:(?:please|what is|what's|tell me|show me|show|check|current|today's|the|how is|now)\\s+)*(?:temperature|weather|climate)(?: (?:outside|here|now|today|please|update|info|information))*$|^how (?:hot|cold) is it(?: .*)?$")
    private val oneCoin = r("^(?:(?:please|what is|what's|tell me|show me|current|today's|the|one|1)\\s+)*($coin)(?: (?:rate|price|value|exchange rate))(?: (?:today|now|in india|in rupees|please))*$")

    /** Whether [question] itself says that it should be searched. */
    fun asks(question: String) = asksToSearch.containsMatchIn(question.trim())

    // ---- questions about something in the chat ----
    /** Words for something that was said before. */
    private val pointing = r("\\b(?:it|its|he|she|they|him|her|his|hers|them|their|theirs|that|those|these|this)\\b")
    private val inText = r("\\b(?:in|from|of|to) (?:the|this|that|my|above) (?:above )?(?:story|text|passage|paragraph|message|article|email|mail|letter|report|log|chat)\\b|\\babove\\b")
    private val asking = r("^(?:(?:please|can you|could you|hey|ok|okay|and|so|then|thunai)[ ,]+)*(?:who|whose|what|what's|when|where|which|why|how|is|are|was|were|do|does|did|can|could|will|would|should|has|have|tell|show|give|explain|write|make|correct|translate|open|search|find|look|check|list|compare|summari[sz]e|help|say|convert|rephrase|rewrite|draft|suggest)\\b")
    private val small = "what when where which whose who whom name names many much does did tell about have from with that this there their were into than then them they".split(' ').toSet()
    private fun content(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 3 && it !in small }
    /** The names in a question: words with a capital that isn't there only because the question begins. */
    private fun names(s: String) = Regex("(?<=[\\p{L}\\p{N},'’] )\\p{Lu}[\\p{L}\\p{N}]*").findAll(s).map { it.value }.filter { it != "I" }.toList()

    /** A message that holds a text, and isn't only a question: something pasted, or a few sentences. */
    private fun isPasted(m: String) = m.length > 160 || '\n' in m.trim() || Regex("[.!?]\\s+\\p{L}").findAll(m).count() >= 2

    /** The [earlier] messages that hold something to ask about. A question that stands alone isn't one. */
    fun given(earlier: List<String>): List<String> = earlier.takeLast(12).filter { m -> isPasted(m) || m.split(' ').size >= 4 && !m.trim().endsWith("?") && !asking.containsMatchIn(m.trim()) && of(m) == null }

    /** Whether [question] is about something that is in the chat already, like a story that was pasted. An encyclopedia can't know that, and finds a page about something else. */
    fun isAboutChat(question: String, earlier: List<String>): Boolean {
        val q = question.trim().trimEnd('?', '.', '!', ' ')
        if (earlier.isEmpty() || asks(q)) return false
        val given = given(earlier)
        if (inText.containsMatchIn(q) && given.isNotEmpty() || pointing.containsMatchIn(q)) return true
        val words = content(q)
        fun inside(texts: List<String>) = texts.any { t -> content(t).map { it.take(6) }.toSet().let { has -> words.any { it.take(6) in has } } }
        if (inside(given)) return true
        // "What is the name of the company?" names nothing that is known outside the text, also when the text doesn't tell
        return given.any(::isPasted) && names(q).isEmpty() && !r("\\b(?:news|headlines)\\b").containsMatchIn(q)
    }

    /** "The company", with nothing that says which one. */
    private val nothingNamed = r("^(?:please |tell me |and )*what (?:is|was|are|were) the (?:name|names) of the \\p{L}+$")

    /** What to look up for [question], or null when nothing should be sent. [earlier] is what the user wrote before in this chat; it is only looked at, and never sent. */
    fun of(question: String, earlier: List<String>): Lookup? {
        val q = question.trim().trimEnd('?', '.', '!', ' ')
        val l = of(question)
        if (!isWriting(q) && q.length <= 90 && !work.containsMatchIn(StockQuestion.heard(q))) {
            MarketQuestion.followUp(q, MarketQuestion.metalBefore(earlier))?.let { return it }
            if (l !is Lookup.Prices && l !is Lookup.Share) StockQuestion.followUp(q, StockQuestion.before(earlier))?.let { return it }
        }
        if (l == null || l.live && !inText.containsMatchIn(q)) return l
        return l.takeUnless { isAboutChat(question, earlier) }
    }

    /** The same for a question that stands alone. */
    fun of(question: String): Lookup? {
        val q = question.trim().trimEnd('?', '.', '!', ' ')
        // logs, code and long texts never leave the phone, whatever they hold
        if (q.length !in 3..160 || '\n' in q || "`" in q || "://" in q || '@' in q || Regex("\\d{6,}").containsMatchIn(q)) return null
        if (isWriting(q)) return null
        val asked = asksToSearch.find(q)?.groupValues?.get(1)?.trim()
        val s = StockQuestion.heard(asked ?: q)
        moneyBefore.find(s)?.let { return Lookup.Money(number(it.groupValues[2]), code(it.groupValues[1]), code(it.groupValues[3])).takeIf { m -> m.from != m.to } }
        money.find(s)?.let { m -> val a = code(m.groupValues[2]); val b = code(m.groupValues[3]); if (a != b) return Lookup.Money(number(m.groupValues[1]), a, b) }
        oneCoin.find(s)?.let { m -> val a = code(m.groupValues[1]); return Lookup.Money(1.0, if (a == "INR") "USD" else a, "INR") }
        val technical = work.containsMatchIn(s)
        if (!technical) MarketQuestion.of(s)?.let { return it }
        if (justTemperature.matches(s)) return Lookup.WhichPlace
        if (!technical && weather.containsMatchIn(s)) {
            val where = place.find(s)?.groupValues?.get(1)?.trim()?.takeIf { !r("^(?:the )?(?:morning|evening|night|afternoon|today|tomorrow|now|phone|cpu|processor|room|moment|weekend|my .*)$").matches(it) }
            if (weatherSure.containsMatchIn(s)) return where?.let { Lookup.Weather(it) } ?: Lookup.WhichPlace
        }
        if (asked != null) return if (news.containsMatchIn(s)) Lookup.News(words(s)) else Lookup.Fact(words(s), recent.containsMatchIn(s))
        if (technical || own.containsMatchIn(s.replace(r("^(?:.*?\\b)?(?:tell|give|show) me\\b"), ""))) return null
        if (nothingNamed.matches(s)) return null
        if (news.containsMatchIn(s)) return Lookup.News(words(s))
        if (fact.containsMatchIn(s)) return Lookup.Fact(words(s), recent.containsMatchIn(s))
        return null
    }

    private fun number(s: String) = s.replace(",", "").trimEnd('.').toDoubleOrNull() ?: 1.0
    private fun code(s: String) = codes.getValue(s.lowercase())

    private val filler = r("^(?:(?:please|can you|could you|hey|ok|okay|thunai|tell me about|tell me|do you know|give me|show me|what is|what are|what's|who is|who was|who are|who were|when is|when was|where is|where was|the|a|an)\\b[ ,]*)+")
    /** The search words: the question without the talk around it. */
    private fun words(s: String) = s.replace(filler, "").replace(r("\\b(?:please|for me|right now)\\b"), " ").replace(Regex("\\s+"), " ").trim().ifEmpty { s }
}
