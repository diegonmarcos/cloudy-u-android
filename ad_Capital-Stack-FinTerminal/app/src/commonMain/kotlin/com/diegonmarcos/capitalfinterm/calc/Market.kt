package com.diegonmarcos.capitalfinterm.calc

import com.diegonmarcos.capitalfinterm.Js
import com.diegonmarcos.capitalfinterm.getDouble
import com.diegonmarcos.capitalfinterm.getString
import com.diegonmarcos.capitalfinterm.objects
import com.diegonmarcos.capitalfinterm.optArr
import com.diegonmarcos.capitalfinterm.optDouble
import com.diegonmarcos.capitalfinterm.optInt
import com.diegonmarcos.capitalfinterm.optObj
import com.diegonmarcos.capitalfinterm.optString
import com.diegonmarcos.capitalfinterm.strings
import kotlinx.serialization.json.JsonObject

data class Bond(val tenor: String, val years: Double, val yld: Double)
data class Sovereign(val code: String, val name: String, val asOf: String, val selected: Int, val bonds: List<Bond>)
data class Benchmark(val code: String, val name: String, val rf: Double, val erp: Double, val crp: Double, val inf: Double)
data class Spread(val rating: String, val bps: Double)
data class Home(val code: String, val name: String, val monthlyIncome: Double, val govRate: Double, val housingRate: Double, val marketPrice: Double)

/** One FX pair; [nums] holds every numeric field of the dataset under the name the pricing terminal gives it. */
data class FxPair(
    val id: String, val base: String, val quote: String, val name: String, val group: String, val brics: Boolean, val cb: String,
    val regime: String, val decimals: Int, val nums: Map<String, Double>, val history: List<Double>,
)

data class TechSnapshot(
    val pair: String, val timeframe: String, val price: Double, val chgAbs: Double, val chgPct: Double, val timestamp: String,
    val indicators: List<Triple<String, String, String>>,
    /** (name, simple, simple action, exponential, exponential action). */
    val averages: List<List<String>>,
    /** (method, s3, s2, s1, p, r1, r2, r3). */
    val pivots: List<List<String>>,
)

/** #2465 the RUNTIME dataset `pricing-market` (repo data/fleet/app/<package>/pricing-market.json), never an asset of the APK. */
data class Market(
    val asOf: String = "",
    val sovereign: List<Sovereign> = emptyList(),
    val benchmarks: List<Benchmark> = emptyList(),
    val spreads: List<Spread> = emptyList(),
    val homes: List<Home> = emptyList(),
    val pairs: List<FxPair> = emptyList(),
    val tech: List<TechSnapshot> = emptyList(),
) {
    val loaded: Boolean get() = sovereign.isNotEmpty() || pairs.isNotEmpty()

    fun curve(code: String): Sovereign? = sovereign.firstOrNull { it.code == code } ?: sovereign.firstOrNull()

    companion object {
        const val DATASET = "pricing-market"

        private fun row(o: JsonObject, keys: List<String>) = keys.map { o.optString(it) }

        fun parse(json: String): Market {
            val o = Js.obj(json)
            require(o.optInt("schemaVersion", 0) == 1) { "pricing-market schemaVersion" }
            return Market(
                asOf = o.optString("asOf"),
                sovereign = o.optArr("sovereign")?.objects.orEmpty().map { s ->
                    Sovereign(s.getString("code"), s.optString("name"), s.optString("asOf"), s.optInt("selectedIdx", 0),
                        s.optArr("bonds")?.objects.orEmpty().map { Bond(it.getString("tenor"), it.getDouble("years"), it.getDouble("yld")) })
                },
                benchmarks = o.optArr("benchmarks")?.objects.orEmpty().map { Benchmark(it.getString("code"), it.optString("name"), it.getDouble("rf"), it.getDouble("erp"), it.getDouble("crp"), it.getDouble("inf")) },
                spreads = o.optArr("creditSpreads")?.objects.orEmpty().map { Spread(it.getString("rating"), it.getDouble("bps")) },
                homes = o.optArr("realEstate")?.objects.orEmpty().map { Home(it.getString("code"), it.optString("name"), it.getDouble("monthlyIncome"), it.getDouble("govRate"), it.getDouble("housingRate"), it.getDouble("marketPrice")) },
                pairs = o.optArr("pairs")?.objects.orEmpty().map { p ->
                    FxPair(
                        p.getString("id"), p.getString("base"), p.getString("quote"), p.optString("name"), p.optString("group"), p.optString("isBrics") == "true",
                        p.optString("cb"), p.optString("regime"), p.optInt("decimals", 4),
                        p.keys.mapNotNull { k -> p.optDouble(k, Double.NaN).takeIf { !it.isNaN() }?.let { k to it } }.toMap(),
                        p.optArr("history")?.strings.orEmpty().mapNotNull { it.toDoubleOrNull() },
                    )
                },
                tech = o.optArr("technical")?.objects.orEmpty().map { t ->
                    TechSnapshot(
                        t.getString("pair"), t.getString("timeframe"), t.getDouble("price"), t.optDouble("chgAbs", 0.0), t.optDouble("chgPct", 0.0), t.optString("timestamp"),
                        t.optArr("indicators")?.objects.orEmpty().map { Triple(it.getString("name"), it.getString("value"), it.getString("action")) },
                        t.optArr("movingAverages")?.objects.orEmpty().map { row(it, listOf("name", "simple", "simpleAction", "exp", "expAction")) },
                        t.optArr("pivots")?.objects.orEmpty().map { row(it, listOf("name", "s3", "s2", "s1", "p", "r1", "r2", "r3")) },
                    )
                },
            )
        }
    }
}
