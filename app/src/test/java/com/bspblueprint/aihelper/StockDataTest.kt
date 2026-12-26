package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.web.Companies
import com.bspblueprint.aihelper.web.Company
import com.bspblueprint.aihelper.web.Prices
import com.bspblueprint.aihelper.web.StockAnswers
import com.bspblueprint.aihelper.web.StockCard
import com.bspblueprint.aihelper.web.StockFact
import com.bspblueprint.aihelper.web.StockReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.TimeZone

/** Reads saved answers of the sources. The page is made after ITC's page at Screener.in, with its numbers of 26 December 2026. */
class StockDataTest {
    private val india = TimeZone.getTimeZone("Asia/Kolkata")
    private val page = listOf(File("src/test/resources/screener-itc.html"), File("app/src/test/resources/screener-itc.html")).first { it.exists() }.readText()

    /** A year of prices, a day apart, up to 24 December 2026, 3:30 PM in India. */
    private fun yahoo(last: Double = 296.5, before: Double = 303.9, currency: String = "INR"): String {
        val end = 1798106400L; val days = 250
        return """{"chart":{"result":[{"meta":{"currency":"$currency","symbol":"ITC.NS","longName":"ITC Limited","regularMarketTime":$end,"regularMarketPrice":$last,"chartPreviousClose":406.1,"gmtoffset":19800},"timestamp":[${(days downTo 0).joinToString { "${end - 22500 - it * 86400L}" }}],
            "indicators":{"quote":[{"close":[${(days downTo 2).joinToString { if (it == 7) "null" else "${300 + it * 0.4}" }},$before,$last]}]}}],"error":null}}"""
    }
    private fun weekly(price: Double) = (0 until 260).map { 20811 - (259 - it) * 7 }.let { d -> Prices(d.toIntArray(), DoubleArray(260) { price }) }
    private fun itc() = StockAnswers.Stock(Companies.of("ITC")[0], StockReader.readHistory(yahoo()), weekly(400.0), StockReader.fundamentals(page))
    private fun say(vararg f: StockFact, s: StockAnswers.Stock = itc()) = StockAnswers.say(s, f.toList(), india, false)

    @Test fun readsTheCompanysPage() {
        val f = StockReader.fundamentals(page)!!
        assertEquals("ITC Ltd", f.name); assertEquals(296.0, f.price!!, 0.0); assertEquals(-2.44, f.change!!, 0.0); assertEquals("24 Dec - close price", f.time)
        assertEquals(listOf(371603.0, 405.0, 253.0, 19.7, 57.0, 4.89, 38.9, 29.3), listOf(f.cap, f.high, f.low, f.pe, f.book, f.dividend, f.roce, f.roe)); assertEquals(5.19, f.pb!!, 0.01)
        assertEquals("Mar 2026" to 78868.0, f.sales.entries.last().toPair()); assertEquals(12, f.eps.size); assertEquals(15.08, f.epsNow!!, 0.0); assertEquals(21018.0, f.profit.values.last(), 0.0)
        assertEquals(listOf(10.0, 4.0, 10.0, 3.0, 32.0, -27.0, 8.0), listOf(f.sales5, f.sales3, f.profit5, f.profit3, f.roe5, f.price1, f.price5))
        assertEquals(1150.0, f.debt!!, 0.0); assertEquals(1150.0 / 71443, f.debtToEquity!!, 1e-6); assertEquals(330.8, f.cover!!, 0.1); assertFalse(f.lender)
        assertEquals(mapOf("FIIs" to 33.22, "DIIs" to 49.81, "Government" to 0.04, "Public" to 16.93), f.owners); assertNull(f.promoterChange); assertNull(f.pledged)
        assertNull("a page about something else", StockReader.fundamentals("<html><h1>Not found</h1></html>"))
    }

    @Test fun readsTheTimeWhileTheMarketIsOpen() {
        val open = page.replace(Regex("24 Dec\\s+- close price"), "28 Dec 1:20 p.m.")
        assertEquals("28 Dec 1:20 p.m.", StockReader.fundamentals(open)!!.time)
    }

    /** A bank has no debts to look at, and a new company no growth over years. */
    @Test fun leavesOutWhatIsntThere() {
        val bank = StockReader.fundamentals(page.replace("Net Profit&nbsp;", "Financing Profit").replace("<td>10%</td>", "<td>%</td>").replace("Stock P/E", "Stock P/E ratio").replace(">19.7<", "><"))!!
        assertTrue(bank.lender); assertNull(bank.sales5); assertNull(bank.pe)
        val s = StockAnswers.Stock(Companies.of("HDFC Bank")[0], null, Prices.NONE, bank)
        assertTrue(StockAnswers.checks(s).none { "debt" in it.second.lowercase() || "capital" in it.second })
        assertEquals("I couldn't get HDFC Bank's P/E ratio just now, so I won't guess. HDFC Bank is at ₹296, down 2.44% from the last close. Taken from Screener.in: 24 Dec, close price.", say(StockFact.Pe, s = s))
        assertTrue(StockAnswers.card(s, india, false)!!.facts.none { it.first == "P/E ratio" || it.first == "Debt to equity" })
    }

