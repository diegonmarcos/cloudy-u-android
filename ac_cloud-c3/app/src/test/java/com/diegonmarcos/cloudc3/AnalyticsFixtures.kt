package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.Analytics
import com.diegonmarcos.cloudc3.pages.AnalyticsConsole
import com.diegonmarcos.cloudc3.pages.AnalyticsConsoleState
import com.diegonmarcos.cloudc3.pages.AnalyticsRealtime
import com.diegonmarcos.cloudc3.pages.AnalyticsReport
import java.io.File
import com.diegonmarcos.cloudc3.cloud.C3Date as LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * #2105 fixture reads of both sources for the Analytics console renders and tests: the repository's own declarations (data/ops_maps.json
 * analytics, build.json ui.sections[ops].pages[analytics]) with deterministic values in every KPI field, every breakdown, the per-day
 * points, the real-time numbers and the All sites table. The JVM has no mesh: every number here is a fixture.
 */
object AnalyticsFixtures {
    private fun moduleFile(p: String) = File(FleetFixtures.moduleDir(), p)
    val decl: Analytics.Decl by lazy { Analytics.parse(Json.parseToJsonElement(moduleFile("data/ops_maps.json").readText()).jsonObject) }
    val buildUi by lazy { Json.parseToJsonElement(moduleFile("build.json").readText()).jsonObject["ui"]!!.jsonObject }
    val console: AnalyticsConsole.Decl by lazy { AnalyticsConsole.parse(AnalyticsConsole.page(buildUi["sections"])) }
    val window = Analytics.Window(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 13))

    private val names = mapOf(
        "pages" to listOf("/", "/blog/fleet", "/pricing", "/about", "/contact"),
        "entry" to listOf("/", "/blog/fleet", "/pricing"), "exit" to listOf("/contact", "/", "/about"),
        "titles" to listOf("Home", "Fleet notes", "Pricing"),
        "countries" to listOf("Germany", "Spain", "United States", "France", "Brazil"),
        "cities" to listOf("Berlin, Germany", "Madrid, Spain", "Austin, United States"),
        "devices" to listOf("Desktop", "Smartphone", "Tablet"), "browsers" to listOf("Chrome", "Firefox", "Safari", "Edge"),
        "os" to listOf("Android", "Windows", "macOS", "Linux", "iOS"), "channels" to listOf("Direct", "Organic search", "Referral", "Social"),
        "referrers" to listOf("google.com", "github.com", "news.ycombinator.com"),
    )
    private val umamiCountries = listOf("DE", "ES", "US", "FR", "PT")

    private fun items(id: String, source: String, scale: Long): List<Analytics.Item> {
        val ns = if (source == "umami" && id == "countries") umamiCountries else names[id] ?: (1..4).map { "$id $it" }
        val counts = ns.mapIndexed { i, _ -> scale * (ns.size - i) * 3 }
        val total = counts.sum().toDouble()
        return ns.mapIndexed { i, n -> Analytics.Item(n, counts[i], counts[i] / total * 100.0) }
    }

    private fun value(f: Analytics.Field, i: Int, scale: Double): Double = when (f.kind) {
        "percent" -> 38.0 + i
        "seconds" -> 95.0 + 7 * i
        else -> (120.0 + 37 * i) * scale
    }

    fun report(source: String, w: Analytics.Window = window, why: String? = null): AnalyticsReport {
        val src = decl.source(source)!!
        val scale = if (source == "matomo") 1.0 else 0.6
        val sites = if (source == "matomo") listOf(Analytics.Site("1", "diegonmarcos.com", "https://diegonmarcos.com"), Analytics.Site("2", "cloud-me", "https://me.diegonmarcos.com"))
            else listOf(Analytics.Site("u-1", "diegonmarcos.com", "diegonmarcos.com"))
        fun rows(k: Analytics.Kpi, s: Double) = k.fields.mapIndexed { i, f -> Analytics.KpiRow(f.label, f.kind, value(f, i, s), value(f, i, s * 0.85)) }
        val kpis = src.kpis.map { k -> k to (if (why != null) null to why else rows(k, scale) to null) }
        val breakdowns = src.breakdowns.associate { b -> b.id to (if (why != null) null to why else items(b.id, source, if (source == "matomo") 4L else 3L) to null) }
        val days = (0 until w.days.toInt()).map { w.from.plusDays(it.toLong()) }
        val series = if (source == "umami") days.mapIndexed { i, d -> Triple("$d 00:00:00", 40L + 9 * i, 18L + 4 * i) } else null
        val daily = if (source == "umami") AnalyticsConsole.umamiDaily(console, series!!)
            else days.mapIndexed { i, d -> AnalyticsConsole.Point(d.toString(), mapOf("pageviews" to 60.0 + 11 * i, "visitors" to 25.0 + 3 * i, "visits" to 30.0 + 4 * i,
                "bounce_rate" to 40.0 - i, "avg_duration" to 110.0 + 5 * i, "pages_per_visit" to (60.0 + 11 * i) / (30.0 + 4 * i))) }
        val prev = daily.map { p -> p.copy(values = p.values.mapValues { (_, v) -> v?.times(0.8) }) }
        val rt = if (source == "matomo") AnalyticsRealtime(4.0, mapOf("visits" to 5.0, "actions" to 14.0, "visitors" to 4.0, "visitsConverted" to 0.0),
            List(decl.realtimeMinutes) { (it % 5).toDouble() }, listOf("Germany · Desktop · Chrome · /blog/fleet"), null)
            else AnalyticsRealtime(2.0, emptyMap(), null, emptyList(), null)
        val overview = src.kpis.firstOrNull()?.let { k -> sites.map { s -> s to (rows(k, scale) to null) } }.orEmpty()
        return AnalyticsReport(sites, why, sites.first().id, w, kpis, breakdowns, if (source == "matomo") 412 else null,
            (if (why == null) "fixture real-time line" else null) to why, (series to (if (series == null) "not read" else null)), overview,
            if (why == null) "mesh" else "", if (why == null) emptyList() else listOf(why), (if (why == null) daily else null) to why, if (why == null) prev else emptyList(),
            if (why == null) rt else AnalyticsRealtime(null, emptyMap(), null, emptyList(), why))
    }

    /** A console state holding the fixture reads of [source] (an option id: matomo | umami | both) on [view]. */
    fun state(source: String, view: String, why: String? = null): AnalyticsConsoleState {
        val st = AnalyticsConsoleState(source, view)
        val reads = console.source(source)!!.reads
        reads.forEach { st.reports[it] = report(it, why = why) }
        st.choices = AnalyticsConsole.siteChoices(reads.associateWith { st.reports[it]!!.sites })
        st.siteKey = st.choices.first().key
        return st
    }
}
