package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.Analytics
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2047 rule 16 field parity of Obsv > Analytics across the switch from the Matomo Live sample to the reporting API: every source, site
 * key, range, KPI tool and field, breakdown (with its Live field, which stays the Matomo fallback), not-served report and tool of the
 * baseline (test/fixtures/analytics-2047-before.json, main f94e5da62) is still declared. A not-served report may only become a served
 * breakdown of the same id. Each check is proven red by a mutation of the current declaration.
 */
class AnalyticsParity2047Test {

    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private val before by lazy {
        Analytics.parse(Json.parseToJsonElement(File(appDir(), "test/fixtures/analytics-2047-before.json").readText()).jsonObject)
    }
    private val now by lazy { Analytics.parse(Json.parseToJsonElement(File(appDir(), "data/ops_maps.json").readText()).jsonObject) }

    /** Umami v2 `url` is v3 `path` (the tool retries the other name). */
    private val umamiAlias = mapOf("url" to "path")

    /** What of [old] is missing from [cur]; empty = parity. */
    private fun missing(old: Analytics.Decl, cur: Analytics.Decl): List<String> {
        val bad = mutableListOf<String>()
        if (old.routeContainer != cur.routeContainer || old.routePath != cur.routePath) bad += "route"
        if (cur.realtimeMinutes != old.realtimeMinutes) bad += "realtime_minutes"
        if (cur.topN < old.topN) bad += "top_n"
        old.ranges.forEach { r -> if (cur.ranges.none { it.id == r.id && it.label == r.label }) bad += "range ${r.id}" }
        old.sources.forEach { o ->
            val c = cur.source(o.id) ?: run { bad += "source ${o.id}"; return@forEach }
            if (c.label != o.label) bad += "${o.id} label"
            if (c.sites != o.sites) bad += "${o.id} sites"
            listOf("rows_tool" to (o.rowsTool to c.rowsTool), "series_tool" to (o.seriesTool to c.seriesTool), "active_tool" to (o.activeTool to c.activeTool),
                "metrics_tool" to (o.metricsTool to c.metricsTool)).forEach { (n, p) -> if (p.first.isNotBlank() && p.first != p.second) bad += "${o.id} $n" }
            if (o.rowsNote.isNotBlank() && c.rowsNote.isBlank()) bad += "${o.id} rows_note"
            o.kpis.forEach { k ->
                val ck = c.kpis.firstOrNull { it.tool == k.tool && it.method.isBlank() } ?: run { bad += "${o.id} kpi ${k.tool}"; return@forEach }
                if (ck.title != k.title) bad += "${o.id} kpi ${k.tool} title"
                k.fields.forEach { f -> if (ck.fields.none { it == f }) bad += "${o.id} kpi ${k.tool} field ${f.key}" }
            }
            o.breakdowns.forEach { b ->
                val cb = c.breakdowns.firstOrNull { it.id == b.id } ?: run { bad += "${o.id} breakdown ${b.id}"; return@forEach }
                if (cb.label != b.label) bad += "${o.id} breakdown ${b.id} label"
                if (cb.of != b.of && cb.of != umamiAlias[b.of]) bad += "${o.id} breakdown ${b.id} of ${b.of}"
            }
            o.notServed.forEach { n ->
                if (c.notServed.none { it.id == n.id } && c.breakdowns.none { it.id == n.id && it.label == n.label }) bad += "${o.id} not_served ${n.id}"
            }
        }
        return bad
    }

    @Test
    fun `every field of the Analytics page before the reporting-API switch is still declared`() {
        assertEquals(listOf("matomo", "umami"), before.sources.map { it.id })
        assertEquals(emptyList<String>(), missing(before, now))
    }

    @Test
    fun `the parity check is red on each kind of removal`() {
        val m = now.source("matomo")!!
        val u = now.source("umami")!!
        fun with(s: Analytics.Source) = now.copy(sources = now.sources.map { if (it.id == s.id) s else it })
        val mutants = mapOf(
            "drop a breakdown" to with(m.copy(breakdowns = m.breakdowns.filter { it.id != "exit" })),
            "drop the Live field of a Matomo breakdown (its fallback)" to with(m.copy(breakdowns = m.breakdowns.map { if (it.id == "cities") it.copy(of = "") else it })),
            "drop a KPI field" to with(m.copy(kpis = m.kpis.map { k -> k.copy(fields = k.fields.filter { it.key != "nb_users" }) })),
            "move a KPI tool behind a report method" to with(m.copy(kpis = m.kpis.map { if (it.tool == "infra.matomo.actions") it.copy(method = "Actions.get") else it })),
            "drop a served former not-served report" to with(u.copy(breakdowns = u.breakdowns.filter { it.id != "goals" })),
            "drop the series tool" to with(u.copy(seriesTool = "")),
            "drop the Live rows tool" to with(m.copy(rowsTool = "")),
            "drop a range" to now.copy(ranges = now.ranges.filter { it.id != "custom" }),
            "change the route" to now.copy(routeContainer = "other"),
            "drop a source" to now.copy(sources = now.sources.filter { it.id != "umami" }),
        )
        mutants.forEach { (name, d) -> assertTrue("mutation '$name' stays green", missing(before, d).isNotEmpty()) }
    }

    @Test
    fun `the baseline is the declaration that read breakdowns from the Live sample`() {
        val m = before.source("matomo")!!
        assertEquals("infra.matomo.live", m.rowsTool)
        assertTrue(m.breakdowns.all { it.report.isBlank() && it.tool.isBlank() })
        assertEquals(listOf("cities", "entry", "exit", "campaigns", "goals"), before.source("umami")!!.notServed.map { it.id })
        assertTrue(File(appDir(), "test/fixtures/analytics-2047-before.json").readText().let { (Json.parseToJsonElement(it) as JsonObject).containsKey("_doc") })
    }
}
