package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.calc.Block
import com.diegonmarcos.capitalfinterm.calc.Calc
import com.diegonmarcos.capitalfinterm.calc.Form
import com.diegonmarcos.capitalfinterm.calc.FxEngine
import com.diegonmarcos.capitalfinterm.calc.FxPages
import com.diegonmarcos.capitalfinterm.calc.Market
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2465 PR > FX against the attachment's model formulas (fx-multi-model-pricing-terminal.html) on its EUR/USD figures, and its parity. */
class FxCalcTest {
    private val md = Market.parse(DataFiles.pricingMarketJson)
    private val eur = md.pairs.first { it.id == "EUR/USD" }
    private fun eq(want: Double, got: Double) = assertEquals(want, got, 1e-9)

    @Test fun theUniverseIsTheAttachments() {
        assertEquals(19, md.pairs.size)
        assertEquals(7, md.pairs.count { it.group == "G10" })
        assertEquals(11, md.pairs.count { it.brics })
        assertEquals(12, md.pairs.count { it.group == "EM" })
    }

    @Test fun everyModelOfEurUsd() {
        val m = FxEngine.models(eur, FxEngine.Setup())
        val s = 1.0425
        eq(s, m.spot)
        eq(114.5 / 100.0, m.pppAbs)
        eq(s * 1.027 / 1.022, m.pppRel)
        eq(s * (1 + 0.0375 - 0.0012) / 1.025, m.cip)
        eq(s * (1 + 0.0375 - 0.0015) / 1.025, m.uip)
        eq(s * (1 - 0.015 - 0.035 + 0.0608 - 0.012), m.beer)
        eq(s * (1 + 2.8 / 30.0), m.feer)
        eq(s * (1 - 1.7 * 28 / 10000), m.micro)
        eq(eur.history.average(), m.value)
        eq(0.2 * m.ppp + 0.15 * m.cip + 0.1 * m.uip + 0.25 * m.beer + 0.2 * m.feer + 0.1 * m.micro, m.composite)
        eq(s * ((1 + 0.0375 - 0.0012) / 1.025) * ((1 + 0.0375 - 0.0012) / 1.025), FxEngine.models(eur, FxEngine.Setup(tenor = 2.0)).cip)
    }

    @Test fun arbitrageAndSignals() {
        val a = FxEngine.arbitrage(eur, 1.0, 1.015, 1_000_000.0) { it.toString() }
        eq(150.0, Math.round(a.gapBps * 1e6) / 1e6)
        eq(15000.0, Math.round(a.profit * 1e6) / 1e6)
        assertTrue(a.strategy.startsWith("Forward is rich: Borrow USD, buy EUR"))
        assertEquals("Strong Buy", FxEngine.signal(9, 0, 2))
        assertEquals("Buy", FxEngine.signal(7, 5))
        // the declared snapshot answers EUR/USD Daily, another timeframe is computed
        assertEquals(1.07, FxPages.techData(Form(emptyMap()), md, md.pairs).price, 0.0)
        val w = FxPages.techData(Form(mapOf("fx-tech-tf" to "Weekly")), md, md.pairs)
        assertEquals(12, w.indicators.size)
        assertEquals(6, w.averages.size)
        assertEquals(listOf("Classic", "Fibonacci", "Camarilla", "Woodie's", "DeMark's"), w.pivots.map { it[0] })
    }

    @Test fun everyTabDrawsEveryPairAndEveryInput() {
        val keys = mutableSetOf<String>()
        for ((tab, _) in FxPages.TABS) for (view in listOf("beer", "feer")) {
            val blocks = Calc.page("pr-fx", mapOf("fx-tab" to tab, "fx-bf-view" to view), md)
            blocks.filterIsInstance<Block.Grid>().forEach { g -> g.rows.forEach { r -> r.forEach { if (it.field.isNotEmpty()) keys += it.field.substringAfterLast(':') } } }
            if (tab != "technical") assertTrue(tab, blocks.filterIsInstance<Block.Grid>().first().rows.size == 19)
        }
        val inputs = setOf("spot", "spreadPips", "basketBase", "basketQuote", "cpiBase", "cpiQuote", "rateBase", "rateQuote", "xccyBasisBps", "prodDiff", "nfaDiff", "totDiff",
            "caActualNet", "caNormNet", "tradeElast", "flowReal", "flowCorp", "flowHf", "flowCb", "lambdaBps")
        assertEquals(inputs, keys)
        val drawer = Calc.page("pr-fx", mapOf("fx-drawer" to "EUR/USD"), md)
        assertTrue(drawer.filterIsInstance<Block.Chart>().size >= 2)
    }

    @Test fun editsFiltersSortAndReset() {
        var v = Calc.act("pr-fx", mapOf("fx:EUR/USD:spot" to "2"), "fx-sort:deltaComp", md)
        assertEquals("desc", v["fx-dir"])
        assertEquals(2.0, FxPages.pairs(Form(v), md).first { it.id == "EUR/USD" }.nums["spot"])
        assertEquals(12, FxPages.csv(Form(mapOf("fx-group" to "EM")), md).lines().size - 1)
        v = Calc.act("pr-fx", v, "fx-ticket", md, Random(1))
        assertEquals(1, v.getValue("fx-tapelog").lines().size)
        v = Calc.act("pr-fx", v, "fx-shock:1", md)
        assertEquals(3.6725, FxPages.pairs(Form(v), md).first { it.id == "USD/AED" }.nums["spot"])
        v = Calc.act("pr-fx", v, "fx-reset", md)
        assertTrue(v.keys.none { it.startsWith("fx:") })
    }
}
