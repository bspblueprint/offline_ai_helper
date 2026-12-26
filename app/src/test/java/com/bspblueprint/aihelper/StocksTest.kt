package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.web.Companies
import com.bspblueprint.aihelper.web.Lookup
import com.bspblueprint.aihelper.web.StockFact
import com.bspblueprint.aihelper.web.WebQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which questions are about a company on the stock market, and what they ask for. */
class StocksTest {
    private fun s(name: String, vararg f: StockFact, others: List<String> = emptyList()) = Lookup.Share(name, f.toList().ifEmpty { listOf(StockFact.Price) }, others)

    @Test fun understandsWhatIsAsked() {
        mapOf(
            "What is ITC current price?" to s("ITC"), "ITC price" to s("ITC"), "price of ITC today" to s("ITC"), "how is Infosys doing today" to s("Infosys"), "What is the current price of Reliance?" to s("Reliance"), "Suzlon share price" to s("Suzlon"), "ITC" to s("ITC"),
            "What is the P/E ratio of ITC?" to s("ITC", StockFact.Pe), "ITC P ratio" to s("ITC", StockFact.Pe), "ITC PE ratio" to s("ITC", StockFact.Pe), "what is the price to earnings ratio of TCS" to s("TCS", StockFact.Pe), "Infosys p e ratio" to s("Infosys", StockFact.Pe),
            "What are the fundamental details of ITC?" to s("ITC", StockFact.Everything), "ITC fundamentals" to s("ITC", StockFact.Everything), "fundamental analysis of Tata Motors" to s("Tata Motors", StockFact.Everything), "Show me the details about ITC share" to s("ITC", StockFact.Everything), "analyse HDFC Bank" to s("HDFC Bank", StockFact.Everything),
            "show the chart of ITC" to s("ITC", StockFact.Chart), "ITC price chart" to s("ITC", StockFact.Chart), "Tata Private Vehicles share price" to s("Tata Private Vehicles"), "market cap of Reliance Industries" to s("Reliance Industries", StockFact.MarketCap), "ITC 52 week high and low" to s("ITC", StockFact.YearRange),
            "dividend yield of Coal India" to s("Coal India", StockFact.Dividend), "ROE of HDFC Bank" to s("HDFC Bank", StockFact.Roe), "What is the ROCE and debt of Tata Steel?" to s("Tata Steel", StockFact.Roce, StockFact.Debt), "promoter holding in Karnataka Bank" to s("Karnataka Bank", StockFact.Owners),
            "ITC share price and fundamentals" to s("ITC", StockFact.Everything), "ITC price and P/E ratio" to s("ITC", StockFact.Pe, StockFact.Price), "Should I buy ITC shares now?" to s("ITC", StockFact.Advice), "Is ITC a good stock to buy?" to s("ITC", StockFact.Advice), "Compare ITC and Hindustan Unilever shares" to s("ITC", others = listOf("Hindustan Unilever")),
            "P/E ratio of Nifty" to s("Nifty", StockFact.Pe), "revenue of Infosys" to s("Infosys", StockFact.Sales), "What is Infosys's profit?" to s("Infosys", StockFact.Profit),
            // not in the list: only when it is clearly about a share
            "Foobar Chemicals share price" to s("Foobar Chemicals"), "P/E ratio of Foobar Chemicals" to s("Foobar Chemicals", StockFact.Pe), "stock price of Apple" to s("Apple"),
        ).forEach { (q, l) -> assertEquals(q, l, WebQuestion.of(q)); assertTrue(q, WebQuestion.of(q)!!.live) }
    }

    /** The voice heard "ITC" as "I2C", twice in one call. */
    @Test fun i2cWithASharePriceIsItc() {
        assertEquals(s("ITC"), WebQuestion.of("What is I2C share price?")); assertEquals(s("ITC", StockFact.Pe), WebQuestion.of("P/E ratio of i 2 c")); assertEquals(s("ITC", StockFact.Everything), WebQuestion.of("fundamental details of I2C"))
        listOf("What is I2C?", "How do I read the i2c clock rate?", "Which Linux command lists the I2C buses?", "Why does my I2C sensor not probe?", "What is the current I2C speed?", "I2C details", "How do I scan the I2C bus in U-Boot?", "What is the value of the I2C register?").forEach { assertFalse(it, WebQuestion.of(it)?.live == true) }
    }

