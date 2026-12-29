package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.Canvas
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.cloud.C3Fmt
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlin.math.cos
import kotlin.math.sin
import com.diegonmarcos.cloudc3.pages.HealthHeadroom as H

/** Test tags of the #2248 Health views (Infra: Overview, Host detail, Consumers, Profiler; Network: Topology, Paths, Layers, Profiler). */
object HeadroomTags {
    const val BANNER = "hr_banner"
    const val OPEN_PROFILER = "hr_open_profiler"
    const val SORT = "hr_sort_"
    const val PROBLEMS_ONLY = "hr_problems_only"
    const val TOPOLOGY = "hr_topology"
    const val MATRIX = "hr_matrix"
    const val EMPTY = "hr_empty"
    const val ALL_HOSTS = "hr_all_hosts"
    const val SILENCE = "hr_silence"
    const val SILENCED = "hr_silenced"
    const val TICKET = "hr_ticket"
    const val NET_BANNER = "hr_net_banner"
    const val TRACE = "hr_trace"
    const val LEGEND = "hr_legend"
    const val CRUMB = "hr_crumb"
    const val WG_HEADER = "hr_wg_header"
    const val EVIDENCE_HEADER = "hr_evidence_header"
    const val DEVICES = "hr_devices"
    const val READOUT = "hr_readout"
    fun range(h: Int) = "hr_range_$h"
    fun card(vm: String) = "hr_card_$vm"
    fun hostChip(vm: String) = "hr_host_$vm"
    fun chart(key: String) = "hr_chart_$key"
    fun tableToggle(key: String) = "hr_table_toggle_$key"
    fun consumer(vm: String, name: String) = "hr_consumer_${vm}_$name"
    fun suspect(name: String) = "hr_suspect_$name"
    fun layer(name: String) = "hr_layer_$name"
    fun family(f: String) = "hr_family_$f"
    fun hop(name: String) = "hr_hop_$name"
    fun target(host: String) = "hr_target_$host"
}

@Composable
private fun levelInk(l: H.Level): Color {
    val p = LocalKitPalette.current
    return when (l) { H.Level.CRIT -> p.bad; H.Level.SERIOUS -> lerp(p.warn, p.bad, 0.45f); H.Level.WARN -> p.warn; H.Level.OK -> p.ok; H.Level.HELD, H.Level.UNREAD -> p.textSecondary }
}

/** A state is always its icon and its word; the colour only repeats it. */
@Composable
internal fun HrChip(l: H.Level, text: String = l.word) {
    val c = levelInk(l)
    Text("${l.icon} $text", color = LocalKitPalette.current.tileInk, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.background(c, RoundedCornerShape(KitStoreRow.gap)).padding(horizontal = KitStoreRow.gap, vertical = 2.dp))
}

@Composable
internal fun HrPill(label: String, on: Boolean, tag: String, onClick: () -> Unit) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Text(label, color = if (on) p.tileInk else p.textPrimary, fontSize = KitStoreRow.caption, maxLines = 1,
        modifier = Modifier.padding(end = KitStoreRow.tight).background(if (on) p.accent else p.surface, shape).border(1.dp, p.hairline, shape)
            .clickable(onClick = onClick).padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight).testTag(tag))
}

@Composable
internal fun HrTitle(text: String, hint: String = "") {
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
        Text(text.uppercase(), color = p.textSecondary, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (hint.isNotBlank()) Text(hint, color = p.textSecondary, fontSize = KitStoreRow.caption)
    }
}

@Composable
internal fun HrNote(text: String, tag: String? = null, color: Color = LocalKitPalette.current.textSecondary) {
    Text(text, color = color, fontSize = KitStoreRow.caption, modifier = Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = 2.dp).then(if (tag == null) Modifier else Modifier.testTag(tag)))
}

@Composable
private fun Cell(text: String, width: Dp, color: Color = LocalKitPalette.current.textPrimary, bold: Boolean = false, onClick: (() -> Unit)? = null, tag: String? = null) {
    Text(text, color = color, fontSize = KitStoreRow.caption, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(width).then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)).then(if (tag == null) Modifier else Modifier.testTag(tag)).padding(end = KitStoreRow.tight, top = 3.dp, bottom = 3.dp))
}

/** The filter row: the time ranges, "All hosts" and "Problems only". */
@Composable
internal fun RangeRow(hours: Int, onHours: (Int) -> Unit, problemsOnly: Boolean = false, onProblems: ((Boolean) -> Unit)? = null, onAllHosts: (() -> Unit)? = null, extra: @Composable () -> Unit = {}) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
        H.RANGES.forEach { (h, label) -> HrPill(label, h == hours, HeadroomTags.range(h)) { onHours(h) } }
        if (onAllHosts != null) HrPill("All hosts", !problemsOnly, HeadroomTags.ALL_HOSTS, onAllHosts)
        if (onProblems != null) HrPill("Problems only", problemsOnly, HeadroomTags.PROBLEMS_ONLY) { onProblems(!problemsOnly) }
        extra()
    }
}

/** Where the view sits: Health, the area, the view. */
@Composable
internal fun Crumb(area: String, view: String) {
    HrNote("Health \u203A $area" + if (view.isBlank()) "" else " \u203A $view", HeadroomTags.CRUMB)
}

/** A banner that was silenced stays one line, so nothing is hidden without saying so. */
@Composable
private fun Silenced(until: Long, onUndo: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH), verticalAlignment = Alignment.CenterVertically) {
        Text("Alert silenced until ${HealthBoard.clock(until)}", color = LocalKitPalette.current.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.weight(1f).testTag(HeadroomTags.SILENCED))
        HrPill("Show", false, "hr_unsilence", onUndo)
    }
}

