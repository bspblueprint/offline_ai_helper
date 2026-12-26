package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.commands.Command.Group
import com.bspblueprint.aihelper.commands.CommandList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CommandListTest {
    private fun file(name: String) = listOf(File(name), File("app/$name")).first { it.exists() }
    private val list = file("src/main/assets/commands.tsv").useLines { CommandList(it) }
    private fun first(q: String, before: String? = null) = list.find(q, before).firstOrNull()?.let { "${it.group.title}: ${it.text}" }

    @Test fun everyEntryIsWhole() {
        assertTrue("${list.all.size}", list.all.size > 200)
        Group.entries.forEach { g -> assertTrue("$g", list.all.count { it.group == g } > 40) }
        assertEquals("a command twice", emptyList<String>(), list.all.groupBy { it.group to it.text }.filter { it.value.size > 1 }.keys.map { it.second })
        val lines = file("src/main/assets/commands.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        assertEquals("no source", emptyList<String>(), lines.filter { l -> l.any { it.isBlank() || it != it.trim() } }.map { it[1] })
        // the model reads it before each answer, and it is said aloud
        assertEquals("too long", emptyList<String>(), list.all.filter { it.what.length > 230 }.map { it.text })
    }

    /** What is asked, and the command that must come first. */
    @Test fun findsTheRightCommand() {
        val cases = file("src/test/resources/commands.tsv").readLines().filter { it.isNotBlank() }.map { it.split('\t') }
        val wrong = cases.filter { (want, q) -> first(q) != want }.map { (want, q) -> "$q -> ${first(q)}, not $want" }
        println("command list: ${cases.size - wrong.size} of ${cases.size} right")
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun aFollowUpKeepsItsSubject() {
        assertEquals("U-Boot: saveenv", first("And how do I save the variable permanently?", "Which U-Boot command changes a variable?"))
        assertEquals("GDB: info threads", first("How do I list the threads?", "How do I attach GDB to a running process?"))
    }

    /** One way to join a running program, not both: the model took the one for a board when it was given both. */
    @Test fun joinsAProgramHereOrOnTheBoard() {
        fun found(q: String, before: String? = null) = list.find(q, before).map { it.text }
        assertEquals(listOf("gdb -p 1234"), found("How do I attach GDB to a running process?"))
        assertEquals(listOf("gdbserver --attach :2345 1234"), found("How do I attach GDB to a running process on my board?"))
        assertEquals(listOf("gdbserver --attach :2345 1234"), found("How do I attach to a running process?", "How do I debug a program on my board with gdbserver?"))
        assertEquals(listOf("gdb -p 1234"), found("How do I attach to a running process?", "How do I open a core dump in GDB?"))
        // what gave two commands before still does
        assertEquals(listOf("gdbserver :2345 ./app", "target remote 192.168.1.50:2345"), found("How do I debug a program on my board with gdbserver?"))
        assertEquals(listOf("kgdboc=ttyS0,115200 kgdbwait", "echo ttyS0 > /sys/module/kgdboc/parameters/kgdboc"), found("How do I debug the Linux kernel with KGDB over the serial port?"))
        assertEquals(listOf("lx-symbols", "add-symbol-file mydriver.ko 0xffffffc000a50000"), found("How do I load the symbols of a kernel module in GDB?"))
    }

    @Test fun staysOutOfOtherQuestions() {
        // the daily questions of the router: only those on the subject may find something
        val daily = file("src/test/resources/routes.tsv").readLines().map { it.split('\t')[1] }.filter { list.find(it).isNotEmpty() }
        println("daily questions with a command: $daily")
        assertTrue("$daily", daily.all { Regex("Linux|U-Boot|kernel|I2C|GPIO|command|insmod|modprobe|debug", RegexOption.IGNORE_CASE).containsMatchIn(it) })
        listOf(
            "What is I2C?", "How does SPI work?", "Explain device tree", "What is a kernel panic?", "How do I cook rice?", "How to improve my English", "How can I check my phone's memory?", "How do I set an alarm?",
            "How do I break a bad habit?", "How do I stop a process of overthinking", "Open YouTube", "How do I start a new service business", "How do I check gold price", "Fix the I2C timeout issue on my board",
            "Write a kernel module that prints hello", "Correct this sentence: the board are not booting in U-Boot", "Make it professional: run the test again", "How many boards of directors can a company have?",
            "How do I play a board game?", "Which network should I choose, Jio or Airtel?", "What does step mean?", "How do I run faster", "What is the best way to run every morning?", "இந்தியாவின் தலைநகரம் எது", "எனக்கு தூக்கம் வரவில்லை என்ன செய்வது", "",
            "How do I load the washing machine?", "How do I start the car?", "Tell me a story about a boat", "Convert 50 ms to seconds.",
        ).forEach { assertEquals(it, emptyList<String>(), list.find(it).map { c -> c.text }) }
    }

    @Test fun itTakesNoTime() {
        val q = "How do I see the kernel log in Linux?"
        repeat(200) { list.find(q) }
        val began = System.nanoTime(); repeat(100) { list.find(q) }
        val ms = (System.nanoTime() - began) / 1e8
        println("command list: %.2f ms a question".format(ms))
        assertTrue("$ms ms", ms < 20)
    }
}
