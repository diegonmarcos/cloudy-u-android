package com.diegonmarcos.superapp.boards.markets

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import com.diegonmarcos.superapp.notificationcenter.BadgeDeclaration
import com.diegonmarcos.superapp.notificationcenter.MarketsBadgeLines
import com.diegonmarcos.superapp.notificationcenter.MarketsQuotes
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/**
 * #2033 point 6: Notify > Boards > Markets is a FULL market data page and a superset of the persistent Markets badge.
 *
 *   T1 badge-to-board parity: every line id the badge emits (rows, power-saving line, failure reason, buttons, tap) is drawn
 *   T2 mutation: a board that drops one instrument row of the badge goes red
 *   T3 every declared instrument has every quote field, grouped by asset class (fake source)
 *   T4 the yield curve chart renders with a fake curve; tenor cells and spreads for every comparison point
 *   T5 a curve source that cannot answer shows its reason, no numbers
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MarketsBoard2033ComposeTest : KitPageHarness() {
    private val now = 1_764_720_000_000L
    private val nc = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("notification_center").toString()
    private val decl = MarketsFull.parseDecl(nc)!!

    private val badgeInstruments = listOf(
        BadgeDeclaration.Instrument("BRL=X", "USD/BRL", 4, "https://finance.yahoo.com/quote/BRL%3DX"),
        BadgeDeclaration.Instrument("EURUSD=X", "EUR/USD", 4, "https://finance.yahoo.com/quote/EURUSD%3DX"),
        BadgeDeclaration.Instrument("CL=F", "WTI", 2, "https://finance.yahoo.com/quote/CL%3DF"),
    )

    private fun badge(): MarketsBadgeLines.Badge = MarketsBadgeLines.assemble(
        "Markets", "No instruments", "Yahoo Finance", "Power saving: prices are not refreshed",
        badgeInstruments,
        mapOf(
            "BRL=X" to MarketsQuotes.Quote("BRL=X", 5.1421, now - 60_000, MarketsQuotes.Status.OK),
            "EURUSD=X" to MarketsQuotes.Quote("EURUSD=X", 1.0812, now - 60_000, MarketsQuotes.Status.OK),
            "CL=F" to MarketsQuotes.unavailable("CL=F", "Rate limited by Yahoo (429)."),
        ),
        now, 3 * 3_600_000L, showActions = true, zone = java.util.TimeZone.getTimeZone("UTC"))

    private fun quote(sym: String, p: Double) = MarketsFull.Quote(sym, p, p * 0.99, p * 0.98, p * 1.01, p * 0.8, p * 1.2, 1_200_000L,
        now - 120_000, "USD", "NYQ", sym, null, now - 60_000)

    private fun history(): MarketsFull.History {
        val m = java.util.TreeMap<LocalDate, Map<String, Double>>()
        val last = LocalDate.parse("2026-11-30")
        fun curve(shift: Double) = MarketsFull.TENORS.withIndex().associate { (i, t) -> t to 4.0 + i * 0.1 + shift }
        m[last] = curve(0.0); m[last.minusWeeks(1)] = curve(0.05); m[last.minusMonths(1)] = curve(-0.1); m[last.minusYears(1)] = curve(-0.4)
        return MarketsFull.History(m)
    }

    private fun model(curveOk: Boolean = true): MarketsBoard.Model {
        val quotes = decl.instruments.associate { it.symbol to quote(it.symbol, 100.0) }
        val ust = decl.curves.first { it.id == "ust" }
        val curves = listOf(
            if (curveOk) MarketsBoardRepo.CurveData(ust, history(), now - 3_600_000, null, 0L)
            else MarketsBoardRepo.CurveData(ust, MarketsFull.empty(), 0L, "HTTP 503 from www.federalreserve.gov", now),
        )
        val pol = decl.policies.first { it.id == "fed" }
        val policies = listOf(MarketsBoardRepo.PolicyData(pol, listOf(MarketsFull.Rate("FOMC target range", "3.75% – 4.00%", "2026-12-01")), now, null, 0L))
        return MarketsBoard.Model(badge(), decl, MarketsBoardRepo.Data(quotes, curves, policies), now, "live")
    }

    private fun tags(): Set<String> =
        compose.onAllNodes(hasAnyAncestor(hasTestTag("root")), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }.toSet()

    private fun show(m: MarketsBoard.Model, badgeLine: (MarketsBadgeLines.Line) -> Boolean = { true }) {
        showKit { Column(Modifier.verticalScroll(rememberScrollState()).testTag("root")) { MarketsBoard.Content(m, badgeLine) } }
        compose.waitForIdle()
    }

    private fun missingBadgeLines(b: MarketsBadgeLines.Badge): List<String> {
        val t = tags()
        return b.lines.filter { l ->
            MarketsBoardTags.badge(l.id) !in t ||
                compose.onAllNodesWithText(l.text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }.map { it.id }
    }

    @Test fun `T1 every line the badge emits is on the board`() {
        val m = model()
        val ids = m.badge.lines.map { it.id }
        assertTrue(ids.containsAll(listOf("title", "text", "row:BRL=X", "row:EURUSD=X", "row:CL=F", "power_saving", "reason:0", "subtext", "tap")))
        assertEquals(3, ids.count { it.startsWith(MarketsBadgeLines.ACTION) })
        show(m)
        assertEquals(emptyList<String>(), missingBadgeLines(m.badge))
        assertTrue(MarketsBoardTags.BADGE_STATE in tags())
    }

    @Test fun `T2 mutation - a board that drops one badge row goes red`() {
        val m = model()
        show(m) { it.id != "row:EURUSD=X" }
        assertEquals(listOf("row:EURUSD=X"), missingBadgeLines(m.badge))
    }

    @Test fun `T3 every instrument has every quote field, by asset class`() {
        show(model())
        val t = tags()
        val want = decl.classes.map { MarketsBoardTags.assetClass(it.id) } +
            decl.instruments.map { MarketsBoardTags.row(it.symbol) } +
            decl.instruments.flatMap { i -> MarketsFull.QUOTE_FIELDS.map { MarketsBoardTags.cell(i.symbol, it) } }
        assertEquals(emptyList<String>(), want.filter { it !in t })
    }

    @Test fun `T4 the curve chart renders with a fake curve, every tenor and spread per point`() {
        show(model())
        val t = tags()
        assertTrue(MarketsBoardTags.chart("ust") in t)
        val want = MarketsFull.POINTS.flatMap { p -> MarketsFull.TENORS.map { MarketsBoardTags.tenor("ust", p, it) } } +
            MarketsFull.POINTS.flatMap { p -> listOf("2s10s", "3m10y").map { MarketsBoardTags.spread("ust", p, it) } }
        assertEquals(emptyList<String>(), want.filter { it !in t })
        // 10Y - 2Y on the fake curve: index 8 vs 4, 0.1 % apart each = +40 bp
        assertTrue(compose.onAllNodesWithText("+40 bp", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(MarketsBoardTags.policy("fed") in t)
        assertTrue(MarketsBoardTags.source("ust") in t && MarketsBoardTags.source("quotes") in t)
    }

    @Test fun `T5 a curve source that cannot answer says why and draws no chart`() {
        show(model(curveOk = false))
        val t = tags()
        assertTrue(MarketsBoardTags.curveError("ust") in t)
        assertTrue(MarketsBoardTags.chart("ust") !in t)
        assertTrue(compose.onAllNodesWithText("HTTP 503 from www.federalreserve.gov", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }
}
