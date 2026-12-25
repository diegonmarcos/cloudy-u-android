package com.diegonmarcos.cloudme

import com.diegonmarcos.cloudme.money.Fig
import com.diegonmarcos.cloudme.money.Folio
import com.diegonmarcos.cloudme.money.Held
import com.diegonmarcos.cloudme.money.Point
import com.diegonmarcos.cloudme.money.Sample
import com.diegonmarcos.cloudme.money.Scenario
import com.diegonmarcos.cloudme.money.Sleeve
import com.diegonmarcos.cloudme.money.SpendRules
import com.diegonmarcos.cloudme.money.Tx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * #2434 the real sample file through MoneySample.kt and MoneyMath.kt, against figures computed separately from the same file. The
 * sleeves and benchmark are money-decl.json's. Gradle runs it as MoneySample2434Test (Robolectric, for org.json);
 * test/test-money-2434.sh runs it on a plain JVM with planted defects.
 */
abstract class MoneySampleChecks {
    private val s = Sample.parse(File("../data/web/trackers/money-sample-portfolio.json").readText())
    private val sleeves = listOf(
        Sleeve("growth", "Growth", 20.0, false, "#9775FA"), Sleeve("blue_chips", "Blue chips", 20.0, false, "#4DABF7"),
        Sleeve("em_fixed_income", "EM fixed income", 60.0, true, "#38D9A9"),
    )
    private val held = s.held("USD")
    private val total = Folio.totalValue(held)
    private val series = Folio.series(held.map { (it.p.quantity * it.rate) to s.histories.getValue(it.p.ticker) })
    private val bench = Folio.benchmark(listOf(20.0 to s.histories.getValue("QQQ"), 20.0 to s.histories.getValue("DIA"), 60.0 to s.histories.getValue("EMB")))
    private val bonds = held.filter { it.p.sleeve == "em_fixed_income" }
    private val equities = held - bonds.toSet()
    private val asOf = LocalDate.parse("2026-12-24")

    private fun eq(want: Double, got: Fig, tolerance: Double = 0.02) {
        assertNotNull(got.why, got.v)
        assertEquals(want, got.v!!, tolerance)
    }

    @Test fun `twelve holdings, the value, the cost and today`() {
        assertEquals(12, held.size)
        assertEquals(527840.12, total, 0.01)
        assertEquals(500000.0, held.sumOf { it.invested }, 0.5)
        assertEquals(-1212.1, held.sumOf { it.today!! }, 0.5)
        held.forEach { assertEquals(it.p.ticker, it.p.price!!, it.price, 0.0001) }
    }

    @Test fun `allocation drifts from 20-20-60 and asks for the trades`() {
        val a = Folio.allocation(held, sleeves)
        listOf(22.87, 20.81, 56.32).forEachIndexed { i, w -> assertEquals(w, a[i].weight, 0.01) }
        assertEquals(listOf(-15162L, -4282L, 19444L), Folio.rebalance(a, 3.0).map { Math.round(it.amount) })
    }

    @Test fun `the nine figures`() {
        eq(7.91, Folio.yearReturn(series))
        eq(6.36, Folio.yearReturn(bench))
        eq(25251.71, Folio.yearIncome(held))
        eq(7.88, Folio.volatility(series))
        eq(0.43, Folio.sharpe(series, 4.3))
        val (dd, at) = Folio.maxDrawdown(series)
        eq(-9.87, dd)
        assertEquals(LocalDate.parse("2026-04-08"), at)
        eq(0.49, Folio.beta(series, s.histories.getValue("ACWI")))
        eq(5.58, Folio.weighted(bonds, { it.duration }, "none"))
        eq(7.14, Folio.weighted(bonds, { it.ytm }, "none"))
        eq(0.211, Folio.weighted(held, { it.feePct }, "none"), 0.001)
        eq(24.81, Folio.weighted(equities, { it.pe }, "none"))
    }