/**
 * A line with one axis: the samples, the declared limit dashed, the deploy waves shaded grey and the anomaly window red. A tap reads the nearest
 * sample under the finger; [axis] prints the top of the scale, the zero and the first and last time. Nothing is drawn for no samples.
 */
@Composable
internal fun LineChart(points: List<H.Point>, limit: Double?, waves: List<Pair<Long, Long>>, height: Dp, modifier: Modifier = Modifier, zeroBased: Boolean = true, anomaly: Pair<Long, Long>? = null, axis: Boolean = false) {
    val p = LocalKitPalette.current
    val line = p.accent; val grid = p.hairline; val shade = p.surfaceSelected; val dash = p.textSecondary; val red = p.bad.copy(alpha = 0.22f)
    var picked by remember(points) { mutableStateOf<H.Point?>(null) }
    val top = maxOf(points.maxOfOrNull { it.v } ?: 0.0, limit ?: 0.0).coerceAtLeast(0.001) * 1.1
    Column(modifier.fillMaxWidth()) {
        if (axis && points.isNotEmpty()) Row(Modifier.fillMaxWidth()) {
            Text(C3Fmt.fixed(top, 1), color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.weight(1f))
            if (waves.isNotEmpty()) Text("shaded: deploy wave", color = p.textSecondary, fontSize = KitStoreRow.caption)
        }
        Canvas(Modifier.fillMaxWidth().height(height).then(if (!axis) Modifier else Modifier.pointerInput(points) {
            detectTapGestures { at ->
                if (points.isNotEmpty()) {
                    val t = points.first().t + ((points.last().t - points.first().t) * (at.x / size.width)).toLong()
                    picked = points.minByOrNull { kotlin.math.abs(it.t - t) }
                }
            }
        })) {
            if (points.isEmpty()) return@Canvas
            val t0 = points.first().t
            val span = (points.last().t - t0).coerceAtLeast(1)
            val bottom = if (zeroBased) 0.0 else points.minOf { it.v } * 0.9
            fun x(t: Long) = (t - t0).toFloat() / span * size.width
            fun y(v: Double) = size.height - ((v - bottom) / (top - bottom).coerceAtLeast(0.001) * size.height).toFloat()
            fun band(a: Long, b: Long, c: Color) {
                val from = x(a).coerceIn(0f, size.width); val to = x(b).coerceIn(0f, size.width)
                if (b >= t0 && a <= t0 + span) drawRect(c, Offset(from, 0f), Size((to - from).coerceAtLeast(2f), size.height))
            }
            waves.forEach { (a, b) -> band(a, b, shade) }
            anomaly?.let { band(it.first, it.second, red) }
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1f)
            if (limit != null) drawLine(dash, Offset(0f, y(limit)), Offset(size.width, y(limit)), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            if (points.size == 1) drawCircle(line, 3f, Offset(size.width / 2, y(points[0].v)))
            else drawPath(Path().apply { points.forEachIndexed { i, s -> if (i == 0) moveTo(x(s.t), y(s.v)) else lineTo(x(s.t), y(s.v)) } }, line, style = Stroke(3f))
            picked?.let { drawCircle(line, 6f, Offset(x(it.t), y(it.v))) }
        }
        if (axis && points.isNotEmpty()) Row(Modifier.fillMaxWidth()) {
            Text("0 \u00B7 ${HealthBoard.clock(points.first().t)}", color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.weight(1f))
            Text(HealthBoard.clock(points.last().t), color = p.textSecondary, fontSize = KitStoreRow.caption)
        }
        picked?.let { Text("${HealthBoard.clock(it.t)}  ${C3Fmt.fixed(it.v, 2)}", color = p.textPrimary, fontSize = KitStoreRow.caption, modifier = Modifier.testTag(HeadroomTags.READOUT)) }
    }
}

@Composable
private fun MeterBar(m: H.Meter, modifier: Modifier) {
    val p = LocalKitPalette.current
    val ink = levelInk(m.level)
    Column(modifier.padding(end = KitStoreRow.gap)) {
        Text("${m.label} ${m.level.icon}", color = p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1)
        Text(m.text, color = p.textPrimary, fontSize = KitStoreRow.caption, maxLines = 2)
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            drawRect(p.hairline, Offset(0f, 2f), Size(size.width, size.height - 4f))
            drawRect(ink, Offset(0f, 2f), Size(size.width * m.fraction, size.height - 4f))
            m.tickFraction?.let { drawLine(p.textPrimary, Offset(size.width * it, 0f), Offset(size.width * it, size.height), 3f) }
        }
    }
}

/**
 * The incident banner: how many hosts are past a floor or limit, how many are near one, and what. The profiler runs on this same read, so it
 * has already run when the banner shows. [onTicket] copies the evidence (no API creates tickets).
 */
