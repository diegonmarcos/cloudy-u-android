package com.diegonmarcos.cloudme.money

import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * #2434 data/web/trackers/money-sample-portfolio.json: the declared SAMPLE portfolio and its sample income, used until positions (and a
 * statement) are imported. No Android here: MoneySampleTest reads the real file on a plain JVM.
 */
data class Sample(
    val positions: List<Position>, val histories: Map<String, List<Point>>, val rates: Map<String, Double>,
    val incomePerMonth: Double, val methodDefault: String, val methods: Map<String, String>,
) {
    /** [rates] are units of the base currency per unit of a currency, the last day of the sample's FX series. */
    fun held(base: String): List<Held> = positions.map { p ->
        val s = histories.getValue(p.ticker)
        Held(p, s.last().v, s[s.size - 2].v, if (p.currency == base) 1.0 else rates.getValue(p.currency))
    }

    /** How a sample payment was made: the statement rows name none. */
    fun method(tx: Tx): Tx = if (tx.method.isNotBlank()) tx else tx.copy(method = methods[tx.merchant] ?: methodDefault)

    companion object {
        const val ASSET = "trackers/money-sample-portfolio.json"

        /** The sample drives the Portfolio while nothing is imported, or when the owner asks to see it. */
        fun shown(imported: Boolean, asked: Boolean): Boolean = !imported || asked

        /** The sample income goes with the sample spending only: a real statement keeps the declared (absent) income. */
        fun rules(declared: SpendRules, sample: Boolean, incomePerMonth: Double): SpendRules =
            if (sample) declared.copy(incomePerMonth = incomePerMonth) else declared

        /** The [n] weekdays up to [end], oldest first. */
        fun weekdays(end: LocalDate, n: Int): List<LocalDate> =
            generateSequence(end) { it.minusDays(1) }.filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }.take(n).toList().reversed()

        fun parse(json: String): Sample {
            val o = JSONObject(json)
            val asOf = LocalDate.parse(o.getString("as_of"))
            fun closes(map: JSONObject): Map<String, List<Point>> = map.keys().asSequence().associateWith { k ->
                val a = map.getJSONArray(k)
                weekdays(asOf, a.length()).mapIndexed { i, d -> Point(d, a.getDouble(i)) }
            }
            val rows = o.getJSONArray("positions")
            val positions = (0 until rows.length()).map { rows.getJSONObject(it) }.map { r ->
                fun num(k: String) = if (r.has(k)) r.getDouble(k) else null
                fun day(k: String) = if (r.has(k)) LocalDate.parse(r.getString(k)) else null
                Position(
                    r.getString("ticker"), r.getDouble("quantity"), r.getDouble("cost"), r.getString("sleeve"), r.optString("name"), r.getString("currency"),
                    num("price"), num("yield_pct"), num("duration"), num("ytm"), num("fee_pct"), day("maturity"), r.optString("rating"),
                    r.optString("country"), r.optString("sector"), num("pe"), r.optString("region"), r.optString("style"), day("next_income"), r.optInt("per_year", 0),
                )
            }
            val spending = o.getJSONObject("spending")
            val methods = spending.getJSONObject("methods")
            return Sample(
                positions, closes(o.getJSONObject("history")), closes(o.getJSONObject("fx")).mapValues { 1 / it.value.last().v },
                spending.getDouble("income_per_month"), spending.getString("method_default"), methods.keys().asSequence().associateWith { methods.getString(it) },
            )
        }
    }
}
