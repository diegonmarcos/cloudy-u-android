package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.ops.charts.OpsBar
import com.diegonmarcos.superapp.ops.charts.OpsBarList
import com.diegonmarcos.superapp.ops.charts.OpsColumn
import com.diegonmarcos.superapp.ops.charts.OpsDataTable
import com.diegonmarcos.superapp.ops.charts.OpsDonut
import com.diegonmarcos.superapp.ops.charts.OpsKpiCard
import com.diegonmarcos.superapp.ops.charts.OpsLineChart
import com.diegonmarcos.superapp.ops.charts.OpsPanel
import com.diegonmarcos.superapp.ops.charts.OpsRow
import com.diegonmarcos.superapp.ops.charts.OpsSeries
import com.diegonmarcos.superapp.ops.charts.OpsSlice
import com.diegonmarcos.superapp.ops.charts.OpsSparkline
import com.diegonmarcos.superapp.ops.charts.opsSeriesColors
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitState
import com.diegonmarcos.superapp.uikit.KitStatePill
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import java.net.URLEncoder
import com.diegonmarcos.cloudc3.cloud.C3Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Test tags of Obsv > Analytics (#2047 tags kept; #2105 adds the console's own). */
object AnalyticsTags {
    const val PAGE = "analytics_page"
    const val ROUTE = "analytics_route"
    fun range(id: String) = "analytics_range_$id"
    fun period(id: String) = "analytics_period_$id"
    fun site(id: String) = "analytics_site_$id"
    const val COMPARE = "analytics_compare"
    const val REFRESH = "analytics_refresh"
    fun kpi(tool: String) = "analytics_kpi_$tool"
    fun breakdown(id: String) = "analytics_breakdown_$id"
    fun notServed(id: String) = "analytics_not_served_$id"
    const val OVERVIEW = "analytics_overview"
    const val REALTIME = "analytics_realtime"
    const val SERIES = "analytics_series"
    // #2105
    fun source(id: String) = "analytics_source_$id"
    fun headline(id: String) = "analytics_headline_$id"
    fun panel(id: String) = "analytics_panel_$id"
    const val VIEWS = "analytics_views"
    const val AUTO_REFRESH = "analytics_auto_refresh"
    const val CUSTOM_FROM = "analytics_custom_from"
    const val CUSTOM_TO = "analytics_custom_to"
    const val SERIES_TABLE = "analytics_series_table"
    const val SOURCE_SPLIT = "analytics_source_split"
    const val REALTIME_SPARK = "analytics_realtime_spark"
}

/** #2105 the real-time read of one source: active visitors, Matomo's counters, visits per minute (oldest first) and the latest visits. */
data class AnalyticsRealtime(val active: Double?, val counters: Map<String, Double>, val minutes: List<Double>?, val recent: List<String>, val why: String?)

/** One row's drill-down as read: per source id, per drill id (referrers, countries, devices), the items or why not. */
typealias AnalyticsDrillResult = List<Pair<String, Map<String, Pair<List<Analytics.Item>?, String?>>>>

/** Everything one load of a source read: each part is its answer or the reason it was not read. */
data class AnalyticsReport(
    val sites: List<Analytics.Site>,
    val sitesWhy: String?,
    val site: String,
    val window: Analytics.Window,
    val kpis: List<Pair<Analytics.Kpi, Pair<List<Analytics.KpiRow>?, String?>>>,
    val breakdowns: Map<String, Pair<List<Analytics.Item>?, String?>>,
    val rowsCount: Int?,
    val realtime: Pair<String?, String?>,
    val series: Pair<List<Triple<String, Long, Long>>?, String?>,
    val overview: List<Pair<Analytics.Site, Pair<List<Analytics.KpiRow>?, String?>>>,
    val via: String,
    val tried: List<String>,
    // #2105 the console's reads: the per-day points (now and previous window), the real-time numbers
    val daily: Pair<List<AnalyticsConsole.Point>?, String?> = null to "not read",
    val dailyPrev: List<AnalyticsConsole.Point> = emptyList(),
    val rt: AnalyticsRealtime? = null,
)

/**
 * Obsv > Analytics (#2105): ONE console over the declared sources. The source selector (Matomo | Umami | Both merged), the site selector,
 * every #2047 date preset, the period granularity, the custom range, Compare and Refresh head the page; the views are the shared pill strip.
 */
class AnalyticsFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val decl = remember { Analytics.parse(Declarations.opsMaps) }
        val console = remember { AnalyticsConsole.parse(AnalyticsConsole.page(Declarations.uiSectionsJson)) }
        val ctx = LocalContext.current
        val endpoints = remember { Analytics.endpoints(decl, Declarations.routes) }
        val bearer = remember { com.diegonmarcos.cloudc3.cloud.C3Bearer.token(ctx) }
        val st = rememberConsoleState(console, arguments?.getString(ARG_SOURCE).orEmpty())
        val scope = rememberCoroutineScope()
        val window = st.window()
        LaunchedEffect(st.source, st.range, st.period, st.compare, st.siteKey, st.refresh, window) {
            if (window == null) return@LaunchedEffect
            // the site the first read picked for itself is already loaded: do not read everything twice
            if (st.siteKey.isNotBlank() && st.siteKey == st.autoPicked) { st.autoPicked = ""; return@LaunchedEffect }
            st.loading = true
            val reads = console.source(st.source)?.reads ?: listOf(st.source)
            val choice = st.choices.firstOrNull { it.key == st.siteKey }
            val loaded = withContext(Dispatchers.IO) {
                coroutineScope {
                    reads.mapNotNull { id ->
                        val src = decl.source(id) ?: return@mapNotNull null
                        val sid = if (choice == null) "" else choice.ids[id] ?: return@mapNotNull null
                        async { id to load(src, decl, endpoints, bearer, sid, window, st.compare, console) }
                    }.awaitAll()
                }
            }
            st.reports.clear(); st.reports.putAll(loaded.toMap())
            st.notTracked = if (choice == null) emptyList() else reads.filter { choice.ids[it] == null }
            if (choice == null) {
                st.choices = AnalyticsConsole.siteChoices(loaded.associate { (id, r) -> id to r.sites })
                val matched = st.choices.firstOrNull { c -> loaded.all { (id, r) -> c.ids[id] == r.site } }?.key
                st.siteKey = matched ?: st.choices.firstOrNull()?.key.orEmpty()
                st.autoPicked = matched.orEmpty()  // a pick that does not match what was read is read again
            }
            st.loading = false
        }
        // Real-time auto-refresh: only the real-time numbers are re-read, every declared interval, while the Real-time view is open.
        LaunchedEffect(st.view, st.autoRefresh, st.siteKey, st.source) {
            while (st.view == "realtime" && st.autoRefresh) {
                delay(console.autoRefreshSec * 1000L)
                val choice = st.choices.firstOrNull { it.key == st.siteKey } ?: continue
                for (id in console.source(st.source)?.reads.orEmpty()) {
                    val src = decl.source(id) ?: continue
                    val sid = choice.ids[id] ?: continue
                    val rt = withContext(Dispatchers.IO) { realtime(src, decl, AnalyticsMcp(endpoints, bearer), sid) }
                    st.reports[id]?.let { st.reports[id] = it.copy(rt = rt) }
                    rt.active?.let { st.activeHistory.add(it); if (st.activeHistory.size > decl.realtimeMinutes) st.activeHistory.removeAt(0) }
                }
            }
        }
        AnalyticsConsoleBody(decl, console, endpoints, st, window) { b, row, sink ->
            scope.launch {
                val w = window ?: return@launch
                val choice = st.choices.firstOrNull { it.key == st.siteKey } ?: return@launch
                val reads = console.source(st.source)?.reads.orEmpty()
                val out: AnalyticsDrillResult = withContext(Dispatchers.IO) {
                    reads.mapNotNull { id ->
                        val src = decl.source(id) ?: return@mapNotNull null
                        val sid = choice.ids[id] ?: return@mapNotNull null
                        id to drill(src, AnalyticsMcp(endpoints, bearer), sid, w, b, row)
                    }
                }
                sink(out)
            }
        }
    }

    companion object {
        private const val ARG_SOURCE = "analytics_source"
        /** [source] = the source option to open on (blank = the declared default); the #2047 deep links open their source. */
        fun newInstance(source: String = "") = AnalyticsFragment().apply { arguments = Bundle().apply { putString(ARG_SOURCE, source) } }

        /** One load of [src] for [siteWanted] (blank = the first declared site) over [w]. Blocking: call on IO. */
        fun load(src: Analytics.Source, decl: Analytics.Decl, endpoints: List<Analytics.Endpoint>, bearer: String, siteWanted: String, w: Analytics.Window, compare: Boolean,
                 console: AnalyticsConsole.Decl? = null): AnalyticsReport {
            val mcp = AnalyticsMcp(endpoints, bearer)
            val zone: (Long) -> Long = com.diegonmarcos.cloudc3.cloud.C3Clock.offsetMs
            fun ok(a: Analytics.Answer): Pair<JsonElement?, String?> = when (a) { is Analytics.Answer.Ok -> a.json to null; is Analytics.Answer.Fail -> null to a.why }
            fun call(tool: String, args: JsonObject): Pair<JsonElement?, String?> = ok(mcp.call(tool, args))
            val (sitesJson, sitesWhy) = call(src.sites.tool, JsonObject(emptyMap()))
            val sites = Analytics.sites(src.sites, sitesJson)
            val site = siteWanted.takeIf { s -> sites.any { it.id == s } } ?: sites.firstOrNull()?.id.orEmpty()
            fun args(tool: String, wd: Analytics.Window, sid: String = site, extra: Map<String, String> = emptyMap()) = Analytics.args(src.id, tool, sid, wd, zone, extra)
            val noSite = sitesWhy ?: "no site is declared in ${src.label}"
            // a KPI with a declared Matomo report method is read through the source's report tool (#2047)
            fun kpiArgs(k: Analytics.Kpi, wd: Analytics.Window, sid: String = site) =
                if (k.method.isBlank()) args(k.tool, wd, sid) else args(k.tool, wd, sid, mapOf("method" to k.method, "flat" to "false"))
            val kpis = src.kpis.map { k ->
                if (site.isBlank()) k to (null to noSite) else {
                    val (now, whyNow) = call(k.tool, kpiArgs(k, w))
                    val before = if (compare && now != null) call(k.tool, kpiArgs(k, w.previous())).first else null
                    k to (if (now == null) null to whyNow else Analytics.kpiRows(k, now, before) to null)
                }
            }
            val overview = src.kpis.firstOrNull()?.let { k ->
                sites.map { s -> val (j, why) = call(k.tool, kpiArgs(k, w, s.id)); s to (if (j == null) null to why else Analytics.kpiRows(k, j, null) to null) }
            }.orEmpty()
            /** A breakdown read from a report (Matomo reporting API, a goals/event-data tool, Umami metrics); null + why when it did not answer. */
            fun reported(b: Analytics.Breakdown): Pair<List<Analytics.Item>?, String?>? {
                val keep = b.sort == "source"
                return when {
                    b.report.isNotBlank() -> if (src.reportTool.isBlank()) null to "no report_tool is declared for ${src.label}" else {
                        val (j, why) = call(src.reportTool, args(src.reportTool, w, extra = mapOf("method" to b.report, "filter_limit" to src.reportLimit.toString(), "flat" to "true")))
                        if (j == null) null to why else Analytics.reportItems(j, b.name, b.metric, src.reportLimit, keep) to null
                    }
                    b.tool.isNotBlank() -> {
                        val (j, why) = call(b.tool, args(b.tool, w))
                        if (j == null) null to why else Analytics.reportItems(j, b.name, b.metric, src.reportLimit, keep) to null
                    }
                    else -> null
                }
            }
            val breakdowns = linkedMapOf<String, Pair<List<Analytics.Item>?, String?>>()
            var rowsCount: Int? = null
            var rtLine: Pair<String?, String?> = null to "not read"
            var series: Pair<List<Triple<String, Long, Long>>?, String?> = null to "not read"
            var rt: AnalyticsRealtime? = null
            if (site.isBlank()) {
                src.breakdowns.forEach { breakdowns[it.id] = null to noSite }
                rtLine = null to noSite; series = null to noSite
                rt = AnalyticsRealtime(null, emptyMap(), null, emptyList(), noSite)
            } else if (src.rowsTool.isNotBlank()) {
                // the Live visits of the window: the fallback of a report that does not answer, and the visit count stated on the page
                val (rows, why) = call(src.rowsTool, args(src.rowsTool, w))
                val visits = Analytics.visits(rows)
                if (rows != null) rowsCount = visits.size
                src.breakdowns.forEach { b ->
                    val r = reported(b)
                    breakdowns[b.id] = when {
                        r == null -> if (rows == null) null to why else Analytics.matomoItems(visits, b.of, decl.topN) to null
                        r.first != null -> r
                        rows != null && b.of.isNotBlank() -> Analytics.matomoItems(visits, b.of, decl.topN) to "the report did not answer (${r.second}); counted from the ${visits.size} Live visits instead"
                        else -> r
                    }
                }
                val r0 = realtime(src, decl, mcp, site)
                rt = r0
                val counterLine = Analytics.counters(JsonObject(r0.counters.mapValues { JsonPrimitive(it.value.toLong()) }))?.let { "Live.getCounters: $it" }
                val minuteLine = r0.minutes?.let { "${it.sum().toLong()} visits in the last ${decl.realtimeMinutes} min" }
                rtLine = if (counterLine == null && minuteLine == null) null to (r0.why ?: "not read") else (listOfNotNull(counterLine, minuteLine) + r0.recent).joinToString("; ") to null
            } else {
                src.breakdowns.forEach { b ->
                    breakdowns[b.id] = reported(b) ?: run {
                        val (j, why) = call(src.metricsTool, args(src.metricsTool, w, extra = mapOf("type" to b.of, "limit" to maxOf(decl.topN, src.reportLimit).toString())))
                        if (j == null) null to why else Analytics.umamiItems(j, maxOf(decl.topN, src.reportLimit)) to null
                    }
                }
                if (src.activeTool.isNotBlank()) {
                    val r0 = realtime(src, decl, mcp, site)
                    rt = r0
                    val n = r0.active
                    rtLine = if (n == null) null to (r0.why ?: "the answer carries no visitor count") else "${n.toLong()} visitors active" to null
                }
                if (src.seriesTool.isNotBlank()) {
                    val (s, why) = call(src.seriesTool, args(src.seriesTool, w))
                    series = if (s == null) null to why else Analytics.series(s) to null
                }
            }
            // #2105 the per-day points of the headline KPIs (sparklines, the time series and its comparison overlay)
            var daily: Pair<List<AnalyticsConsole.Point>?, String?> = null to "not read"
            var dailyPrev: List<AnalyticsConsole.Point> = emptyList()
            if (console != null && site.isNotBlank()) {
                if (src.seriesTool.isNotBlank()) {
                    val s = series.first
                    daily = if (s != null) AnalyticsConsole.umamiDaily(console, s, w.days > 2) to null else null to series.second
                    if (compare && s != null) call(src.seriesTool, args(src.seriesTool, w.previous())).first?.let { dailyPrev = AnalyticsConsole.umamiDaily(console, Analytics.series(it), w.days > 2) }
                } else {
                    val tools = console.dailyTools[src.id].orEmpty()
                    fun days(wd: Analytics.Window): Pair<Map<String, JsonElement?>, String?> {
                        val answers = tools.associateWith { t -> call(t, buildJsonObject { put("idSite", site); put("period", "day"); put("date", "${wd.from},${wd.to}") }) }
                        return answers.mapValues { it.value.first } to answers.values.firstOrNull { it.first == null }?.second
                    }
                    val (now, why) = days(w)
                    daily = if (now.values.all { it == null }) null to (why ?: "no daily tool declared for ${src.label}") else AnalyticsConsole.matomoDaily(console, now) to null
                    if (compare && daily.first != null) dailyPrev = AnalyticsConsole.matomoDaily(console, days(w.previous()).first)
                }
            }
            return AnalyticsReport(sites, sitesWhy, site, w, kpis, breakdowns, rowsCount, rtLine, series, overview, mcp.answered, mcp.tried.toList(), daily, dailyPrev, rt)
        }

        /** The real-time read of one source (Matomo: Live.getCounters and today's Live visits by minute; Umami: active visitors). Blocking. */
        fun realtime(src: Analytics.Source, decl: Analytics.Decl, mcp: AnalyticsMcp, site: String): AnalyticsRealtime {
            fun get(tool: String, args: JsonObject): Pair<JsonElement?, String?> = when (val a = mcp.call(tool, args)) { is Analytics.Answer.Ok -> a.json to null; is Analytics.Answer.Fail -> null to a.why }
            if (src.rowsTool.isNotBlank()) {
                val counted = if (src.countersTool.isBlank()) null else get(src.countersTool, buildJsonObject { put("idSite", site); put("lastMinutes", decl.realtimeMinutes) })
                val (rows, why) = get(src.rowsTool, buildJsonObject { put("idSite", site); put("period", "day"); put("date", C3Date.now().toString()) })
                val now = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() / 1000
                val visits = Analytics.visits(rows)
                val active = Analytics.realtime(visits, now, decl.realtimeMinutes)
                val counters = AnalyticsConsole.counters(counted?.first)
                return AnalyticsRealtime(counters["visitors"] ?: rows?.let { active.size.toDouble() }, counters,
                    rows?.let { AnalyticsConsole.minuteBuckets(visits, now, decl.realtimeMinutes) },
                    active.take(10).map { v -> listOf("country", "device", "browser", "page").flatMap { Analytics.valuesOf(v, it).take(1) }.joinToString(" · ") },
                    listOfNotNull(counted?.second?.let { "Live.getCounters: $it" }, why?.let { "Live: $it" }).joinToString("; ").ifBlank { null })
            }
            if (src.activeTool.isBlank()) return AnalyticsRealtime(null, emptyMap(), null, emptyList(), "no real-time tool declared for ${src.label}")
            val (a, why) = get(src.activeTool, buildJsonObject { put("website_id", site) })
            val n = Analytics.active(a)?.toDouble()
            return AnalyticsRealtime(n, emptyMap(), null, emptyList(), why ?: if (n == null) "the answer carries no visitor count" else null)
        }

        /** The drill-downs of a row: id, the Matomo report method and the Umami metrics type it reads. */
        val DRILLS = listOf(Triple("referrers", "Referrers.getAll", "referrer"), Triple("countries", "UserCountry.getCountry", "country"), Triple("devices", "DevicesDetection.getType", "device"))
        private val SEGMENT = mapOf("pages" to "pageUrl", "entry" to "entryPageUrl", "exit" to "exitPageUrl", "titles" to "pageTitle")
        fun drillable(breakdown: String) = breakdown in SEGMENT

        /** One row drilled into its referrers, countries and devices (Matomo: a page segment; Umami: the path filter, pages only). Blocking. */
        fun drill(src: Analytics.Source, mcp: AnalyticsMcp, site: String, w: Analytics.Window, breakdown: String, row: String): Map<String, Pair<List<Analytics.Item>?, String?>> {
            val zone: (Long) -> Long = com.diegonmarcos.cloudc3.cloud.C3Clock.offsetMs
            fun get(tool: String, args: JsonObject): Pair<JsonElement?, String?> = when (val a = mcp.call(tool, args)) { is Analytics.Answer.Ok -> a.json to null; is Analytics.Answer.Fail -> null to a.why }
            return DRILLS.associate { (id, method, type) ->
                val dim = SEGMENT[breakdown]
                id to when {
                    dim == null -> null to "no drill-down for $breakdown"
                    src.reportTool.isNotBlank() -> {
                        val (j, why) = get(src.reportTool, Analytics.args(src.id, src.reportTool, site, w, zone,
                            mapOf("method" to method, "filter_limit" to "25", "flat" to "true", "segment" to "$dim=@" + URLEncoder.encode(row, "UTF-8"))))
                        if (j == null) null to why else Analytics.reportItems(j, "", "", 25) to null
                    }
                    src.metricsTool.isNotBlank() && breakdown in setOf("pages", "entry", "exit") -> {
                        val (j, why) = get(src.metricsTool, Analytics.args(src.id, src.metricsTool, site, w, zone, mapOf("type" to type, "limit" to "25", "path" to row)))
                        if (j == null) null to why else Analytics.umamiItems(j, 25) to null
                    }
                    else -> null to "${src.label} serves no drill-down for this report"
                }
            }
        }
    }
}

