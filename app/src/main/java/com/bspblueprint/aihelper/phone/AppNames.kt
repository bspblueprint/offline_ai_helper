package com.bspblueprint.aihelper.phone

/** An app on the phone: the name under its icon, and its package. */
data class AppName(val label: String, val id: String)

/** Finds out whether someone asks to open an app, and which one, also when speech to text misheard the name. */
object AppNames {
    /** [sure] is false when what is asked for could be something else than an app, like "open the log". */
    data class Request(val name: String, val sure: Boolean)

    sealed interface Found {
        data class One(val app: AppName) : Found
        /** Several fit, or one that only sounds like it. */
        data class Ask(val apps: List<AppName>) : Found
        data object None : Found
    }

    private const val POLITE = "(?:(?:hey|hi|ok|okay|please|kindly|just|now|thunai|can you|could you|will you|would you|i want you to|i want to|i need to|help me|let us|let's)[ ,]+)*"
    private val before = Regex("^$POLITE(?:open(?: up)?|launch|start|run|go to|switch to|take me to)\\s+(.+)$", RegexOption.IGNORE_CASE)
    /** "YouTube open pannu", "open it" said last, as in Tamil. */
    private val after = Regex("^$POLITE(.+?)\\s+(?:app\\s+)?(?:open|start|launch)\\s*(?:pannu|pannunga|pannungal|pannuda|pa|panna|please|now|karo|cheyyi)?$", RegexOption.IGNORE_CASE)
    private val ending = Regex("(?:[ ,]+(?:for me|please|now|once|only|no|da|pa|on my phone|in my phone|on the phone|on this phone|immediately|quickly))+$", RegexOption.IGNORE_CASE)
    /** These words also start many Linux questions, so only a name that fits an app exactly counts after them. */
    private val weak = Regex("^$POLITE(?:start|run|go to|switch to|take me to)\\b", RegexOption.IGNORE_CASE)

    fun request(text: String): Request? {
        val t = text.trim().trimEnd('.', '!', '?', ' ')
        if (t.length > 80 || '\n' in t) return null
        val m = before.find(t) ?: after.find(t) ?: return null
        var name = m.groupValues[1].replace(ending, "").trim()
        val saysApp = Regex("\\b(?:app|application)\\b", RegexOption.IGNORE_CASE).containsMatchIn(name)
        name = name.replace(Regex("^(?:the|my|a|an|app|application)\\s+", RegexOption.IGNORE_CASE), "").replace(Regex("\\s+(?:app|application)$", RegexOption.IGNORE_CASE), "").trim()
        // "open YouTube and search for songs" asks for more than this can do
        if (name.isEmpty() || name.split(' ').size > 4 || Regex("\\b(?:and|then|with|in|from|using)\\b", RegexOption.IGNORE_CASE).containsMatchIn(name)) return null
        return Request(name, saysApp && !weak.containsMatchIn(t))
    }

    /** What people call an app, and the names it can have on a phone. */
    private val calls = mapOf(
        "maps" to listOf("googlemaps"), "map" to listOf("maps", "googlemaps"), "mail" to listOf("gmail", "email"), "email" to listOf("gmail", "email"), "insta" to listOf("instagram"),
        "browser" to listOf("chrome", "browser", "firefox"), "internet" to listOf("chrome", "browser"), "googlechrome" to listOf("chrome"),
        "playstore" to listOf("googleplaystore", "playstore"), "appstore" to listOf("googleplaystore", "playstore"), "gpay" to listOf("googlepay", "gpay"), "fb" to listOf("facebook"),
        "gallery" to listOf("photos", "gallery"), "dialer" to listOf("phone"), "calls" to listOf("phone"), "sms" to listOf("messages", "messaging"), "messages" to listOf("messaging"),
        "calculator" to listOf("calculator"), "drive" to listOf("googledrive"), "music" to listOf("ytmusic", "youtubemusic"), "youtubemusic" to listOf("ytmusic"), "twitter" to listOf("x"),
        "alarm" to listOf("clock"), "whatsup" to listOf("whatsapp"), "whatsappbusiness" to listOf("whatsappbusiness", "wabusiness"),
    )

    private fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    fun find(name: String, apps: List<AppName>): Found {
        val want = plain(name)
        if (want.isEmpty()) return Found.None
        fun all(match: (String) -> Boolean) = apps.filter { match(plain(it.label)) }.distinctBy { it.id }
        fun pick(l: List<AppName>): Found? = when { l.isEmpty() -> null; l.size == 1 -> Found.One(l[0]); else -> Found.Ask(l.take(4)) }
        pick(all { it == want })?.let { return it }
        calls[want]?.forEach { other -> pick(all { it == other })?.let { return it } }
        // a whole word of the name: "Maps" for "Google Maps"
        val words = name.lowercase().split(Regex("\\W+")).filter { it.isNotEmpty() }
        pick(apps.filter { a -> val w = a.label.lowercase().split(Regex("\\W+")); words.all { it in w } }.distinctBy { it.id })?.let { return it }
        // misheard: "you tub", "whats up"
        if (want.length >= 4) {
            val near = apps.map { it to off(want, plain(it.label)) }.filter { (a, d) -> d <= if (minOf(want.length, plain(a.label).length) >= 7) 2 else 1 }.sortedBy { it.second }
            if (near.isNotEmpty()) return Found.Ask(near.filter { it.second == near[0].second }.map { it.first }.distinctBy { it.id }.take(4))
        }
        return Found.None
    }

    /** The app whose whole name is somewhere in [text], the longest when there are several: "I want to use Google Maps, open it". */
    fun namedIn(text: String, apps: List<AppName>): AppName? {
        val said = " " + text.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim() + " "
        return apps.filter { a -> val l = a.label.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim(); l.length > 2 && " $l " in said }
            .groupBy { it.label.length }.maxByOrNull { it.key }?.value?.singleOrNull()
    }

    private val yes = Regex("^(?:yes|yeah|yep|ya|yup|ok|okay|sure|correct|right|aama|ama|haan|open it|that one)\\b.*", RegexOption.IGNORE_CASE)
    private val places = listOf("first|1st|one|1", "second|2nd|two|2", "third|3rd|three|3", "fourth|4th|four|4")

    /** The answer to "which one?", or null when it isn't one. */
    fun answer(text: String, asked: List<AppName>): AppName? {
        val t = text.trim().trimEnd('.', '!', '?')
        if (asked.size == 1 && yes.matches(t)) return asked[0]
        places.forEachIndexed { i, p -> if (Regex("^(?:the )?(?:$p)(?: one)?$", RegexOption.IGNORE_CASE).matches(t)) return asked.getOrNull(i) }
        val found = find(request(t)?.name ?: t, asked)
        return (found as? Found.One)?.app ?: (found as? Found.Ask)?.apps?.singleOrNull()
    }

    /** How many letters differ. */
    private fun off(a: String, b: String): Int {
        var p = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val q = IntArray(b.length + 1); q[0] = i + 1
            for (j in b.indices) q[j + 1] = minOf(p[j + 1] + 1, q[j] + 1, p[j] + if (a[i] == b[j]) 0 else 1)
            p = q
        }
        return p[b.length]
    }
}
