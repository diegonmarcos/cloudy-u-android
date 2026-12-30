package com.diegonmarcos.cloudme.money

import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.fleet.platform.fleetFormat
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * #2409 every analysis formula of the Money page, in one pure module (no Android, no clock, no network), so the JVM suite and
 * test/test-money-2409.sh (mutants) hold each one. A figure with no data is a [Fig] with no value and the reason.
 */
data class Fig(val v: Double?, val why: String = "")

/** The calendar reads FleetDate leaves to its callers. */
internal fun FleetDate.isAfter(o: FleetDate): Boolean = this > o
internal fun FleetDate.lengthOfMonth(): Int = withDayOfMonth(1).plusMonths(1).minusDays(1).dayOfMonth
internal fun daysBetween(from: FleetDate, to: FleetDate): Long = to.toEpochDay - from.toEpochDay

/** One payment. [method] is empty when the source has none. */
data class Tx(val date: FleetDate, val merchant: String, val category: String, val amount: Double, val method: String = "")

data class Window(val start: FleetDate, val end: FleetDate) {
    val days: Int get() = daysBetween(start, end).toInt() + 1
    fun previous(): Window = Window(start.minusDays(days.toLong()), start.minusDays(1))
    operator fun contains(d: FleetDate): Boolean = !d.isBefore(start) && !d.isAfter(end)
}

data class SpendRules(
    val incomePerMonth: Double?, val budgets: Map<String, Double>, val fixedCategories: Set<String>, val fixedMerchants: Set<String>,
    val unusualFactor: Double, val recurringMonths: Int, val recurringTolerancePct: Double,
)

data class Summary(
    val total: Double, val previous: Fig, val changePct: Fig, val dailyAvg: Double, val count: Int,
    val income: Fig, val net: Fig, val savingsRate: Fig, val forecast: Fig, val budget: Fig,
    val fixedShare: Fig, val median: Fig, val largest: Tx?, val noSpendDays: Int,
)

data class CategoryRow(val name: String, val total: Double, val share: Double, val changePct: Fig, val trend: List<Double>, val budgetUsed: Fig)
data class Merchant(val name: String, val total: Double, val times: Int)
data class Recurring(val merchant: String, val amount: Double, val nextDue: FleetDate)
data class Flag(val kind: String, val title: String, val detail: String)
data class Tile(val x: Float, val y: Float, val w: Float, val h: Float)

object Spend {
    private const val DAYS_PER_MONTH = 365.25 / 12
    const val NO_EARLIER = "no earlier data"
    const val NO_INCOME = "no income declared"
    const val NO_PAYMENTS = "no payments in the period"

    /** The window of a declared period, anchored on the newest payment: [days] back, or `month` = the calendar month so far, or everything. */
    fun window(rows: List<Tx>, id: String, days: Int?): Window {
        val end = rows.maxOf { it.date }
        val first = rows.minOf { it.date }
        val start = when {
            days != null -> end.minusDays(days - 1L)
            id == "month" -> end.withDayOfMonth(1)
            else -> first
        }
        return Window(start, end)
    }

    fun within(rows: List<Tx>, w: Window): List<Tx> = rows.filter { it.date in w }

    /** Spent in the window before [w]; no value unless the record reaches back over all of it. */
    fun previousTotal(rows: List<Tx>, w: Window): Fig {
        val p = w.previous()
        return if (rows.isEmpty() || rows.minOf { it.date }.isAfter(p.start)) Fig(null, NO_EARLIER) else Fig(within(rows, p).sumOf { it.amount })
    }

    fun change(now: Double, before: Fig): Fig {
        val b = before.v ?: return Fig(null, before.why)
        return if (b == 0.0) Fig(null, "nothing spent before") else Fig((now - b) / b * 100)
    }

    fun median(values: List<Double>): Fig {
        if (values.isEmpty()) return Fig(null, NO_PAYMENTS)
        val s = values.sorted()
        val m = s.size / 2
        return Fig(if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2)
    }

    /** (income - spent) / income, in %. */
    fun savingsRate(income: Double?, spent: Double): Fig =
        if (income == null || income <= 0.0) Fig(null, NO_INCOME) else Fig((income - spent) / income * 100)

