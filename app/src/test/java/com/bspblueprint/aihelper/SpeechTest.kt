package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.voice.SpeechFeed
import com.bspblueprint.aihelper.voice.SpokenText
import com.bspblueprint.aihelper.voice.Tongue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the voice gets to read: every word, in English and in Tamil. */
class SpeechTest {
    private fun said(s: String) = SpokenText.sentences(s)
    private fun streamed(s: String): List<String> { val f = SpeechFeed(); return Regex("\\S+\\s*").findAll(s).flatMap { f.feed(it.value) }.toList() + f.finish() }

    /** Found on a phone: only "200 ... 12" was said, which sounded like 212. */
    @Test fun tamilIsReadWhole() {
        val t = "மொத்தம் 200 பலகைகளில் 12 தோல்வியடைந்தன."
        assertEquals(listOf(t), said(t)); assertEquals(listOf(t), streamed(t))
        // the sign for the vowel at the end of a word is a part of it
        assertEquals(listOf("இது ஒரு பலகை", "அவை"), said("**இது ஒரு பலகை**\n(அவை)"))
        assertEquals(listOf("தாமதம் 50 மில்லி விநாடிகள்."), said("தாமதம் 50 மில்லி விநாடிகள்."))
    }

    @Test fun eachSentenceHasItsLanguage() {
        val l = said("The board failed. பலகை வேலை செய்யவில்லை. Check the kernel log. In Tamil it is நன்றி.\n1. முதலில் பாருங்கள்.\n2. Then restart.")
        assertEquals(listOf("The board failed.", "பலகை வேலை செய்யவில்லை.", "Check the kernel log.", "In Tamil it is நன்றி.", "1. முதலில் பாருங்கள்.", "2. Then restart."), l)
        assertEquals(listOf(Tongue.English, Tongue.Tamil, Tongue.English, Tongue.Tamil, Tongue.Tamil, Tongue.English), l.map { Tongue.of(it) })
        assertEquals(null, Tongue.of("200"))
        assertEquals(l, streamed("The board failed. பலகை வேலை செய்யவில்லை. Check the kernel log. In Tamil it is நன்றி.\n1. முதலில் பாருங்கள்.\n2. Then restart."))
    }

    /** Found on a phone: the screen said "50 milliseconds" and the voice only "50". */
    @Test fun unitsAreNeverSkipped() {
        listOf("The delay is 50 milliseconds.", "The delay is 50 ms.", "The delay is 50ms.", "The delay is 50\u00a0ms.", "The delay is 50\u202fms.", "The delay is 50\u00a0milliseconds.", "The delay is **50 ms**.", "The delay is `50 ms`.", "The delay is 50-ms.").forEach {
            assertEquals(it, listOf("The delay is 50 milliseconds."), said(it)); assertEquals(it, "The delay is 50 milliseconds.", streamed(it).joinToString(" "))
        }
        mapOf("100 MHz" to "100 megahertz", "5 mA" to "5 milliamps", "3.3V" to "3.3 volts", "10 µs" to "10 microseconds", "10 \u03bcs" to "10 microseconds", "the clock in MHz" to "the clock in megahertz", "85°C" to "85 degrees Celsius", "6%" to "6 percent", "1,200 MB/s" to "1,200 megabytes per second",
            "eMMC" to "E M M C", "U-Boot" to "U Boot", "the u-boot prompt" to "the U Boot prompt", "/dev/i2c-1" to "/dev/i2c-1", "I2C at 0x48" to "I2C at 0x48", "12 ÷ 200 × 100" to "12 divided by 200 times 100", "200 - 12" to "200 minus 12", "₹1,250" to "₹1,250", "₹500 for 1 gram (24 carat), unchanged." to "₹500 for 1 gram, 24 carat, unchanged.", "200 boards were tested (the start)." to "200 boards were tested, the start.", "(12 + 15) ÷ 3" to "12 + 15 divided by 3", "us and them" to "us and them", "I am 5 A" to "I am 5 A").forEach { (w, s) -> assertEquals(w, listOf(s), said(w)) }
        assertEquals(listOf("தாமதம் 50 milliseconds, 6%."), said("தாமதம் 50 ms, 6%."))
    }

    /** Found on a phone: "${loadaddr}" was sent as "${loadaddr." and "${kernel_addr_r}" as "${kernel addr r". */
    @Test fun namesOfUBootAreSaidCleanly() {
        mapOf(
            "It loads Image at the address in `\${loadaddr}`." to "It loads Image at the address in load address.",
            "The kernel is at `\${kernel_addr_r}` and the Device Tree Blob at `\${fdt_addr_r}`." to "The kernel is at kernel address r and the Device Tree Blob at fdt address r.",
            "Set `ipaddr` and `serverip` first." to "Set IP address and serverip first.", "\$loadaddr is set." to "load address is set.", "make -j\$(nproc) builds it" to "make dash jnproc builds it", "\$HOME and \$3,646.70" to "HOME and \$3,646.70",
            "The addr is wrong." to "The address is wrong.", "A baddraw stays." to "A baddraw stays.",
            "`i2cdetect -l` lists the buses." to "i2cdetect dash l lists the buses.", "Use `dtc -I dtb -O dts` here." to "Use dtc dash I dtb dash O dts here.", "`-l` lists them." to "dash l lists them.", "The option (`-y`) skips the question." to "The option, dash y, skips the question.", "gdbserver --attach :2345" to "gdbserver dash dash attach 2345",
            "`cat /sys/kernel/debug/devices_deferred`" to "cat /sys/kernel/debug/devices deferred", "It is -5 now, a well-known value - the lowest." to "It is -5 now, a well-known value the lowest.",
        ).forEach { (w, s) -> assertEquals(w, listOf(s), said(w)); assertEquals(w, s, streamed(w).joinToString(" ")) }
        assertEquals(listOf("i2cdetect dash l command Linux-ல் I2C bus-களை பட்டியலிடும்."), said("i2cdetect -l command Linux-ல் I2C bus-களை பட்டியலிடும்."))
        // a list is a list, also without a space after its dash
        assertEquals(listOf("Check the clock", "Check the reset"), said("-Check the clock\n- Check the reset"))
    }

    /** Whatever is on the screen outside of code, each of its words reaches the voice. */
    @Test fun aSlashInARatioIsNotSaid() {
        assertEquals(listOf("ITC's P E ratio is 19.7:", "the price is 19.7 times the profit of a year."), said("ITC's P/E ratio is 19.7: the price is 19.7 times the profit of a year."))
    }

    @Test fun noWordIsLost() {
        val t = "The eMMC runs at 200 MHz in HS400 mode, and U-Boot reads it with `mmc read`. Set bootdelay=3, then type `printenv`: it lists *all* variables (e.g. bootcmd). Load it at 0x48000000; the i2c-bus needs 4.7 kΩ pull-ups. பலகை 12 தோல்வி; the rest (188) passed!"
        for (l in listOf(said(t), streamed(t))) {
            val all = l.joinToString(" ").lowercase()
            listOf("e m m c", "200 megahertz", "hs400", "u boot", "mmc read", "bootdelay=3", "printenv", "all", "variables", "bootcmd", "0x48000000", "i2c-bus", "4.7 kilo ohms", "pull-ups", "பலகை", "12", "தோல்வி", "188", "passed").forEach { assertTrue("$it in: $all", it in all) }
        }
    }
}