/** The console's state (selectors, the reads, the real-time samples). */
class AnalyticsConsoleState(initialSource: String, initialView: String) {
    var source by mutableStateOf(initialSource)
    var view by mutableStateOf(initialView)
    var range by mutableStateOf("last7")
    var period by mutableStateOf("range")
    var compare by mutableStateOf(true)
    var siteKey by mutableStateOf("")
    var fromText by mutableStateOf(C3Date.now().minusDays(13).toString())
    var toText by mutableStateOf(C3Date.now().toString())
    var refresh by mutableIntStateOf(0)
    var autoRefresh by mutableStateOf(true)
    var loading by mutableStateOf(false)
    var choices by mutableStateOf<List<AnalyticsConsole.SiteChoice>>(emptyList())
    var notTracked by mutableStateOf<List<String>>(emptyList())
    /** The site key the first read chose by itself (its reports are already the ones loaded). */
    var autoPicked: String = ""
    val reports = mutableStateMapOf<String, AnalyticsReport>()
    val activeHistory = mutableStateListOf<Double>()

    fun window(today: C3Date = C3Date.now()): Analytics.Window? =
        Analytics.window(range, today, runCatching { C3Date.parse(fromText.trim()) }.getOrNull(), runCatching { C3Date.parse(toText.trim()) }.getOrNull())
            ?.let { Analytics.periodWindow(period, it) }
}

