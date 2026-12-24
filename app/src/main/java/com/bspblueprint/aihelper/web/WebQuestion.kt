package com.bspblueprint.aihelper.web

/** What to look up. [words] is all that is sent. */
sealed interface Lookup {
    val words: String
    data class Weather(val place: String) : Lookup { override val words get() = place }
    data class Money(val amount: Double, val from: String, val to: String) : Lookup { override val words get() = "$from to $to" }
    data class News(override val words: String) : Lookup
    data class Fact(override val words: String, val recent: Boolean = false) : Lookup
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

    /** Whether [question] itself says that it should be searched. */
    fun asks(question: String) = asksToSearch.containsMatchIn(question.trim())

    /**
     * What to look up for [question], or null when nothing should be sent. [likely] is true when the router is sure that it is one to look up:
     * then it doesn't have to start like a typical one, but everything that keeps private things on the phone still holds.
     */
    fun of(question: String, likely: Boolean = false): Lookup? {
        val q = question.trim().trimEnd('?', '.', '!', ' ')
        // logs, code and long texts never leave the phone, whatever they hold
        if (q.length !in 3..160 || '\n' in q || "`" in q || "://" in q || '@' in q || Regex("\\d{6,}").containsMatchIn(q)) return null
        val asked = asksToSearch.find(q)?.groupValues?.get(1)?.trim()
        val s = asked ?: q
        moneyBefore.find(s)?.let { return Lookup.Money(number(it.groupValues[2]), code(it.groupValues[1]), code(it.groupValues[3])).takeIf { m -> m.from != m.to } }
        money.find(s)?.let { m -> val a = code(m.groupValues[2]); val b = code(m.groupValues[3]); if (a != b) return Lookup.Money(number(m.groupValues[1]), a, b) }
        val technical = work.containsMatchIn(s)
        if (!technical && weather.containsMatchIn(s)) {
            val where = place.find(s)?.groupValues?.get(1)?.trim()?.takeIf { !r("^(?:the )?(?:morning|evening|night|afternoon|today|tomorrow|now|phone|cpu|processor|room|moment|weekend|my .*)$").matches(it) }
            if (weatherSure.containsMatchIn(s)) return where?.let { Lookup.Weather(it) } ?: Lookup.WhichPlace
        }
        if (asked != null) return if (news.containsMatchIn(s)) Lookup.News(words(s)) else Lookup.Fact(words(s), recent.containsMatchIn(s))
        if (technical || own.containsMatchIn(s.replace(r("^(?:.*?\\b)?(?:tell|give|show) me\\b"), ""))) return null
        if (news.containsMatchIn(s)) return Lookup.News(words(s))
        if (likely || fact.containsMatchIn(s)) return Lookup.Fact(words(s), likely || recent.containsMatchIn(s))
        return null
    }

    private fun number(s: String) = s.replace(",", "").trimEnd('.').toDoubleOrNull() ?: 1.0
    private fun code(s: String) = codes.getValue(s.lowercase())

    private val filler = r("^(?:(?:please|can you|could you|hey|ok|okay|thunai|tell me about|tell me|do you know|give me|show me|what is|what are|what's|who is|who was|who are|who were|when is|when was|where is|where was|the|a|an)\\b[ ,]*)+")
    /** The search words: the question without the talk around it. */
    private fun words(s: String) = s.replace(filler, "").replace(r("\\b(?:please|for me|right now)\\b"), " ").replace(Regex("\\s+"), " ").trim().ifEmpty { s }
}