@Composable
fun InfraBanner(
    hosts: List<H.Host>, limits: H.Limits, silencedUntil: Long = 0L, now: Long = 0L, onSilence: ((Long) -> Unit)? = null, onTicket: ((String) -> Unit)? = null, onProfiler: () -> Unit,
) {
    val p = LocalKitPalette.current
    val crossed = hosts.flatMap { H.crossings(it, limits) }
    val down = hosts.filter { it.reachable == false }
    if (crossed.isEmpty() && down.isEmpty()) return
    if (silencedUntil > now && onSilence != null) { Silenced(silencedUntil) { onSilence(0L) }; return }
    val near = H.warnings(hosts, limits).size
    val critical = down.size + hosts.count { it.reachable != false && H.crossings(it, limits).isNotEmpty() }
    val lines = down.map { "${it.alias}: unreachable ${it.error}" } + hosts.filter { it.reachable != false && H.crossings(it, limits).isNotEmpty() }.map { "${it.alias}: ${H.incident(it, limits)}" }
    Column(Modifier.fillMaxWidth().padding(KitStoreRow.padH).background(p.bad.copy(alpha = 0.12f), RoundedCornerShape(KitStoreRow.gap)).border(1.dp, p.bad, RoundedCornerShape(KitStoreRow.gap))
        .padding(KitStoreRow.padH).testTag(HeadroomTags.BANNER)) {
        Text("${H.Level.CRIT.icon} $critical critical \u00B7 $near warnings", color = p.bad, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold)
        Text("${down.size} unreachable \u00B7 ${crossed.size} beyond a floor or limit", color = p.textSecondary, fontSize = KitStoreRow.caption)
        lines.forEach { Text(it, color = p.textPrimary, fontSize = KitStoreRow.caption) }
        if (crossed.isNotEmpty()) Text("The profiler ran automatically on this read.", color = p.textSecondary, fontSize = KitStoreRow.caption)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = KitStoreRow.tight)) {
            if (crossed.isNotEmpty()) HrPill("Open profiler \u203A", true, HeadroomTags.OPEN_PROFILER, onProfiler)
            if (onSilence != null) HrPill("Silence 1 h", false, HeadroomTags.SILENCE) { onSilence(now + 3_600_000L) }
            if (onTicket != null) HrPill("Open ticket (copies evidence)", false, HeadroomTags.TICKET) { onTicket(lines.joinToString("\n")) }
        }
    }
}

/** The network banner: the lost or failing paths, with the trace one tap away. */
@Composable
fun NetBanner(broken: List<String>, silencedUntil: Long = 0L, now: Long = 0L, onSilence: ((Long) -> Unit)? = null, onTrace: () -> Unit) {
    val p = LocalKitPalette.current
    if (broken.isEmpty()) return
    if (silencedUntil > now && onSilence != null) { Silenced(silencedUntil) { onSilence(0L) }; return }
    Column(Modifier.fillMaxWidth().padding(KitStoreRow.padH).background(p.warn.copy(alpha = 0.12f), RoundedCornerShape(KitStoreRow.gap)).border(1.dp, p.warn, RoundedCornerShape(KitStoreRow.gap))
        .padding(KitStoreRow.padH).testTag(HeadroomTags.NET_BANNER)) {
        Text("${H.Level.WARN.icon} ${broken.size} ${if (broken.size == 1) "path" else "paths"} degraded", color = p.warn, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold)
        broken.take(6).forEach { Text(it, color = p.textPrimary, fontSize = KitStoreRow.caption) }
        if (broken.size > 6) Text("and ${broken.size - 6} more (see Paths)", color = p.textSecondary, fontSize = KitStoreRow.caption)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = KitStoreRow.tight)) {
            HrPill("Trace the path \u203A", true, HeadroomTags.TRACE, onTrace)
            if (onSilence != null) HrPill("Silence 1 h", false, HeadroomTags.SILENCE + "_net") { onSilence(now + 3_600_000L) }
        }
    }
}

/** One host's headroom card: the state pill, the four bars with their ticks and the sparkline of its worst metric over the chosen range. */
@Composable
fun HostCard(h: H.Host, limits: H.Limits, arch: String = "", selected: Boolean = false, onOpen: () -> Unit) {
    val p = LocalKitPalette.current
    val meters = H.meters(h, limits)
    val worst = H.worstSeries(h, limits)
    Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).background(p.surface, RoundedCornerShape(KitStoreRow.gap))
        .border(1.dp, if (selected) p.accent else p.hairline, RoundedCornerShape(KitStoreRow.gap)).clickable(onClick = onOpen).padding(KitStoreRow.gap).testTag(HeadroomTags.card(h.vm))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(h.alias, color = p.textPrimary, fontSize = KitStoreRow.title, fontWeight = FontWeight.SemiBold)
                Text(hostSpec(h, arch), color = p.textSecondary, fontSize = KitStoreRow.caption)
            }
            HrChip(H.status(h, limits))
        }
        Row(Modifier.fillMaxWidth().padding(top = KitStoreRow.tight)) { meters.forEach { MeterBar(it, Modifier.weight(1f)) } }
        val series = h.series[worst].orEmpty()
        Text(H.CHARTS.first { it.first == worst }.second + if (series.isEmpty()) ": no data" else "", color = p.textSecondary, fontSize = KitStoreRow.caption)
        LineChart(H.chartSeries(worst, h), H.chartLimit(worst, h, limits), emptyList(), 28.dp)
    }
}

private fun hostSpec(h: H.Host, arch: String = ""): String = listOfNotNull(arch.ifBlank { null }, h.cores?.let { "${C3Fmt.fixed(it, 0)} vCPU" }, h.memTotalGb?.let { "${C3Fmt.fixed(it, 0)} GB" },
    h.diskTotalGb?.let { "${C3Fmt.fixed(it, 0)} GB disk" }).joinToString(" \u00B7 ").ifBlank { "no data" }

@Composable
private fun HostChips(hosts: List<H.Host>, selected: String?, onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
        hosts.forEach { h -> HrPill(h.alias, h.vm == selected, HeadroomTags.hostChip(h.vm)) { onSelect(h.vm) } }
    }
}

