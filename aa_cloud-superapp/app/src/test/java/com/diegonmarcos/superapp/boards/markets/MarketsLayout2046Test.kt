package com.diegonmarcos.superapp.boards.markets

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2046 the Markets board's reference layout, pure side, on recorded Yahoo spark answers (2026-12-03): the batch parser keeps
 * every symbol's quote and intraday series, the sector weights and day returns, the treemap, the sort, and the declaration
 * (every instrument of the screenshots is declared; every symbol the layout draws is a declared instrument; keyless).
 */
class MarketsLayout2046Test {
    private fun res(name: String) = MarketsLayout2046Test::class.java.classLoader!!.getResource("markets/$name")!!.readText()
    private val nc = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("notification_center").toString()
    private val decl get() = MarketsFull.parseDecl(nc)!!

    @Test fun `the layout is declared, every symbol it draws is a declared instrument, every screenshot instrument is there`() {
        val d = decl
        val l = d.layout
        assertNotNull(l); l!!
        assertEquals(listOf("overview", "world_indices", "futures", "bonds", "currencies", "sectors", "crypto"), l.tabs)
        assertEquals(listOf("ES=F", "YM=F", "NQ=F", "RTY=F"), l.ticker.map { it.first })
        assertEquals(listOf("americas", "europe", "asia"), l.worldIndices.map { it.id })
        assertEquals(listOf("commodities", "currencies", "treasury"), l.assets.map { it.id })
        assertEquals(emptyList<String>(), (l.symbols - d.bySymbol.keys).toList())
        val screenshots = listOf(
            "^VIX", "^GSPTSE", "^DJI", "^RUT", "DX-Y.NYB", "FPACEBOUS-USD-TR.FGI", "^GSPC", "^IXIC", "^BVSP",
            "^GDAXI", "^FTSE", "^FCHI", "^STOXX50E", "^N100", "FPCPEXVE-USD-TR.FGI", "^XDB", "^125904-USD-STRD", "^XDE",
            "^KS11", "^N225", "^AXJO", "^XDA", "^XDN", "FPCPEXVA-USD-TR.FGI", "000001.SS", "^BSESN", "^HSI",
            "SI=F", "PL=F", "GC=F", "HG=F", "CL=F", "BZ=F", "NG=F",
            "GBP=X", "MXN=X", "AUD=X", "CAD=X", "HKD=X", "JPY=X", "EURUSD=X",
            "^FVX", "^TNX", "TLT", "^IRX", "^TYX", "ZN=F", "ZT=F", "ES=F", "YM=F", "NQ=F", "RTY=F")
        assertEquals(emptyList<String>(), screenshots.filter { it !in d.bySymbol })
        val bonds = l.tabGroups.getValue("bonds").first().symbols
        assertTrue(bonds.containsAll(listOf("^IRX", "^FVX", "^TNX", "^TYX", "ZT=F", "ZN=F")))
        assertEquals(11, l.sectors.size)
        // keyless, batched within Yahoo's 20-symbol limit
        assertEquals(20, d.batchMax)
        for (e in listOf(d.batchEndpoint, l.sectorsEndpoint)) {
            assertTrue(e, e.startsWith("https://query1.finance.yahoo.com/v7/finance/spark?symbols={symbols}"))
            assertTrue(listOf("key=", "apikey", "crumb", "token=").none { e.lowercase().contains(it) })
        }
        // the #2033 content stays declared (rule 16)
        assertTrue(d.curves.map { it.id }.containsAll(listOf("ust", "ecb_aaa", "ecb_all")))
        assertTrue(d.policies.map { it.id }.containsAll(listOf("ecb", "fed")))
    }

