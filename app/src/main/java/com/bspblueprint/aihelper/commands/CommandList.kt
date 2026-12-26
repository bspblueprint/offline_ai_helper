package com.bspblueprint.aihelper.commands

import kotlin.math.ln

/** One line of assets/commands.tsv: a command as it is typed, and what it does. */
class Command(val group: Group, val text: String, val what: String, words: String) {
    enum class Group(val title: String) { Linux("Linux"), UBoot("U-Boot"), Gdb("GDB") }

    /** What people call it: "insmod", "i2c probe", "/proc/interrupts". */
    val names: Set<String> = namesOf(text)
    /** GDB for a program on another machine, and for one on its own. */
    internal val needsServer = text.startsWith("gdbserver ")
    internal val joinsHere = text.startsWith("gdb -p ")
    /** The words it is found by, and how much each says about it. */
    internal val weights: Map<String, Double> = buildMap {
        Words.of(what).forEach { put(it, 0.6) }
        Words.of(text).forEach { put(it, 1.0) }
        Words.of(words).forEach { put(it, 1.0) }
    }

    private companion object {
        /** Tools whose second word says what they do. */
        val TWO = "ip mmc sf i2c env fdt gpio mtd nand ubi usb dm part info set target thread monitor systemctl make ls load mii mdio pci bootflow mkimage perf ethtool trace-cmd dtc modprobe dmesg coredumpctl".split(' ').toSet()
        /** They only show or write a file, or are a value: the file is the name then. */
        val AROUND = setOf("cat", "zcat", "echo", "ls", "watch", "mount")
        /** Said in every other question, so the name says nothing about what is asked. */
        val NEVER = setOf("gdb", "gcc", "openocd", "gdbserver")

        fun namesOf(text: String): Set<String> {
            val w = text.split(' ')
            val file = Regex("/(?:proc|sys)/[\\w/.*-]+").find(text)?.value
            return buildSet {
                if (file != null) { add(file); add(file.substringAfterLast('/')) }
                val head = w[0].substringAfterLast('/')
                if (head !in NEVER && (head !in AROUND || file == null)) add(head.substringBefore('.').takeIf { head.endsWith(".sh") || head.endsWith(".pl") || Regex("m[dw]\\.l").matches(head) } ?: head)
                if (head in TWO && w.size > 1) add("$head ${w[1]}")
            }.filter { it.isNotBlank() }.map { it.lowercase() }.toSet()
        }
    }
}

/** Turns a question into the words that count. */
internal object Words {
    private val joined = listOf(
        "u[ -]?boot" to "uboot", "core[ -]?(?:dump|file)s?" to "coredump", "device[ -]?tree" to "devicetree", "break[ -]?point" to "breakpoint", "watch[ -]?point" to "watchpoint", "back[ -]?trace" to "backtrace",
        "call stack|stack trace" to "backtrace", "k[ -]gdb" to "kgdb", "gdb[ -]server" to "gdbserver", "i2c[ -]?tools" to "i2c", "file ?systems?" to "filesystem", "environment" to "env", "command[ -]?line" to "cmdline",
        "boot ?loader" to "uboot", "e[ -]?mmc" to "emmc", "sd[ -]?card" to "sdcard", "wi-?fi" to "wifi", "real[ -]time" to "realtime", "open ?ocd" to "openocd", "root ?fs" to "rootfs", "dead ?lock" to "deadlock", "multi-?arch" to "multiarch", "multi[ -]?thread(?:ed|ing)?" to "threads",
    ).map { (a, b) -> Regex("\\b(?:$a)", RegexOption.IGNORE_CASE) to b }