/** Host detail: small multiples, one axis each, deploy waves shaded, the declared limit dashed, a table under every chart. */
@Composable
fun HostDetailScreen(hosts: List<H.Host>?, selected: String?, events: List<H.Event>, limits: H.Limits, onSelect: (String) -> Unit, header: @Composable () -> Unit) {
    val p = LocalKitPalette.current
    val host = hosts?.firstOrNull { it.vm == selected } ?: hosts?.firstOrNull { H.crossings(it, limits).isNotEmpty() } ?: hosts?.firstOrNull()
    val waves = remember(events) { H.waves(events) }
    var table by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize().testTag(HealthPageTags.LIST)) {
        item { header() }
        if (host == null) { item { HrNote("Host figures are not read.", HeadroomTags.EMPTY) }; return@LazyColumn }
        item { HostChips(hosts.orEmpty(), host.vm, onSelect) }
        item { HrTitle(host.alias, hostSpec(host)) }
        item { HrNote("One axis per chart. Shaded bands are deploy waves; the dashed line is the declared floor or limit. Tap a chart to read a point.") }
        H.CHARTS.forEach { (key, title) ->
            item {
                val series = H.chartSeries(key, host)
                val limit = H.chartLimit(key, host, limits)
                Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).background(p.surface, RoundedCornerShape(KitStoreRow.gap))
                    .border(1.dp, p.hairline, RoundedCornerShape(KitStoreRow.gap)).padding(KitStoreRow.gap).testTag(HeadroomTags.chart(key))) {
                    Row {
                        Text(title, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(H.chartNow(key, host), color = p.textSecondary, fontSize = KitStoreRow.body)
                    }
                    if (series.isEmpty()) HrNote("No data for this range.")
                    else LineChart(series, limit, waves, 70.dp, axis = true)
                    limit?.let { Text("${if (key == "disk_free_gb") "floor" else "limit"} ${C3Fmt.fixed(it, 1)}", color = p.textSecondary, fontSize = KitStoreRow.caption) }
                    if (series.isNotEmpty()) Text(if (table == key) "Hide table" else "Table (${series.size})", color = p.accent, fontSize = KitStoreRow.caption,
                        modifier = Modifier.clickable { table = if (table == key) null else key }.testTag(HeadroomTags.tableToggle(key)))
                    if (table == key) series.asReversed().forEach { s ->
                        Row { Cell(HealthBoard.clock(s.t), 60.dp, p.textSecondary); Cell(C3Fmt.fixed(s.v, 2), 80.dp) }
                    }
                }
            }
        }
    }
}

/** Consumers: the sortable per-container table of a host, and what fills its disk. */
@Composable
fun ConsumersScreen(hosts: List<H.Host>?, rows: List<H.Consumer>?, selected: String?, onSelect: (String) -> Unit, limits: H.Limits, header: @Composable () -> Unit) {
    val p = LocalKitPalette.current
    val host = hosts?.firstOrNull { it.vm == selected } ?: hosts?.firstOrNull { H.crossings(it, limits).isNotEmpty() } ?: hosts?.firstOrNull()
    var sort by remember { mutableStateOf(H.Sort.CPU) }
    val mine = remember(rows, host?.vm, sort) { H.sorted(rows.orEmpty().filter { host == null || it.vm == host.vm || it.alias == host.alias }, sort) }
    val scroll = rememberScrollState()
    LazyColumn(Modifier.fillMaxSize().testTag(HealthPageTags.LIST)) {
        item { header() }
        item { HostChips(hosts.orEmpty(), host?.vm, onSelect) }
        if (rows == null) { item { HrNote("Container figures are not read.", HeadroomTags.EMPTY) }; return@LazyColumn }
        item { HrTitle("Top consumers" + host?.let { " \u00B7 ${it.alias}" }.orEmpty(), "tap a column to sort") }
        item {
            Row(Modifier.horizontalScroll(scroll).padding(horizontal = KitStoreRow.padH)) {
                H.Sort.values().forEach { s -> Cell(s.label + if (s == sort) " \u25BE" else "", if (s == H.Sort.NAME) 170.dp else 90.dp, p.textSecondary, true, { sort = s }, HeadroomTags.SORT + s.name) }
                Cell("State", 130.dp, p.textSecondary, true)
            }
        }
        mine.forEach { c ->
            item {
                Row(Modifier.horizontalScroll(scroll).background(if (c.hot) p.surfaceSelected else p.surface).padding(horizontal = KitStoreRow.padH).testTag(HeadroomTags.consumer(c.vm, c.name))) {
                    Column(Modifier.width(170.dp)) {
                        Cell((if (c.hot) "${H.Level.WARN.icon} " else "") + c.name, 170.dp)
                        listOf(c.onDemandWord, if ((c.ooms ?: 0) > 0) "OOM-killed ${c.ooms}\u00D7 in 24 h" else "").filter { it.isNotBlank() }.joinToString(" \u00B7 ").takeIf { it.isNotBlank() }
                            ?.let { Text(it, color = p.textSecondary, fontSize = KitStoreRow.caption) }
                    }
                    Column(Modifier.width(90.dp)) {
                        Cell(c.cpu?.let { C3Fmt.fixed(it, 1) } ?: "-", 90.dp)
                        c.cpu?.let { v -> Box(Modifier.width((v / 4).coerceIn(0.0, 80.0).dp).height(4.dp).background(p.accent)) }
                    }
                    Cell(c.memMb?.let { "${C3Fmt.fixed(it, 0)} / ${c.limitMb?.let { l -> C3Fmt.fixed(l, 0) } ?: "no limit"} MB" } ?: "-", 90.dp, if (c.memOverLimit) p.bad else p.textPrimary)
                    Cell(C3Fmt.fixed(c.diskGb, 2), 90.dp)
                    Cell(c.restarts?.toString() ?: "-", 90.dp)
                    Box(Modifier.width(90.dp)) { if ((c.ooms ?: 0) > 0) HrChip(H.Level.CRIT, c.ooms.toString()) else Cell(c.ooms?.toString() ?: "-", 90.dp) }
                    Cell(listOf(c.state, c.onDemandWord).filter { it.isNotBlank() }.joinToString(" \u00B7 "), 130.dp, p.textSecondary)
                }
            }
        }
        item { HrNote("Highlighted rows are at their memory limit, OOM-killed, restarting, or on-demand services that are running.") }
        if (host != null) {
            val owners = H.diskByOwner(host, rows)
            val max = owners.maxOfOrNull { it.gb } ?: 1.0
            item { HrTitle("Disk by owner", host.diskTotalGb?.let { "what fills the ${C3Fmt.fixed(it, 0)} GB" }.orEmpty()) }
            if (owners.isEmpty()) item { HrNote("No data.") }
            owners.forEach { o ->
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH), verticalAlignment = Alignment.CenterVertically) {
                        Cell(o.label + if (o.reclaimable) " (reclaimable)" else "", 190.dp, p.textSecondary)
                        Canvas(Modifier.weight(1f).height(8.dp)) { drawRect(p.accent, Offset.Zero, Size((o.gb / max).toFloat() * size.width, size.height)) }
                        Cell("  ${C3Fmt.fixed(o.gb, 1)} GB", 80.dp)
                    }
                }
            }
            item { HrNote("About ${C3Fmt.fixed(owners.filter { it.reclaimable }.sumOf { it.gb }, 1)} GB reclaimable (images of stopped containers).") }
        }
    }
}

