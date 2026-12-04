package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Test tags of Obsv > Analytics. */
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
}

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
)

/** Obsv > Analytics > Matomo | Umami: one declared source (data/ops_maps.json analytics.sources[id]). */
class AnalyticsFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val sourceId = remember { arguments?.getString(ARG_SOURCE).orEmpty() }
        val decl = remember { Analytics.parse(Declarations.opsMaps) }
        val src = remember(sourceId) { decl.source(sourceId) }
        val ctx = LocalContext.current
        val p = LocalKitPalette.current
        if (src == null) {
            Text(stringResource(R.string.analytics_undeclared, sourceId), color = p.textSecondary, modifier = Modifier.padding(16.dp)); return
        }
        val endpoints = remember { Analytics.endpoints(decl, Declarations.routes) }
        var range by rememberSaveable { mutableStateOf("last7") }
        var period by rememberSaveable { mutableStateOf("range") }
        var compare by rememberSaveable { mutableStateOf(true) }
        var site by rememberSaveable { mutableStateOf("") }
        var fromText by rememberSaveable { mutableStateOf(LocalDate.now().minusDays(13).toString()) }
        var toText by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
        var refresh by remember { mutableIntStateOf(0) }
        var report by remember { mutableStateOf<AnalyticsReport?>(null) }
        var loading by remember { mutableStateOf(false) }
        val window = Analytics.window(range, LocalDate.now(), runCatching { LocalDate.parse(fromText.trim()) }.getOrNull(), runCatching { LocalDate.parse(toText.trim()) }.getOrNull())
            ?.let { Analytics.periodWindow(period, it) }
        LaunchedEffect(range, period, compare, site, refresh, window) {
            if (window == null) return@LaunchedEffect
            loading = true
            val bearer = runCatching { com.diegonmarcos.superapp.ops.dagu.DaguPrefs(ctx).bearerToken }.getOrDefault("")
            report = withContext(Dispatchers.IO) { load(src, decl, endpoints, bearer, site, window, compare) }
            if (site.isBlank()) report?.site?.takeIf { it.isNotBlank() }?.let { site = it }
            loading = false
        }
        AnalyticsBody(src, decl, endpoints, report, range, compare, window, loading, fromText, toText,
            onRange = { range = it }, onCompare = { compare = !compare }, onRefresh = { refresh++ }, onSite = { site = it }, onFrom = { fromText = it }, onTo = { toText = it },
            period = period, onPeriod = { period = it })
    }

    companion object {
        private const val ARG_SOURCE = "analytics_source"
        fun newInstance(source: String) = AnalyticsFragment().apply { arguments = Bundle().apply { putString(ARG_SOURCE, source) } }

        /** One load of [src] for [siteWanted] (blank = the first declared site) over [w]. Blocking: call on IO. */
        fun load(src: Analytics.Source, decl: Analytics.Decl, endpoints: List<Analytics.Endpoint>, bearer: String, siteWanted: String, w: Analytics.Window, compare: Boolean): AnalyticsReport {
            val mcp = AnalyticsMcp(endpoints, bearer)
            val zone = ZoneId.systemDefault()
            fun ok(a: Analytics.Answer): Pair<JsonElement?, String?> = when (a) { is Analytics.Answer.Ok -> a.json to null; is Analytics.Answer.Fail -> null to a.why }
            var via = ""
            fun call(tool: String, args: JsonObject): Pair<JsonElement?, String?> = mcp.call(tool, args).also { if (it is Analytics.Answer.Ok) via = it.via }.let(::ok)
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
            val today = LocalDate.now()
            var realtime: Pair<String?, String?> = null to "not read"
            var series: Pair<List<Triple<String, Long, Long>>?, String?> = null to "not read"
            if (site.isBlank()) {
                src.breakdowns.forEach { breakdowns[it.id] = null to noSite }
                realtime = null to noSite; series = null to noSite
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
                val (todayRows, whyToday) = call(src.rowsTool, args(src.rowsTool, Analytics.Window(today, today)))
                val counted = if (src.countersTool.isBlank()) null else call(src.countersTool, kotlinx.serialization.json.buildJsonObject {
                    put("idSite", kotlinx.serialization.json.JsonPrimitive(site)); put("lastMinutes", kotlinx.serialization.json.JsonPrimitive(decl.realtimeMinutes))
                })
                val countersLine = counted?.let { (j, why) -> if (j == null) "Live.getCounters not read: $why" else Analytics.counters(j)?.let { "Live.getCounters: $it" } ?: "Live.getCounters answered no counter: $j" }
                realtime = if (todayRows == null) { if (counted?.first != null) countersLine to null else null to whyToday } else {
                    val now = Analytics.realtime(Analytics.visits(todayRows), System.currentTimeMillis() / 1000, decl.realtimeMinutes)
                    listOfNotNull(countersLine).joinToString("") { "$it; " } +
                    "${now.size} visits active, ${now.sumOf { v -> Analytics.valuesOf(v, "page").size }} page views; " +
                        now.take(10).joinToString("; ") { v -> listOf("country", "device", "browser").flatMap { Analytics.valuesOf(v, it) }.joinToString(" ") } to null
                }
            } else {
                src.breakdowns.forEach { b ->
                    breakdowns[b.id] = reported(b) ?: run {
                        val (j, why) = call(src.metricsTool, args(src.metricsTool, w, extra = mapOf("type" to b.of, "limit" to maxOf(decl.topN, src.reportLimit).toString())))
                        if (j == null) null to why else Analytics.umamiItems(j, maxOf(decl.topN, src.reportLimit)) to null
                    }
                }
                if (src.activeTool.isNotBlank()) {
                    val (a, why) = call(src.activeTool, kotlinx.serialization.json.buildJsonObject { put("website_id", kotlinx.serialization.json.JsonPrimitive(site)) })
                    realtime = if (a == null) null to why else (Analytics.active(a)?.let { "$it visitors active" } ?: "the answer carries no visitor count: $a") to null
                }
                if (src.seriesTool.isNotBlank()) {
                    val (s, why) = call(src.seriesTool, args(src.seriesTool, w))
                    series = if (s == null) null to why else Analytics.series(s) to null
                }
            }
            return AnalyticsReport(sites, sitesWhy, site, w, kpis, breakdowns, rowsCount, realtime, series, overview, via, mcp.tried.toList())
        }
    }
}