    private val same = mapOf(
        "display" to "show", "see" to "show", "view" to "show", "list" to "show", "prints" to "show", "print" to "show", "check" to "show", "look" to "show", "shows" to "show", "dump" to "show",
        "variable" to "var", "load" to "load", "insert" to "load", "unload" to "remove", "delete" to "remove", "erase" to "erase", "log" to "log", "message" to "log", "flash" to "flash", "adapter" to "bus", "disk" to "disk",
        "address" to "addr", "register" to "reg", "restart" to "reset", "reboot" to "reset", "launch" to "start", "begin" to "start", "attach" to "attach", "stopped" to "stop", "halt" to "stop", "modify" to "change", "edit" to "change", "changed" to "change", "loaded" to "load", "saved" to "save", "running" to "run", "runs" to "run", "open" to "open", "opened" to "open", "enabled" to "enable",
        "program" to "app", "application" to "app", "interrupt" to "irq", "ram" to "memory", "assembly" to "disassemble", "disassembly" to "disassemble", "stack" to "backtrace", "bt" to "backtrace", "ethernet" to "eth", "eth0" to "eth",
        "permanently" to "save", "persistent" to "save", "permanent" to "save", "store" to "save", "keep" to "save", "driver" to "module", "previous" to "previous", "last" to "previous", "crashed" to "crash", "panic" to "crash", "segfault" to "crash",
        "configuration" to "config", "setting" to "config", "speed" to "speed", "usage" to "use", "used" to "use", "uses" to "use", "pinmux" to "pinmux", "connected" to "connect", "sdcard" to "mmc", "emmc" to "mmc", "host" to "host",
        "decompile" to "decompile", "folder" to "directory", "uart" to "serial", "partitions" to "partition", "remotely" to "remote", "analyse" to "open", "analyze" to "open",
    )
    private val noise = (
        "a an the of in on to for from with by at as is are was were be been it its this that these those my your our me i you we he she they and or not no if so do does did done can could would should will shall may " +
            "what which who whom whose when where why how give tell say explain please want need way use using know let get got have has had there here all any some each every one ones command commands thing linux uboot gdb " +
            "just only also then than them their about out up down now new current own right exactly mean means called call make made between difference different vs versus both same work works working help " +
            "hey hi ok okay thunai show name number shell terminal type enter run embedded system board target debug debugging pannu panna pannuvathu panrathu enna enga epdi eppadi eppad parkurathu paakurathu pakrathu parkka paakka irukku sollu vendum"
        ).split(' ').toSet()
    private val token = Regex("[a-z0-9_+][a-z0-9_+./-]*")

    fun plain(s: String): String { var t = s.lowercase(); for ((a, b) in joined) t = a.replace(t, b); return t }
    private fun stem(w: String): String {
        val s = when {
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 5 && (w.endsWith("sses") || w.endsWith("xes") || w.endsWith("ches") || w.endsWith("shes") || w.endsWith("buses")) -> w.dropLast(2)
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") -> w.dropLast(1)
            w.length > 6 && w.endsWith("ing") -> w.dropLast(3).let { if (it.length > 3 && it[it.lastIndex] == it[it.lastIndex - 1] && it.last() !in "sl") it.dropLast(1) else it }
            else -> w
        }
        return same[s] ?: same[w] ?: s
    }
    /** All words of [s], also those that say little. */
    fun raw(s: String): List<String> = token.findAll(plain(s)).map { it.value.trimEnd('.', '-', '/') }.filter { it.isNotEmpty() }.toList()
    fun of(s: String): Set<String> = raw(s).filter { it !in noise }.map(::stem).filter { it !in noise && it.length > 1 }.toSet()
}

/**
 * Finds the commands that fit a question, so that the model only has to explain them: a small model mixes up command names. It is a plain
 * search through a small list, done in about a millisecond, and in doubt it finds nothing.
 */
class CommandList(lines: Sequence<String>) {
    val all: List<Command> = lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { l ->
        val f = l.split('\t'); require(f.size == 5) { "not five fields: $l" }
        Command(when (f[0]) { "linux" -> Command.Group.Linux; "uboot" -> Command.Group.UBoot; "gdb" -> Command.Group.Gdb; else -> error("no such group: $l") }, f[1], f[2], f[3])
    }.toList()

