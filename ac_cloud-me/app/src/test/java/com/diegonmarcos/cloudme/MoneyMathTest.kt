package com.diegonmarcos.cloudme

import com.diegonmarcos.cloudme.money.Fig
import com.diegonmarcos.cloudme.money.Folio
import com.diegonmarcos.cloudme.money.Held
import com.diegonmarcos.cloudme.money.Point
import com.diegonmarcos.cloudme.money.Position
import com.diegonmarcos.cloudme.money.Scenario
import com.diegonmarcos.cloudme.money.Sleeve
import com.diegonmarcos.cloudme.money.Spend
import com.diegonmarcos.cloudme.money.SpendRules
import com.diegonmarcos.cloudme.money.Tx
import com.diegonmarcos.cloudme.money.Window
import com.diegonmarcos.fleet.platform.FleetDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2409 every formula of MoneyMath.kt against hand-computed fixtures. Plain JVM (no Android): test/test-money-2409.sh compiles it with
 * MoneyMath.kt alone and requires it to go RED for each planted defect.
 */
class MoneyMathTest {
    private fun d(s: String) = FleetDate.parse(s)
    private fun tx(date: String, merchant: String, category: String, amount: Double) = Tx(d(date), merchant, category, amount)
    private val rules = SpendRules(1000.0, mapOf("Food" to 100.0), setOf("Transport"), emptySet(), 3.0, 3, 10.0)
    private val rows = listOf(
        tx("2026-02-10", "Cafe", "Food", 10.0), tx("2026-02-20", "Cafe", "Food", 20.0),
        tx("2026-03-02", "Cafe", "Food", 10.0), tx("2026-03-02", "Cafe", "Food", 10.0),
        tx("2026-03-05", "Train", "Transport", 40.0), tx("2026-03-10", "Market", "Food", 30.0),
    )
    private val w = Window(d("2026-03-01"), d("2026-03-10"))

    private fun eq(want: Double, got: Fig) = assertEquals(want, got.v!!, 0.01)

    @Test fun `periods are anchored on the newest payment`() {
        assertEquals(w, Spend.window(rows, "30d", 10))
        assertEquals(w, Spend.window(rows, "month", null))
        assertEquals(Window(d("2026-02-10"), d("2026-03-10")), Spend.window(rows, "all", null))
        assertEquals(Window(d("2026-02-19"), d("2026-02-28")), w.previous())
    }

    @Test fun `total, change, daily average, median, largest, no-spend days`() {
        val s = Spend.summary(rows, w, rules)
        assertEquals(90.0, s.total, 0.001)
        eq(20.0, s.previous)
        eq(350.0, s.changePct)
        assertEquals(9.0, s.dailyAvg, 0.001)
        eq(20.0, s.median)
        eq(30.0, Spend.median(listOf(50.0, 10.0, 30.0)))
        assertEquals("Train", s.largest!!.merchant)
        assertEquals(7, s.noSpendDays)
        eq(44.44, s.fixedShare)
    }

    @Test fun `savings rate, income and net`() {
        eq(75.0, Spend.savingsRate(1000.0, 250.0))
        val s = Spend.summary(rows, w, rules)
        eq(328.54, s.income)
        eq(238.54, s.net)
        eq(72.61, s.savingsRate)
        val none = Spend.summary(rows, w, rules.copy(incomePerMonth = null))
        for (f in listOf(none.income, none.net, none.savingsRate)) {
            assertNull(f.v)
            assertEquals(Spend.NO_INCOME, f.why)
        }
    }

    @Test fun `the forecast is the month at its pace so far`() {
        eq(279.0, Spend.forecast(rows, d("2026-03-10")))
        assertNull(Spend.forecast(rows, d("2026-04-10")).v)
    }

    @Test fun `no earlier data is no change, not zero`() {
        val s = Spend.summary(rows, Window(d("2026-02-15"), d("2026-03-10")), rules)
        assertNull(s.previous.v)
        assertNull(s.changePct.v)
        assertEquals(Spend.NO_EARLIER, s.changePct.why)
    }