    @Test fun theChangeIsSinceTheLastCloseNotSinceAYearAgo() {
        val h = StockReader.readHistory(yahoo())
        assertEquals(303.9, h.quote.before!!, 0.0); assertEquals(250, h.prices.size); assertEquals(296.5, h.prices.close.last(), 0.0); assertEquals(20811, h.prices.days.last())
        assertEquals("one day has no price", 30, h.prices.last(30).size)
    }

    @Test fun saysWhatWasAskedFor() {
        assertEquals("ITC is at ₹296.50, down 2.44% from the last close. Taken at 3:30 PM, 24 December.", say(StockFact.Price))
        assertEquals("ITC's P/E ratio is 19.7: the price is 19.7 times the profit of a year. About 24.4 was usual over the last 5 years. ITC is at ₹296.50, down 2.44% from the last close. Taken at 3:30 PM, 24 December.", say(StockFact.Pe))
        assertTrue(say(StockFact.MarketCap), say(StockFact.MarketCap).startsWith("ITC's market value is ₹3.72 lakh crore."))
        assertTrue(say(StockFact.YearRange), say(StockFact.YearRange).startsWith("In the last 52 weeks, ITC was between ₹253 and ₹405."))
        assertTrue(say(StockFact.Dividend, StockFact.Roe), say(StockFact.Dividend, StockFact.Roe).startsWith("ITC's dividend yield is 4.89%: that much of the price comes back as dividend in a year. ITC's return on equity is 29.3%, and 32% over 5 years."))
        assertTrue(say(StockFact.Debt), say(StockFact.Debt).startsWith("ITC has debts of ₹1,150 crore, 0.02 times the owners' money."))
        assertTrue(say(StockFact.Sales), say(StockFact.Sales).startsWith("ITC's sales in the year to Mar 2026 were ₹78,868 crore. They grew 10% a year over 5 years."))
        assertTrue(say(StockFact.Owners), say(StockFact.Owners).startsWith("ITC's shares are held by: foreign funds 33.2%, Indian funds 49.8%, government 0.04%, public 16.9%."))
        assertTrue(say(StockFact.Returns), say(StockFact.Returns).startsWith("ITC's share price fell 27% in a year, and rose 8% a year over 5 years."))
        assertTrue(say(StockFact.Chart), say(StockFact.Chart).endsWith("The chart is on the screen."))
        assertEquals("ITC is at ₹296.50, down 2.44% from the last close. Taken at 3:30 PM, 24 December. P/E ratio 19.7, market value ₹3.72 lakh crore, return on equity 29.3%, dividend yield 4.89%. 7 of 7 common checks look good. The chart and the details are on the screen.", say(StockFact.Everything))
        assertTrue(say(StockFact.Advice).startsWith("Whether to buy or sell is your decision; I can only show the numbers. ITC is at"))
    }

    /** Tata Elxsi's page for the group ends in March 2015, and the P/E ratio on it, 228, is of that year. */
    @Test fun numbersOfYearsAgoAreNoticed() {
        val f = StockReader.fundamentals(page)!!
        assertFalse(f.old(20811)); assertFalse("a year's result can be late", f.old(StockReader.yearEnd("Sep 2027")!!)); assertTrue(f.old(StockReader.yearEnd("Mar 2028")!!)); assertTrue(StockReader.fundamentals(page.replace("Mar 20", "Mar 19"))!!.old(20811))
    }

    /** Tata Motors Passenger Vehicles: P/E 19.4 with a loss per share and a return on equity of 75.7%, from the year in which the company was split. */
    @Test fun aOneTimeGainIsSaidToBeOne() {
        assertFalse(StockReader.fundamentals(page)!!.oneOff)
        val f = StockReader.fundamentals(page.replace(">15.08<", ">-6.69<").replace(">29.3<", ">75.7<"))!!
        assertEquals(-6.69, f.epsNow!!, 0.0); assertEquals(75.7, f.roe!!, 0.0); assertTrue(f.oneOff)
        val s = StockAnswers.Stock(Companies.of("TMPV")[0], StockReader.readHistory(yahoo()), weekly(400.0), f)
        assertNull(s.usualPe); assertTrue(StockAnswers.checks(s).none { "is 75.7%" in it.second || it.second.startsWith("Profit grew") })
        val all = say(StockFact.Everything, s = s)
        assertFalse(all, "75.7" in all); assertTrue(all, "a one-time gain or loss is in the profit" in all)
        assertTrue(say(StockFact.Roe, s = s), "A one-time gain or loss is in the profit, so this number says little." in say(StockFact.Roe, s = s))
    }

