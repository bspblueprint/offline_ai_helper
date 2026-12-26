package com.bspblueprint.aihelper.phone

import java.util.Calendar

/** What Thunai answers to spoken Tamil without a model, as [PhoneFacts] and [AppNames] do for English. */
object TamilTalk {
    private val word = Regex("[\\p{L}\\p{M}\\p{N}]+")
    private val filler = "இப்போ இப்போது இப்ப இப்பொழுது தற்போது இன்று இன்னைக்கு இன்னிக்கு இன்னைக்கி இன்னிக்கி இந்த என்ன எத்தனை எவ்வளவு சொல்லு சொல்லுங்கள் சொல்லுங்க சொல்லுங்களேன் சொல் ஆகுது ஆகிறது ஆச்சு ஆயிருக்கு இருக்கு எனக்கு கொஞ்சம் சரியான ஆகும் ஆ தான் please now today what is the".split(' ').toSet()
    private val time = setOf("மணி", "நேரம்", "time", "டைம்")
    private val date = setOf("தேதி", "date", "கிழமை", "நாள்", "day", "டேட்")

    private val price = Regex("விலை|ரேட்|\\b(?:price|rate)s?\\b", RegexOption.IGNORE_CASE)
    private val goods = Regex("தங்க|வெள்ளி|பெட்ரோல்|டீசல்|பங்கு|ஷேர்|டாலர்|\\b(?:gold|silver|petrol|diesel|shares?|stocks?|nifty|sensex|bitcoin|dollars?)\\b", RegexOption.IGNORE_CASE)
    private val sky = Regex("வானிலை|வெதர்|வெப்பநிலை|மழை (?:வரு|பெய்யு)|\\b(?:weather|temperature)\\b", RegexOption.IGNORE_CASE)
    private val news = Regex("செய்திகள்|நியூஸ்|(?:இன்றைய|இன்னைக்கு|புதிய) செய்தி|\\bnews\\b", RegexOption.IGNORE_CASE)

    /** Said in place of a number that a model would make up. */
    const val NOT_LIVE = "இப்போதைய விலை, வானிலை, செய்திகளை என்னால் இன்னும் தமிழில் பார்க்க முடியாது. ஆங்கிலத்தில் கேளுங்கள், பார்த்துச் சொல்கிறேன்."

    /** The time or the date, when [q] asks for nothing else. */
    fun clock(q: String, now: PhoneNow): String? {
        val words = word.findAll(q.lowercase()).map { it.value }.toList()
        val asksTime = words.any { it in time }; val asksDate = words.any { it in date }
        if (!asksTime && !asksDate || words.any { it !in time && it !in date && it !in filler }) return null
        val c = Calendar.getInstance(now.zone).apply { timeInMillis = now.time }
        val hour = c.get(Calendar.HOUR_OF_DAY)
        val clock = "%d:%02d".format(if (now.clock24) hour else (hour + 11) % 12 + 1, c.get(Calendar.MINUTE))
        val part = when (hour) { in 4..11 -> "காலை"; in 12..15 -> "மதியம்"; in 16..18 -> "மாலை"; else -> "இரவு" }
        return listOfNotNull(
            if (asksTime) "இப்போது ${if (now.clock24) "" else "$part "}$clock மணி." else null,
            if (asksDate) "இன்று ${DAYS[c.get(Calendar.DAY_OF_WEEK) - 1]}, ${MONTHS[c.get(Calendar.MONTH)]} ${c.get(Calendar.DAY_OF_MONTH)}, ${c.get(Calendar.YEAR)}." else null,
        ).joinToString(" ")
    }

    /** True for a number that changes by the hour, which Thunai can only look up in English. */
    fun wantsLive(q: String) = price.containsMatchIn(q) && goods.containsMatchIn(q) || sky.containsMatchIn(q) && q.length < 80 || news.containsMatchIn(q) && q.length < 60

    private val open = Regex("^(.{2,30}?)(?:\\s*(?:-?ஐ|-?ஐத்|app|ஆப்|அப்ளிகேஷன்))?\\s+(?:திற(?:ங்கள்|ங்க|க்கவும்|ந்து விடு)?|(?:open|ஓபன்) (?:பண்ணு|பண்ணுங்க|பண்ணுங்கள்|செய்|செய்யுங்கள்|செய்யவும்))$", RegexOption.IGNORE_CASE)
    private val apps = mapOf("யூடியூப்" to "YouTube", "வாட்ஸ்அப்" to "WhatsApp", "வாட்ஸப்" to "WhatsApp", "வாட்ஸாப்" to "WhatsApp", "கூகுள்" to "Google", "கூகிள்" to "Google", "கேமரா" to "Camera", "ஜிமெயில்" to "Gmail", "மேப்ஸ்" to "Maps", "மேப்" to "Maps", "செட்டிங்ஸ்" to "Settings", "கால்குலேட்டர்" to "Calculator", "பேஸ்புக்" to "Facebook", "இன்ஸ்டாகிராம்" to "Instagram")

    /** The app in "YouTube open பண்ணு" or "யூடியூப் திற". */
    fun app(q: String): String? = open.find(q.trim().trimEnd('.', '!', '?', ' '))?.groupValues?.get(1)?.trim()?.let { name -> apps[name.removeSuffix("ை")] ?: name.takeIf { n -> n.none { it in '\u0B80'..'\u0BFF' } } }

    private val DAYS = listOf("ஞாயிற்றுக்கிழமை", "திங்கட்கிழமை", "செவ்வாய்க்கிழமை", "புதன்கிழமை", "வியாழக்கிழமை", "வெள்ளிக்கிழமை", "சனிக்கிழமை")
    internal val MONTHS = listOf("ஜனவரி", "பிப்ரவரி", "மார்ச்", "ஏப்ரல்", "மே", "ஜூன்", "ஜூலை", "ஆகஸ்ட்", "செப்டம்பர்", "அக்டோபர்", "நவம்பர்", "டிசம்பர்")
}