    @Test fun `a spark answer splits into chart bodies the quote parser reads, with the intraday series`() {
        val body = res("yahoo-spark-indices-2026-12-03.json")
        val parts = MarketsFull.parseSpark(body)
        val raw = JSONObject(body).getJSONObject("spark").getJSONArray("result")
        assertEquals(raw.length(), parts.size)
        for (i in 0 until raw.length()) {
            val r = raw.getJSONObject(i)
            val sym = r.getString("symbol")
            val resp = r.getJSONArray("response").getJSONObject(0)
            val meta = resp.getJSONObject("meta")
            val q = MarketsFull.parseQuote(sym, parts.getValue(sym))
            assertEquals(sym, meta.getDouble("regularMarketPrice"), q.price!!, 1e-9)
            assertEquals(sym, meta.getDouble("previousClose"), q.previousClose!!, 1e-9)
            assertEquals(sym, meta.getDouble("fiftyTwoWeekHigh"), q.high52!!, 1e-9)
            val closes = resp.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).getJSONArray("close")
            val want = (0 until closes.length()).mapNotNull { k -> (closes.opt(k) as? Number)?.toDouble() }
            assertEquals(sym, want, MarketsFull.series(parts.getValue(sym)))
        }
        val gspc = MarketsFull.parseQuote("^GSPC", parts.getValue("^GSPC"))
        assertEquals(7401.26, gspc.price!!, 1e-9)
        assertEquals(-0.0397, gspc.changePct!!, 0.001)
        // Yahoo sends "currency": null for some indexes: no currency, never the text "null"
        assertNull(MarketsFull.parseQuote("^STOXX50E", parts.getValue("^STOXX50E")).currency)
        assertEquals("USD", gspc.currency)
        // a broken answer: nothing, never a number
        assertEquals(emptyMap<String, String>(), MarketsFull.parseSpark("""{"spark":{"result":null,"error":{"code":"Bad Request"}}}"""))
        assertEquals(emptyMap<String, String>(), MarketsFull.parseSpark(null))
    }

    @Test fun `sector weights are the levels' shares, the day return is against the last close before the session`() {
        val l = decl.layout!!
        val rows = MarketsFull.sectors(l.sectors, res("yahoo-spark-sectors-5d-2026-12-03.json"))
        assertEquals(11, rows.size)
        assertEquals(100.0, rows.sumOf { it.weightPct!! }, 1e-6)
        val tech = rows.first { it.symbol == "^YH311" }
        // Yahoo's own figures for that moment: Technology 31.11 % of the market, +0.08 % on the day; Energy +2.10 %
        assertEquals(31.11, tech.weightPct!!, 0.01)
        assertEquals(0.08, tech.dayPct!!, 0.01)
        assertEquals(2.10, rows.first { it.symbol == "^YH309" }.dayPct!!, 0.01)
        assertEquals(1.55, rows.first { it.symbol == "^YH207" }.dayPct!!, 0.01)
        // a sector the answer lacks has no numbers
        val missing = MarketsFull.sectors(l.sectors + MarketsFull.SectorDecl("^YH999", "Nowhere"), res("yahoo-spark-sectors-5d-2026-12-03.json"))
        val none = missing.first { it.symbol == "^YH999" }
        assertNull(none.level); assertNull(none.weightPct); assertNull(none.dayPct)
    }

    @Test fun `treemap tiles cover the box with areas equal to the weights`() {
        val w = listOf(31.11, 13.63, 10.53, 10.20, 9.82, 8.53, 4.85, 4.81, 2.47, 2.06, 2.00)
        val tiles = MarketsFull.treemap(w, 0.9f)
        assertEquals(w.size, tiles.size)
        val total = w.sum()
        for (t in tiles) {
            assertEquals(w[t.index] / total, (t.w * t.h).toDouble(), 1e-4)
            assertTrue(t.x >= -1e-6 && t.y >= -1e-6 && t.x + t.w <= 1.0001f && t.y + t.h <= 1.0001f)
        }
        assertEquals(1.0, tiles.sumOf { (it.w * it.h).toDouble() }, 1e-4)
        assertTrue(MarketsFull.treemap(listOf(0.0, -1.0)).isEmpty())
    }

    @Test fun `sort by change percent and heat colours`() {
        fun q(s: String, p: Double?, pc: Double?) = MarketsFull.Quote(s, p, pc, null, null, null, null, null, 0L, null, null, null)
        val quotes = mapOf("A" to q("A", 101.0, 100.0), "B" to q("B", 98.0, 100.0), "C" to q("C", null, null), "D" to q("D", 103.0, 100.0))
        val syms = listOf("A", "B", "C", "D")
        assertEquals(syms, MarketsFull.sorted(syms, quotes, 0))
        assertEquals(listOf("D", "A", "B", "C"), MarketsFull.sorted(syms, quotes, 1))
        assertEquals(listOf("B", "A", "D", "C"), MarketsFull.sorted(syms, quotes, 2))
        val up = MarketsFull.heat(3.5); val down = MarketsFull.heat(-3.5); val flat = MarketsFull.heat(0.0)
        assertTrue((up shr 8 and 0xFF) > (up shr 16 and 0xFF))       // green dominates
        assertTrue((down shr 16 and 0xFF) > (down shr 8 and 0xFF))    // red dominates
        assertEquals(0xFF4A4C54.toInt(), flat)
    }
}
