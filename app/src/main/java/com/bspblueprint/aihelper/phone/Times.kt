package com.bspblueprint.aihelper.phone

import java.util.Calendar

/** Finds clock times, days and lengths of time in what someone says, in English, in Tamil, and in Tamil written with English letters. A plain rule, free of Android. */
object Times {
    /** [half] is null when neither morning nor evening was said: then [hour] is 1 to 12. */
    data class Clock(val hour: Int, val minute: Int, val half: Half?)
    enum class Half { AM, PM }

    sealed interface Day {
        /** 0 is today, 1 tomorrow. */
        data class In(val days: Int) : Day
        /** The next one, as [Calendar.MONDAY]. */
        data class Weekday(val day: Int) : Day
        /** Month from 0, or null for "on the 28th". */
        data class Date(val day: Int, val month: Int?) : Day
        data class Every(val days: Set<Int>) : Day
    }

    /** What was found. [rest] is the text without it. [several] times, or an [unclear] one like "7 AM in the evening", aren't guessed at. */
    data class Heard(val clock: Clock?, val day: Day?, val seconds: Int?, val rest: String, val several: Boolean = false, val unclear: Boolean = false, val part: Part? = null)

    enum class Part { Morning, Afternoon, Evening, Night }

    val ALL = (Calendar.SUNDAY..Calendar.SATURDAY).toSet()
    val WORKDAYS = (Calendar.MONDAY..Calendar.FRIDAY).toSet()
    private val WEEKEND = setOf(Calendar.SATURDAY, Calendar.SUNDAY)

    // \b doesn't know the vowel signs of Tamil
    internal const val B = "(?<![\\p{L}\\p{M}\\p{N}])"
    internal const val E = "(?![\\p{L}\\p{M}\\p{N}])"
    private const val TAIL = "[\\p{L}\\p{M}]*"
    private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    private fun any(words: Collection<String>) = words.sortedByDescending { it.length }.joinToString("|", "(?:", ")") { Regex.escape(it) }