    /** The month of [anchor] at its pace so far: spent to date / days elapsed * days of the month. */
    fun forecast(rows: List<Tx>, anchor: FleetDate): Fig {
        val month = Window(anchor.withDayOfMonth(1), anchor)
        val spent = within(rows, month)
        return if (spent.isEmpty()) Fig(null, NO_PAYMENTS) else Fig(spent.sumOf { it.amount } / anchor.dayOfMonth * anchor.lengthOfMonth())
    }

    fun months(w: Window): Double = w.days / DAYS_PER_MONTH

    fun noSpendDays(rows: List<Tx>, w: Window): Int = w.days - within(rows, w).map { it.date }.distinct().size

    fun isFixed(t: Tx, rules: SpendRules): Boolean = t.category in rules.fixedCategories || t.merchant in rules.fixedMerchants

    fun summary(rows: List<Tx>, w: Window, rules: SpendRules): Summary {
        val now = within(rows, w)
        val total = now.sumOf { it.amount }
        val previous = previousTotal(rows, w)
        val income = rules.incomePerMonth?.let { Fig(it * months(w)) } ?: Fig(null, NO_INCOME)
        val budget = rules.budgets.values.sum()
        return Summary(
            total = total, previous = previous, changePct = change(total, previous), dailyAvg = total / w.days, count = now.size,
            income = income,
            net = income.v?.let { Fig(it - total) } ?: Fig(null, income.why),
            savingsRate = savingsRate(income.v, total),
            forecast = forecast(rows, w.end),
            budget = if (budget > 0) Fig(budget) else Fig(null, "no budget declared"),
            fixedShare = if (total > 0) Fig(now.filter { isFixed(it, rules) }.sumOf { it.amount } / total * 100) else Fig(null, NO_PAYMENTS),
            median = median(now.map { it.amount }),
            largest = now.maxByOrNull { it.amount },
            noSpendDays = noSpendDays(rows, w),
        )
    }

    /** Every category of the window, largest first (name breaks ties, as the #2403 table). The trend is the last [buckets] windows of the same length. */
    fun categories(rows: List<Tx>, w: Window, rules: SpendRules, buckets: Int = 6): List<CategoryRow> {
        val now = within(rows, w)
        val grand = now.sumOf { it.amount }
        val before = previousTotal(rows, w)
        val past = generateSequence(w) { it.previous() }.take(buckets).toList().reversed()
        return now.groupBy { it.category }.map { (name, list) ->
            val total = list.sumOf { it.amount }
            val prev = if (before.v == null) Fig(null, before.why) else Fig(within(rows, w.previous()).filter { it.category == name }.sumOf { it.amount })
            val budget = rules.budgets[name]?.times(months(w))
            CategoryRow(
                name, total, total / grand * 100, change(total, prev),
                past.map { p -> rows.filter { it.category == name && it.date in p }.sumOf { it.amount } },
                if (budget == null || budget <= 0) Fig(null, "no budget declared") else Fig(total / budget * 100),
            )
        }.sortedWith(compareByDescending<CategoryRow> { it.total }.thenBy { it.name })
    }

    /** Running total per day of the window. */
    fun cumulative(rows: List<Tx>, w: Window): List<Double> {
        val byDay = within(rows, w).groupBy { it.date }.mapValues { e -> e.value.sumOf { it.amount } }
        var sum = 0.0
        return (0 until w.days).map { sum += byDay[w.start.plusDays(it.toLong())] ?: 0.0; sum }
    }

    /** Average spent per weekday, Monday first: the weekday's total over how many of that weekday the window holds. */
    fun weekdayAverages(rows: List<Tx>, w: Window): List<Double> {
        val count = IntArray(7)
        for (i in 0 until w.days) count[w.start.plusDays(i.toLong()).dayOfWeek.value - 1]++
        val sum = DoubleArray(7)
        within(rows, w).forEach { sum[it.date.dayOfWeek.value - 1] += it.amount }
        return (0 until 7).map { if (count[it] == 0) 0.0 else sum[it] / count[it] }
    }

    /** Share of the spend per payment method, largest first; empty when the source names none. */
    fun methods(rows: List<Tx>): List<Pair<String, Double>> {
        val known = rows.filter { it.method.isNotBlank() }
        val total = known.sumOf { it.amount }
        return known.groupBy { it.method }.map { (m, l) -> m to l.sumOf { it.amount } / total * 100 }.sortedByDescending { it.second }
    }