/** The Analytics page drawn from its state (the fragment holds the state and loads; the JVM suite renders this with a fixture report). */
@Composable
fun AnalyticsBody(
    src: Analytics.Source, decl: Analytics.Decl, endpoints: List<Analytics.Endpoint>, report: AnalyticsReport?, range: String, compare: Boolean,
    window: Analytics.Window?, loading: Boolean, fromText: String, toText: String,
    onRange: (String) -> Unit, onCompare: () -> Unit, onRefresh: () -> Unit, onSite: (String) -> Unit, onFrom: (String) -> Unit, onTo: (String) -> Unit,
    period: String = "range", onPeriod: (String) -> Unit = {},
) {
    val p = LocalKitPalette.current
    fun mono(size: Float, c: Color, w: FontWeight = FontWeight.Normal) = TextStyle(fontFamily = FontFamily.Monospace, fontSize = size.sp, color = c, fontWeight = w)
    @Composable
    fun chip(label: String, on: Boolean, tag: String, onClick: () -> Unit) = Text(label, style = mono(11f, if (on) p.tileInk else p.textPrimary),
        modifier = Modifier.padding(end = 4.dp).background(if (on) p.textPrimary else Color.Transparent, RoundedCornerShape(4.dp))
            .border(1.dp, p.hairline, RoundedCornerShape(4.dp)).clickable(onClick = onClick).padding(6.dp, 3.dp).testTag(tag))
    @Composable
    fun head(t: String) = Text(t, color = p.accent, fontSize = KitStoreRow.meta, modifier = Modifier.padding(start = KitStoreRow.padH, top = KitStoreRow.gap, bottom = KitStoreRow.tight))
    @Composable
    fun why(t: String) = Text(stringResource(R.string.analytics_not_read, t), style = mono(11f, p.textSecondary), modifier = Modifier.padding(horizontal = KitStoreRow.padH))
    @Composable
    fun cells(vararg c: Pair<String, Float>, bold: Boolean = false) = Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = 1.dp)) {
        c.forEach { (t, w) -> Text(t, style = mono(11f, p.textPrimary, if (bold) FontWeight.Bold else FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(w)) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(AnalyticsTags.PAGE)) {
        val r = report
        Text(
            if (endpoints.isEmpty()) stringResource(R.string.analytics_no_route, decl.routeContainer)
            else stringResource(R.string.analytics_route, src.label, endpoints.joinToString("  then  ") { "${it.via} ${it.url}" + if (it.bearer) " (bearer)" else "" }, r?.via?.ifBlank { "-" } ?: "-"),
            style = mono(11f, p.textSecondary), modifier = Modifier.padding(KitStoreRow.padH, 4.dp).testTag(AnalyticsTags.ROUTE),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = 2.dp)) {
            decl.ranges.forEach { rg -> chip(rg.label, range == rg.id, AnalyticsTags.range(rg.id)) { onRange(rg.id) } }
        }
        // #2047 the period: the range as one span, or the Matomo calendar period (day / week / month / year) that holds its last day
        if (decl.periods.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = 2.dp)) {
            Text(stringResource(R.string.analytics_period) + " ", style = mono(11f, p.textSecondary), modifier = Modifier.padding(top = 3.dp, end = 4.dp))
            decl.periods.forEach { pd -> chip(pd.label, period == pd.id, AnalyticsTags.period(pd.id)) { onPeriod(pd.id) } }
        }
        if (range == "custom") Row(Modifier.padding(horizontal = KitStoreRow.padH, vertical = 2.dp)) {
            listOf(stringResource(R.string.analytics_from) to fromText, stringResource(R.string.analytics_to) to toText).forEachIndexed { i, (lab, v) ->
                Text("$lab ", style = mono(11f, p.textSecondary), modifier = Modifier.padding(top = 6.dp))
                BasicTextField(v, { if (i == 0) onFrom(it) else onTo(it) }, singleLine = true, textStyle = mono(12f, p.textPrimary), cursorBrush = SolidColor(p.accent),
                    modifier = Modifier.width(110.dp).padding(end = 8.dp).border(1.dp, p.hairline, RoundedCornerShape(4.dp)).padding(6.dp))
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = 2.dp)) {
            chip(stringResource(R.string.analytics_compare), compare, AnalyticsTags.COMPARE) { onCompare() }
            chip(stringResource(R.string.analytics_refresh), false, AnalyticsTags.REFRESH) { onRefresh() }
        }
        Text(
            if (window == null) stringResource(R.string.analytics_bad_window) else stringResource(R.string.analytics_window, window.toString(), if (compare) window.previous().toString() else "-") +
                if (loading) "  " + stringResource(R.string.analytics_loading) else "",
            style = mono(11f, p.textSecondary), modifier = Modifier.padding(horizontal = KitStoreRow.padH),
        )
        if (r == null) return@Column
        if (r.sitesWhy != null) why(r.sitesWhy)
        if (r.sites.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = 2.dp)) {
            r.sites.forEach { s -> chip(s.name, r.site == s.id, AnalyticsTags.site(s.id)) { onSite(s.id) } }
        }
        if (r.tried.isNotEmpty() && r.via.isBlank()) r.tried.forEach { why(it) }
        // every site at a glance: the first summary tool's first fields
        Column(Modifier.testTag(AnalyticsTags.OVERVIEW)) {
            head(stringResource(R.string.analytics_all_sites, r.overview.size))
            val first = src.kpis.firstOrNull()?.fields.orEmpty().take(4)
            cells(*(listOf(stringResource(R.string.analytics_site) to 2f) + first.map { it.label to 1f }).toTypedArray(), bold = true)
            r.overview.forEach { (s, a) ->
                val rows = a.first
                if (rows == null) cells(s.name to 2f, (a.second ?: "") to 4f)
                else cells(*(listOf(s.name to 2f) + rows.take(4).map { Analytics.format(it.value, it.kind) to 1f }).toTypedArray())
            }
        }
        r.kpis.forEach { (k, a) ->
            Column(Modifier.testTag(AnalyticsTags.kpi(k.tool))) {
                head(k.title)
                val rows = a.first
                if (rows == null) why(a.second.orEmpty()) else {
                    cells(stringResource(R.string.analytics_metric) to 2f, stringResource(R.string.analytics_value) to 1f, stringResource(R.string.analytics_previous) to 1f, stringResource(R.string.analytics_change) to 1f, bold = true)
                    rows.forEach { kr ->
                        cells(kr.label to 2f, Analytics.format(kr.value, kr.kind) to 1f, (if (compare) Analytics.format(kr.previous, kr.kind) else "-") to 1f,
                            (kr.deltaPct?.takeIf { compare }?.let { "%+.1f%%".format(it) } ?: "-") to 1f)
                    }
                }
            }
        }
        Column(Modifier.testTag(AnalyticsTags.REALTIME)) {
            head(stringResource(R.string.analytics_realtime, decl.realtimeMinutes))
            r.realtime.first?.let { cells(it to 1f) } ?: why(r.realtime.second.orEmpty())
        }
        if (src.seriesTool.isNotBlank()) Column(Modifier.testTag(AnalyticsTags.SERIES)) {
            head(stringResource(R.string.analytics_series))
            val s = r.series.first
            if (s == null) why(r.series.second.orEmpty()) else {
                cells(stringResource(R.string.analytics_bucket) to 2f, stringResource(R.string.analytics_pageviews) to 1f, stringResource(R.string.analytics_sessions) to 1f, bold = true)
                s.forEach { (b, pv, ss) -> cells(b to 2f, "%,d".format(pv) to 1f, "%,d".format(ss) to 1f) }
            }
        }
        if (src.rowsNote.isNotBlank() && r.rowsCount != null) Text(stringResource(R.string.analytics_rows_note, r.rowsCount, src.rowsNote), style = mono(11f, p.textSecondary), modifier = Modifier.padding(KitStoreRow.padH, 6.dp))
        src.breakdowns.forEach { b ->
            val a = r.breakdowns[b.id]
            Column(Modifier.testTag(AnalyticsTags.breakdown(b.id))) {
                head("${b.label} (${a?.first?.size ?: 0})")
                val items = a?.first
                if (items == null) why(a?.second ?: "-") else {
                    a?.second?.let { Text(stringResource(R.string.analytics_fallback, it), style = mono(11f, p.textSecondary), modifier = Modifier.padding(horizontal = KitStoreRow.padH)) }
                    if (items.isEmpty()) cells(stringResource(R.string.analytics_none) to 1f) else {
                        items.forEach { cells(it.name to 4f, "%,d".format(it.count) to 1f, "%.1f%%".format(it.share) to 1f) }
                    }
                }
            }
        }
        src.notServed.forEach { n ->
            Column(Modifier.testTag(AnalyticsTags.notServed(n.id))) {
                head(n.label)
                Text(stringResource(R.string.analytics_not_served, n.why), style = mono(11f, p.textSecondary), modifier = Modifier.padding(horizontal = KitStoreRow.padH))
            }
        }
        Text("", modifier = Modifier.padding(bottom = 24.dp))
    }
}