    @Test fun `categories carry share, change, trend and budget used`() {
        val c = Spend.categories(rows, w, rules)
        assertEquals(listOf("Food", "Transport"), c.map { it.name })
        assertEquals(55.56, c[0].share, 0.01)
        eq(150.0, c[0].changePct)
        eq(152.19, c[0].budgetUsed)
        assertEquals(50.0, c[0].trend.last(), 0.001)
        assertEquals(20.0, c[0].trend[c[0].trend.size - 2], 0.001)
        assertNull(c[1].budgetUsed.v)
    }

    @Test fun `cumulative, weekdays, merchants, methods`() {
        assertEquals(listOf(0.0, 20.0, 20.0, 20.0, 60.0, 60.0, 60.0, 60.0, 60.0, 90.0), Spend.cumulative(rows, w))
        val avg = Spend.weekdayAverages(rows, w)
        assertEquals(10.0, avg[0], 0.001)   // two Mondays, 20 spent
        assertEquals(15.0, avg[1], 0.001)   // two Tuesdays, 30 spent
        assertEquals(40.0, avg[3], 0.001)   // one Thursday
        assertEquals("Cafe" to 4, Spend.topMerchants(rows).first().let { it.name to it.times })
        assertTrue(Spend.methods(rows).isEmpty())
        assertEquals(listOf("Card" to 75.0, "Cash" to 25.0), Spend.methods(listOf(rows[0].copy(method = "Cash"), rows[5].copy(method = "Card"))))
    }

    @Test fun `recurring is one payment a month, months running, a steady amount`() {
        val gym = listOf(tx("2026-01-05", "Gym", "Health", 30.0), tx("2026-02-05", "Gym", "Health", 30.0), tx("2026-03-05", "Gym", "Health", 31.0))
        val r = Spend.recurring(gym, rules)
        assertEquals(listOf("Gym"), r.map { it.merchant })
        assertEquals(d("2026-04-05"), r[0].nextDue)
        assertEquals(30.0, r[0].amount, 0.001)
        assertTrue(Spend.recurring(gym.drop(1), rules).isEmpty())
        assertTrue(Spend.recurring(gym + tx("2026-03-20", "Gym", "Health", 30.0), rules).isEmpty())
        assertTrue(Spend.recurring(gym.dropLast(1) + tx("2026-03-05", "Gym", "Health", 60.0), rules).isEmpty())
        assertTrue(Spend.recurring(listOf(gym[0], gym[1], gym[2].copy(date = d("2026-04-05"))), rules).isEmpty())
    }

    @Test fun `flags name over budget, unusual, duplicate and a falling category`() {
        assertEquals(listOf("over", "unusual", "duplicate"), Spend.flags(rows, w, rules).map { it.kind })
        val base = listOf("2026-01-01", "2026-01-02", "2026-01-03").map { tx(it, "Cafe", "Food", 10.0) }
        val one = Window(d("2026-02-01"), d("2026-02-10"))
        fun kinds(amount: Double) = Spend.flags(base + tx("2026-02-05", "Feast", "Food", amount), one, rules.copy(budgets = emptyMap())).map { it.kind }
        assertEquals(listOf("unusual"), kinds(35.0))
        assertEquals(emptyList<String>(), kinds(29.0))
        val falling = listOf(tx("2026-01-01", "A", "Food", 1.0), tx("2026-02-10", "A", "Food", 30.0), tx("2026-02-20", "A", "Food", 20.0), tx("2026-03-02", "A", "Food", 10.0))
        assertEquals(listOf("good"), Spend.flags(falling, w, rules.copy(budgets = emptyMap())).map { it.kind })
    }

    @Test fun `the treemap's areas are the shares`() {
        val t = Spend.treemap(listOf(2.0, 1.0, 1.0), 0f, 0f, 100f, 100f)
        assertEquals(listOf(5000f, 2500f, 2500f), t.map { it.w * it.h })
        assertEquals(listOf(0f to 0f, 50f to 0f, 50f to 50f), t.map { it.x to it.y })
    }

    // ── portfolio ──────────────────────────────────────────────────────────────────────────────────