/** The culprit profiler: it runs on whatever is past a floor or limit, ranks the suspects and shows the evidence; its actions are declared remedies only. */
@Composable
fun ProfilerScreen(
    hosts: List<H.Host>?, rows: List<H.Consumer>?, events: List<H.Event>, limits: H.Limits, now: Long, remedies: List<H.Remedy>, folderOf: (String) -> String?,
    onOpenUrl: (String) -> Unit, onCopy: (String) -> Unit, header: @Composable () -> Unit,
) {
    val p = LocalKitPalette.current
    val profiles = remember(hosts, rows, events) {
        hosts.orEmpty().flatMap { h -> H.crossings(h, limits).map { c -> h to H.profile(c, h, rows.orEmpty(), events, limits, now) } }
    }
    val waves = remember(events) { H.waves(events) }
    var table by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize().testTag(HealthPageTags.LIST)) {
        item { header() }
        if (hosts == null) { item { HrNote("Host figures are not read: the profiler has nothing to run on.", HeadroomTags.EMPTY) }; return@LazyColumn }
        if (profiles.isEmpty()) { item { HrNote("${H.Level.OK.icon} No host is past a declared floor or limit, so there is nothing to profile.", HeadroomTags.EMPTY) }; return@LazyColumn }
        item { HrTitle("Culprit profiler", "auto-run at ${HealthBoard.clock(now)}") }
        if (rows == null) item { HrNote("Container figures are not read: suspects come from change events only.", color = p.warn) }
        profiles.forEach { (h, pr) ->
            val c = pr.crossing
            val key = "${c.vm}_${c.metric}"
            item { HrTitle("${c.alias} \u00B7 ${c.label}", pr.window?.let { "${HealthBoard.clock(it.first)} to ${HealthBoard.clock(it.second)}" } ?: "now") }
            item {
                val series = H.chartSeries(c.metric, h)
                Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH).border(1.dp, p.hairline, RoundedCornerShape(KitStoreRow.gap)).padding(KitStoreRow.gap)) {
                    Text(H.CHARTS.firstOrNull { it.first == c.metric }?.second ?: c.label, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.SemiBold)
                    if (series.isEmpty()) HrNote("No data for this range.")
                    else LineChart(series, H.chartLimit(c.metric, h, limits), waves, 90.dp, anomaly = pr.window, axis = true)
                    Text("\u2501 ${c.label}   \u25A0 red: anomaly window   \u25A0 grey: deploy wave", color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.testTag(HeadroomTags.LEGEND + "_$key"))
                    Text(if (table == key) "Hide table" else "Table (${series.size})", color = p.accent, fontSize = KitStoreRow.caption,
                        modifier = Modifier.clickable { table = if (table == key) null else key }.testTag(HeadroomTags.tableToggle(key)))
                    if (table == key) series.asReversed().forEach { s -> Row { Cell(HealthBoard.clock(s.t), 60.dp, p.textSecondary); Cell(C3Fmt.fixed(s.v, 2), 80.dp) } }
                }
            }
            item { HrTitle("Ranked suspects", "evidence = time overlap \u00D7 resource share \u00D7 change event") }
            if (pr.suspects.isEmpty()) item { HrNote("No container or change event could be tied to it.") }
            pr.suspects.forEachIndexed { i, s ->
                item { SuspectCard(i, s) }
                if (i == 0 && s.name != "deploy wave") item {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH)) {
                        remedies.forEach { r ->
                            val folder = folderOf(s.name)
                            if (folder != null || "{folder}" !in r.url) HrPill(r.label, false, "hr_remedy_${r.label}") { onOpenUrl(r.url.replace("{folder}", folder.orEmpty()).replace("{name}", s.name)) }
                        }
                        HrPill("Copy evidence for a ticket", false, "hr_copy_$key") { onCopy(H.report(pr)) }
                    }
                }
            }
            item { HrTitle("Evidence trail") }
            item { Row(Modifier.padding(horizontal = KitStoreRow.padH).testTag(HeadroomTags.EVIDENCE_HEADER + "_$key")) { Cell("Time", 50.dp, p.textSecondary, true); Cell("Event", 220.dp, p.textSecondary, true); Cell("Source", 90.dp, p.textSecondary, true) } }
            if (pr.trail.isEmpty()) item { HrNote("No change event in the window.") }
            pr.trail.takeLast(15).forEach { e ->
                item { Row(Modifier.padding(horizontal = KitStoreRow.padH)) { Cell(HealthBoard.clock(e.t), 50.dp, p.textSecondary); Cell(e.text, 220.dp); Cell(e.source, 90.dp, p.textSecondary) } }
            }
            item { HrNote("Actions are declared remedies only (they open a pull request or dispatch a declared job), never host commands.") }
        }
    }
}