    fun topMerchants(rows: List<Tx>, n: Int = 5): List<Merchant> =
        rows.groupBy { it.merchant }.map { (m, l) -> Merchant(m, l.sumOf { it.amount }, l.size) }.sortedWith(compareByDescending<Merchant> { it.total }.thenBy { it.name }).take(n)

    /** Paid once a month, in at least [SpendRules.recurringMonths] months running up to now, amounts within the tolerance: next due = a month after the last. */
    fun recurring(rows: List<Tx>, rules: SpendRules): List<Recurring> {
        if (rows.isEmpty()) return emptyList()
        // a month is named by its first day
        fun month(d: FleetDate) = d.withDayOfMonth(1)
        val newest = month(rows.maxOf { it.date })
        return rows.groupBy { it.merchant }.mapNotNull { (merchant, list) ->
            val byMonth = list.groupBy { month(it.date) }
            val months = byMonth.keys.sorted()
            if (months.size < rules.recurringMonths || byMonth.values.any { it.size > 1 }) return@mapNotNull null
            if (months.last().isBefore(newest.minusMonths(1))) return@mapNotNull null
            if (months.zipWithNext().any { (a, b) -> a.plusMonths(1) != b }) return@mapNotNull null
            val amounts = list.map { it.amount }
            val mid = median(amounts).v!!
            if (amounts.any { abs(it - mid) > mid * rules.recurringTolerancePct / 100 }) return@mapNotNull null
            Recurring(merchant, mid, list.maxOf { it.date }.plusMonths(1))
        }.sortedBy { it.nextDue }
    }

    /** Over budget, unusual payment (against the category's median of the 90 days before), possible duplicate, a category down two periods running. */
    fun flags(rows: List<Tx>, w: Window, rules: SpendRules): List<Flag> {
        val out = ArrayList<Flag>()
        val cats = categories(rows, w, rules)
        cats.forEach { c -> c.budgetUsed.v?.let { if (it > 100) out += Flag("over", "${c.name} is ${it.toInt()}% of its budget", "${within(rows, w).count { t -> t.category == c.name }} payments this period") } }
        val now = within(rows, w)
        now.forEach { t ->
            val earlier = rows.filter { it.category == t.category && it.date.isBefore(t.date) && !it.date.isBefore(t.date.minusDays(90)) }.map { it.amount }
            val mid = median(earlier).v
            if (earlier.size >= 3 && mid != null && t.amount >= mid * rules.unusualFactor) {
                out += Flag("unusual", "Unusual payment: ${"%.2f".fleetFormat(t.amount)} at ${t.merchant}", "${"%.1f".fleetFormat(t.amount / mid)} times your median ${t.category} payment of the 90 days before, ${t.date}")
            }
        }
        now.groupBy { Triple(it.date, it.merchant, it.amount) }.filter { it.value.size > 1 }.keys.forEach { (d, m, a) ->
            out += Flag("duplicate", "Possible duplicate: $m ${"%.2f".fleetFormat(a)}", "same amount more than once on $d")
        }
        val before = w.previous()
        if (previousTotal(rows, before).v != null) {
            fun spent(name: String, x: Window) = within(rows, x).filter { it.category == name }.sumOf { it.amount }
            cats.forEach { c ->
                val mid = spent(c.name, before)
                if (c.total < mid && mid < spent(c.name, before.previous())) out += Flag("good", "${c.name} is down for the second period running", "")
            }
        }
        return out
    }

    /** A treemap of [values] (largest first) in a [w] x [h] box: split the list in two halves of equal weight, cut the longer side. Area = share. */
    fun treemap(values: List<Double>, x: Float, y: Float, w: Float, h: Float): List<Tile> {
        if (values.isEmpty()) return emptyList()
        if (values.size == 1) return listOf(Tile(x, y, w, h))
        val total = values.sum()
        var head = 0.0
        var cut = 0
        while (cut < values.size - 1 && (cut == 0 || head + values[cut] / 2 <= total / 2)) head += values[cut++]
        val f = (head / total).toFloat()
        val a = values.subList(0, cut)
        val b = values.subList(cut, values.size)
        return if (w >= h) treemap(a, x, y, w * f, h) + treemap(b, x + w * f, y, w * (1 - f), h)
        else treemap(a, x, y, w, h * f) + treemap(b, x, y + h * f, w, h * (1 - f))
    }
}

