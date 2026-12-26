package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.web.GoldRate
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
        assertEquals("TCS.NS" to "Tata Consultancy", MarketAnswers.readSearch("""{"quotes":[{"symbol":"TCS","quoteType":"EQUITY"},{"symbol":"TCS.BO","quoteType":"EQUITY"},{"symbol":"TCS.NS","longname":"Tata Consultancy","quoteType":"EQUITY"}]}"""))
        assertEquals("AAPL" to "AAPL", MarketAnswers.readSearch("""{"quotes":[{"symbol":"AAPL","quoteType":"EQUITY"},{"symbol":"X","quoteType":"ETF"}]}"""))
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
            "price of 2 sovereigns of gold" to p(16.0), "one pavan gold" to p(8.0), "gold for 1 gram and 10 grams" to p(1.0, 10.0), "What is the price of 2.5 grams of gold?" to p(2.5), "24 carat gold 1 gram" to p(1.0).copy(carat = 24), "gold 1 kg price" to p(1000.0), "half gram gold" to p(0.5),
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

    /** Karuna's question on a phone: the 22 and the Chennai in it were passed over, and the world price was given. */
    @Test fun goldByCaratAndCity() {
        fun p(vararg g: Double, carat: Int? = null, city: String? = null, gst: Boolean = false) = Lookup.Prices(listOf(Instrument.Gold), g.toList(), carat, city, gst)
        mapOf(
            "1 gram 22 karat gold in Chennai" to p(1.0, carat = 22, city = "Chennai"), "What is the price of 1 gram 22 carat gold in Chennai today?" to p(1.0, carat = 22, city = "Chennai"), "22k gold rate" to p(carat = 22), "22 carrot gold" to p(carat = 22),
            "one gram twenty two carat gold rate" to p(1.0, carat = 22), "gold rate in Madurai" to p(city = "Madurai"), "today gold rate in Tamil Nadu" to p(city = "Chennai"), "gold rate in India" to p(city = "India"), "24 carat gold price 10 grams" to p(10.0, carat = 24),
            "gold rate in Salem" to p(city = "Salem"), "916 gold rate today" to p(carat = 22), "8 grams of 22 carat gold with GST" to p(8.0, carat = 22, gst = true), "price of 18 carat gold in Bangalore" to p(carat = 18, city = "Bengaluru"), "how much is 1 gram of gold in rupees" to p(1.0),
            "silver rate in Chennai" to Lookup.Prices(listOf(Instrument.Silver), city = "Chennai"),
        ).forEach { (q, l) -> assertEquals(q, l, WebQuestion.of(q)) }
        fun after(vararg before: String, q: String) = WebQuestion.of(q, before.toList())
        assertEquals(p(1.0, carat = 24, city = "Chennai"), after("1 gram 22 carat gold in Chennai", q = "And 24 carat?"))
        assertEquals(p(8.0, carat = 22, city = "Chennai"), after("1 gram 22 carat gold in Chennai", q = "for 1 sovereign"))
        assertEquals(p(8.0, carat = 22, city = "Madurai"), after("1 gram 22 carat gold in Chennai", "for 1 sovereign", q = "in Madurai?"))
        assertEquals("Gold, Chennai", p(1.0).words)
    }

    /** The text of the page on 26 December 2026, in tags like the page's. */
    private val chennai = """<html><script>var x="22K gold, per 10 g ₹1";</script><h1>Welcome to Chennai</h1><section><h3>CWJA board rate, <time>26 Dec 2026</time>, 9:14&nbsp;am IST</h3><table><tr><th>Rate</th><th>CWJA board</th><th>National (Bhavflow)</th></tr>
        <tr><th>22K gold, per 10 g</th><td>&#8377;1,16,650</td><td>₹1,15,522</td></tr><tr><th>18K gold, per 10 g</th><td>₹95,450</td><td>₹94,518</td></tr><tr><th>Silver, per kg</th><td>₹1,65,000</td><td>₹1,53,537</td></tr></table></section></html>""".replace("<time>26 Dec 2026</time>,", "26 Dec 2026,")
    private val allIndia = """{"source":"Bhavflow (bhavflow.com)","rows":[{"date":"2026-12-25","gold24_inr_per_10g":125997,"gold22_inr_per_10g":115497,"gold18_inr_per_10g":94497,"silver999_inr_per_kg":153500,"basis":"recorded"},{"date":"2026-12-26","gold24_inr_per_10g":126024,"gold22_inr_per_10g":115522,"gold18_inr_per_10g":94518,"silver999_inr_per_kg":153537,"basis":"recorded"}]}"""

    @Test fun saysTheJewellersRate() {
        val r = GoldRate.readCity(chennai, "Chennai")!!
        fun say(q: String) = GoldRate.say(r, WebQuestion.of(q) as Lookup.Prices, null)
        assertEquals("22 carat gold in Chennai is ₹11,665 for 1 gram. This is the rate of the city's jewellers' association. GST (3%) and making charges come on top. Taken at 9:14 AM, 26 December.", say("1 gram 22 karat gold in Chennai"))
        assertTrue(say("gold rate today"), say("gold rate today").startsWith("22 carat gold in Chennai is ₹11,665 for 1 gram and ₹93,320 for 8 grams, 1 sovereign. 24 carat gold in Chennai is about ₹12,725 for 1 gram and ₹1,01,804 for 8 grams, 1 sovereign, worked out from the rate for 22 carat."))
        assertTrue(say("18 carat gold 10 grams"), say("18 carat gold 10 grams").startsWith("18 carat gold in Chennai is ₹95,450 for 10 grams."))
        assertTrue(say("silver price"), say("silver price").startsWith("Silver in Chennai is ₹165 for 1 gram and ₹1,65,000 for 1 kg."))
        assertTrue(say("1 gram 22 carat gold with GST"), "is ₹12,015 for 1 gram." in say("1 gram 22 carat gold with GST") && "with 3% GST added" in say("1 gram 22 carat gold with GST"))
        assertNull("a page without the jewellers' rate", GoldRate.readCity("<p>22K gold, per 10 g ₹1,15,522</p>", "Chennai")); assertNull(GoldRate.page("Salem"))
        val i = GoldRate.readIndia(allIndia)!!
        assertEquals("22 carat gold in India (I have no rate for Salem itself) is ₹11,552 for 1 gram. This is Bhavflow's estimate for all of India; a shop's rate can differ. GST (3%) and making charges come on top. Taken on 26 December.", GoldRate.say(i, WebQuestion.of("1 gram 22 carat gold in Salem") as Lookup.Prices, "Salem"))
        assertTrue("24 carat gold in India is ₹12,602 for 1 gram and" in GoldRate.say(i, WebQuestion.of("gold rate in India") as Lookup.Prices, "India")); assertNull(GoldRate.readIndia("{}"))
    }

    @Test fun theWeightIsWorkedOutInCode() {
        fun g(vararg w: Double, i: Instrument = Instrument.Gold) = MarketAnswers.metal(i, quote(4200.0, 4200.0, "USD", "Gold"), quote(90.0, 90.0, "INR", "USD/INR"), india, false, w.toList())
        assertTrue(g(1.0), g(1.0).startsWith("Gold is about ₹12,153 for 1 gram (24 carat), "))
        assertTrue(g(8.0), g(8.0).startsWith("Gold is about ₹97,224 for 8 grams, 1 sovereign (24 carat), "))
        assertTrue(g(1.0, 10.0), g(1.0, 10.0).startsWith("Gold is about ₹12,153 for 1 gram and ₹1,21,530 for 10 grams (24 carat), "))
        assertTrue(g(2.5), g(2.5).startsWith("Gold is about ₹30,382 for 2.5 grams") && "I couldn't get the jewellers' rate just now." in g(2.5))
        assertTrue(g(i = Instrument.Silver), " for 1 kg, " in g(i = Instrument.Silver))
    }
}