@Composable
internal fun SuspectCard(rank: Int, s: H.Suspect) {
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = 2.dp).border(1.dp, if (rank == 0) p.bad else p.hairline, RoundedCornerShape(KitStoreRow.gap))
        .padding(KitStoreRow.gap).testTag(HeadroomTags.suspect(s.name))) {
        Box(Modifier.padding(end = KitStoreRow.gap).size(24.dp).background(p.surfaceSelected, CircleShape), contentAlignment = Alignment.Center) {
            Text("${rank + 1}", color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            Text(s.name, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold)
            s.evidence.forEach { Text(it, color = p.textSecondary, fontSize = KitStoreRow.caption) }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("${s.score}", color = p.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("evidence", color = p.textSecondary, fontSize = KitStoreRow.caption)
        }
    }
}

// ── Network ─────────────────────────────────────────────────────────────────

/** One link of the map: hub to peer, with the hub's handshake and its measured round trip. */
data class MeshLink(val from: String, val to: String, val level: H.Level, val rttMs: Double?, val lossPct: Double?, val handshake: String)

/** The hub-to-VM links: the state is the hub's WireGuard handshake, made worse by measured loss. */
fun meshLinks(vms: List<FleetModel.Vm>, wg: List<NetLive.WgVm>?, paths: H.Paths?): List<MeshLink> {
    val hub = vms.firstOrNull { it.wgRole == "hub" } ?: return emptyList()
    val live = wg?.firstOrNull { it.vm == hub.id || it.vm == hub.alias }
    val src = paths?.sources?.firstOrNull { it.vm == hub.id || it.vm == hub.alias }
    return vms.filter { it.id != hub.id }.map { vm ->
        val peer = live?.peers?.firstOrNull { p -> p.allowedIps.any { it.substringBefore('/') == vm.wgIp } }
        val age = peer?.let { NetLive.handshakeAgeS(it.latestHandshake) }
        val hit = src?.hits?.firstOrNull { (it.to == vm.id || it.to == vm.alias) && it.family == "v4" }
        val level = when {
            hit?.lossPct != null && hit.lossPct >= 100 -> H.Level.CRIT
            live == null -> H.Level.UNREAD
            age == null -> H.Level.CRIT
            age > HealthBoard.HANDSHAKE_FRESH_S || (hit?.lossPct ?: 0.0) > 0 -> H.Level.WARN
            else -> H.Level.OK
        }
        MeshLink(hub.alias, vm.alias, level, hit?.rttMs, hit?.lossPct, age?.let { "${HealthBoard.span(it)} ago" } ?: if (live == null) H.NOT_READ else "never")
    }
}

/**
 * The declared device peers (phone, desktop, runners) on the hub's WireGuard: a fresh handshake is healthy, anything else is idle, never
 * critical (a device that sleeps is not a fault). Not read when the hub's peers were not read.
 */
fun deviceLinks(vms: List<FleetModel.Vm>, decl: VpnPeers.Decl, wg: List<NetLive.WgVm>?): List<MeshLink> {
    val hub = vms.firstOrNull { it.wgRole == "hub" } ?: return emptyList()
    val live = wg?.firstOrNull { it.vm == hub.id || it.vm == hub.alias }
    return decl.peers.filter { it.cls == "device" && it.meshes["wg0"] != null }.map { d ->
        val ip = d.meshes.getValue("wg0").ip4.substringBefore('/')
        val age = live?.peers?.firstOrNull { p -> p.allowedIps.any { it.substringBefore('/') == ip } }?.let { NetLive.handshakeAgeS(it.latestHandshake) }
        val level = when { live == null -> H.Level.UNREAD; age != null && age <= HealthBoard.HANDSHAKE_FRESH_S -> H.Level.OK; else -> H.Level.HELD }
        MeshLink(hub.alias, d.id, level, null, null, age?.let { "${HealthBoard.span(it)} ago" } ?: if (live == null) H.NOT_READ else "never")
    }
}

/** The public edge as a node: the hub's (else any source's) measured request to it. */
fun edgeLink(vms: List<FleetModel.Vm>, paths: H.Paths?): MeshLink? {
    val hub = vms.firstOrNull { it.wgRole == "hub" } ?: return null
    val src = paths?.sources?.firstOrNull { it.vm == hub.id || it.vm == hub.alias }
    val c = src?.let { H.publicCell(it) }
    return MeshLink(hub.alias, "Cloudflare edge", c?.level ?: H.Level.UNREAD, c?.rttMs, null, "-")
}

/** The mesh map: the hub in the middle, a line per node in the colour of its state, labelled with the round trip; the VM links as a table under it. */
@Composable
fun TopologyMap(links: List<MeshLink>, others: List<MeshLink> = emptyList(), problemsOnly: Boolean = false) {
    val p = LocalKitPalette.current
    val measurer = rememberTextMeasurer()
    val nodes = (links + others)
    val inks = nodes.map { levelInk(it.level) }
    var picked by remember { mutableStateOf<MeshLink?>(null) }
    if (nodes.isEmpty()) { HrNote("No hub is declared, so there is no map.", HeadroomTags.EMPTY); return }
    fun nodeAt(i: Int, w: Float, h: Float): Offset {
        val a = 2 * kotlin.math.PI * i / nodes.size
        return Offset(w / 2 + w * 0.36f * cos(a).toFloat(), h / 2 + h * 0.38f * sin(a).toFloat())
    }
    Column(Modifier.fillMaxWidth()) {
        HrTitle("Mesh topology", "edge = round trip \u00B7 colour = state \u00B7 tap a node")
        Canvas(Modifier.fillMaxWidth().height(300.dp).padding(horizontal = KitStoreRow.padH).background(p.surface, RoundedCornerShape(KitStoreRow.gap))
            .border(1.dp, p.hairline, RoundedCornerShape(KitStoreRow.gap)).pointerInput(nodes) {
                detectTapGestures { at -> picked = nodes.indices.minByOrNull { (nodeAt(it, size.width.toFloat(), size.height.toFloat()) - at).getDistanceSquared() }?.let { nodes[it] } }
            }.testTag(HeadroomTags.TOPOLOGY)) {
            val centre = Offset(size.width / 2, size.height / 2)
            val style = TextStyle(color = p.textPrimary, fontSize = KitStoreRow.caption)
            fun label(text: String, at: Offset) {
                val m = measurer.measure(text, style)
                drawText(m, topLeft = Offset((at.x - m.size.width / 2).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f)), at.y.coerceIn(0f, (size.height - m.size.height).coerceAtLeast(0f))))
            }
            nodes.forEachIndexed { i, l ->
                val at = nodeAt(i, size.width, size.height)
                drawLine(inks[i], centre, at, 4f, pathEffect = if (l.level == H.Level.UNREAD || l.level == H.Level.HELD) PathEffect.dashPathEffect(floatArrayOf(10f, 10f)) else null)
                drawCircle(inks[i], 10f, at)
                label("${l.to} ${l.level.icon}", at + Offset(0f, 12f))
                l.rttMs?.let { label("${C3Fmt.fixed(it, 1)} ms", Offset((centre.x + at.x) / 2, (centre.y + at.y) / 2)) }
            }
            drawCircle(p.accent, 12f, centre)
            label(nodes.first().from + " (hub)", centre + Offset(0f, 14f))
        }
        picked?.let { HrNote("${it.from} \u2194 ${it.to}: ${it.level.word}" + (it.rttMs?.let { r -> ", ${C3Fmt.fixed(r, 1)} ms" } ?: ", no round trip data") +
            (if (it.handshake != "-") ", handshake ${it.handshake}" else ""), HeadroomTags.READOUT, p.textPrimary) }
        HrNote("${H.Level.OK.icon} healthy   ${H.Level.WARN.icon} slow or lossy   ${H.Level.CRIT.icon} down   ${H.Level.HELD.icon} idle   ${H.Level.UNREAD.icon} not read", HeadroomTags.LEGEND)
        HrTitle("WireGuard peers", "handshake \u00B7 round trip \u00B7 loss")
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH).testTag(HeadroomTags.WG_HEADER)) {
            Cell("Peer", 110.dp, p.textSecondary, true); Cell("Handshake", 80.dp, p.textSecondary, true); Cell("RTT", 70.dp, p.textSecondary, true)
            Cell("Loss", 45.dp, p.textSecondary, true); Cell("State", 80.dp, p.textSecondary, true)
        }
        (links + others.filter { it.handshake != "-" }).filter { !problemsOnly || it.level !in listOf(H.Level.OK, H.Level.HELD) }.forEach { l ->
            Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH), verticalAlignment = Alignment.CenterVertically) {
                Cell(l.to, 110.dp)
                Cell(l.handshake, 80.dp, p.textSecondary)
                Cell(l.rttMs?.let { "${C3Fmt.fixed(it, 1)} ms" } ?: H.NOT_READ, 70.dp)
                Cell(l.lossPct?.let { "${C3Fmt.fixed(it, 0)} %" } ?: "-", 45.dp)
                HrChip(l.level)
            }
        }
    }
}