// ── portfolio ───────────────────────────────────────────────────────────────────────────────────────

/** One imported position. [price] is a manual price for what no quote source lists; [cost] is the unit cost. Percent fields are in %. */
data class Position(
    val ticker: String, val quantity: Double, val cost: Double, val sleeve: String, val name: String = "", val currency: String = "USD",
    val price: Double? = null, val yieldPct: Double? = null, val duration: Double? = null, val ytm: Double? = null, val feePct: Double? = null,
    val maturity: FleetDate? = null, val rating: String = "", val country: String = "", val sector: String = "", val pe: Double? = null,
    val region: String = "", val style: String = "", val nextIncome: FleetDate? = null, val perYear: Int = 0,
)

/** A position with its value in the base currency ([price] and [prev] in the position's own). */
data class Held(val p: Position, val price: Double, val prev: Double?, val rate: Double) {
    val value: Double get() = p.quantity * price * rate
    val invested: Double get() = p.quantity * p.cost * rate
    val pnlPct: Double? get() = if (p.cost > 0) (price - p.cost) / p.cost * 100 else null
    val today: Double? get() = prev?.let { p.quantity * (price - it) * rate }
}

data class Point(val date: FleetDate, val v: Double)
data class Sleeve(val id: String, val label: String, val target: Double, val bond: Boolean, val color: String)
data class Alloc(val sleeve: Sleeve, val value: Double, val weight: Double, val drift: Double)
data class Trade(val sleeve: Sleeve, val amount: Double)
data class Payment(val date: FleetDate, val ticker: String, val amount: Double)
data class Scenario(val label: String, val equityPct: Double, val bondPct: Double, val rateBp: Double, val spreadBp: Double, val fxPct: Double)

object Folio {
    const val TRADING_DAYS = 252
    const val NO_HISTORY = "not enough price history"

    fun totalValue(held: List<Held>): Double = held.sumOf { it.value }

    /**
     * The value series at today's quantities and FX over the positions that have a history: every date any of them traded, from the
     * first day all of them have a price, a missing day carrying the last close.
     */
    fun series(weights: List<Pair<Double, List<Point>>>): List<Point> {
        val with = weights.filter { it.second.isNotEmpty() }
        if (with.isEmpty()) return emptyList()
        val from = with.maxOf { it.second.first().date }
        val dates = with.flatMap { e -> e.second.map { it.date } }.filter { !it.isBefore(from) }.distinct().sorted()
        val idx = IntArray(with.size)
        return dates.map { d ->
            var sum = 0.0
            with.forEachIndexed { i, (w, s) ->
                while (idx[i] + 1 < s.size && !s[idx[i] + 1].date.isAfter(d)) idx[i]++
                sum += w * s[idx[i]].v
            }
            Point(d, sum)
        }
    }

    /** The declared benchmark: each component rebased to 1 on the common first day, weighted. Empty unless every component has history. */
    fun benchmark(components: List<Pair<Double, List<Point>>>): List<Point> {
        if (components.isEmpty() || components.any { it.second.isEmpty() }) return emptyList()
        val from = components.maxOf { it.second.first().date }
        val total = components.sumOf { it.first }
        return series(components.map { (w, s) ->
            val base = s.last { !it.date.isAfter(from) }.v
            (w / total / base) to s
        })
    }

    /** The part of [s] a range chip shows: 1M 3M 1Y 3Y back from its last day, YTD, or Max. */
    fun range(s: List<Point>, id: String): List<Point> {
        val end = s.lastOrNull()?.date ?: return s
        val from = when (id) {
            "1M" -> end.minusMonths(1); "3M" -> end.minusMonths(3); "1Y" -> end.minusYears(1); "3Y" -> end.minusYears(3)
            "YTD" -> FleetDate.of(end.year - 1, 12, 31); else -> return s
        }
        return s.filter { !it.date.isBefore(from) }
    }

    /** Price return over the last year, in %; no value unless the series starts a year back (a week's grace for holidays). */
    fun yearReturn(s: List<Point>): Fig {
        val end = s.lastOrNull()?.date ?: return Fig(null, NO_HISTORY)
        val from = end.minusYears(1)
        if (s.first().date.isAfter(from.plusDays(7))) return Fig(null, "history starts ${s.first().date}")
        val base = s.lastOrNull { !it.date.isAfter(from) } ?: s.first()
        return Fig((s.last().v / base.v - 1) * 100)
    }

