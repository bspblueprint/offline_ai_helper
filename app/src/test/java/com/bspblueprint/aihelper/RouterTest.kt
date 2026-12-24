package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.llm.Fit
import com.bspblueprint.aihelper.llm.Models
import com.bspblueprint.aihelper.phone.AppName
import com.bspblueprint.aihelper.phone.AppNames
import com.bspblueprint.aihelper.phone.PhoneFacts
import com.bspblueprint.aihelper.phone.PhoneNow
import com.bspblueprint.aihelper.route.Kind
import com.bspblueprint.aihelper.route.Router
import com.bspblueprint.aihelper.web.Lookup
import com.bspblueprint.aihelper.web.WebQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.TimeZone

class RouterTest {
    private fun file(path: String) = listOf(File(path), File("app/$path")).first { it.exists() }
    private val router = Router(file("src/main/assets/router.bin").inputStream())

    /** Sentences that the router wasn't trained with. The spoken ones went through a computer voice and the app's speech to text. */
    private fun score(name: String, atLeast: Double, sureAtLeast: Double) {
        val all = file("src/test/resources/router-$name.tsv").readLines().map { it.split('\t') }.map { (k, s) -> Triple(k, s, router.guess(s)) }
        fun right(l: List<Triple<String, String, com.bspblueprint.aihelper.route.Guess>>) = l.count { it.first == it.third.kind.name.lowercase() } * 100.0 / l.size
        val sure = all.filter { it.third.sure }
        println("router, $name: %.1f%% of ${all.size} right; sure of ${sure.size}, %.1f%% of those right".format(right(all), right(sure)))
        assertTrue("${right(all)}", right(all) >= atLeast)
        assertTrue("${right(sure)}", right(sure) >= sureAtLeast)
    }

    @Test fun typedSentences() = score("typed", 94.0, 99.5)
    @Test fun spokenSentences() = score("spoken", 86.0, 99.0)

    /** Everyday questions that hold a word like "time" or "open" must not get the clock or an app. */
    @Test fun everydayQuestionsGoToTheModel() {
        listOf("How can I lose weight safely?", "What is a good gift for my mother?", "How do I change a tyre?", "How do I open a bank account?", "How do I open a tight jar?", "How much time does rice take to cook?", "What is the best time to exercise?",
            "When should I water my plants?", "How do I calm a crying baby?", "What to do when a phone gets wet?", "Explain democracy to a child").forEach {
            val g = router.guess(it); assertFalse("$it: $g", g.surely(Kind.App, Kind.Phone, Kind.Notes))
        }
    }

    @Test fun nonsenseIsNotSure() {
        listOf("", "?", "...", "qwrt zxcv", "\u0ba8\u0bc7\u0bb0\u0bae\u0bcd").forEach { assertFalse(it, router.guess(it).sure) }
    }

    private val now = PhoneNow(1_798_113_600_000, TimeZone.getTimeZone("Asia/Kolkata"), false, battery = 62, freeStorage = 20_500_000_000, storage = 128_000_000_000, model = "realme RMX1901", android = "11")

    @Test fun phoneQuestionsAreAnsweredWithoutTheModel() {
        mapOf(
            "What is the time now?" to "It is 5:30 PM.", "Time enna aachu" to "It is 5:30 PM.", "What's the time in my phone" to "It is 5:30 PM.", "Today which day?" to "Today is Thursday, 24 December 2026.",
            "What is the dime?" to "It is 5:30 PM on Thursday, 24 December 2026.", "what day will it be tomorrow" to "Tomorrow is Friday, 25 December 2026.", "battery level of my phone" to "The battery is at 62%, not charging.",
            "Which Android version is running on this phone?" to "This phone is a realme RMX1901 with Android 11.", "at what time is my alarm" to "No alarm is set.",
        ).forEach { (q, a) -> assertEquals(q, a, PhoneFacts.answer(q, now)) }
    }

    @Test fun findsAnAppNamedAnywhere() {
        val apps = listOf("Google Maps", "Google", "YouTube", "X").map { AppName(it, it) }
        assertEquals("Google Maps", AppNames.namedIn("I want to use Google Maps, open it", apps)?.label)
        assertNull(AppNames.namedIn("open the x file", apps))
    }

    @Test fun aLikelyLookupStillKeepsPrivateThingsHere() {
        assertEquals(Lookup.Fact("petrol price in Chennai", true), WebQuestion.of("petrol price in Chennai", likely = true))
        assertNull(WebQuestion.of("petrol price in Chennai"))
        listOf("price of my house", "the kernel driver error", "mail to a@b.com", "9876543210").forEach { assertNull(it, WebQuestion.of(it, likely = true)) }
    }

    @Test fun theBiggerModelNeedsRoomBesideTheEverydayOne() {
        val small = Models.QWEN_15B; val both = listOf(small, Models.LLAMA_3B, Models.PHI_4_MINI)
        assertEquals(Models.PHI_4_MINI, Fit.bigger(small, both, 4_500_000_000, null))
        assertEquals(Models.LLAMA_3B, Fit.bigger(small, both, 3_600_000_000, null))
        assertNull(Fit.bigger(small, both, 2_500_000_000, null))
        assertNull("nothing bigger on the phone", Fit.bigger(small, listOf(small, Models.LLAMA_1B), 6_000_000_000, null))
        assertEquals("already loaded", Models.LLAMA_3B, Fit.bigger(small, listOf(small, Models.LLAMA_3B), 1_000_000_000, Models.LLAMA_3B))
        assertNull("a big one is the everyday one", Fit.bigger(Models.PHI_4_MINI, both, 6_000_000_000, null))
    }

    @Test fun autoKeepsASmallModelLoaded() {
        val all = Models.all
        assertEquals("Phi was picked before", Models.QWEN_15B, Fit.everyday(Models.PHI_4_MINI, all))
        assertEquals("a small one that was picked stays", Models.LLAMA_1B, Fit.everyday(Models.LLAMA_1B, all))
        assertEquals("nothing else there", Models.PHI_4_MINI, Fit.everyday(Models.QWEN_15B, listOf(Models.PHI_4_MINI)))
        assertEquals(Models.QWEN_05B, Fit.everyday(Models.PHI_4_MINI, listOf(Models.PHI_4_MINI, Models.LLAMA_3B, Models.QWEN_05B)))
        assertNull(Fit.everyday(Models.QWEN_15B, emptyList()))
        assertEquals("the quicker one with 2 fast cores", Models.LLAMA_1B, Fit.everyday(Models.PHI_4_MINI, all, fastCores = 2))
        assertEquals("but not over a small one that was picked", Models.QWEN_15B, Fit.everyday(Models.QWEN_15B, all, fastCores = 2))
    }

    @Test fun autoLeavesOutAModelThatIsTooHeavy() {
        val all = Models.all
        // 2 fast cores, as in a Realme X; 4, as in a Pixel 9a
        assertEquals(Models.LLAMA_3B, Fit.bigger(Models.QWEN_15B, all, 6_000_000_000, null, fastCores = 2))
        assertNull(Fit.bigger(Models.QWEN_15B, listOf(Models.QWEN_15B, Models.PHI_4_MINI), 6_000_000_000, null, fastCores = 2))
        assertEquals(Models.PHI_4_MINI, Fit.bigger(Models.QWEN_15B, all, 6_000_000_000, null, fastCores = 4))
    }
}