private val FAMILIES = listOf("v6" to "IPv6", "v4" to "IPv4", "public" to "Public edge")

/** The path matrix: every source against every destination; the ramp is the round trip, a lost path is marked \u2715, an unread pair "?". */
@Composable
fun PathsScreen(vms: List<FleetModel.Vm>, paths: H.Paths?, phone: H.Source?, devices: List<String> = emptyList(), header: @Composable () -> Unit) {
    val p = LocalKitPalette.current
    var family by remember { mutableStateOf("v6") }
    val scroll = rememberScrollState()
    val sources = paths?.sources.orEmpty() + listOfNotNull(phone)
    fun alias(id: String) = vms.firstOrNull { it.id == id }?.alias ?: id
    LazyColumn(Modifier.fillMaxSize().testTag(HealthPageTags.LIST)) {
        item { header() }
        item { HrTitle("Path matrix", "median ms, stronger = slower \u00B7 \u2715 = lost \u00B7 ? = not read") }
        item {
            Row(Modifier.padding(horizontal = KitStoreRow.padH)) { FAMILIES.forEach { (f, label) -> HrPill(label, f == family, HeadroomTags.family(f)) { family = f } } }
        }
        if (sources.isEmpty()) { item { HrNote("Paths are not read: ${paths?.reason?.ifBlank { "no source has probed yet" } ?: "no answer"}.", HeadroomTags.EMPTY) }; return@LazyColumn }
        val cols = if (family == "public") listOf("edge") else vms.map { it.id }
        item {
            Row(Modifier.horizontalScroll(scroll).padding(horizontal = KitStoreRow.padH).testTag(HeadroomTags.MATRIX)) {
                Cell("from \\ to", 100.dp, p.textSecondary, true)
                cols.forEach { Cell(alias(it), 90.dp, p.textSecondary, true) }
            }
        }
        sources.forEach { s ->
            item {
                Row(Modifier.horizontalScroll(scroll).padding(horizontal = KitStoreRow.padH)) {
                    Cell(alias(s.vm), 100.dp)
                    cols.forEach { to ->
                        val self = to == s.vm
                        val c = if (self) null else if (family == "public") H.publicCell(s) else H.cell(s, to, family)
                        val shade = c?.rttMs?.let { 0.12f + 0.12f * (it / 12.0).toInt().coerceIn(0, 5) }
                        Box(Modifier.width(90.dp).then(if (shade == null) Modifier else Modifier.background(p.accent.copy(alpha = shade)))) {
                            Cell(c?.text ?: "\u2014", 90.dp, if (c != null && c.level == H.Level.CRIT) p.bad else if (c != null && c.level == H.Level.WARN) p.warn else p.textPrimary)
                        }
                    }
                }
            }
        }
        val probed = paths?.devices.orEmpty()
        if (probed.isNotEmpty()) item { HrNote("Devices, from ${alias(probed.first().from)}: " + probed.joinToString("  \u00B7  ") { "${it.id} ${H.deviceText(it)}" }, HeadroomTags.DEVICES) }
        val unprobed = devices.filter { d -> probed.none { it.id == d } }
        if (unprobed.isNotEmpty()) item { HrNote("No data for ${unprobed.joinToString(", ")}: not probed.", HeadroomTags.DEVICES + "_none") }
        item { HrNote("This phone measures a TCP connect to each VM's mesh address and to the public edge; the VMs ping each other.") }
    }
}