    /** Daily returns by the day they end on. */
    fun returns(s: List<Point>): Map<FleetDate, Double> = s.zipWithNext().filter { it.first.v != 0.0 }.associate { (a, b) -> b.date to b.v / a.v - 1 }

    private fun variance(x: List<Double>): Double { val m = x.average(); return x.sumOf { (it - m) * (it - m) } / (x.size - 1) }

    private fun covariance(x: List<Double>, y: List<Double>): Double {
        val mx = x.average(); val my = y.average()
        return x.indices.sumOf { (x[it] - mx) * (y[it] - my) } / (x.size - 1)
    }

    private const val MIN_RETURNS = 20

    /** Annualised standard deviation of the last year's daily returns, in %. */
    fun volatility(s: List<Point>): Fig {
        val r = returns(range(s, "1Y")).values.toList()
        return if (r.size < MIN_RETURNS) Fig(null, NO_HISTORY) else Fig(sqrt(variance(r) * TRADING_DAYS) * 100)
    }

    /** (annualised mean daily return - risk-free) / annualised volatility, over the last year. */
    fun sharpe(s: List<Point>, riskFreePct: Double): Fig {
        val vol = volatility(s)
        val v = vol.v ?: return vol
        if (v == 0.0) return Fig(null, "no variation")
        return Fig((returns(range(s, "1Y")).values.average() * TRADING_DAYS * 100 - riskFreePct) / v)
    }

    /** The deepest fall from a running peak over the last year, in % (negative), and the day it bottomed. */
    fun maxDrawdown(s: List<Point>): Pair<Fig, FleetDate?> {
        val y = range(s, "1Y")
        if (y.size < 2) return Fig(null, NO_HISTORY) to null
        var peak = y.first().v
        var worst = 0.0
        var at = y.first().date
        for (p in y) {
            if (p.v > peak) peak = p.v
            val dd = (p.v / peak - 1) * 100
            if (dd < worst) { worst = dd; at = p.date }
        }
        return Fig(worst) to at
    }

    private fun aligned(a: List<Point>, b: List<Point>): Pair<List<Double>, List<Double>> {
        val ra = returns(range(a, "1Y"))
        val rb = returns(range(b, "1Y"))
        val days = ra.keys.intersect(rb.keys).sorted()
        return days.map { ra.getValue(it) } to days.map { rb.getValue(it) }
    }

    fun beta(portfolio: List<Point>, market: List<Point>): Fig {
        val (p, m) = aligned(portfolio, market)
        if (p.size < MIN_RETURNS) return Fig(null, if (market.isEmpty()) "no market index history" else NO_HISTORY)
        val v = variance(m)
        return if (v == 0.0) Fig(null, "no variation") else Fig(covariance(p, m) / v)
    }

    fun correlation(a: List<Point>, b: List<Point>): Fig {
        val (x, y) = aligned(a, b)
        if (x.size < MIN_RETURNS) return Fig(null, NO_HISTORY)
        val d = sqrt(variance(x) * variance(y))
        return if (d == 0.0) Fig(null, "no variation") else Fig(covariance(x, y) / d)
    }

    /** Value-weighted mean of [field] over the positions that declare it (duration, YTM, fees, P/E, yield). */
    fun weighted(held: List<Held>, field: (Position) -> Double?, missing: String): Fig {
        val with = held.filter { field(it.p) != null }
        val total = totalValue(with)
        return if (total <= 0) Fig(null, missing) else Fig(with.sumOf { it.value * field(it.p)!! } / total)
    }

    /** A year of income from the declared yields. */
    fun yearIncome(held: List<Held>): Fig {
        val with = held.filter { it.p.yieldPct != null }
        return if (with.isEmpty()) Fig(null, "no yield_pct in the positions") else Fig(with.sumOf { it.value * it.p.yieldPct!! / 100 })
    }

    fun allocation(held: List<Held>, sleeves: List<Sleeve>): List<Alloc> {
        val total = totalValue(held)
        return sleeves.map { s ->
            val v = held.filter { it.p.sleeve == s.id }.sumOf { it.value }
            val w = if (total > 0) v / total * 100 else 0.0
            Alloc(s, v, w, w - s.target)
        }
    }

