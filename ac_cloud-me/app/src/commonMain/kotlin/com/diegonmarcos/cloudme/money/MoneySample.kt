package com.diegonmarcos.cloudme.money

import com.diegonmarcos.cloudme.parseJson
import com.diegonmarcos.cloudme.str
import com.diegonmarcos.fleet.platform.FleetDate
import kotlinx.serialization.json.JsonObject

/**
 * #2434 data/web/trackers/money-sample-portfolio.json: the declared SAMPLE portfolio and its sample income, used until positions (and a
 * statement) are imported. No platform here: MoneySampleTest reads the real file on a plain JVM.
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
        fun weekdays(end: FleetDate, n: Int): List<FleetDate> =
            generateSequence(end) { it.minusDays(1) }.filter { it.dayOfWeek.value < 6 }.take(n).toList().reversed()

        fun parse(json: String): Sample {
            val o = parseJson(json) as JsonObject
            val asOf = FleetDate.parse(o.str("as_of"))
            fun closes(map: JsonObject): Map<String, List<Point>> = map.keys.associateWith { k ->
                val a = map.doubles(k)
                weekdays(asOf, a.size).mapIndexed { i, d -> Point(d, a[i]) }
            }
            val positions = o.objects("positions").map { r ->
                fun day(k: String) = r.str(k).ifBlank { null }?.let { FleetDate.parse(it) }
                Position(
                    r.str("ticker"), r.number("quantity"), r.number("cost"), r.str("sleeve"), r.str("name"), r.str("currency"),
                    r.numberOrNull("price"), r.numberOrNull("yield_pct"), r.numberOrNull("duration"), r.numberOrNull("ytm"), r.numberOrNull("fee_pct"), day("maturity"), r.str("rating"),
                    r.str("country"), r.str("sector"), r.numberOrNull("pe"), r.str("region"), r.str("style"), day("next_income"), r.numberOrNull("per_year")?.toInt() ?: 0,
                )
            }
            val spending = o.child("spending")
            val methods = spending.child("methods")
            return Sample(
                positions, closes(o.child("history")), closes(o.child("fx")).mapValues { 1 / it.value.last().v },
                spending.number("income_per_month"), spending.str("method_default"), methods.keys.associateWith { methods.str(it) },
            )
        }
    }
}
