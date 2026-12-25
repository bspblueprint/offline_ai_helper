package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.web.Instrument
import com.bspblueprint.aihelper.web.Lookup
import com.bspblueprint.aihelper.web.MarketAnswers
import com.bspblueprint.aihelper.web.WebAnswers
import com.bspblueprint.aihelper.web.WebQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class MarketTest {
    private val india = TimeZone.getTimeZone("Asia/Kolkata")

    @Test fun understandsMarketQuestions() {
        fun p(vararg i: Instrument) = Lookup.Prices(i.toList())
        mapOf(
            "Nifty" to p(Instrument.Nifty), "What is the Nifty today?" to p(Instrument.Nifty), "bank nifty now" to p(Instrument.BankNifty), "sensex value" to p(Instrument.Sensex),
            "today's gold rate" to p(Instrument.Gold), "What is the silver price?" to p(Instrument.Silver), "NIFTY and gold price today" to p(Instrument.Nifty, Instrument.Gold), "bitcoin price" to p(Instrument.Bitcoin),
            "How is the market today?" to p(Instrument.Nifty, Instrument.Sensex), "stock market update" to p(Instrument.Nifty, Instrument.Sensex), "crude oil price" to p(Instrument.Crude),
            "share price of TCS" to Lookup.Share("TCS"), "What is the Infosys share price today?" to Lookup.Share("Infosys"), "tell me the stock price of Tata Motors now" to Lookup.Share("Tata Motors"), "Reliance stock price" to Lookup.Share("Reliance"),
            "petrol price today" to Lookup.NoSource("petrol"), "dollar rate today" to Lookup.Money(1.0, "USD", "INR"), "temperature" to Lookup.WhichPlace, "What is the temperature now?" to Lookup.WhichPlace,
            "temperature in Chennai" to Lookup.Weather("Chennai"), "How hot is it today?" to Lookup.WhichPlace,
        ).forEach { (q, l) -> assertEquals(q, l, WebQuestion.of(q)); assertTrue(q, WebQuestion.of(q)!!.live) }
    }

    /** Correcting and rephrasing are about the words, whatever is in them. */
    @Test fun aTextToWorkOnIsNotAQuestion() {
        listOf(
            "Correct this: I am open the YouTube", "Rephrase: the gold price is very high today", "Make this professional: what is the temperature in lab", "Is this sentence correct: Nifty is going up today",
            "Translate what is the time to Tamil", "Write a mail about the share price of our company", "Correct the grammar, he go to market today",
        ).forEach { assertTrue(it, WebQuestion.isWriting(it)); assertNull(it, WebQuestion.of(it)) }
        listOf("Open YouTube", "What is the time?", "gold price", "Who wrote Thirukkural?").forEach { assertFalse(it, WebQuestion.isWriting(it)) }
        listOf("Which command shows the temperature of the CPU?", "How do I read the i2c clock rate?", "What is a stock kernel?", "Explain gold plating", "What is the current driver version?").forEach { assertFalse(it, WebQuestion.of(it)?.live == true) }
    }

    private fun quote(price: Double, before: Double, currency: String, name: String) =
        MarketAnswers.readQuote("""{"chart":{"result":[{"meta":{"currency":"$currency","symbol":"X","shortName":"$name","regularMarketTime":1798106400,"regularMarketPrice":$price,"chartPreviousClose":$before}}],"error":null}}""")

    @Test fun saysThePriceWithItsTime() {
        assertEquals("NIFTY 50 is at 26,120.50, up 0.50% from the last close. Taken at 3:30 PM, 24 December.", MarketAnswers.index(Instrument.Nifty, quote(26120.5, 25990.547, "INR", "NIFTY 50"), india, false))
        assertEquals("Tata Consultancy is at ₹3,210.00, down 1.23% from the last close. Taken at 15:30, 24 December.", MarketAnswers.share(quote(3210.0, 3250.0, "INR", "Tata Consultancy"), india, true))
        val gold = MarketAnswers.metal(Instrument.Gold, quote(4200.0, 4200.0, "USD", "Gold"), quote(90.0, 90.0, "INR", "USD/INR"), india, false)
        assertTrue(gold, gold.startsWith("Gold is about ₹1,21,530 for 10 grams (24 carat), unchanged") && gold.endsWith("Taken at 3:30 PM, 24 December."))
        assertEquals("12,34,567.80", MarketAnswers.number(1234567.8, true)); assertEquals("999.00", MarketAnswers.number(999.0, true)); assertEquals("1,234,567.80", MarketAnswers.number(1234567.8, false))
    }

    @Test fun findsTheIndianShareFirst() {
        assertEquals("TCS.NS", MarketAnswers.readSearch("""{"quotes":[{"symbol":"TCS","quoteType":"EQUITY"},{"symbol":"TCS.BO","quoteType":"EQUITY"},{"symbol":"TCS.NS","quoteType":"EQUITY"}]}"""))
        assertEquals("AAPL", MarketAnswers.readSearch("""{"quotes":[{"symbol":"AAPL","quoteType":"EQUITY"},{"symbol":"X","quoteType":"ETF"}]}"""))
        assertNull(MarketAnswers.readSearch("""{"quotes":[]}"""))
    }

    @Test fun theWeatherSaysWhenItWasTaken() {
        val w = """{"current":{"time":"2026-12-24T21:30","temperature_2m":27.6,"relative_humidity_2m":80,"weather_code":2,"wind_speed_10m":9},"daily":{"weather_code":[61,0],"temperature_2m_max":[29.2,30],"temperature_2m_min":[23,22.6],"precipitation_probability_max":[70,null]}}"""
        assertTrue(WebAnswers.readWeather(w, "Chennai").endsWith("Taken at 9:30 PM, 24 December."))
    }

    /** Found on a phone: "Gold rate today" was answered, "1 gram of gold" wasn't, and every price was for 10 grams. */
    @Test fun goldByWeight() {
        fun p(vararg g: Double) = Lookup.Prices(listOf(Instrument.Gold), g.toList())
        mapOf(
            "Gold rate today" to p(), "1 gram of gold" to p(1.0), "1 gram gold" to p(1.0), "1g gold rate" to p(1.0), "gold rate per gram" to p(1.0), "How much is one gram of gold today?" to p(1.0), "8 grams of gold" to p(8.0), "1 sovereign gold price" to p(8.0),
            "price of 2 sovereigns of gold" to p(16.0), "one pavan gold" to p(8.0), "gold for 1 gram and 10 grams" to p(1.0, 10.0), "What is the price of 2.5 grams of gold?" to p(2.5), "24 carat gold 1 gram" to p(1.0), "gold 1 kg price" to p(1000.0), "half gram gold" to p(0.5),
            "100 grams of silver" to Lookup.Prices(listOf(Instrument.Silver), listOf(100.0)),
        ).forEach { (q, l) -> assertEquals(q, l, WebQuestion.of(q)) }
        listOf("How many atoms are in 1 gram of gold?", "Melt 1 gram of gold", "Correct this: 1 gram of gold cost how much", "gold medal", "1 gram of sugar").forEach { assertFalse(it, WebQuestion.of(it)?.live == true) }
    }

    @Test fun goldAsAFollowUp() {
        fun after(vararg before: String, q: String) = WebQuestion.of(q, before.toList())
        val gold = listOf(Instrument.Gold)
        assertEquals(Lookup.Prices(gold, listOf(1.0)), after("Gold rate today", q = "1 gram?"))
        assertEquals(Lookup.Prices(gold, listOf(8.0)), after("Gold rate today", "1 gram", q = "And what is the price of 8 grams?"))
        assertEquals(Lookup.Prices(gold, listOf(8.0)), after("1 gram of gold", q = "what about 1 sovereign"))
        assertEquals(Lookup.Prices(listOf(Instrument.Silver), listOf(500.0)), after("Gold rate today", "silver price", q = "for 500 grams"))
        // only right after a price
        assertNull(after("Gold rate today", "Who are you?", q = "1 gram?")); assertNull(after(q = "1 gram?")); assertNull(after("Gold rate today", q = "What is a gram?"))
    }

    @Test fun theWeightIsWorkedOutInCode() {
        fun g(vararg w: Double, i: Instrument = Instrument.Gold) = MarketAnswers.metal(i, quote(4200.0, 4200.0, "USD", "Gold"), quote(90.0, 90.0, "INR", "USD/INR"), india, false, w.toList())
        assertTrue(g(1.0), g(1.0).startsWith("Gold is about ₹12,153 for 1 gram (24 carat), "))
        assertTrue(g(8.0), g(8.0).startsWith("Gold is about ₹97,224 for 8 grams, 1 sovereign (24 carat), "))
        assertTrue(g(1.0, 10.0), g(1.0, 10.0).startsWith("Gold is about ₹12,153 for 1 gram and ₹1,21,530 for 10 grams (24 carat), "))
        assertTrue(g(2.5), g(2.5).startsWith("Gold is about ₹30,382 for 2.5 grams"))
        assertTrue(g(i = Instrument.Silver), " for 1 kg, " in g(i = Instrument.Silver))
    }
}