@Composable
fun rememberConsoleState(console: AnalyticsConsole.Decl, wanted: String): AnalyticsConsoleState {
    val initial = wanted.takeIf { console.source(it) != null } ?: console.defaultSource.ifBlank { console.sources.firstOrNull()?.id.orEmpty() }
    val src = rememberSaveable { mutableStateOf(initial) }
    val view = rememberSaveable { mutableStateOf(console.views.firstOrNull()?.id.orEmpty()) }
    val st = remember { AnalyticsConsoleState(src.value, view.value) }
    LaunchedEffect(st.source, st.view) { src.value = st.source; view.value = st.view }
    return st
}

/**
 * The console drawn from its state (the fragment holds the state and loads; the JVM suite renders this with fixture reports). [drill] reads
 * one row's drill-down (breakdown id, row name) and hands it to the sink.
 */
@Composable
fun AnalyticsConsoleBody(
    decl: Analytics.Decl, console: AnalyticsConsole.Decl, endpoints: List<Analytics.Endpoint>, st: AnalyticsConsoleState, window: Analytics.Window?,
    drill: (String, String, (AnalyticsDrillResult) -> Unit) -> Unit = { _, _, _ -> },
) {
    val p = LocalKitPalette.current
    val reads = console.source(st.source)?.reads ?: listOf(st.source)
    val loaded = reads.mapNotNull { id -> st.reports[id]?.let { id to it } }
    val retry: () -> Unit = { st.refresh++ }
    @Composable
    fun pill(label: String, on: Boolean, tag: String, onClick: () -> Unit) = Text(label, color = if (on) p.tileInk else p.textPrimary, fontSize = KitDensity.body,
        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
        modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(KitDensity.corner)).background(if (on) p.textPrimary else p.surfaceSelected)
            .border(KitDensity.rule, p.hairline, RoundedCornerShape(KitDensity.corner)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp).testTag(tag))
    @Composable
    fun label(t: String) = Text(t, color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(end = 6.dp, top = 6.dp))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(AnalyticsTags.PAGE)) {
        // ── status chip: which route answered (mesh | public), not a banner
        Row(Modifier.fillMaxWidth().padding(horizontal = KitDensity.small, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val via = loaded.map { it.second.via }.firstOrNull { it.isNotBlank() }.orEmpty()
            val noRoute = stringResource(R.string.analytics_chip_no_route)
            val reading = stringResource(R.string.analytics_loading)
            val (word, state) = when {
                endpoints.isEmpty() -> noRoute to KitState.BAD
                via == "mesh" -> stringResource(R.string.analytics_chip_via, via) to KitState.OK
                via.isNotBlank() -> stringResource(R.string.analytics_chip_via, via) to KitState.WARN
                loaded.isEmpty() -> reading to if (st.loading) KitState.BUSY else KitState.IDLE
                else -> noRoute to KitState.BAD
            }
            Box(Modifier.testTag(AnalyticsTags.ROUTE)) { KitStatePill(word, state) }
            Text(
                if (window == null) stringResource(R.string.analytics_bad_window)
                else "  " + stringResource(R.string.analytics_window, window.toString(), if (st.compare) window.previous().toString() else "-") + if (st.loading) "  $reading" else "",
                color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        if (endpoints.isEmpty()) Text(stringResource(R.string.analytics_no_route, decl.routeContainer), color = p.textSecondary, fontSize = KitDensity.caption,
            modifier = Modifier.padding(horizontal = KitDensity.small))
        // why no route answered, said once under the chip (each panel says its own cause too)
        if (loaded.isNotEmpty() && loaded.all { it.second.via.isBlank() }) loaded.flatMap { it.second.tried }.distinct().forEach {
            Text(it, color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(horizontal = KitDensity.small))
        }
        // ── source and site
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitDensity.small, vertical = 2.dp)) {
            label(stringResource(R.string.analytics_source))
            console.sources.forEach { o -> pill(o.label, st.source == o.id, AnalyticsTags.source(o.id)) { st.source = o.id } }
        }
        if (st.choices.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitDensity.small, vertical = 2.dp)) {
            label(stringResource(R.string.analytics_site))
            st.choices.forEach { c -> pill(c.name, st.siteKey == c.key, AnalyticsTags.site(c.key)) { st.siteKey = c.key } }
        }
        st.notTracked.forEach { id -> Text(stringResource(R.string.analytics_not_tracked, decl.source(id)?.label ?: id), color = p.textSecondary, fontSize = KitDensity.caption,
            modifier = Modifier.padding(horizontal = KitDensity.small)) }
        // ── every #2047 date control
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitDensity.small, vertical = 2.dp)) {
            decl.ranges.forEach { rg -> pill(rg.label, st.range == rg.id, AnalyticsTags.range(rg.id)) { st.range = rg.id } }
        }
        if (decl.periods.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitDensity.small, vertical = 2.dp)) {
            label(stringResource(R.string.analytics_period))
            decl.periods.forEach { pd -> pill(pd.label, st.period == pd.id, AnalyticsTags.period(pd.id)) { st.period = pd.id } }
        }
        if (st.range == "custom") Row(Modifier.padding(horizontal = KitDensity.small, vertical = 2.dp)) {
            label(stringResource(R.string.analytics_from))
            BasicTextField(st.fromText, { st.fromText = it }, singleLine = true, textStyle = TextStyle(color = p.textPrimary, fontSize = KitDensity.body), cursorBrush = SolidColor(p.accent),
                modifier = Modifier.width(112.dp).padding(end = 8.dp).border(KitDensity.rule, p.hairline, RoundedCornerShape(6.dp)).padding(6.dp).testTag(AnalyticsTags.CUSTOM_FROM))
            label(stringResource(R.string.analytics_to))
            BasicTextField(st.toText, { st.toText = it }, singleLine = true, textStyle = TextStyle(color = p.textPrimary, fontSize = KitDensity.body), cursorBrush = SolidColor(p.accent),
                modifier = Modifier.width(112.dp).padding(end = 8.dp).border(KitDensity.rule, p.hairline, RoundedCornerShape(6.dp)).padding(6.dp).testTag(AnalyticsTags.CUSTOM_TO))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitDensity.small, vertical = 2.dp)) {
            pill(stringResource(R.string.analytics_compare), st.compare, AnalyticsTags.COMPARE) { st.compare = !st.compare }
            pill(stringResource(R.string.analytics_refresh), false, AnalyticsTags.REFRESH) { st.refresh++ }
            if (st.view == "realtime") pill(stringResource(R.string.analytics_auto_refresh, console.autoRefreshSec), st.autoRefresh, AnalyticsTags.AUTO_REFRESH) { st.autoRefresh = !st.autoRefresh }
        }
        // ── the views: the fleet's shared pill strip
        Box(Modifier.testTag(AnalyticsTags.VIEWS)) {
            NavBarTopSecondRow(pages = console.views.map { NavPage(it.id, it.label, it.icon) }, selectedId = st.view, onSelect = { st.view = it.id }, underTopChrome = false)
        }
        val view = console.view(st.view) ?: console.views.firstOrNull() ?: return@Column
        if (loaded.isEmpty()) {
            OpsPanel(view.label, error = if (st.loading || window == null) null else stringResource(R.string.analytics_no_answer), onRetry = retry,
                retryLabel = stringResource(R.string.analytics_retry), tag = AnalyticsTags.panel("empty")) {
                Text(stringResource(R.string.analytics_loading), color = p.textSecondary, fontSize = KitDensity.body)
            }
            return@Column
        }
        view.sections.forEach { sec -> AnalyticsSection(sec, decl, console, st, loaded, retry, drill) }
        Spacer(Modifier.height(24.dp))
    }
}