    @Test fun `every other block has its data`() {
        held.forEach { assertNotNull(it.p.ticker, Folio.yearReturn(s.histories.getValue(it.p.ticker)).v) }
        assertTrue(Folio.yearReturn(s.histories.getValue("EMLC")).v!! < -5)
        val by = sleeves.map { sl -> Folio.series(held.filter { it.p.sleeve == sl.id }.map { (it.p.quantity * it.rate) to s.histories.getValue(it.p.ticker) }) }
        by.forEach { a -> by.forEach { assertNotNull(Folio.correlation(a, it).v) } }
        assertEquals(5, Folio.ladder(bonds, asOf).count { it > 0 })
        assertEquals(setOf("A or above", "BBB", "BB", "B and below"), Folio.exposure(bonds) { Folio.ratingBucket(it.rating) }.map { it.first }.toSet())
        assertEquals(setOf("USD", "MXN", "BRL"), Folio.exposure(bonds) { it.currency }.map { it.first }.toSet())
        for (group in listOf(Folio.exposure(bonds) { it.country }, Folio.exposure(equities) { it.sector }, Folio.exposure(equities) { it.region }, Folio.exposure(equities) { it.style })) {
            assertTrue(group.isNotEmpty() && group.none { it.first == "not stated" })
        }
        assertTrue(Folio.incomeCalendar(held, asOf).size > 5)
        assertNotNull(Folio.stress(held, sleeves, Scenario("all", -18.0, -15.0, -100.0, 200.0, -10.0), "USD").v)
        assertNotNull(Folio.topWeight(equities, 3).v)
    }

    @Test fun `every optional field is in the sample`() {
        val p = s.positions
        assertTrue(p.all { it.name.isNotEmpty() && it.price != null && it.yieldPct != null && it.feePct != null && it.country.isNotEmpty() })
        assertTrue(p.any { it.currency != "USD" } && p.any { it.duration != null } && p.any { it.ytm != null } && p.any { it.maturity != null })
        assertTrue(p.any { it.rating.isNotEmpty() } && p.any { it.sector.isNotEmpty() } && p.any { it.pe != null } && p.any { it.region.isNotEmpty() })
        assertTrue(p.any { it.style.isNotEmpty() } && p.any { it.nextIncome != null } && p.any { it.perYear > 0 })
    }

    @Test fun `the history covers every range on weekdays`() {
        val days = s.histories.getValue("QQQ").map { it.date }
        assertEquals(asOf, days.last())
        assertTrue(days.none { it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY })
        val sizes = listOf("1M", "3M", "1Y", "3Y", "Max").map { Folio.range(series, it).size }
        assertEquals(sizes.sorted().distinct(), sizes)
        assertTrue(Folio.range(series, "YTD").size > 200)
        assertEquals(days.size, series.size)
        assertEquals(1 / 18.25, s.rates.getValue("MXN"), 0.000001)
    }

    @Test fun `the sample shows with no import, an import replaces it, the switch brings it back`() {
        assertTrue(Sample.shown(imported = false, asked = false))
        assertTrue(!Sample.shown(imported = true, asked = false))
        assertTrue(Sample.shown(imported = true, asked = true))
    }

    @Test fun `the sample income and payment methods go with the sample spending only`() {
        val none = SpendRules(null, emptyMap(), emptySet(), emptySet(), 3.0, 3, 10.0)
        assertEquals(2450.0, Sample.rules(none, true, s.incomePerMonth).incomePerMonth!!, 0.001)
        assertNull(Sample.rules(none, false, s.incomePerMonth).incomePerMonth)
        val tx = Tx(asOf, "Cafe Luna", "Food", 1.0)
        assertEquals("Cash", s.method(tx).method)
        assertEquals("Card \u00b7\u00b721", s.method(tx.copy(merchant = "Elsewhere")).method)
        assertEquals("Own", s.method(tx.copy(method = "Own")).method)
    }
}
