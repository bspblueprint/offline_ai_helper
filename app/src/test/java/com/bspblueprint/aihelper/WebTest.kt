package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.web.Lookup
import com.bspblueprint.aihelper.web.WebAnswers
import com.bspblueprint.aihelper.web.WebQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebTest {
    @Test fun sendsOnlyTheSearchWords() {
        mapOf(
            "Who invented the transistor?" to Lookup.Fact("Who invented the transistor"),
            "Please tell me what is the capital of Australia" to Lookup.Fact("capital of Australia"),
            "What is the weather in Chennai today?" to Lookup.Weather("Chennai"),
            "will it rain in New Delhi tomorrow" to Lookup.Weather("New Delhi"),
            "What's the weather?" to Lookup.WhichPlace,
            "100 dollars in rupees" to Lookup.Money(100.0, "USD", "INR"),
            "how much is 2,500 euros to indian rupees" to Lookup.Money(2500.0, "EUR", "INR"),
            "convert \$50 to INR" to Lookup.Money(50.0, "USD", "INR"),
            "Who won the cricket match yesterday?" to Lookup.News("Who won the cricket match yesterday"),
            "Search for my favourite actor Rajinikanth" to Lookup.Fact("my favourite actor Rajinikanth"),
            "search the web for Linux 7.2 release" to Lookup.Fact("Linux 7.2 release"),
        ).forEach { (q, l) -> assertEquals(q, l, WebQuestion.of(q)) }
        assertTrue((WebQuestion.of("Who is the current prime minister of India?") as Lookup.Fact).recent)
    }

    @Test fun keepsTheRestOnThePhone() {
        listOf(
            "Why does my I2C sensor not probe?", "What is the name of the function in this driver?", "Where is the kernel log?", "Who is my manager?", "When is my wife's birthday?", "When was this board made?",
            "Which command shows the temperature of the CPU?", "What is a device tree?", "Rewrite this mail politely", "What is the time?", "How much battery is left?", "Write a poem about rain", "Is my phone hot?",
            "Who is at root@192.168.1.4", "Who is 9876543210", "Who is this\n[ 1.23] panic", "where is https://example.com/secret", "Who " + "x".repeat(200),
        ).forEach { assertNull(it, WebQuestion.of(it)) }
    }

    @Test fun takesTheSentencesThatAnswerTheQuestion() {
        val t = "A transistor is a semiconductor device used to amplify or switch electrical signals. It is one of the basic building blocks of modern electronics. " + "It is composed of semiconductor material, usually with at least three terminals. ".repeat(6) +
            "Physicists John Bardeen, Walter Brattain and William Shockley invented the first working device at Bell Labs in 1947. Most are made from very pure silicon."
        val f = WebAnswers.fitting(t, "Who invented the transistor", 350)
        assertTrue(f, f.startsWith("A transistor is") && "Bardeen" in f && f.length <= 350)
        val pm = "The prime minister of India is the head of government. " + "The office exists since independence and is defined by law. ".repeat(8) + "The incumbent prime minister is A. Person, since 2014."
        assertTrue("A. Person" in WebAnswers.fitting(pm, "current prime minister of India", 250))
        assertEquals("prime minister of India", WebAnswers.forWikipedia("current prime minister of India"))
        assertEquals("", WebAnswers.fitting("", "x", 100))
    }

    @Test fun readsTheAnswers() {
        val wiki = """{"query":{"pages":[{"title":"Radio","index":2,"extract":"Radio is the technology of communicating using radio waves, which are electromagnetic."},{"title":"Transistor","index":1,"extract":"A transistor is a semiconductor device used to amplify or switch signals.\nIt was invented in 1947."}]}}"""
        assertEquals(listOf("Transistor", "Radio"), WebAnswers.readWikipedia(wiki, 700).map { it.first })
        assertEquals(emptyList<Any>(), WebAnswers.readWikipedia("""{"batchcomplete":true}""", 700))
        val news = "<rss><channel><title>x</title><item><title>India win &amp; go top - The Hindu</title><link>l</link><pubDate>Thu, 24 Dec 2026 10:00:00 GMT</pubDate></item><item><title>Two</title></item></channel></rss>"
        assertEquals(listOf("24 Dec 2026: India win & go top - The Hindu", "Two"), WebAnswers.readNews(news, 4))
        assertEquals("Chennai, India", WebAnswers.readPlace("""{"results":[{"name":"Chennai","country":"India","latitude":13.08,"longitude":80.27}]}""")!!.name)
        assertNull(WebAnswers.readPlace("""{"generationtime_ms":0.5}"""))
        val w = """{"current":{"temperature_2m":27.6,"relative_humidity_2m":80,"weather_code":2,"wind_speed_10m":9},"daily":{"weather_code":[61,0],"temperature_2m_max":[29.2,30],"temperature_2m_min":[23,22.6],"precipitation_probability_max":[70,null]}}"""
        assertEquals("In Chennai it is 28 °C now, partly cloudy, with 80% humidity. Today: rain, 23 to 29 °C, 70% chance of rain. Tomorrow: clear, 23 to 30 °C.", WebAnswers.readWeather(w, "Chennai"))
        assertEquals("100 USD is 8,950.00 INR. The rate is the European Central Bank's, taken on 2026-12-24.".replace("8,950.00", "8,950"), WebAnswers.readRate("""{"date":"2026-12-24","rates":{"INR":89.5}}""", Lookup.Money(100.0, "USD", "INR")))
    }

    private val story = "Meena tests boards for a small company in Chennai. On Monday her team tested 200 boards. 12 boards failed, because a clock was set wrong. Ravi found the fault on Tuesday, and Meena wrote a report about it."

    /** Found on a phone: a story was pasted, and this question about it was looked up at Wikipedia, which gave a page about something else. */
    @Test fun aQuestionAboutAPastedTextIsNotLookedUp() {
        val q = "What is the name of the company?"
        for (chat in listOf(listOf(story), listOf("Read this story.\n$story"), listOf(story, "Who found the fault?"), emptyList())) assertNull("$chat", WebQuestion.of(q, chat))
        listOf("Who is Ravi?", "Who found the fault?", "When did he find it?", "Where is the company?", "Who is the supplier?", "What is the name of the author in the story?", "What was the cost of the boards?").forEach { assertNull(it, WebQuestion.of(it, listOf(story))) }
        // unless it is asked for, or about something else
        assertEquals(Lookup.Fact("name of the company Meena works for"), WebQuestion.of("Search the web for name of the company Meena works for", listOf(story)))
        assertEquals(Lookup.Fact("Who invented the telephone in America"), WebQuestion.of("Who invented the telephone in America?", listOf(story)))
        assertEquals(Lookup.Weather("Madurai"), WebQuestion.of("What is the weather in Madurai?", listOf(story)))
        assertTrue(WebQuestion.of("Gold rate today", listOf(story))!!.live)
    }

    @Test fun aQuestionAboutAnEarlierMessageIsNotLookedUp() {
        assertNull(WebQuestion.of("Who is the supplier of the boards?", listOf("Our new boards come from a supplier in Pune.")))
        assertNull("the page for these words is about anything", WebQuestion.of("When did he die?", listOf("Who invented the telephone?")))
        // questions one after the other stay apart
        assertEquals(Lookup.Fact("capital of Australia"), WebQuestion.of("What is the capital of Australia?", listOf("Who invented the transistor?", "Write a poem about rain", "open YouTube")))
        assertEquals(Lookup.Fact("transistor invented"), WebQuestion.of("When was the transistor invented?", listOf("Who invented the transistor?")))
    }

    @Test fun onlyAPageThatAnswersCounts() {
        fun page(title: String, text: String) = """{"query":{"pages":[{"title":"$title","index":1,"extract":"$text"}]}}"""
        val tribunal = page("Tribunal", "A tribunal, generally, is any person or institution with authority to judge or determine claims or disputes.")
        assertEquals(emptyList<Any>(), WebAnswers.readWikipedia(tribunal, 700, "name of the company"))
        assertEquals(emptyList<Any>(), WebAnswers.readWikipedia(page("Canberra bus", "A bus route in the south of the city, with many stops and a depot."), 700, "capital of Australia"))
        assertEquals(1, WebAnswers.readWikipedia(page("Transistor", "A transistor is a semiconductor device. William Shockley invented the first one with others at Bell Labs."), 700, "Who invented the transistor").size)
        val found = "Wikipedia, Transistor: The first device was invented by Shockley, Bardeen and Brattain at Bell Labs in 1947."
        assertTrue(WebAnswers.used("It was William Shockley with John Bardeen and Walter Brattain.", found, "Who invented the transistor?"))
        listOf("The text does not say the name of the company.", "I'm not sure who that is, maybe Shockley.", "A transistor was invented.", "The story doesn't mention it.").forEach { org.junit.Assert.assertFalse(it, WebAnswers.used(it, found, "Who invented the transistor?")) }
    }
}