    // ---- numbers ----
    private val ones = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(' ').withIndex().associate { it.value to it.index + 1 }
    private val tens = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fourty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)
    private val tamilNumbers: Map<String, Int> = buildMap {
        fun n(value: Int, words: String) = words.split(' ').forEach { put(it, value) }
        n(1, "ஒரு ஒன்று ஒண்ணு ஒன்னு"); n(2, "இரண்டு ரெண்டு"); n(3, "மூன்று மூணு மூனு"); n(4, "நான்கு நாலு"); n(5, "ஐந்து அஞ்சு"); n(6, "ஆறு"); n(7, "ஏழு"); n(8, "எட்டு"); n(9, "ஒன்பது ஒம்பது"); n(10, "பத்து")
        n(11, "பதினொன்று பதினொன்னு பதினொண்ணு பதினோரு"); n(12, "பன்னிரண்டு பன்னிரெண்டு பன்னெண்டு பனிரெண்டு பனிரண்டு"); n(13, "பதிமூன்று பதிமூணு"); n(14, "பதினான்கு பதினாலு"); n(15, "பதினைந்து பதினஞ்சு"); n(16, "பதினாறு"); n(17, "பதினேழு"); n(18, "பதினெட்டு"); n(19, "பத்தொன்பது பத்தொம்பது")
        val single = toMap().filterValues { it < 10 }
        for ((t, words) in listOf(20 to "இருபது இருபத்தி இருபத்து", 30 to "முப்பது முப்பத்தி முப்பத்து", 40 to "நாற்பது நாற்பத்தி நாற்பத்து", 50 to "ஐம்பது ஐம்பத்தி அம்பது அம்பத்தி ஐம்பத்து")) {
            val (full, joins) = words.split(' ').partition { it.endsWith("து") && !it.endsWith("த்து") }
            full.forEach { put(it, t) }
            for (j in joins) for ((w, v) in single) { put("$j $w", t + v); put(j + w, t + v) }
        }
        n(25, "இருபத்தைந்து இருபத்தஞ்சு"); n(35, "முப்பத்தைந்து முப்பத்தஞ்சு"); n(45, "நாற்பத்தைந்து நாற்பத்தஞ்சு"); n(55, "ஐம்பத்தைந்து ஐம்பத்தஞ்சு அம்பத்தஞ்சு"); n(60, "அறுபது"); n(70, "எழுபது"); n(80, "எண்பது"); n(90, "தொண்ணூறு")
    }
    /** "ஆறரை" is half past six, and six and a half hours. In minutes past the hour, or sixtieths. */
    private val tamilParts: Map<String, Pair<Int, Int>> = buildMap {
        for ((w, v) in tamilNumbers) if (v <= 12 && w.endsWith("ு") && w != "ஒரு") { val s = w.dropLast(1); put(s + "ரை", v to 30); for (gap in listOf("", " ")) { put(s + "ே" + gap + "கால்", v to 15); put(s + "ே" + gap + "முக்கால்", v to 45) } }
    }

    private val word = any(ones.keys + tens.keys + listOf("hundred"))
    private val words = "$word(?:(?:[ -]and[ -]|[ -])$word)*"
    private fun number(s: String): Double? {
        s.replace(',', '.').toDoubleOrNull()?.let { return it }
        tamilNumbers[s]?.let { return it.toDouble() }
        var sum = 0
        for (w in s.lowercase().split(Regex("[ -]+"))) sum = when (w) { "and" -> sum; "hundred" -> maxOf(sum, 1) * 100; else -> sum + (ones[w] ?: tens[w] ?: return null) }
        return sum.toDouble()
    }

    private val hour = "(?:[01]?\\d|2[0-3]|${any(ones.keys)}|twenty(?:[ -](?:one|two|three))?|${any(tamilNumbers.filterValues { it <= 23 }.keys)})"
    private val minuteWord = "(?:(?:oh|o|zero)[ -]${any(ones.filterValues { it < 10 }.keys)}|(?:twenty|thirty|forty|fourty|fifty)(?:[ -]${any(ones.filterValues { it < 10 }.keys)})?|${any(ones.filterValues { it >= 10 }.keys)}|${any(tamilNumbers.filterValues { it in 5..59 }.keys)})"
    private fun minute(s: String): Int? = number(s.lowercase().replace(Regex("^(?:oh|o|zero)[ -]"), ""))?.toInt()

    // ---- days ----
    private val weekdays: Map<String, Int> = buildMap {
        listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday").forEachIndexed { i, d -> put(d, i + 1) }
        listOf("ஞாயிறு ஞாயிற்றுக்கிழமை ஞாயித்துக்கிழமை", "திங்கள் திங்கட்கிழமை திங்கள்கிழமை திங்கக்கிழமை", "செவ்வாய் செவ்வாய்க்கிழமை செவ்வாய்கிழமை", "புதன் புதன்கிழமை புதன்கிழம", "வியாழன் வியாழக்கிழமை வியாழன்கிழமை", "வெள்ளி வெள்ளிக்கிழமை வெள்ளிகிழமை", "சனி சனிக்கிழமை சனிகிழமை").forEachIndexed { i, l -> l.split(' ').forEach { put(it, i + 1) } }
    }
    private val weekday = any(weekdays.keys)
    private val months = listOf("january|jan", "february|feb", "march", "april", "may", "june", "july", "august|aug", "september|sept|sep", "october|oct", "november|nov", "december|dec")
    private val month = "(?:${months.joinToString("|")})"
    private fun month(s: String) = months.indexOfFirst { Regex(it, RegexOption.IGNORE_CASE).matches(s) }

    private class Rule(val find: Regex, val day: (MatchResult) -> Day?)
    private fun day(p: String, d: Day) = Rule(r("$B(?:$p)$E")) { d }
    private fun listed(m: MatchResult) = Day.Every(r(weekday).findAll(m.value).map { weekdays.getValue(it.value.lowercase()) }.toSet())
    /** The first that fits counts. "This" and "every" stay in front of a part of the day, which is looked for later. */
    private val dayRules = listOf(
        day("(?:on )?(?:every |each |all )?(?:week ?days?|working days?)|(?:from )?monday (?:to|till|through) friday|திங்கள் முதல் வெள்ளி வரை$TAIL|வார நாட்கள்$TAIL|வாரநாட்கள்$TAIL|வார நாட்களில்", Day.Every(WORKDAYS)),
        day("(?:on |at )?(?:every |each |the )?weekends?", Day.Every(WEEKEND)),
        day("every ?day|each day|daily|all days|தினமும்|தினந்தோறும்|தினசரி|டெய்லி|ஒவ்வொரு நாளும்|(?:every|each)(?= (?:early )?(?:morning|afternoon|evening|night)$E)|dhinamum|thinamum|dinamum", Day.Every(ALL)),
        Rule(r("$B(?:on )?(?:every|each|ஒவ்வொரு) $weekday(?:(?:,| and|,? and| &|மற்றும்)? ?$weekday)*(?:s|யும்)?$E")) { listed(it) },
        Rule(r("$B(?:on )?(?:${any(weekdays.keys.filter { it.endsWith("day") })}s(?:, and |, | and | & )?)+$E")) { listed(it) },
        Rule(r("$B$weekday ?தோறும்$E")) { listed(it) },
        day("(?:the )?day after tomorrow|day after tmrw|நாளை மறுநாள்|நாளைமறுநாள்|நாளை மறுதினம்|நாளன்னைக்கு|நாளன்னிக்கு|naalai marunaal|nalanaiku", Day.In(2)),
        day("tomm?orr?ow(?:'?s)?|tmrw|tmr|நாளைக்கு|நாளைக்கி|நாளை|naalaikku|naalaiku|nalaikku|nalaiku|nalaiki|naalai", Day.In(1)),
        day("today(?:'?s)?|இன்றைக்கு|இன்று|இன்னைக்கு|இன்னிக்கு|இன்னைக்கி|innaikku|innaiku|inniku|indru|(?:this)(?= (?:morning|afternoon|evening)$E)", Day.In(0)),
        Rule(r("$B(?:on )?(?:the )?(\\d{1,2})(?:st|nd|rd|th)?(?: of)? ($month)$E")) { m -> date(m.groupValues[1], m.groupValues[2]) },
        Rule(r("$B(?:on )?($month) (?:the )?(\\d{1,2})(?:st|nd|rd|th)?(?![:.]?\\d| ?[ap]\\.? ?m)$E")) { m -> date(m.groupValues[2], m.groupValues[1]) },
        Rule(r("$B(?:on )?(?:the )?(\\d{1,2})(?:st|nd|rd|th)$E")) { m -> date(m.groupValues[1], null) },
        Rule(r("$B(?:on |this |next |coming |வரும் |வர )*($weekday)(?:ன்று|யன்று|யில்)?$E")) { m -> Day.Weekday(weekdays.getValue(m.groupValues[1].lowercase())) },
    )
    private fun date(d: String, m: String?) = d.toInt().takeIf { it in 1..31 }?.let { Day.Date(it, m?.let(::month)) }

    // ---- lengths ----
    private val howMany = "(?:\\d+(?:[.,]\\d+)?|$words|half an?|half|an?|a couple of|${any(tamilParts.keys)}|${any(tamilNumbers.keys)}|அரை|முக்கால்|கால்)"
    private val unit = "(?:hours?|hrs?|minutes?|mins?|minits?|seconds?|secs?|மணி ?நேர$TAIL|அவர்$TAIL|நிமிட$TAIL|நிமிஷ$TAIL|மினிட்$TAIL|மினிட்ஸ்|வினாடி$TAIL|விநாடி$TAIL|செகண்ட்$TAIL|செகன்ட்$TAIL|நொடி$TAIL|mani ?neram|nimisham|nimidam|nimishathuku|nimidathuku|nimidathil|nimishathula|(?<=\\d)[hms])"
    private val oneLength = "(?:($howMany)(?: and (?:a )?(half|quarter))? ?(?:more )?($unit)(?: and (?:a )?(half|quarter))?|((?:a |three |3 )?quarters?) (?:of )?an hour)"
    private val length = r("$B$oneLength(?:(?: ?, ?| and | )$oneLength){0,2}$E")
    private val eachLength = r(oneLength)
    private fun seconds(m: MatchResult): Double? {
        if (m.groupValues[5].isNotEmpty()) return if (r("^(?:three|3)").containsMatchIn(m.groupValues[5])) 2700.0 else 900.0
        val n = m.groupValues[1].lowercase()
        val u = m.groupValues[3].lowercase()
        val size = when { r("^(?:h|மணி|அவர்|mani)").containsMatchIn(u) -> 3600; r("^(?:s|வினா|விநா|செக|நொடி)").containsMatchIn(u) -> 1; else -> 60 }
        val count = when (n) { "a", "an" -> 1.0; "half", "half a", "half an", "அரை" -> 0.5; "முக்கால்" -> 0.75; "கால்" -> 0.25; "a couple of" -> 2.0; else -> tamilParts[n]?.let { it.first + it.second / 60.0 } ?: number(n) ?: return null }
        val more = when (m.groupValues[2] + m.groupValues[4]) { "half" -> 0.5; "quarter" -> 0.25; else -> 0.0 }
        return (count + more) * size
    }

    // ---- parts of the day ----
    private val parts = listOf(
        Part.Morning to "(?:early )?mornings?|அதிகாலை|விடியற்காலை|விடிகாலை|காலை$TAIL|மார்னிங்|kaalai|kaalaila|kalaila|kaalaiyil|kalaiyil|kalai|kaalaile",
        Part.Afternoon to "afternoons?|மதியம்|மதிய|மத்தியானம்|பிற்பகல்|நண்பகல்|பகல்|madhiyam|mathiyam",
        Part.Evening to "evenings?|மாலை|மாலையில்|மாலைல|சாயங்காலம்|சாயந்திரம்|சாயந்தரம்|சாய்ந்தரம்|ஈவினிங்|ஈவ்னிங்|maalai|maalaila|saayangalam|sayangalam|sayandhiram",
        Part.Night to "nights?|tonight|இரவு|இரவில்|ராத்திரி|நைட்|iravu|raathiri|rathiri",
    ).map { (p, w) -> p to r("$B(in the |in |at |during the )?($w)$E") }
    /** What can stand after "morning" when it tells the time. "The morning walk" doesn't. */
    private val afterPart = r("^\\s*(?:$|[$CUT,.]|(?:at|for|to|by|around|on|please|and|sharp|itself|da|pa|alarm|timer|அலார|டைமர்|எழுப்|என்னை|எனக்கு|ஒரு|wake)(?![\\p{L}\\p{N}]))")

    // ---- clock times ----
    private const val HALF = "(?:a\\.? ?m\\b\\.?|p\\.? ?m\\b\\.?|ஏ\\.?எம்|பி\\.?எம்)"
    private const val OCLOCK = "o'? ?clock|o’clock|மணி$TAIL|manikku|manikki|maniku|maniki|mani ku|mani"
    private val noon = r("$B(?:at |by |12 |twelve )?(?:o'? ?clock )?(noon|midnight|நள்ளிரவு)(?: 12| twelve| பன்னிரண்டு)?(?: மணி$TAIL)?$E")
    private val past = r("$B(half|(?:a )?quarter|5|10|15|20|25|$minuteWord|five|\\d{1,2}(?= (?:minutes?|past)))(?: minutes?)? (past|to|after) ($hour)$E(?: (?:$OCLOCK)$E)?(?: ?($HALF))?")
    private val tamilPast = r("$B(${any(tamilParts.keys)})(?: ?(?:$OCLOCK)$E| ?க்கு)?")
    private val clock = r("$B($hour)(?!\\d)(?:(?: ?[:.] ?| )($minuteWord|[0-5]\\d)(?=(?:$HALF)?$E(?!%)|க்கு))?(?: ?($OCLOCK)$E)?(?: ($minuteWord|[0-5]\\d|\\d(?= ?நிமி))(?: ?நிமிட$TAIL| ?நிமிஷ$TAIL)?(?![\\p{L}\\p{M}\\p{N}:.%]| ?(?:$OCLOCK)))?(?: ?($HALF)(?![\\p{L}\\p{N}]))?(?: ?-?(க்கு))?")
    /** "630" and "1830" */
    private val joined = r("$B([01]?\\d|2[0-3])([0-5]\\d)(?: ?hours| ?hrs)?(?: ?($HALF))?$E")
    private val before = r("$B(at|for|by|to|around|about|alarm|up|@)[ ,]*$")

    private const val CUT = '\u0001'
    /** Stands where something was taken out of the text. */
    internal const val CUT_FREE = "$CUT"

    /** With [answer], [text] answers "at what time?": then a number alone is a time. A [timer] wants a length. In a [title]
     * like "walk for 30 minutes" or "the Friday report", only what surely is the time of it counts. */
    fun find(text: String, clock24: Boolean = false, answer: Boolean = false, timer: Boolean = false, title: Boolean = false): Heard {
        var s = text.trim().trimEnd('.', '!', '?', ' ')
        fun cut(m: MatchResult) { s = s.replaceRange(m.range, "$CUT") }
        val days = mutableListOf<Day>()
        for (rule in dayRules) while (true) { val m = rule.find.findAll(s).firstOrNull { !title || standsAlone(it, s) } ?: break; days += rule.day(m) ?: break; cut(m) }

        var seconds: Int? = null; var spoken = ""; var vague = false; var more = false
        // "6 மணி 30 நிமிடத்துக்கு" is half past six, unless a timer is asked for
        if (!(clockWithMinutes.containsMatchIn(s) && !timer)) length.findAll(s).firstOrNull { !title || r("(?:^|$B)(?:in|after|within) $").containsMatchIn(s.substring(0, it.range.first)) || r("^ *(?:from now|later|கழித்து|கழிச்சு|அப்புறம்|பிறகு|ல$E|இல்$E)").containsMatchIn(s.substring(it.range.last + 1)) || r("(?:த்தில்|த்துல|ங்களில்|த்துக்குள்|த்திற்குள்)$").containsMatchIn(it.value) }?.let { m ->
            val sum = eachLength.findAll(m.value).map { seconds(it) }.toList()
            // "0600 hours" is a time, "18 hours" may be one, and "10 minutes before 6" is another one
            val lead = s.substring(0, m.range.first)
            if (r("^[012]\\d[0-5]\\d ?(?:hours|hrs)$").matches(m.value)) return@let
            val after = s.substring(m.range.last + 1)
            if (!timer && (r("^\\s*(?:before|early|முன்)").containsMatchIn(after) || r("$B(?:for|at|to) $").containsMatchIn(lead) && r("^\\d{1,2} ?(?:hours?|hrs?)$").matches(m.value) && !r("^ *(?:from now|later)").containsMatchIn(after))) vague = true
            else if (null !in sum) { seconds = Math.round(sum.filterNotNull().sum()).toInt(); spoken = m.value; cut(m) }
        } else if (timer) clockWithMinutes.find(s)?.let { m -> seconds = ((number(m.groupValues[1]) ?: 0.0) * 3600 + (number(m.groupValues[2]) ?: 0.0) * 60).toInt(); spoken = m.value; cut(m) }

        if (seconds != null && timer) more = length.containsMatchIn(s)

        // strong: it says itself that it is a time
        class Said(val hour: Int, val minute: Int, val half: Half?, val strong: Boolean, val range: IntRange, val exact: Boolean = false)
        val found = mutableListOf<Said>()
        fun half(w: String) = if (w.isEmpty()) null else if (w[0] in "aAஏ") Half.AM else Half.PM
        fun free(m: MatchResult) = found.none { it.range.first <= m.range.last && m.range.first <= it.range.last }
        for (m in noon.findAll(s)) found += Said(if (m.groupValues[1].equals("noon", true)) 12 else 0, 0, null, true, m.range, exact = true)
        for (m in past.findAll(s)) if (free(m)) {
            val n = when { m.groupValues[1].endsWith("half", true) -> 30; m.groupValues[1].endsWith("quarter", true) -> 15; else -> minute(m.groupValues[1]) } ?: continue
            val h = number(m.groupValues[3])?.toInt() ?: continue
            if (n !in 1..59) continue
            val to = m.groupValues[2].equals("to", true)
            found += Said(if (!to) h else if (h == 1) 12 else if (h == 0) 23 else h - 1, if (to) 60 - n else n, half(m.groupValues[4]).let { a -> if (to && h == 12 && a != null) (if (a == Half.AM) Half.PM else Half.AM) else a }, true, m.range)
        }
        for (m in tamilPast.findAll(s)) if (free(m)) tamilParts.getValue(m.groupValues[1]).let { (h, n) -> found += if (m.groupValues[1].endsWith("முக்கால்")) Said(h, 45, null, true, m.range) else Said(h, n, null, true, m.range) }
        for (m in clock.findAll(s)) if (free(m)) {
            val (h, n1, oclock, n2, a, ku) = m.destructured
            val lone = n1.isEmpty() && n2.isEmpty() && oclock.isEmpty() && a.isEmpty() && ku.isEmpty()
            // "one" is mostly not a time
            val led = before.find(s.substring(0, m.range.first))?.groupValues?.get(1)?.lowercase()
            if (lone && !answer && led == null && !s.substring(m.range.last + 1).trimStart().let { t -> t.startsWith(CUT) || r("^(?:in the|at night)").containsMatchIn(t) || parts.any { p -> p.second.find(t)?.range?.first == 0 } } && !s.substring(0, m.range.first).trimEnd().let { t -> t.endsWith(CUT) || parts.any { p -> p.second.findAll(t).lastOrNull()?.range?.last == t.lastIndex } }) continue
            if (title && lone && led != "at" && led != "by" && led != "@" && led != "around") continue
            if (n2.isNotEmpty() && oclock.isEmpty()) continue
            val n = n1.ifEmpty { n2 }.let { if (it.isEmpty()) 0 else minute(it) ?: continue }
            val hh = number(h)?.toInt() ?: continue
            if (h.lowercase() == "a" || h == "ஒரு" && oclock.isEmpty()) continue
            found += Said(hh, n, half(a), !lone, m.range, exact = clock24 && h.length == 2 && h[0] == '0' && ':' in m.value)
        }
        for (m in joined.findAll(s)) if (free(m) || found.any { it.range == m.range && !it.strong }) {
            val led = before.containsMatchIn(s.substring(0, m.range.first))
            if ((!led || title) && m.groupValues[3].isEmpty() && !answer) continue
            found.removeAll { it.range.first <= m.range.last && m.range.first <= it.range.last }
            found += Said(m.groupValues[1].toInt(), m.groupValues[2].toInt(), half(m.groupValues[3]), true, m.range)
        }
        val told = found.filter { it.strong }.ifEmpty { found }.sortedBy { it.range.first }
        val several = more || told.distinctBy { Triple(it.hour, it.minute, it.half) }.size > 1 && told[0].strong
        // of the bare numbers, the one after "at", or else the first
        val said = if (told.size > 1 && !told[0].strong) told.firstOrNull { s.substring(0, it.range.first).trimEnd().endsWith("at", true) } ?: told[0] else told.firstOrNull()
        if (said != null) s = s.replaceRange(said.range, "$CUT")

        // the part of the day, when it stands for the time and isn't a word of what the alarm is for
        var part: Part? = null; var mixed = false; var tonight = false
        for ((p, find) in parts) while (true) {
            val m = find.findAll(s).firstOrNull { m ->
                val lead = s.substring(0, m.range.first).trimEnd()
                m.groupValues[1].isNotEmpty() && !m.groupValues[1].equals("at ", true) || m.groupValues[2].equals("tonight", true) || lead.isEmpty() || lead.endsWith(CUT) || afterPart.containsMatchIn(s.substring(m.range.last + 1)) && !r("(?:$B(?:the|my|a|an|good))$").containsMatchIn(lead)
            } ?: break
            if (part != null && part != p) mixed = true
            part = p; if (m.groupValues[2].equals("tonight", true)) tonight = true
            cut(m)
        }
        if (tonight && days.isEmpty()) days += Day.In(0)

        var unclear = vague || mixed || !timer && r("$B(?:before|முன்$TAIL)$E ?$CUT|$CUT ?முன்").containsMatchIn(s) || days.distinct().size > 1
        var time: Clock? = null
        var shift = 0
        if (said != null) {
            val h = said.hour
            val byPart = part?.let { half(it, h, answer) }
            val sure = said.exact || h == 0 || h > 12
            val half = said.half ?: byPart
            time = when {
                said.exact -> Clock(h, said.minute, if (h < 12) Half.AM else Half.PM)
                h > 23 -> null
                sure -> Clock(h, said.minute, if (h < 12) Half.AM else Half.PM).also { if (said.half == Half.AM && h > 12 || part != null && !fits(part, h)) unclear = true }
                else -> {
                    if (part != null && (byPart == null || said.half != null && said.half != byPart)) unclear = true
                    if (half == null) Clock(h, said.minute, null) else Clock(h % 12 + if (half == Half.PM) 12 else 0, said.minute, half)
                }
            }
            // "tonight at 12" and "tonight at 1" are after midnight
            if (time?.half != null && time.hour < 5 && (part == Part.Night || said.exact && h == 0 && r("midnight|நள்ளிரவு").containsMatchIn(text))) shift = 1
            if (time == null) unclear = true
        }
        var day = days.firstOrNull()
        if (shift == 1) day = when (day) { null -> null; is Day.In -> if (day.days == 0) Day.In(1) else { unclear = true; day }; is Day.Every -> if (day.days == ALL) day else { unclear = true; day }; else -> { unclear = true; day } }
        // a time and a length: the length belongs to what the alarm is for
        if (time != null && seconds != null && !timer) { seconds = null; s += " $spoken" }
        return Heard(time, day, seconds, clean(s), several, unclear, part)
    }

    /** [c] with the part of the day that was said later. */
    fun withPart(c: Clock, p: Part?): Clock = if (c.half != null || p == null) c else half(p, c.hour, true)?.let { h -> Clock(c.hour % 12 + if (h == Half.PM) 12 else 0, c.minute, h) } ?: c

    /** Whether a day in [s] is when, and not part of a name: "on Friday" and "call him Friday", but not "the Friday report" or "tomorrow's meeting". */
    private fun standsAlone(m: MatchResult, s: String): Boolean {
        if (m.value.endsWith("s", true) && r("(?:tomm?orr?ow|today)'?s$").containsMatchIn(m.value)) return false
        if (!r("(?:sun|mon|tues|wednes|thurs|fri|satur)day$").containsMatchIn(m.value)) return true
        val lead = s.substring(0, m.range.first).trimEnd(); val after = s.substring(m.range.last + 1).trimStart()
        return !r("$B(?:the|my|our|his|her|their|a)$").containsMatchIn(lead) && (r("^(?:on|this|next|every|each|coming) ").containsMatchIn(m.value) || after.isEmpty() || after[0] in "$CUT,." || r("^(?:at|to|for|by|about|early|morning|afternoon|evening|night|\\d)$E").containsMatchIn(after))
    }

    private val clockWithMinutes = r("$B($hour) ?மணி ($minuteWord|[0-5]?\\d) ?(?:நிமிட|நிமிஷ)$TAIL")

    /** AM or PM for "6 in the evening", or null when that is no time: "9 in the afternoon". [lenient] after the app itself offered the two. */
    private fun half(p: Part, h: Int, lenient: Boolean): Half? = when (p) {
        Part.Morning -> if (h == 12) null else Half.AM
        Part.Afternoon -> if (h == 12 || h <= 6 || lenient) Half.PM else null
        Part.Evening -> if (h in 3..11 || lenient && h != 12) Half.PM else null
        Part.Night -> if (h == 12) Half.AM else if (h >= 6) Half.PM else if (h <= 4) Half.AM else null
    }
    private fun fits(p: Part, h: Int) = when (p) { Part.Morning -> h < 12; Part.Afternoon -> h in 12..18; Part.Evening -> h in 15..23; Part.Night -> h >= 18 || h < 5 }

    /** The words that are left, without the small ones that only led to a time. */
    private fun clean(s: String) = s
        .replace(r("(?:$B(?:at|for|on|by|in|from|to|after|around|about|exactly|the|of|next|another|starting|coming|every|and|till|until|within)\\s+)+(?=[$CUT])"), "")
        .replace(r("[$CUT]\\s*(?:from now|later|sharp|exactly|itself|onwards|long|கழித்து|கழிச்சு|அப்புறம்|பிறகு|பின்|க்கு|kazhichu|aprom)$E"), "$CUT")
        .replace(Regex("[$CUT]"), " ").replace(Regex("\\s+"), " ").trim(' ', ',', '.', '-', ':', ';')
}