    private val rarity: Map<String, Double> = buildMap<String, Int> { all.forEach { c -> c.weights.keys.forEach { merge(it, 1, Int::plus) } } }.mapValues { (w, n) -> ln(1.0 + all.size.toDouble() / n) * if (w == "show" || w == "find") 0.7 else 1.0 }
    private val unknown = ln(1.0 + all.size / 4.0)

    private fun group(plain: String): Command.Group? = when {
        gdb.containsMatchIn(plain) -> Command.Group.Gdb
        "uboot" in plain -> Command.Group.UBoot
        linux.containsMatchIn(plain) -> Command.Group.Linux
        debugging.containsMatchIn(plain) -> Command.Group.Gdb
        else -> null
    }

    /** The commands for [question], the best first, or none. [before] is the question before it: "and how do I save it?" goes on with the same subject. */
    fun find(question: String, before: String? = null): List<Command> {
        val q = question.trim()
        if (q.length > 300 || q.count { it == '\n' } > 1 || other.containsMatchIn(q)) return emptyList()
        val plain = Words.plain(q)
        val said = group(plain)
        val group = said ?: before?.takeIf { it.length < 300 && find(it).isNotEmpty() }?.let { group(Words.plain(it)) }
        val raw = Words.raw(q)
        // "how do I use GDB?" says nothing else: then the few commands to begin with
        val words = Words.of(q).ifEmpty { if (said != null && raw.size > 2) setOf("basic") else emptySet() }

        val here = all.filter { said == null || it.group == group }
        fun score(c: Command): Double {
            var got = 0.0; var of = 0.0
            for (w in words) { val r = rarity[w] ?: unknown; of += r; got += r * (c.weights[w] ?: 0.0) }
            return if (of == 0.0) 0.0 else got / of
        }
        // of two that fit alike the first in the file comes first
        val order = compareByDescending<Pair<Command, Double>> { it.second }

        // Named itself: "what is bootcmd?", "insmod or modprobe?", "the finish command".
        val padded = " " + raw.joinToString(" ") + " "
        fun isNamed(n: String) = " $n " in padded && (n !in common && ' ' !in n || group != null && asName(n).containsMatchIn(plain))
        val named = here.filter { c -> c.names.any(::isNamed) }
        if (named.isNotEmpty()) {
            val by = named.groupBy { c -> c.names.filter(::isNamed).maxBy { it.length } }
            val names = by.keys.filter { k -> by.keys.none { it != k && " $k " in " $it " } }
            if (names.size <= 3) return names.map { k -> by.getValue(k).map { it to score(it) }.sortedWith(order).first().first }
        }

        if (words.isEmpty() || !intent.containsMatchIn(plain) || group == null && !topic.containsMatchIn(plain)) return emptyList()
        val wanted = group ?: Command.Group.Linux
        // GDB joins a program on the same machine by itself, and one on a board through gdbserver: both at once made the model take the wrong one
        val far = elsewhere.containsMatchIn(plain) || said == null && before != null && elsewhere.containsMatchIn(Words.plain(before))
        val ranked = all.filter { it.group == wanted && (if (far) !it.joinsHere else !it.needsServer) }.map { it to score(it) }
            .filter { (c, s) -> s >= ENOUGH && words.count { it in c.weights } >= minOf(2, words.size) }.sortedWith(order)
        val top = ranked.firstOrNull()?.second ?: return emptyList()
        return ranked.takeWhile { it.second >= top * NEAR }.take(if ("basic" in words) 4 else 3).map { it.first }
    }

