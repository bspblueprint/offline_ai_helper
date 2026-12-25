package com.bspblueprint.aihelper.tpu

import com.bspblueprint.aihelper.llm.Checks

/** The same questions for both sides. [right] only looks for what must be in the answer; without it the answer is for reading. */
class TpuQuestion(val title: String, val ask: String, val expected: String, val right: ((String) -> Boolean)? = null)

object TpuQuestions {
    private fun has(vararg words: String): (String) -> Boolean = { a -> words.any { Checks.right(a, it) } }
    private fun tamil(a: String) = a.count { it in '\u0B80'..'\u0BFF' } > 5
    /** Half of the list that the speed test uses: about 1,300 tokens. */
    private val table = Checks.table.lines().take(60).joinToString("\n")
    private val address = table.lines().first { it.startsWith("I2C6 ") }.split(' ')[2].removePrefix("0x")

    val ALL = listOf(
        TpuQuestion("Explaining", Checks.SPEED, "A mutex lets the waiting task sleep, a spinlock keeps it running in a loop. Spinlocks are for short sections and interrupts."),
        TpuQuestion("Linux command", "Which Linux command shows the kernel messages? Reply with the command only.", "dmesg", has("dmesg", "journalctl -k")),
        TpuQuestion("U-Boot command", "Which U-Boot command shows all environment variables? Reply with the command only.", "printenv", has("printenv", "env print")),
        TpuQuestion("Copying numbers", Checks.short[0].first, Checks.short[0].second, has(Checks.short[0].second)),
        TpuQuestion("Adding", "What is 17 + 26? Reply with the number only.", "43", has("43")),
        TpuQuestion("Grammar", "Correct this sentence: She don't has any idea about this bug.", "She doesn't have any idea about this bug.", has("doesn't have any idea", "doesn’t have any idea", "does not have any idea")),
        TpuQuestion("Work email", "Write this politely for a work email, in one or two sentences: Your patch broke the build. Fix it now.", "A polite request that keeps both facts: the patch broke the build, and a fix is needed soon."),
        TpuQuestion("Tamil", "Translate to Tamil: The meeting is at 10 AM tomorrow.", "Like: நாளை காலை 10 மணிக்கு கூட்டம்.", ::tamil),
        TpuQuestion("Long text", "The devices of a board:\n$table\n\nIn the list, what is the base address of I2C6? Reply with the address only.", "0x$address", has(address)),
    )
}