    private fun series(start: String, vararg v: Double) = v.mapIndexed { i, x -> Point(d(start).plusDays(i.toLong()), x) }
    private fun walk(vararg step: Double, days: Int = 20): List<Point> {
        var v = 100.0
        return listOf(Point(d("2026-01-01"), v)) + (0 until days).map { v *= 1 + step[it % step.size]; Point(d("2026-01-02").plusDays(it.toLong()), v) }
    }
    private fun held(ticker: String, value: Double, sleeve: String, duration: Double? = null, currency: String = "USD", maturity: String? = null, yld: Double? = null, next: String? = null, perYear: Int = 0) =
        Held(Position(ticker, value, 1.0, sleeve, currency = currency, duration = duration, maturity = maturity?.let(::d), yieldPct = yld, nextIncome = next?.let(::d), perYear = perYear), 1.0, 0.5, 1.0)
    private val sleeves = listOf(Sleeve("g", "Growth", 20.0, false, "#000000"), Sleeve("b", "Blue", 20.0, false, "#000000"), Sleeve("em", "EM", 60.0, true, "#000000"))

    @Test fun `the value series starts when every position has a price and carries the last close`() {
        val s = Folio.series(listOf(2.0 to series("2026-01-01", 10.0, 11.0, 12.0), 1.0 to listOf(Point(d("2026-01-02"), 100.0))))
        assertEquals(listOf(Point(d("2026-01-02"), 122.0), Point(d("2026-01-03"), 124.0)), s)
        val b = Folio.benchmark(listOf(50.0 to series("2026-01-01", 10.0, 20.0), 50.0 to series("2026-01-01", 100.0, 100.0)))
        assertEquals(1.0, b[0].v, 0.001)
        assertEquals(1.5, b[1].v, 0.001)
        assertTrue(Folio.benchmark(listOf(1.0 to emptyList<Point>())).isEmpty())
    }

    @Test fun `ranges and the one year return`() {
        val s = listOf(Point(d("2025-01-01"), 100.0), Point(d("2025-12-31"), 108.0), Point(d("2026-01-01"), 110.0))
        eq(10.0, Folio.yearReturn(s))
        assertNull(Folio.yearReturn(s.drop(1)).v)
        assertEquals(2, Folio.range(s, "YTD").size)
        assertEquals(2, Folio.range(s, "1M").size)
        assertEquals(3, Folio.range(s, "Max").size)
    }

    @Test fun `volatility, Sharpe and beta are annualised from daily returns`() {
        eq(16.29, Folio.volatility(walk(0.01, -0.01)))
        eq(-0.25, Folio.sharpe(walk(0.01, -0.01), 4.0))
        eq(15.23, Folio.sharpe(walk(0.02, 0.0), 4.0))
        assertNull(Folio.volatility(walk(0.01, days = 5)).v)
        eq(2.0, Folio.beta(walk(0.02, -0.02), walk(0.01, -0.01)))
        eq(1.0, Folio.correlation(walk(0.02, -0.02), walk(0.01, -0.01)))
        eq(-1.0, Folio.correlation(walk(0.01, -0.01), walk(-0.01, 0.01)))
        assertNull(Folio.beta(walk(0.01, -0.01), emptyList()).v)
    }

    @Test fun `drawdown is the deepest fall from a running peak`() {
        val (fig, at) = Folio.maxDrawdown(series("2026-01-01", 100.0, 120.0, 90.0, 130.0, 117.0))
        eq(-25.0, fig)
        assertEquals(d("2026-01-03"), at)
    }

    @Test fun `duration is value weighted and missing data says why`() {
        eq(5.0, Folio.weighted(listOf(held("A", 100.0, "em", 2.0), held("B", 300.0, "em", 6.0), held("C", 900.0, "em")), { it.duration }, "none"))
        val none = Folio.weighted(listOf(held("C", 1.0, "em")), { it.duration }, "no duration")
        assertNull(none.v)
        assertEquals("no duration", none.why)
    }