/** Health by layer, bottom-up. */
@Composable
fun LayersScreen(layers: List<H.Layer>, problemsOnly: Boolean = false, header: @Composable () -> Unit) {
    val p = LocalKitPalette.current
    LazyColumn(Modifier.fillMaxSize().testTag(HealthPageTags.LIST)) {
        item { header() }
        item { HrTitle("Health by layer", "bottom-up, like the OSI stack") }
        layers.filter { !problemsOnly || it.level != H.Level.OK }.forEach { l ->
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = 3.dp).background(p.surface, RoundedCornerShape(KitStoreRow.gap))
                    .border(1.dp, p.hairline, RoundedCornerShape(KitStoreRow.gap)).padding(KitStoreRow.gap).testTag(HeadroomTags.layer(l.name)), verticalAlignment = Alignment.CenterVertically) {
                    Text(l.name, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(92.dp).padding(end = KitStoreRow.tight))
                    Text(l.detail, color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.weight(1f).padding(end = KitStoreRow.tight))
                    HrChip(l.level, l.value)
                }
            }
        }
    }
}

/** The path profiler: the chosen host probed hop by hop from this phone; the first failing hop is the culprit, then the ranked change events. */
@Composable
fun NetProfilerScreen(targets: List<String>, selected: String?, hops: List<H.Hop>?, running: Boolean, suspects: List<H.Suspect>, onSelect: (String) -> Unit, header: @Composable () -> Unit) {
    val p = LocalKitPalette.current
    LazyColumn(Modifier.fillMaxSize().testTag(HealthPageTags.LIST)) {
        item { header() }
        item { HrTitle("Path profiler" + selected?.let { " \u00B7 phone \u2192 $it" }.orEmpty(), "from this phone") }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH)) {
                targets.forEach { t -> HrPill(t, t == selected, HeadroomTags.target(t)) { onSelect(t) } }
            }
        }
        if (selected == null) item { HrNote("Pick a public name to trace its path.", HeadroomTags.EMPTY) }
        else if (running || hops == null) item { HrNote("Probing $selected...") }
        else {
            hops.forEach { h ->
                item {
                    val level = when (h.ok) { true -> H.Level.OK; false -> H.Level.CRIT; null -> H.Level.UNREAD }
                    Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = 3.dp).testTag(HeadroomTags.hop(h.name)), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.padding(end = KitStoreRow.gap).size(12.dp).background(levelInk(level), CircleShape))
                        Column(Modifier.weight(1f)) {
                            Text(h.name, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.SemiBold)
                            Text(h.detail, color = p.textSecondary, fontSize = KitStoreRow.caption)
                        }
                        HrChip(level, when (h.ok) { null -> "not reached"; else -> h.ms?.let { "$it ms" } ?: if (h.ok) "ok" else "failed" })
                    }
                }
            }
            item { HrNote("Each hop is probed on its own. The first failing hop is the culprit; later hops are not reached.") }
            if (hops.any { it.ok == false }) {
                item { HrTitle("Ranked suspects", "changes of the selected range") }
                if (suspects.isEmpty()) item { HrNote("No change event in the range.") }
                suspects.forEachIndexed { i, s -> item { SuspectCard(i, s) } }
            }
        }
    }
}

/** Test tags of the Health pages (#2155): one screen draws all five. */
object HealthPageTags {
    const val ROOT = "health_page"
    const val HEADLINE = "health_headline"
    const val STAMP = "health_stamp"
    const val ERRORS = "health_errors"
    const val REFRESH = "health_refresh"
    const val PROBE = "health_probe"
    const val NOTE = "health_note"
    const val LIST = "health_list"
    const val EMPTY = "health_empty"
    const val DETAIL = "health_detail"
    const val DETAIL_ACTION = "health_detail_action"
    const val DETAIL_OPEN = "health_detail_open"
    const val DETAIL_CLOSE = "health_detail_close"
    /** Summary's Export .md and Copy are [ReportTags] of kind [HealthReport.KIND]. */
    fun filter(tone: HealthBoard.Tone?) = "health_filter_${tone?.id ?: "all"}"
    fun row(id: String) = "health_row_$id"
    fun dot(id: String) = "health_dot_$id"
    fun group(name: String) = "health_group_$name"
    fun fact(key: String) = "health_fact_$key"
}
