package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.maths.Sums
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SumsTest {
    private val story = "Meena tests boards for a small company in Chennai. On Monday her team tested 200 boards. 12 boards failed, because a clock was set wrong."

    /** Found on a phone: "What percent of the boards failed?" gave "12 of every 200". */
    @Test fun aPercentageIsWorkedOut() {
        val q = "What percent of the boards failed?"
        assertEquals(Sums.Kind.Percent, Sums.needed(q, listOf(story)))
        assertEquals("6%. That is 12 ÷ 200 × 100.", Sums.answer(Sums.Kind.Percent, " 12 / 200 * 100", story))
        // however the model writes it
        listOf("12/200*100 = 6.5", "Calculation: 12 / 200", "`(12 / 200) * 100`", "**12 ÷ 200 × 100**", "12 / 200 * 100\n\nExplanation: 12 of 200").forEach { assertTrue(it, Sums.answer(Sums.Kind.Percent, it, story)!!.startsWith("6%.")) }
        assertEquals("94%. That is (200 - 12) ÷ 200 × 100.", Sums.answer(Sums.Kind.Percent, "(200 - 12) / 200 * 100", story))
        // the text and the question in one message
        assertEquals(Sums.Kind.Percent, Sums.needed("$story\n\n$q", emptyList()))
        assertEquals(Sums.Kind.Percent, Sums.needed("We tested 200 boards and 12 failed. What percentage failed?", emptyList()))
    }

    /** The model gets the text and the question by themselves, also when both came in one message. */
    @Test fun theModelGetsOnlyTheText() {
        val q = "What percent of the boards failed?"
        for (c in listOf(Sums.chat(q, Sums.Kind.Percent, listOf(story)), Sums.chat("$story\n\n$q", Sums.Kind.Percent, emptyList()))) assertEquals("user" to "Text: $story\nQuestion: $q", c.last().let { it.first to it.second.replace(Regex("\n+"), "\n") })
        assertNull(Sums.answer(Sums.Kind.Percent, "0", story))
    }

    @Test fun numbersThatAreNotInTheTextAreNotTrusted() {
        listOf("5 / 40 * 100", "12 / 188 * 100", "NONE", "", "12", "about 6 percent", "12 of every 200").forEach { assertNull(it, Sums.answer(Sums.Kind.Percent, it, story)) }
        assertNull(Sums.answer(Sums.Kind.Percent, "12 / 0 * 100", "$story 0"))
    }

    @Test fun totalsDifferencesAndAverages() {
        val t = "The shop sold 1,250 boards in May, 2,300 in June and four hundred and fifty, that is 450, in July."
        assertEquals("4,000. That is 1,250 + 2,300 + 450.", Sums.answer(Sums.Kind.Total, "1,250 + 2,300 + 450", t))
        assertEquals("1,050. That is 2,300 - 1,250.", Sums.answer(Sums.Kind.Difference, "2300 - 1250", t)!!.replace("2300 - 1250", "2,300 - 1,250"))
        assertEquals("About 1,333.33. That is (1250 + 2300 + 450) ÷ 3.", Sums.answer(Sums.Kind.Average, "(1250 + 2300 + 450) / 3", t))
        assertEquals(Sums.Kind.Total, Sums.needed("How many boards were sold in total?", listOf(t)))
        assertEquals(Sums.Kind.Difference, Sums.needed("What is the difference between the boards sold in May and June?", listOf(t)))
    }

    @Test fun sumsInTheQuestionNeedNoModel() {
        mapOf(
            "What is 15% of 3,400?" to "510.", "15 percent of 3400 rupees" to "510.", "What percent of 200 is 12?" to "6%.", "What percent is 45 of 180?" to "25%.", "12 out of 200 in percent" to "6%.", "12 is what percentage of 200?" to "6%.", "percentage of 12 out of 200" to "6%.",
            "What is the average of 12, 15 and 18?" to "15.", "total of 1,250, 2,300 and 450" to "4,000.", "What is the sum of 10 20 30?" to "60.", "What is the difference between 120 and 75?" to "45.", "difference between 75 and 120" to "45.",
            "percentage increase from 80 to 100" to "25%.", "12 * 14" to "168.", "What is 100 / 8?" to "12.5.", "(3 + 4) × 2 = ?" to "14.", "What percent of 3 is 1?" to "About 33.33%.", "12.5% of 1,00,000 rupees" to "12,500.", "What is the total of ₹1,50,000 and ₹2,25,000?" to "3,75,000.",
        ).forEach { (q, a) -> assertTrue("$q -> ${Sums.direct(q)}", Sums.direct(q)?.startsWith("$a That is ") == true) }
    }

    @Test fun otherQuestionsAreLeftAlone() {
        listOf("What is the difference between insmod and modprobe?", "difference between USB 2 and USB 3", "How do I calculate a percentage?", "What does the total memory of 8 GB mean?", "2026-12-25", "24/7", "9876543210", "What is 5G?", "1.2.3", "What is the time?", "top 10", "Which command shows the total memory?").forEach { assertNull(it, Sums.direct(it)) }
        listOf("What is the difference between insmod and modprobe?", "Which command shows the total memory in Linux?", "How do I calculate the percentage?", "Who found the fault?", "Correct this: 12 percent of 200 boards is fail", "What is the total cost of ownership?").forEach { assertNull(it, Sums.needed(it, listOf(story))) }
        assertNull(Sums.needed("What percent of the boards failed?", emptyList()))
    }

    @Test fun calculatesInTheRightOrder() {
        assertEquals(14.0, Sums.evaluate("2 + 3 * 4")!!, 0.0); assertEquals(-5.0, Sums.evaluate("-(2 + 3)")!!, 0.0); assertEquals(2.0, Sums.evaluate("8 / 2 / 2")!!, 0.0)
        listOf("", "2 +", "(2 + 3", "1 / 0", "2 3)", "1..2").forEach { assertNull(it, Sums.evaluate(it)) }
    }
}
