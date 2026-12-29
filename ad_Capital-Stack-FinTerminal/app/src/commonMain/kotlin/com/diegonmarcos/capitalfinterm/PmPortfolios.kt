package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.fleetFormat
import kotlin.math.round
import kotlinx.serialization.json.JsonArray

/** One allocation of a portfolio: its name, its weight in percent and the price-history proxy symbol (null = no free history). */
data class PmLeg(val name: String, val weight: Double, val symbol: String?, val detail: String = "")

/** One portfolio of the Portfolios page: a row of the DM vs EM table or of a US cyclical profile, with its legs, its declared model Vol and the reason it has no free history, if any. */
data class PmPortfolio(val id: String, val table: String, val name: String, val legs: List<PmLeg>, val modelVol: String?, val noHistory: String?, val historyVol: Boolean)

/** The window of the Performance page (data/pm.json performance.windows). */
data class PmWindow(val id: String, val label: String, val days: Int, val years: Int, val cagr: Boolean)

data class PmPerfDecl(
    val heatPct: Double, val windows: List<PmWindow>, val columns: List<String>, val labels: List<Float>, val rebalance: String, val historyUrl: String, val userAgent: String, val source: String, val ttlSeconds: Long, val ui: Map<String, String>,
) {
    fun word(k: String): String = ui[k].orEmpty()
}

data class PmTableDecl(val id: String, val title: String)
data class PmPortfoliosDecl(val weightUnit: String, val columns: List<String>, val labels: List<Float>, val top: Int, val seeAll: String, val allTitle: String, val note: String, val tables: List<PmTableDecl>, val portfolios: List<PmPortfolio>)

/** #1539 the portfolios of the PM Portfolios and Performance pages, read from data/pm.json (vol, profiles, portfolios, performance): Kotlin names no portfolio, company, proxy or column. */
object PmPortfolios {
    private fun strs(a: JsonArray?): List<String> = a?.strings.orEmpty()

    fun perf(json: String): PmPerfDecl {
        val p = Js.obj(json).getObj("performance")
        val w = p.getArr("windows"); val h = p.getObj("history"); val ui = p.getObj("ui")
        return PmPerfDecl(
            p.getDouble("heat_pct"), w.objects.map { PmWindow(it.getString("id"), it.getString("label"), it.optInt("days", 0), it.optInt("years", 0), it.optBoolean("cagr", false)) },
            strs(p.getArr("columns")), strs(p.getArr("label_fracs")).map { it.toFloat() }, p.getString("rebalance"), h.getString("url"), h.getString("user_agent"), h.getString("source"), h.getDouble("ttl_s").toLong(),
            ui.keys.associateWith { ui.getString(it) } + ("rebalance_rule" to p.getObj("rebalance_rules").getString(p.getString("rebalance"))),
        )
    }

    /** The portfolios of both tables: the DM vs EM rows (legs from their allocation cells, named by their dashboard) and the US cyclical profiles (equal weights). */
    fun parse(json: String, nameOf: (String) -> String): PmPortfoliosDecl {
        val root = Js.obj(json)
        val d = root.getObj("portfolios"); val perf = root.getObj("performance")
        val proxies = perf.getObj("proxies"); val none = perf.getObj("no_history")
        val out = ArrayList<PmPortfolio>(); val tables = ArrayList<PmTableDecl>()
        for (t in d.getArr("tables").objects) {
            val src = root.getObj(t.getString("table"))
            tables += PmTableDecl(t.getString("id"), t.getString("title"))
            if ("weighting" in t) {   // equal-weight profiles: one portfolio per tab, its rows the companies (ticker, company, sector)
                for (tab in src.getArr("tabs").objects) {
                    val rows = tab.getArr("rows"); val n = rows.size
                    out += PmPortfolio(tab.getString("id"), t.getString("id"), tab.getString("label"), rows.map { strs(it as JsonArray) }.map { PmLeg(it[0], 100.0 / n, it[0], it.getOrElse(1) { "" }) }, null, null, t.optString("vol_basis") == "history")
                }
            } else {
                val legs = t.getArr("legs").objects; val noLegs = strs(t.optArr("no_legs"))
                for (row in src.getArr("rows").objects) {
                    val id = row.getString("dashboard"); val cells = strs(row.getArr("cells"))
                    val ls = if (id in noLegs) emptyList() else legs.mapNotNull { l ->
                        val w = cells.getOrNull(l.getInt("cell"))?.toDoubleOrNull() ?: return@mapNotNull null
                        if (w > 0.0) PmLeg(l.getString("name"), w, proxies.optString(l.getString("name")).ifEmpty { null }) else null
                    }
                    out += PmPortfolio(id, t.getString("id"), nameOf(id), ls, cells.getOrNull(t.getInt("vol_cell"))?.ifEmpty { null }, if (id in none) none.getString(id) else null, false)
                }
            }
        }
        return PmPortfoliosDecl(d.getString("weight_unit"), strs(d.getArr("columns")), strs(d.getArr("label_fracs")).map { it.toFloat() }, d.getInt("top"), d.getString("see_all"), d.getString("all_title"), d.getString("note"), tables, out)
    }

    /** The [n] largest allocations (weight > 0), the declared order breaking ties. */
    fun top(legs: List<PmLeg>, n: Int): List<PmLeg> = legs.filter { it.weight > 0.0 }.withIndex().sortedWith(compareBy({ -it.value.weight }, { it.index })).take(n).map { it.value }

    fun weight(w: Double): String = if (w == round(w)) "%.0f".fleetFormat(w) else "%.1f".fleetFormat(w)

    fun topText(legs: List<PmLeg>, n: Int): String = top(legs, n).joinToString(" · ") { it.name + " " + weight(it.weight) }
}