/** A KPI tool's full table (every declared field): metric, value, previous, change. */
@Composable
private fun KpiFieldsTable(k: Analytics.Kpi, rows: List<Analytics.KpiRow>, compare: Boolean) {
    val p = LocalKitPalette.current
    @Composable
    fun line(cells: List<String>, head: Boolean) = Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        cells.forEachIndexed { i, c ->
            Text(c, color = if (head) p.textSecondary else if (i == 0) p.textPrimary else p.textSecondary, fontSize = if (head) KitDensity.caption else KitDensity.body,
                fontWeight = if (head || i == 1) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(if (i == 0) 2f else 1f))
        }
    }
    line(listOf(stringResource(R.string.analytics_metric), stringResource(R.string.analytics_value), stringResource(R.string.analytics_previous), stringResource(R.string.analytics_change)), true)
    rows.forEachIndexed { i, kr ->
        Box(Modifier.testTag("analytics_field_${k.tool}${k.method}_${k.fields.getOrNull(i)?.key ?: kr.label}")) {
            line(listOf(kr.label, Analytics.format(kr.value, kr.kind), if (compare) Analytics.format(kr.previous, kr.kind) else "-",
                kr.deltaPct?.takeIf { compare }?.let { "%+.1f%%".format(it) } ?: "-"), false)
        }
    }
}

