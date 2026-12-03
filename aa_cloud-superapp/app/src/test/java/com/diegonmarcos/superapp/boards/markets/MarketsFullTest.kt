package com.diegonmarcos.superapp.boards.markets

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * #2033 point 6: the Markets board's parsers on recorded answers of every declared source (2026-12-02), the curve
 * comparison points and spreads, and the declaration itself (superset of the badge's instruments, keyless endpoints).
 */
class MarketsFullTest {
    private fun res(name: String) = MarketsFullTest::class.java.classLoader!!.getResource("markets/$name")!!.readText()
    private val nc = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("notification_center").toString()
    private val decl get() = MarketsFull.parseDecl(nc)!!
    private fun curve(id: String) = decl.curves.first { it.id == id }

    @Test fun `the declaration carries every asset class, the badge's instruments, two curve sources and policy rates`() {
        val d = decl
        assertEquals(listOf("equity", "fx", "rates", "commodities", "crypto", "futures", "bond_prices"), d.classes.map { it.id })   // #2046 adds the last two
        val badge = JSONObject(nc).getJSONArray("producers").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .first { it.optString("id") == "markets_prices" }.getJSONArray("instruments")
        val badgeSymbols = (0 until badge.length()).map { badge.getJSONObject(it).getString("symbol") }
        assertTrue("the board is a superset of the badge's instruments", d.instruments.map { it.symbol }.containsAll(badgeSymbols))
        assertTrue(d.curves.map { it.id }.containsAll(listOf("ust", "ecb_aaa")))
        assertTrue(d.policies.map { it.id }.containsAll(listOf("ecb", "fed")))
        for (c in d.curves) assertTrue(c.id, c.tenors.all { it.second in MarketsFull.TENORS })
        val endpoints = listOf(d.quoteEndpoint) + d.curves.flatMap { listOf(it.endpoint, it.endpointYearAgo) } + d.policies.map { it.endpoint }
        for (e in endpoints.filter { it.isNotBlank() }) {
            assertTrue(e, e.startsWith("https://"))
            assertTrue("no key in $e", listOf("key=", "apikey", "api_key", "token=").none { e.lowercase().contains(it) })
        }
        assertTrue(curve("ust").endpoint.startsWith("https://www.federalreserve.gov/datadownload/"))
        assertTrue(curve("ecb_aaa").endpoint.startsWith("https://data-api.ecb.europa.eu/service/data/YC/"))
    }

    @Test fun `US Treasury curve from H15 - every tenor, holidays skipped, four comparison points, spreads`() {
        val h = MarketsFull.parseFedH15(res("fed-h15-treasury-cm-2026-12-02.csv"), curve("ust").tenors)
        assertEquals(LocalDate.parse("2026-11-30"), h.latest)
        assertNull("an ND row (holiday) is skipped, never zero", h.byDate[LocalDate.parse("2026-11-26")])
        val snaps = MarketsFull.snapshots(h)
        assertEquals(MarketsFull.POINTS, snaps.map { it.point })
        val today = snaps[0].yields
        assertEquals(MarketsFull.TENORS.toSet(), today.keys)
        assertEquals(4.93, today.getValue("10Y"), 1e-9)
        assertEquals(19.0, MarketsFull.spreadBp(today, "10Y", "2Y")!!, 1e-6)
        assertEquals(61.0, MarketsFull.spreadBp(today, "10Y", "3M")!!, 1e-6)
        assertEquals(LocalDate.parse("2026-11-23"), snaps[1].date)
        assertEquals(LocalDate.parse("2025-11-28"), snaps[3].date)
    }

    @Test fun `euro area curve from the ECB - recent and year-ago windows merge into four points`() {
        val c = curve("ecb_aaa")
        val h = MarketsFull.parseEcbCsv(res("ecb-yc-aaa-last25-2026-12-02.csv"), c.tenors)
            .merge(MarketsFull.parseEcbCsv(res("ecb-yc-aaa-year-ago-2026-12-02.csv"), c.tenors))
        assertEquals(LocalDate.parse("2026-12-01"), h.latest)
        val snaps = MarketsFull.snapshots(h)
        assertEquals(MarketsFull.POINTS, snaps.map { it.point })
        assertEquals(LocalDate.parse("2025-12-01"), snaps[3].date)
        assertEquals(c.tenors.map { it.second }.toSet(), snaps[0].yields.keys)
        assertTrue("the ECB publishes no 1M point", "1M" !in snaps[0].yields)
        assertNotNull(MarketsFull.spreadBp(snaps[0].yields, "10Y", "2Y"))
        // without the year-ago window the 1y point is left out, not guessed
        val recent = MarketsFull.snapshots(MarketsFull.parseEcbCsv(res("ecb-yc-aaa-last25-2026-12-02.csv"), c.tenors))
        assertEquals(listOf("today", "1w", "1m"), recent.map { it.point })
    }

    @Test fun `policy rates - ECB key rates and the NY Fed EFFR with the target range`() {
        val p = decl.policies.first { it.id == "ecb" }
        val ecb = MarketsFull.ecbRates(MarketsFull.parseEcbCsv(res("ecb-key-rates-2026-12-02.csv"), p.series), p.series)
        assertEquals(listOf("Deposit facility rate", "Main refinancing operations rate", "Marginal lending facility rate"), ecb.map { it.label })
        assertEquals("2.50%", ecb[0].value)
        assertEquals("since 2026-09-16", ecb[0].date)
        val fed = MarketsFull.parseNyFedEffr(res("nyfed-effr-2026-12-02.json"))
        assertEquals("3.89%", fed.first { it.label.startsWith("Effective") }.value)
        assertEquals("3.75% – 4.00%", fed.first { it.label == "FOMC target range" }.value)
        assertTrue(MarketsFull.parseNyFedEffr("not json").isEmpty())
    }

    @Test fun `a quote carries every field the source sends, a broken one says why`() {
        val q = MarketsFull.parseQuote("^GSPC", res("yahoo-chart-gspc.json"))
        assertEquals(6850.25, q.price!!, 1e-9)
        assertEquals(30.25, q.change!!, 1e-9)
        assertEquals(30.25 / 6820.0 * 100, q.changePct!!, 1e-9)
        assertEquals(6812.4, q.dayLow!!, 1e-9); assertEquals(6871.1, q.dayHigh!!, 1e-9)
        assertEquals(4835.04, q.low52!!, 1e-9); assertEquals(6920.5, q.high52!!, 1e-9)
        assertEquals(2873450000L, q.volume)
        assertEquals(1764709200000L, q.asOfMs)
        assertEquals("S&P 500", q.name)
        val bad = MarketsFull.parseQuote("X", """{"chart":{"result":[{"meta":{"regularMarketPrice":0}}]}}""")
        assertNull(bad.price); assertNotNull(bad.error)
        assertNotNull(MarketsFull.parseQuote("X", null).error)
    }

    @Test fun `a source with no answer gives no curve`() {
        assertNull(MarketsFull.parseFedH15("<html>404</html>", curve("ust").tenors).latest)
        assertTrue(MarketsFull.snapshots(MarketsFull.parseEcbCsv("", curve("ecb_aaa").tenors)).isEmpty())
    }

    @Test fun `the year-ago window is two weeks ending one day after the same date last year`() {
        assertEquals("s=2025-11-18&e=2025-12-03", MarketsFull.yearAgoUrl("s={start}&e={end}", LocalDate.parse("2026-12-02")))
    }
}
