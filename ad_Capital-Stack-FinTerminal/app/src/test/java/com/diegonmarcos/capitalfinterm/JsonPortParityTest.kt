package com.diegonmarcos.capitalfinterm

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2463 field parity of the kotlinx.serialization parsers against the org.json readers they replace, over the shipped data files. */
class JsonPortParityTest {
    private fun list(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }
    private fun objs(a: JSONArray): List<JSONObject> = (0 until a.length()).map { a.getJSONObject(it) }

    @Test
    fun controlDeclKeepsEveryField() {
        val o = JSONObject(DataFiles.controlJson)
        val c = o.getJSONObject("container"); val api = o.getJSONObject("api"); val st = o.getJSONObject("states")
        fun s(j: JSONObject, k: String) = if (j.isNull(k)) "" else j.optString(k, "")
        val old = ControlDecl(
            s(c, "vm"), s(c, "name"), s(c, "label"), s(c, "source"), s(api, "fleet_endpoint"), s(api, "health_path"), s(api, "status_path"),
            s(api, "action_path"), s(st, "running_prefix"), s(st, "unhealthy_marker"),
            objs(o.getJSONArray("actions")).map { ControlAction(s(it, "id"), s(it, "label"), it.optBoolean("confirm", true), list(it.optJSONArray("enabled_when")).toSet()) },
        )
        assertEquals(old, Control.parse(DataFiles.controlJson))
    }

    @Test
    fun performanceDeclKeepsEveryField() {
        val p = JSONObject(DataFiles.pmJson).getJSONObject("performance")
        val h = p.getJSONObject("history"); val ui = p.getJSONObject("ui")
        val old = PmPerfDecl(
            p.getDouble("heat_pct"), objs(p.getJSONArray("windows")).map { PmWindow(it.getString("id"), it.getString("label"), it.optInt("days"), it.optInt("years"), it.optBoolean("cagr")) },
            list(p.getJSONArray("columns")), list(p.getJSONArray("label_fracs")).map { it.toFloat() }, p.getString("rebalance"), h.getString("url"), h.getString("user_agent"),
            h.getString("source"), h.getLong("ttl_s"),
            ui.keys().asSequence().associateWith { ui.getString(it) } + ("rebalance_rule" to p.getJSONObject("rebalance_rules").getString(p.getString("rebalance"))),
        )
        assertEquals(old, PmPortfolios.perf(DataFiles.pmJson))
    }

    @Test
    fun portfoliosDeclKeepsEveryField() {
        val root = JSONObject(DataFiles.pmJson)
        val d = root.getJSONObject("portfolios"); val perf = root.getJSONObject("performance")
        val proxies = perf.getJSONObject("proxies"); val none = perf.getJSONObject("no_history")
        val out = ArrayList<PmPortfolio>(); val tables = ArrayList<PmTableDecl>()
        for (t in objs(d.getJSONArray("tables"))) {
            val src = root.getJSONObject(t.getString("table"))
            tables += PmTableDecl(t.getString("id"), t.getString("title"))
            if (t.has("weighting")) {
                for (tab in objs(src.getJSONArray("tabs"))) {
                    val rows = tab.getJSONArray("rows"); val n = rows.length()
                    out += PmPortfolio(tab.getString("id"), t.getString("id"), tab.getString("label"), (0 until n).map { rows.getJSONArray(it) }.map { PmLeg(it.getString(0), 100.0 / n, it.getString(0), it.optString(1)) }, null, null, t.optString("vol_basis") == "history")
                }
            } else {
                val noLegs = list(t.optJSONArray("no_legs"))
                for (row in objs(src.getJSONArray("rows"))) {
                    val id = row.getString("dashboard"); val cells = row.getJSONArray("cells")
                    val ls = if (id in noLegs) emptyList() else objs(t.getJSONArray("legs")).mapNotNull { l ->
                        val w = cells.optString(l.getInt("cell")).toDoubleOrNull() ?: return@mapNotNull null
                        if (w > 0.0) PmLeg(l.getString("name"), w, proxies.optString(l.getString("name")).ifEmpty { null }) else null
                    }
                    out += PmPortfolio(id, t.getString("id"), "name:$id", ls, cells.optString(t.getInt("vol_cell")).ifEmpty { null }, if (none.has(id)) none.getString(id) else null, false)
                }
            }
        }
        val old = PmPortfoliosDecl(d.getString("weight_unit"), list(d.getJSONArray("columns")), list(d.getJSONArray("label_fracs")).map { it.toFloat() }, d.getInt("top"), d.getString("see_all"), d.getString("all_title"), d.getString("note"), tables, out)
        assertEquals(old, PmPortfolios.parse(DataFiles.pmJson) { "name:$it" })
    }

    @Test
    fun percentEncodingIsTheSameAsUrlEncoder() {
        val s = "a b+c/d?e=f&g%h~i*j-k_l.m é €"
        assertEquals(java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20"), Requests.enc(s))
    }
}
