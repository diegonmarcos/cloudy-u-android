package com.diegonmarcos.superapp.boards.markets

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.notificationcenter.MarketsBadgeLines
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/**
 * #2046 Notify > Boards > Markets in the reference layout, drawn from recorded Yahoo spark answers (2026-12-03):
 *   M1 Overview: ticker strip, the seven tabs, the region tables (every declared symbol a row, with its sparkline), the
 *      Assets tables, the sectors list and heatmap; then every #2033 block (badge, class tables, curves, policy, sources)
 *   M2 a table sorts by change % (tap the header); M3 each tab draws its view (Bonds: the 52-week range bars and the curves)
 *   M4 a symbol the source did not answer shows a dash, never a number; M5 field parity with #2033 kept on Overview
 *   M6 screenshots: board-2046-markets-overview.png, board-2046-markets-bonds.png (app/build/board-shots)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h4000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarketsBoard2046ComposeTest : KitPageHarness() {
    private val now = 1_796_290_800_000L
    private val nc = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("notification_center").toString()
    private val decl = MarketsFull.parseDecl(nc)!!
    private fun res(name: String) = MarketsBoard2046ComposeTest::class.java.classLoader!!.getResource("markets/$name")!!.readText()

    private fun parts(): Map<String, String> = listOf("indices", "commodities", "fx-bonds", "crypto-sectors-etf", "rest")
        .flatMap { MarketsFull.parseSpark(res("yahoo-spark-$it-2026-12-03.json")).entries }.associate { it.key to it.value }

    private fun model(drop: Set<String> = emptySet()): MarketsBoard.Model {
        val p = parts()
        val quotes = decl.instruments.associate { i ->
            val b = p[i.symbol]?.takeIf { i.symbol !in drop }
            i.symbol to MarketsFull.parseQuote(i.symbol, b).copy(fetchedMs = if (b != null) now - 300_000 else 0L,
                error = if (b == null) "the batch answer carries no quote for ${i.symbol}" else null)
        }
        val series = decl.instruments.associate { it.symbol to MarketsFull.series(p[it.symbol]?.takeIf { _ -> it.symbol !in drop }) }
        val l = decl.layout!!
        val sectors = MarketsBoardRepo.SectorData(MarketsFull.sectors(l.sectors, res("yahoo-spark-sectors-5d-2026-12-03.json")), now - 300_000, null)
        val h = java.util.TreeMap<LocalDate, Map<String, Double>>()
        val last = LocalDate.parse("2026-12-02")
        fun curve(shift: Double) = MarketsFull.TENORS.withIndex().associate { (k, t) -> t to 4.0 + k * 0.1 + shift }
        h[last] = curve(0.0); h[last.minusWeeks(1)] = curve(0.05); h[last.minusMonths(1)] = curve(-0.1); h[last.minusYears(1)] = curve(-0.4)
        val curves = listOf(MarketsBoardRepo.CurveData(decl.curves.first { it.id == "ust" }, MarketsFull.History(h), now - 3_600_000, null, 0L))
        val pol = decl.policies.first { it.id == "fed" }
        val policies = listOf(MarketsBoardRepo.PolicyData(pol, listOf(MarketsFull.Rate("FOMC target range", "3.75% – 4.00%", "2026-12-01")), now, null, 0L))
        val badge = MarketsBadgeLines.assemble("Markets", "No instruments", "Yahoo Finance", "", emptyList(), emptyMap(), now, 3 * 3_600_000L,
            showActions = false, zone = java.util.TimeZone.getTimeZone("UTC"))
        return MarketsBoard.Model(badge, decl, MarketsBoardRepo.Data(quotes, curves, policies, series, sectors), now, "live")
    }

    private fun tags(): List<String> =
        compose.onAllNodes(hasAnyAncestor(hasTestTag("root")), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private fun show(m: MarketsBoard.Model) {
        showKit {
            Column(Modifier.fillMaxWidth().background(Color(0xFF101013)).padding(8.dp).verticalScroll(rememberScrollState()).testTag("root")) {
                MarketsBoard.Content(m)
            }
        }
        compose.waitForIdle()
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test fun `M1 Overview draws the ticker, the tabs, every region and asset table, the sectors, then the 2033 blocks`() {
        show(model())
        val t = tags().toSet()
        val l = decl.layout!!
        assertTrue(MarketsLayoutTags.TICKER in t)
        for ((s, _) in l.ticker) assertTrue(s, MarketsLayoutTags.ticker(s) in t)
        assertTrue(MarketsLayoutTags.tabSelected("overview") in t)
        for (tab in l.tabs.drop(1)) assertTrue(tab, MarketsLayoutTags.tab(tab) in t)
        for (g in l.worldIndices + l.assets) {
            assertTrue(g.id, MarketsLayoutTags.table(g.id) in t)
            for (s in g.symbols) {
                assertTrue("${g.id} $s", MarketsLayoutTags.tableRow(g.id, s) in t)
                assertTrue("${g.id} $s spark", MarketsLayoutTags.spark(g.id, s) in t)
            }
        }
        for (s in l.sectors) {
            assertTrue(s.symbol, MarketsLayoutTags.sectorRow(s.symbol) in t)
            assertTrue(s.symbol, MarketsLayoutTags.heatTile(s.symbol) in t)
        }
        assertTrue(compose.onAllNodesWithText("31.11%", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(MarketsLayoutTags.QUOTES_AGE in t)
        // the #2033 blocks follow on Overview (rule 16)
        val want = listOf(MarketsBoardTags.card("badge"), MarketsBoardTags.chart("ust"), MarketsBoardTags.policy("fed"), MarketsBoardTags.source("quotes"),
            MarketsBoardTags.source("quotes_batch"), MarketsBoardTags.source("sectors")) +
            decl.classes.map { MarketsBoardTags.assetClass(it.id) } + decl.instruments.flatMap { i -> MarketsFull.QUOTE_FIELDS.map { MarketsBoardTags.cell(i.symbol, it) } }
        assertEquals(emptyList<String>(), want.filter { it !in t })
        // order: the reference layout first, the #2033 page after it
        val order = tags()
        assertTrue(order.indexOf(MarketsLayoutTags.TICKER) < order.indexOf(MarketsLayoutTags.OVERVIEW))
        assertTrue(order.indexOf(MarketsLayoutTags.OVERVIEW) < order.indexOf(MarketsBoardTags.card("badge")))
    }

    @Test fun `M2 a table sorts by change percent`() {
        show(model())
        fun rows(id: String) = tags().filter { it.startsWith("mkboard:table:$id:row:") }.map { it.substringAfter(":row:") }
        val g = decl.layout!!.worldIndices.first { it.id == "americas" }
        assertEquals(g.symbols, rows("americas"))
        click(MarketsLayoutTags.sort("americas"))
        val q = model().data!!.quotes
        val desc = rows("americas")
        assertEquals(MarketsFull.sorted(g.symbols, q, 1), desc)
        val pcts = desc.mapNotNull { q[it]?.changePct }
        assertEquals(pcts.sortedDescending(), pcts)
        click(MarketsLayoutTags.sort("americas"))
        val asc = rows("americas")
        assertEquals(MarketsFull.sorted(g.symbols, q, 2), asc)
        assertTrue("ascending differs from the declared order", asc != g.symbols)
        assertEquals(asc.mapNotNull { q[it]?.changePct }.sorted(), asc.mapNotNull { q[it]?.changePct })
    }

    @Test fun `M3 every tab draws its view, Bonds with range bars, curves and policy rates`() {
        show(model())
        val l = decl.layout!!
        for (tab in l.tabs.drop(1)) {
            click(MarketsLayoutTags.tab(tab))
            val t = tags().toSet()
            assertTrue(tab, MarketsLayoutTags.tabSelected(tab) in t)
            assertTrue("$tab keeps the ticker", MarketsLayoutTags.TICKER in t)
            when (tab) {
                "world_indices" -> for (g in l.worldIndices) assertTrue(MarketsLayoutTags.table(g.id) in t)
                "sectors" -> assertTrue(MarketsLayoutTags.SECTORS in t)
                "bonds" -> {
                    for (s in l.tabGroups.getValue("bonds").first().symbols) {
                        assertTrue(s, MarketsLayoutTags.bondRow(s) in t); assertTrue(s, MarketsLayoutTags.range52(s) in t)
                    }
                    assertTrue(MarketsBoardTags.chart("ust") in t); assertTrue(MarketsBoardTags.policy("fed") in t)
                    shot("board-2046-markets-bonds.png")
                }
                else -> for (g in l.tabGroups.getValue(tab)) for (s in g.symbols) assertTrue("$tab $s", MarketsLayoutTags.tableRow(g.id, s) in t)
            }
        }
        click(MarketsLayoutTags.tab("overview"))
        assertTrue(MarketsLayoutTags.OVERVIEW in tags())
    }

    @Test fun `M4 a symbol the source did not answer is a dash with its reason`() {
        show(model(drop = setOf("^VIX")))
        val row = compose.onNodeWithTag(MarketsLayoutTags.tablePct("americas", "^VIX"), useUnmergedTree = true).fetchSemanticsNode()
        assertEquals("—", row.config.getOrNull(SemanticsProperties.Text)!!.joinToString { it.text })
        assertTrue(compose.onAllNodesWithText("the batch answer carries no quote for ^VIX", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    private fun shot(name: String) {
        var drawn: android.graphics.Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            drawn = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(drawn!!))
        }
        val bmp = drawn!!
        File("build/board-shots").apply { mkdirs() }.let { File(it, name) }.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val seen = HashSet<Int>()
        for (x in 0 until bmp.width step 9) for (y in 0 until bmp.height step 9) seen += bmp.getPixel(x, y)
        assertTrue("$name is blank (${seen.size} colours)", seen.size > 8)
    }

    @Test fun `M6 screenshot of the Overview`() {
        show(model())
        shot("board-2046-markets-overview.png")
    }
}