    private companion object {
        const val ENOUGH = 0.6
        const val NEAR = 0.96
        private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)
        val gdb = r("\\b(?:k?gdb|gdbserver|openocd|coredumps?)\\b")
        /** The program that GDB looks at runs on another machine. */
        val elsewhere = r("\\b(?:boards?|gdbserver|remote(?:ly)?|targets?|over (?:the )?(?:network|ethernet|tcp|lan|wifi)|another (?:machine|computer|device)|raspberry|beaglebone)\\b|போர்ட|பலகை")
        val debugging = r("\\b(?:breakpoints?|watchpoints?|backtraces?|vmlinux)\\b")
        val linux = r("\\b(?:linux|bash|shell|terminal|ubuntu|debian|oops)\\b")
        /** What the list is about. Without one of these words a question has to name Linux, U-Boot or GDB, or the command itself. */
        val topic = r("\\b(?:i2c|spi|spidev|gpios?|pinctrl|pinmux|uart|serial|usb|pcie?|kernel|dmesg|modules?|drivers?|devicetree|dtbo?|dtso?|overlay|irqs?|interrupts?|mtd|nand|nor|mmc|emmc|sdcard|partitions?|mount|filesystem|rootfs|ext4|" +
            "ftrace|perf|strace|syscalls?|system calls?|sysrq|oops|debugfs|sysfs|regulators?|ethernet|eth0|systemd|probe|boot|deferred|board|network|dynamic debug|threads?|process(?:es)?|pid|jtag|swd|tftp|yocto|cpu|cmdline|command)\\b")
        /** Asks how something is done, and not what something is. */
        val intent = r("\\bcommands?\\b|\\bhow (?:do|can|to|should|would|could|will)\\b|\\bepp?ad[iy]\\b|\\bpann?(?:u|a)\\w*|\\bset ?up\\b|எப்படி|எவ்வாறு|கமாண்ட்|கட்டளை|காட்ட|பார்க்க|^(?:please |can you |could you )?(?:show|list|see|print|read|write|set|find|check|scan|dump|enable|disable|turn|load|unload|remove|mount|unmount|" +
            "erase|flash|copy|boot|start|stop|attach|connect|measure|trace|record|follow|decompile|compile|build|convert|apply|capture|open|get|give|which|save|delete|change|debug|step|reset|test|kill|run|ping)\\b")
        /** An ordinary word that is meant as a command: "the finish command", "what does step do", "break and tbreak". */
        fun asName(n: String): Regex { val e = Regex.escape(n); return r("\\b$e command\\b|\\bcommand $e\\b|`$e`|^$e\\b.{0,12}$|\\bwhat (?:is|does|are) (?:the )?$e\\b(?! \\w+ing)|\\b(?:between|difference of) $e\\b|\\b$e (?:and|or|vs) \\w+ in\\b|\\b(?:and|or|vs) $e(?: in\\b|\\W*$)") }
        /** Asks about words, or for something to be written: the list has nothing for that. */
        val other = r("\\b(?:grammar|grammatically|rephrase|reword|rewrite|proofread|translate|sentence|professional(?:ly)?|formal(?:ly)?|polite(?:ly)?|e-?mail|resume|interview|spelling)\\b|" +
            "\\bcorrect (?:this|my|the|it)\\b|\\b(?:write|create|make|give)\\b.{0,40}\\b(?:driver|program|function|code|class|letter|quiz|table)\\b|\\bis (?:it|this|that) (?:right|correct|true)\\b|\\b(?:yocto|bitbake|recipe|buildroot)\\b")
        /** Ordinary words that are also the names of commands. They count only when the question speaks of Linux, U-Boot or GDB. */
        val common = ("run start next step finish continue load list print display watch break reset boot source help version delete frame top free kill mount make install blame control trace state scan file core thread layout monitor " +
            "handle address name parameters debug less more date time test base size part read write save env gpio usb pci mmc nand mtd ubi i2c spi sf ls cp mv cat dhcp ping route devices rescan new_device gpio.0 load command board uboot " +
            "gpio host clear set info target cmdline maps status core_pattern interrupts version perf ip dm ps ss df du scp md mw nm mm bootflow vmlinux local x u-boot loady resume script parameter find date tail uptime chmod tar").split(' ').toSet()
    }
}
