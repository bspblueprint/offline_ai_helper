package com.bspblueprint.aihelper.voice

/** Puts right what speech to text usually mishears in technical talk: it writes "U Art" for UART and "colonel panic" for kernel panic. */
object HeardText {
    private fun r(pattern: String, to: String) = Regex(pattern, RegexOption.IGNORE_CASE) to to

    private val fixes = listOf(
        r("\\b(?:i|eye) (?:two|to|too|2|squared) (?:c|see)\\b", "I2C"),
        r("\\bu[ -]?boot\\b", "U-Boot"),
        r("\\b(the|my|flash|build|in|from) you boot\\b", "$1 U-Boot"),
        r("\\b(?:u|you) art\\b", "UART"),
        r("\\b(?:d|dee)[ -]?(?:message|mesg)\\b", "dmesg"),
        r("\\bcolonel(?= (?:panic|log|module|driver|source|version|build|command|message|config|image|crash|space|tree|thread))", "kernel"),
        r("\\b(linux|the latest) colonel\\b", "$1 kernel"),
        r("\\b(?:the|device) vice (?:tree|three)\\b", "the device tree"),
        r("\\b(?:devised?|device|advice) (?:tree|three|free)\\b", "device tree"),
        r("\\b(?:yok|yac|yoc|yak)to\\b", "Yocto"),
        r("\\bbuild root\\b", "Buildroot"),
        r("\\bbit bake\\b", "BitBake"),
        r("\\bdef config\\b", "defconfig"),
        r("\\bmenu config\\b", "menuconfig"),
        r("\\be mmc\\b", "eMMC"),
        r("\\broot f ?s\\b", "rootfs"),
        r("\\byou ?tube\\b", "YouTube"),
        r("\\bwhat(?:'?s|s) ?app\\b", "WhatsApp"),
        r("\\b(open|start|launch) what(?:'?s| is) up\\b", "$1 WhatsApp"),
    )
    /** Letters said one by one: "G P I O". */
    private val spelled = Regex("\\b[A-Z](?:[ .-][A-Z]\\b\\.?){2,}")
    private val sounds = Regex("\\[[^]]*]|\\([^)]*\\)")

    fun fix(heard: String): String {
        var t = heard.replace(sounds, "").replace(Regex("\\s+"), " ").trim()
        t = spelled.replace(t) { m -> m.value.filter { it.isLetter() } + if (m.value.endsWith(".") && m.range.last == t.lastIndex) "." else "" }
        for ((from, to) in fixes) t = from.replace(t, to)
        return t
    }
}