    @Test fun `rebalance trades only beyond the band, back to target`() {
        fun trades(g: Double, b: Double, em: Double) =
            Folio.rebalance(Folio.allocation(listOf(held("G", g, "g"), held("B", b, "b"), held("E", em, "em")), sleeves), 3.0).map { it.sleeve.id to Math.round(it.amount) }
        assertEquals(listOf("g" to -10L, "em" to 10L), trades(30.0, 20.0, 50.0))
        assertEquals(emptyList<Pair<String, Long>>(), trades(22.0, 20.0, 58.0))
        assertEquals(10.0, Folio.allocation(listOf(held("G", 30.0, "g"), held("E", 70.0, "em")), sleeves)[0].drift, 0.001)
    }

    @Test fun `income, calendar and cover`() {
        val h = listOf(held("Q", 1000.0, "em", yld = 4.0, next = "2026-03-15", perYear = 4), held("M", 1200.0, "em", yld = 6.0, next = "2026-01-15", perYear = 12))
        eq(112.0, Folio.yearIncome(h))
        val c = Folio.incomeCalendar(h, d("2026-03-01"))
        assertEquals(listOf("2026-03-15 M", "2026-03-15 Q", "2026-04-15 M", "2026-05-15 M"), c.map { "${it.date} ${it.ticker}" })
        assertEquals(10.0, c[1].amount, 0.001)
        assertEquals(6.0, c[0].amount, 0.001)
        eq(2.0, Folio.incomeCover(Fig(100.0), 50.0))
    }

    @Test fun `stress shocks classes, rates by duration and foreign currency`() {
        val h = listOf(held("E", 500.0, "g"), held("B", 1000.0, "em", 5.0), held("M", 1000.0, "em", 5.0, currency = "MXN"))
        fun run(s: Scenario) = Folio.stress(h, sleeves, s, "USD")
        eq(-100.0, run(Scenario("eq", -20.0, 0.0, 0.0, 0.0, 0.0)))
        eq(100.0, run(Scenario("rates", 0.0, 0.0, -100.0, 0.0, 0.0)))
        eq(-200.0, run(Scenario("spread", 0.0, 0.0, 0.0, 200.0, 0.0)))
        eq(-100.0, run(Scenario("fx", 0.0, 0.0, 0.0, 0.0, -10.0)))
        eq(-200.0, run(Scenario("replay", -10.0, -7.5, 0.0, 0.0, 0.0)))
        assertNull(Folio.stress(listOf(held("B", 1.0, "em")), sleeves, Scenario("rates", 0.0, 0.0, -100.0, 0.0, 0.0), "USD").v)
    }

    @Test fun `ladder, ratings, exposure and top weight`() {
        val bonds = listOf(held("a", 1.0, "em", maturity = "2026-09-01"), held("b", 2.0, "em", maturity = "2030-03-01"), held("c", 4.0, "em", maturity = "2040-01-01"), held("fund", 8.0, "em"))
        assertEquals(listOf(1.0, 0.0, 2.0, 0.0, 0.0, 4.0), Folio.ladder(bonds, d("2026-03-01")))
        assertEquals(listOf("A or above", "BBB", "BBB", "BB", "BB", "B and below", "not rated"), listOf("AA-", "BBB+", "Baa2", "BB-", "Ba1", "B", "").map(Folio::ratingBucket))
        assertEquals(listOf("USD" to 75.0, "MXN" to 25.0), Folio.exposure(listOf(held("a", 3.0, "em"), held("b", 1.0, "em", currency = "MXN"))) { it.currency })
        eq(70.0, Folio.topWeight(listOf(held("a", 1.0, "g"), held("b", 3.0, "g"), held("c", 4.0, "g"), held("d", 2.0, "g")), 2))
    }

    @Test fun `a held position is priced at quantity, price and FX`() {
        val h = Held(Position("X", 10.0, 4.0, "g"), 5.0, 4.5, 2.0)
        assertEquals(100.0, h.value, 0.001)
        assertEquals(80.0, h.invested, 0.001)
        assertEquals(25.0, h.pnlPct!!, 0.001)
        assertEquals(10.0, h.today!!, 0.001)
    }
}