/** One section of a view: a panel id of [AnalyticsConsole.PANELS] or a declared breakdown id. */
@Composable
private fun AnalyticsSection(
    sec: String, decl: Analytics.Decl, console: AnalyticsConsole.Decl, st: AnalyticsConsoleState, loaded: List<Pair<String, AnalyticsReport>>, retry: () -> Unit,
    drill: (String, String, (AnalyticsDrillResult) -> Unit) -> Unit,
) {
    val p = LocalKitPalette.current
    val colors = opsSeriesColors(p)
    val retryLabel = stringResource(R.string.analytics_retry)
    val labelOf = { id: String -> decl.source(id)?.label ?: id }
    val merged = loaded.size > 1
    fun allWhy(sel: (AnalyticsReport) -> String?): String? = loaded.mapNotNull { (id, r) -> sel(r)?.let { "${labelOf(id)}: $it" } }.takeIf { it.size == loaded.size }?.joinToString("; ")
    val daily = AnalyticsConsole.mergeDaily(console, loaded.mapNotNull { it.second.daily.first })
    val dailyPrev = AnalyticsConsole.mergeDaily(console, loaded.map { it.second.dailyPrev }.filter { it.isNotEmpty() })
    val kindOf = { id: String -> console.kpis.firstOrNull { it.id == id }?.kind.orEmpty() }
    when (sec) {
        "kpis" -> {
            val kv = AnalyticsConsole.mergeKpis(console, loaded.map { (id, r) -> AnalyticsConsole.kpis(console, id, r) })
            val vs = console.kpis.associate { k -> k.id to (kv[k.id]?.prev?.takeIf { st.compare }?.let { Analytics.format(it, k.kind) }) }
            val vsWord = stringResource(R.string.analytics_vs)
            OpsPanel(stringResource(R.string.analytics_kpis), error = allWhy { r -> r.kpis.firstOrNull()?.second?.second }, onRetry = retry, retryLabel = retryLabel,
                subtitle = if (merged) stringResource(R.string.analytics_merged_note, loaded.joinToString(" + ") { labelOf(it.first) }) else null, tag = AnalyticsTags.panel("kpis")) {
                console.kpis.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KitDensity.small)) {
                        pair.forEach { k ->
                            val v = kv[k.id] ?: AnalyticsConsole.Val(null, null)
                            OpsKpiCard(k.label, Analytics.format(v.now, k.kind), if (st.compare) v.deltaPct else null, daily.map { it.values[k.id] },
                                Modifier.weight(1f).padding(bottom = KitDensity.small), lowerIsBetter = k.lowerIsBetter,
                                previous = vs[k.id]?.let { "$vsWord $it" }, tag = AnalyticsTags.headline(k.id))
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        "series" -> {
            val prevWord = stringResource(R.string.analytics_prev_series)
            OpsPanel(stringResource(R.string.analytics_series), error = if (daily.isEmpty()) allWhy { it.daily.second } ?: stringResource(R.string.analytics_none) else null,
                onRetry = retry, retryLabel = retryLabel, tag = AnalyticsTags.SERIES) {
                val shown = console.kpis.filter { it.id == "pageviews" || it.id == "visitors" }
                val lines = shown.mapIndexed { i, k -> OpsSeries(k.label, daily.map { d -> d.values[k.id] }, colors[i], fill = i == 0) } +
                    (if (st.compare && dailyPrev.isNotEmpty()) shown.mapIndexed { i, k -> OpsSeries("${k.label} $prevWord", dailyPrev.map { d -> d.values[k.id] }, colors[i].copy(alpha = 0.6f), dashed = true) } else emptyList())
                OpsLineChart(daily.map { it.bucket }, lines)
            }
        }
        "series_table" -> OpsPanel(stringResource(R.string.analytics_series_table), error = if (daily.isEmpty()) allWhy { it.daily.second } ?: stringResource(R.string.analytics_none) else null,
            onRetry = retry, retryLabel = retryLabel, tag = AnalyticsTags.SERIES_TABLE) {
            val total = daily.sumOf { it.values["pageviews"] ?: 0.0 }
            OpsDataTable(daily.map { d -> OpsRow(d.bucket, d.bucket, console.kpis.associate { it.id to d.values[it.id] }, if (total > 0) (d.values["pageviews"] ?: 0.0) / total * 100 else 0.0) },
                console.kpis.map { OpsColumn(it.id, it.label) }, nameLabel = stringResource(R.string.analytics_bucket), searchHint = stringResource(R.string.analytics_search),
                format = { id, v -> Analytics.format(v, kindOf(id)) }, initialSort = "name", tag = "analytics_series_rows")
            // the #2047 Umami bucket table (page views, sessions) stays, raw, for every source that answers one
            loaded.forEach { (id, r) -> r.series.first?.takeIf { it.isNotEmpty() }?.let { s ->
                Text("${labelOf(id)} · ${stringResource(R.string.analytics_pageviews)} / ${stringResource(R.string.analytics_sessions)}", color = p.textSecondary, fontSize = KitDensity.caption,
                    modifier = Modifier.padding(top = 6.dp))
                val t = s.sumOf { it.second }.toDouble()
                OpsDataTable(s.map { (b, pv, ss) -> OpsRow(b, b, mapOf("pv" to pv.toDouble(), "ss" to ss.toDouble()), if (t > 0) pv / t * 100 else 0.0) },
                    listOf(OpsColumn("pv", stringResource(R.string.analytics_pageviews)), OpsColumn("ss", stringResource(R.string.analytics_sessions))),
                    nameLabel = stringResource(R.string.analytics_bucket), initialSort = "name", tag = "analytics_series_raw_$id")
            } }
        }
        "source_split" -> OpsPanel(stringResource(R.string.analytics_source_split), tag = AnalyticsTags.SOURCE_SPLIT, subtitle = loaded.joinToString(" · ") { labelOf(it.first) }) {
            val per = loaded.map { (id, r) -> id to AnalyticsConsole.kpis(console, id, r) }
            OpsDonut(per.mapIndexed { i, (id, m) -> OpsSlice(labelOf(id), m["pageviews"]?.now ?: 0.0, colors[i % colors.size]) },
                Analytics.format(per.sumOf { it.second["pageviews"]?.now ?: 0.0 }, ""), console.kpis.firstOrNull { it.id == "pageviews" }?.label.orEmpty(), tag = "analytics_source_donut")
            OpsDataTable(per.map { (id, m) -> OpsRow(id, labelOf(id), m.mapValues { it.value.now }, 0.0) }, console.kpis.map { OpsColumn(it.id, it.label) },
                nameLabel = stringResource(R.string.analytics_source), format = { id, v -> Analytics.format(v, kindOf(id)) }, tag = "analytics_source_rows")
        }
        "summary" -> loaded.forEach { (id, r) ->
            r.kpis.forEach { (k, a) ->
                OpsPanel(k.title + if (merged) " · ${labelOf(id)}" else "", error = a.second, onRetry = retry, retryLabel = retryLabel,
                    tag = AnalyticsTags.kpi(k.tool) + (if (k.method.isNotBlank()) ":${k.method}" else "") + (if (merged) ":$id" else "")) {
                    KpiFieldsTable(k, a.first.orEmpty(), st.compare)
                }
            }
        }
        "realtime" -> {
            val rts = loaded.mapNotNull { (id, r) -> r.rt?.let { id to it } }
            val activeWord = stringResource(R.string.analytics_active_now)
            OpsPanel(stringResource(R.string.analytics_realtime, decl.realtimeMinutes),
                error = allWhy { r -> r.rt?.takeIf { it.active == null && it.minutes == null }?.why ?: if (r.rt == null) r.realtime.second else null },
                onRetry = retry, retryLabel = retryLabel, tag = AnalyticsTags.REALTIME) {
                val total = rts.mapNotNull { it.second.active }.takeIf { it.isNotEmpty() }?.sum()
                Text(total?.let { "%,d".format(it.toLong()) } ?: "–", color = p.textPrimary, fontSize = KitDensity.display, fontWeight = FontWeight.SemiBold)
                Text(activeWord, color = p.textSecondary, fontSize = KitDensity.caption)
                rts.forEach { (id, rt) ->
                    val parts = listOfNotNull(rt.active?.let { "${it.toLong()} $activeWord" }) + rt.counters.map { (k, v) -> "${v.toLong()} $k" }
                    Text("${labelOf(id)}: " + parts.joinToString(" · ") + (rt.why?.let { " ($it)" } ?: ""), color = p.textPrimary, fontSize = KitDensity.body, modifier = Modifier.padding(top = 4.dp))
                    rt.recent.forEach { Text(it, color = p.textSecondary, fontSize = KitDensity.caption) }
                }
                // the #2047 real-time line of each source, as it was read
                loaded.forEach { (id, r) -> r.realtime.first?.let { Text("${labelOf(id)} · $it", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(top = 2.dp)) } }
            }
            OpsPanel(stringResource(R.string.analytics_realtime_spark, decl.realtimeMinutes), tag = AnalyticsTags.REALTIME_SPARK) {
                val minutes = rts.mapNotNull { it.second.minutes }
                val spark = if (minutes.isNotEmpty()) List(decl.realtimeMinutes) { i -> minutes.sumOf { it.getOrElse(i) { 0.0 } } } else st.activeHistory.toList()
                if (spark.isEmpty()) Text(stringResource(R.string.analytics_spark_sampling), color = p.textSecondary, fontSize = KitDensity.caption)
                OpsSparkline(spark, height = 56.dp)
                Text(stringResource(R.string.analytics_spark_note, spark.size), color = p.textSecondary, fontSize = KitDensity.caption)
            }
        }
        "sites_table" -> loaded.forEach { (id, r) ->
            val fields = decl.source(id)?.kpis?.firstOrNull()?.fields.orEmpty()
            OpsPanel(stringResource(R.string.analytics_all_sites, r.overview.size) + if (merged) " · ${labelOf(id)}" else "", error = r.sitesWhy, onRetry = retry, retryLabel = retryLabel,
                tag = AnalyticsTags.OVERVIEW + if (merged) ":$id" else "") {
                val total = r.overview.sumOf { it.second.first?.firstOrNull()?.value ?: 0.0 }
                OpsDataTable(r.overview.map { (s, a) ->
                    OpsRow(s.id, s.name, fields.mapIndexed { i, f -> f.key to a.first?.getOrNull(i)?.value }.toMap(),
                        if (total > 0) (a.first?.firstOrNull()?.value ?: 0.0) / total * 100 else 0.0, note = a.second.orEmpty())
                }, fields.map { OpsColumn(it.key, it.label) }, nameLabel = stringResource(R.string.analytics_site), searchHint = stringResource(R.string.analytics_search),
                    format = { c, v -> Analytics.format(v, fields.firstOrNull { it.key == c }?.kind.orEmpty()) }, tag = "analytics_sites_$id")
            }
        }
        "not_served" -> loaded.forEach { (id, r) ->
            val src = decl.source(id) ?: return@forEach
            src.notServed.forEach { n ->
                OpsPanel(n.label, tag = AnalyticsTags.notServed(n.id)) { Text(stringResource(R.string.analytics_not_served, n.why), color = p.textSecondary, fontSize = KitDensity.body) }
            }
            if (src.rowsNote.isNotBlank() && r.rowsCount != null) Text(stringResource(R.string.analytics_rows_note, r.rowsCount, src.rowsNote), color = p.textSecondary, fontSize = KitDensity.caption,
                modifier = Modifier.padding(horizontal = KitDensity.medium, vertical = 4.dp))
        }
        else -> AnalyticsBreakdown(sec, decl, loaded, retry, drill)
    }
}

/** A declared breakdown: a donut or bars over the top rows, then the full sortable, searchable table with share bars and drill-down. */
@Composable
private fun AnalyticsBreakdown(id: String, decl: Analytics.Decl, loaded: List<Pair<String, AnalyticsReport>>, retry: () -> Unit,
                               drill: (String, String, (AnalyticsDrillResult) -> Unit) -> Unit) {
    val p = LocalKitPalette.current
    val colors = opsSeriesColors(p)
    val labelOf = { s: String -> decl.source(s)?.label ?: s }
    val having = loaded.filter { (s, _) -> decl.source(s)?.breakdowns?.any { it.id == id } == true }
    if (having.isEmpty()) return
    val title = having.firstNotNullOf { (s, _) -> decl.source(s)?.breakdowns?.firstOrNull { it.id == id }?.label }
    val answers = having.map { (s, r) -> s to (r.breakdowns[id] ?: (null to "not read")) }
    val ok = answers.filter { it.second.first != null }
    val items = AnalyticsConsole.mergeItems(id, ok.mapNotNull { it.second.first })
    val errors = answers.filter { it.second.first == null }.map { "${labelOf(it.first)}: ${it.second.second}" }
    val onlyNote = if (having.size < loaded.size) stringResource(R.string.analytics_only, having.joinToString(" + ") { labelOf(it.first) }) else null
    val fallbacks = ok.mapNotNull { (s, a) -> a.second?.let { "${labelOf(s)}: $it" } }.map { stringResource(R.string.analytics_fallback, it) }
    val notes = listOfNotNull(onlyNote, if (ok.isNotEmpty() && errors.isNotEmpty()) errors.joinToString("; ") else null) + fallbacks
    val country = id == "countries"
    val name = { n: String -> if (country) AnalyticsConsole.countryName(n) else n }
    val lead = { n: String -> if (country) AnalyticsConsole.flag(n) else if (id == "cities") AnalyticsConsole.flag(n.substringAfterLast(", ")) else "" }
    val otherWord = stringResource(R.string.analytics_other)
    OpsPanel("$title (${items.size})", subtitle = notes.joinToString("\n").ifBlank { null }, error = if (ok.isEmpty()) errors.joinToString("; ") else null,
        onRetry = retry, retryLabel = stringResource(R.string.analytics_retry), tag = AnalyticsTags.breakdown(id)) {
        if (items.isEmpty()) Text(stringResource(R.string.analytics_none), color = p.textSecondary, fontSize = KitDensity.body)
        else if (id in AnalyticsConsole.DONUTS) {
            val top = items.take(7); val rest = items.drop(7).sumOf { it.count }
            OpsDonut(top.mapIndexed { i, it -> OpsSlice(name(it.name), it.count.toDouble(), colors[i % colors.size]) } +
                (if (rest > 0) listOf(OpsSlice(otherWord, rest.toDouble(), p.hairline)) else emptyList()),
                "%,d".format(items.sumOf { it.count }), title, tag = "analytics_donut_$id")
        } else OpsBarList(items.take(8).map { OpsBar(name(it.name), "%,d".format(it.count), it.share, lead(it.name)) }, tag = "analytics_bars_$id")
        @Composable
        fun table(drillRow: (@Composable (OpsRow) -> Unit)?) = OpsDataTable(
            items.map { OpsRow(it.name, name(it.name), mapOf("count" to it.count.toDouble(), "share" to it.share), it.share, lead(it.name)) },
            listOf(OpsColumn("count", stringResource(R.string.analytics_count)), OpsColumn("share", stringResource(R.string.analytics_share))),
            modifier = Modifier.padding(top = 6.dp), nameLabel = title, searchHint = stringResource(R.string.analytics_search), emptyText = stringResource(R.string.analytics_none),
            format = { c, v -> if (v == null) "–" else if (c == "share") "%.1f%%".format(v) else "%,d".format(v.toLong()) },
            drill = drillRow, tag = "analytics_table_$id",
        )
        if (items.isNotEmpty()) {
            if (AnalyticsFragment.drillable(id)) table { row -> AnalyticsDrill(id, row.key, decl, drill) } else table(null)
        }
    }
}

/** A drilled row: its referrers, countries and devices per source (merged when both answer), read on first open. */
@Composable
private fun AnalyticsDrill(breakdown: String, row: String, decl: Analytics.Decl, drill: (String, String, (AnalyticsDrillResult) -> Unit) -> Unit) {
    val p = LocalKitPalette.current
    var got by remember(breakdown, row) { mutableStateOf<AnalyticsDrillResult?>(null) }
    LaunchedEffect(breakdown, row) { drill(breakdown, row) { got = it } }
    val g = got
    if (g == null) { Text(stringResource(R.string.analytics_loading), color = p.textSecondary, fontSize = KitDensity.caption); return }
    AnalyticsFragment.DRILLS.forEach { (dim, _, _) ->
        val label = decl.sources.firstNotNullOfOrNull { s -> s.breakdowns.firstOrNull { it.id == dim }?.label } ?: dim
        val parts = g.mapNotNull { (_, m) -> m[dim]?.first }
        val why = g.mapNotNull { (s, m) -> m[dim]?.second?.let { "${decl.source(s)?.label ?: s}: $it" } }
        Text(label, color = p.textPrimary, fontSize = KitDensity.caption, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp).testTag("analytics_drill_$dim"))
        val items = AnalyticsConsole.mergeItems(dim, parts).take(5)
        if (items.isEmpty()) Text(why.joinToString("; ").ifBlank { stringResource(R.string.analytics_none) }, color = p.textSecondary, fontSize = KitDensity.caption)
        else OpsBarList(items.map { OpsBar(if (dim == "countries") AnalyticsConsole.countryName(it.name) else it.name, "%,d".format(it.count), it.share,
            if (dim == "countries") AnalyticsConsole.flag(it.name) else "") }, tag = "analytics_drill_bars_$dim")
    }
}