    @Test fun neverMakesANumberUp() {
        val s = StockAnswers.Stock(Companies.of("ITC")[0], StockReader.readHistory(yahoo()), Prices.NONE, null)
        assertEquals("ITC is at ₹296.50, down 2.44% from the last close. Taken at 3:30 PM, 24 December. I couldn't get ITC's fundamentals just now, so I won't guess.", say(StockFact.Everything, s = s))
        assertTrue(say(StockFact.Pe, s = s).startsWith("I couldn't get ITC's P/E ratio just now, so I won't guess."))
        val apple = StockAnswers.Stock(Company("AAPL", "Apple Inc.", "AAPL"), StockReader.readHistory(yahoo(270.0, 268.0, "USD")), Prices.NONE, null)
        assertTrue(say(StockFact.Price, s = apple).startsWith("Apple Inc. is at $270.00, up 0.75%"))
    }

    @Test fun theUsualPeNeedsYearsOfProfits() {
        val eps = StockReader.fundamentals(page)!!.eps
        assertEquals(400 / 16.39, StockReader.usualPe(weekly(400.0), eps)!!, 0.01)
        assertNull(StockReader.usualPe(weekly(400.0), eps.filterKeys { it >= "Mar 2025" })); assertNull(StockReader.usualPe(Prices.NONE, eps)); assertNull("losses", StockReader.usualPe(weekly(400.0), eps.mapValues { -it.value }))
    }

    @Test fun theCardIsKeptWithTheChat() {
        val c = StockAnswers.card(itc(), india, false)!!
        assertEquals("₹296.50", c.price); assertEquals("▼ 2.44%", c.change); assertEquals(false, c.up); assertEquals("3:30 PM, 24 December", c.time); assertEquals("Price: Yahoo Finance. Numbers: Screener.in", c.from)
        assertEquals(listOf("P/E ratio" to "19.7", "Usual P/E, 5 years" to "about 24.4", "Market value" to "₹3.72 lakh crore", "P/B ratio" to "5.20", "Return on equity" to "29.3%", "Return on capital" to "38.9%", "Profit per share" to "₹15.08", "Book value per share" to "₹57.0", "Dividend yield" to "4.89%", "Debt to equity" to "0.02", "52-week high" to "₹405", "52-week low" to "₹253"), c.facts.map { it.first to it.second.replace("5.19", "5.20") })
        assertEquals("Mar 2026" to "78,868 | 21,018", c.years.last()); assertEquals("Share price, 1 year" to "-27%", c.growth.last()); assertTrue(c.checks.any { it.first && it.second == "Debt is 0.02 times the owners' money (good up to 0.5)" })
        val back = StockCard.fromJson(org.json.JSONObject(c.toJson().toString()))
        assertEquals(c.toJson().toString(), back.toJson().toString()); assertEquals(c.facts, back.facts); assertEquals(c.checks, back.checks); assertEquals(c.daily.size, back.daily.size); assertEquals(false, back.up)
        assertTrue("small enough to be kept: ${c.toJson().toString().length}", c.toJson().toString().length < 12_000)
    }

    @Test fun findsTheFund() {
        val found = """[{"schemeCode":1,"schemeName":"Parag Parikh Flexi Cap Fund - Regular Plan - Growth"},{"schemeCode":2,"schemeName":"Parag Parikh Flexi Cap Fund - Direct Plan - Growth"},{"schemeCode":3,"schemeName":"Parag Parikh Flexi Cap Fund - Direct Plan - IDCW"},{"schemeCode":4,"schemeName":"Parag Parikh Tax Saver"}]"""
        assertEquals(2, StockAnswers.readFunds(found, "Parag Parikh Flexi Cap").first()); assertEquals(1, StockAnswers.readFunds(found, "Parag Parikh Flexi Cap regular").first()); assertEquals(emptyList<Int>(), StockAnswers.readFunds("[]", "x"))
        assertEquals("The NAV of Parag Parikh Flexi Cap Fund - Direct Plan - Growth is ₹93.4567. It is the value of 24 December 2026." to "2026-12-24", StockAnswers.readFund("""{"meta":{"scheme_name":"Parag Parikh Flexi Cap Fund - Direct Plan - Growth"},"data":[{"date":"24-12-2026","nav":"93.45670"}],"status":"SUCCESS"}"""))
        assertNull(StockAnswers.readFund("""{"meta":{},"data":[]}"""))
    }
}