    /** The trades back to target (+ buy, - sell), only once a sleeve has drifted beyond the declared band. */
    fun rebalance(alloc: List<Alloc>, bandPt: Double): List<Trade> {
        if (alloc.none { abs(it.drift) > bandPt }) return emptyList()
        val total = alloc.sumOf { it.value }
        return alloc.map { Trade(it.sleeve, total * it.sleeve.target / 100 - it.value) }.filter { abs(it.amount) >= 1 }
    }

    /** Value by a group label, largest first, as shares in %; positions without one are "not stated". */
    fun exposure(held: List<Held>, key: (Position) -> String): List<Pair<String, Double>> {
        val total = totalValue(held)
        if (total <= 0) return emptyList()
        return held.groupBy { key(it.p).ifBlank { "not stated" } }.map { (k, l) -> k to totalValue(l) / total * 100 }.sortedByDescending { it.second }
    }

    val LADDER = listOf("<1y", "1-3", "3-5", "5-7", "7-10", "10+")

    /** Bond value per years-to-maturity bucket; positions with no maturity (funds) are left out. */
    fun ladder(bonds: List<Held>, today: FleetDate): List<Double> {
        val out = DoubleArray(LADDER.size)
        bonds.forEach { h ->
            val years = daysBetween(today, h.p.maturity ?: return@forEach) / 365.25
            out[when { years < 1 -> 0; years < 3 -> 1; years < 5 -> 2; years < 7 -> 3; years < 10 -> 4; else -> 5 }] += h.value
        }
        return out.toList()
    }

    fun ratingBucket(rating: String): String {
        val r = rating.trim().uppercase().trimEnd('+', '-')
        return when {
            r.isEmpty() || r == "NR" -> "not rated"
            r in setOf("AAA", "AA", "A", "AA1", "AA2", "AA3", "A1", "A2", "A3") -> "A or above"
            r.startsWith("BBB") || r.startsWith("BAA") -> "BBB"
            r.startsWith("BB") || r.startsWith("BA") -> "BB"
            else -> "B and below"
        }
    }

    /** Declared income dates rolled forward over the next [days]: value x yield / payments a year. */
    fun incomeCalendar(held: List<Held>, today: FleetDate, days: Int = 90): List<Payment> {
        val until = today.plusDays(days.toLong())
        return held.flatMap { h ->
            val first = h.p.nextIncome
            val yld = h.p.yieldPct
            if (first == null || yld == null || h.p.perYear !in 1..12) return@flatMap emptyList<Payment>()
            val step = 12L / h.p.perYear
            generateSequence(0L) { it + 1 }.map { first.plusMonths(it * step) }.takeWhile { !it.isAfter(until) }
                .filter { !it.isBefore(today) }.map { Payment(it, h.p.ticker, h.value * yld / 100 / h.p.perYear) }.toList()
        }.sortedWith(compareBy<Payment> { it.date }.thenBy { it.ticker })
    }

    /**
     * The change in value of one scenario: a price shock per class, -duration x (rate + spread) for bonds, an FX shock on what is not in
     * the base currency. No value when a bond has no duration and the scenario moves rates or spreads.
     */
    fun stress(held: List<Held>, sleeves: List<Sleeve>, s: Scenario, base: String): Fig {
        var sum = 0.0
        for (h in held) {
            val bond = sleeves.firstOrNull { it.id == h.p.sleeve }?.bond == true
            sum += h.value * (if (bond) s.bondPct else s.equityPct) / 100
            val bp = s.rateBp + s.spreadBp
            if (bond && bp != 0.0) sum += h.value * -(h.p.duration ?: return Fig(null, "${h.p.ticker} has no duration")) * bp / 10_000
            if (!h.p.currency.equals(base, ignoreCase = true)) sum += h.value * s.fxPct / 100
        }
        return Fig(sum)
    }

    /** The share of the equity value held by its [n] largest positions, in %. */
    fun topWeight(equities: List<Held>, n: Int): Fig {
        val total = totalValue(equities)
        return if (total <= 0) Fig(null, "no equities") else Fig(equities.map { it.value }.sortedDescending().take(n).sum() / total * 100)
    }

    /** How many months of average spending a year of income pays for. */
    fun incomeCover(yearIncome: Fig, monthlySpend: Double): Fig {
        val i = yearIncome.v ?: return yearIncome
        return if (monthlySpend <= 0) Fig(null, "no spending recorded") else Fig(i / monthlySpend)
    }
}