    @Test fun otherQuestionsStayWhatTheyAre() {
        listOf(
            "What is a P/E ratio?", "What does P/E ratio mean?", "What is the P/E ratio?", "What is a good PE ratio?", "Explain dividend yield", "What is market capitalization?", "How do I calculate ROE?", "What is a share?", "How does the stock market work?", "Which stock is best to buy?",
            "Titan watch price", "Tata Motors car price", "Who founded Infosys?", "Tell me about Reliance", "How much does Infosys pay freshers?", "Where is the TCS office in Chennai?", "What is the full form of BEL?", "Is Swiggy down?", "Asian Paints price per litre", "Write a mail about ITC share price", "Share this with my team", "How do I share a file?",
            "What are the fundamentals of electronics?", "Explain the fundamentals of device tree", "What is the return value of probe?", "page fault details", "What is the difference between a stock kernel and a custom kernel?", "What is the current time?", "Open Zomato", "What is the price?", "Is it a good time to visit Ooty?", "How is the weather in Chennai today?",
        ).filter { WebQuestion.of(it) is Lookup.Share }.let { assertEquals(emptyList<String>(), it) }
    }

    @Test fun oneQuestionLeadsToTheNext() {
        fun after(vararg before: String, q: String) = WebQuestion.of(q, before.toList())
        assertEquals(s("ITC", StockFact.Pe), after("What is ITC current price?", q = "What is the P/E ratio?")); assertEquals(s("ITC", StockFact.Pe), after("ITC share price", q = "and its p ratio?"))
        assertEquals(s("ITC", StockFact.Everything), after("ITC share price", "what is its PE ratio", q = "Show me the fundamentals")); assertEquals(s("ITC", StockFact.Chart), after("ITC share price", q = "show the chart"))
        assertEquals(s("TCS", StockFact.Pe), after("P/E ratio of ITC", q = "What about TCS?")); assertEquals(s("Tata Motors"), after("ITC share price", q = "and Tata Motors?")); assertEquals(s("ITC"), after("ITC fundamentals", q = "What is the price?"))
        assertFalse(after("ITC share price", q = "What does P/E ratio mean?") is Lookup.Share); assertFalse(after("ITC share price", "Who are you?", q = "What is the P/E ratio?") is Lookup.Share); assertFalse(after("ITC share price", q = "Thank you") is Lookup.Share)
        assertFalse(after("ITC share price", q = "What is the weather in Chennai?") is Lookup.Share)
    }

    @Test fun knowsTheCompanies() {
        assertEquals(listOf("TMPV", "TMCV"), Companies.of("Tata Motors").map { it.symbol }); assertEquals(listOf("TMPV"), Companies.of("tata private vehicles").map { it.symbol }); assertEquals(listOf("TMCV"), Companies.of("Tata Motors commercial vehicles").map { it.symbol })
        fun inside(q: String) = Companies.inside(q).map { it.of.first().symbol }
        assertEquals(listOf("ITCHOTELS"), inside("ITC Hotels price")); assertEquals(listOf("SBIN"), inside("state bank of india share")); assertEquals(listOf("SBICARD"), inside("SBI Card share")); assertEquals(emptyList<String>(), inside("reserve bank of india repo rate"))
        assertEquals(listOf("LT", "M&M"), inside("L&T and M&M")); assertEquals(listOf("BAJAJ-AUTO"), inside("Bajaj Auto's profit")); assertEquals(listOf("SOUTHBANK", "KTKBANK", "TMB", "HDFCBANK", "IDFCFIRSTB"), inside("South Indian Bank, Karnataka Bank, Tamilnad Mercantile Bank, HDFC Bank and IDFC First Bank"))
        assertEquals("^NSEI", Companies.of("nifty")[0].yahoo); assertEquals("TMPV.NS", Companies.of("tmpv")[0].yahoo)
    }

    @Test fun otherMoneyQuestions() {
        assertEquals(Lookup.Fund("Parag Parikh Flexi Cap"), WebQuestion.of("What is the NAV of Parag Parikh Flexi Cap?")); assertEquals(Lookup.Fund("SBI Small Cap"), WebQuestion.of("SBI Small Cap mutual fund NAV today")); assertFalse(WebQuestion.of("What is NAV?") is Lookup.Fund)
        for ((q, about) in mapOf("What is the current repo rate?" to "the repo rate", "FD rate today" to "deposit rates", "latest IPO GMP" to "IPOs", "top gainers today" to "the day's gainers and losers", "Why is ITC falling today?" to "why ITC moved", "FII data today" to "what foreign and Indian funds bought and sold", "why is the market down today" to "why the market moved"))
            (WebQuestion.of(q) as? Lookup.MoneyNews).let { assertEquals(q, about, it?.about); assertTrue(it!!.live && it.words.length > 4) }
        listOf("What is repo rate?", "What is an IPO?", "Why is the sky blue today?", "Why is my board down?", "What does inflation mean?").forEach { assertFalse(it, WebQuestion.of(it) is Lookup.MoneyNews) }
    }
}
