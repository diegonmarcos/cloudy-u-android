package com.diegonmarcos.cloudc3.pages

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** Test tags of the Health debugger (the old row tag `c3:health:<name>` is kept on the Lights rows). */
object HealthTags {
    const val ROOT = "health_screen"
    const val BANNER = "health_root_banner"
    const val PROBE = "health_probe_now"
    const val VANTAGE = "health_vantage"
    const val NOTES = "health_notes"
    fun tab(id: String) = "health_tab_$id"
    fun layer(id: String) = "health_layer_$id"
    fun row(id: String) = "health_row_$id"
    fun scope(s: String) = "health_scope_$s"
    fun lightsRow(name: String) = "c3:health:$name"
}

/** Everything the screen draws: the checks (with the engine's attribution), the engine's analysis, and every note about what could not be read. */
data class HealthUi(
    val checks: List<HealthModel.Check>,
    val analysis: HealthModel.Analysis?,
    val notes: List<String>,
    val busy: Boolean = false,
    val probedAt: String = "",
    /** #2152 the time of the last full run, per vantage (the c3 API suites, this phone). */
    val lastRun: String = "",
)

/** The views of the Checks report: each is a declared page ui.sections[ops] ops_health_checks_<view> (the ids, in order). */
val HEALTH_VIEWS = listOf("summary", "table", "lights", "containers", "vms", "mesh", "more", "profile", "cause")

@Composable
private fun inkOf(s: HealthModel.St): Color {
    val p = LocalKitPalette.current
    return when (s) {
        HealthModel.St.OK -> KitStoreRow.UP
        HealthModel.St.DOWN -> KitStoreRow.BAD
        HealthModel.St.WARN -> KitStoreRow.UPDATE
        else -> p.textSecondary
    }
}

@Composable
private fun HChip(tag: String, label: String, on: Boolean, click: () -> Unit) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.tight)
    Text(label, color = if (on) p.tileInk else p.textPrimary, fontSize = KitStoreRow.caption,
        modifier = Modifier.padding(end = KitStoreRow.tight).background(if (on) p.accent else p.surface, shape).border(1.dp, p.hairline, shape)
            .clickable(onClick = click).padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight).testTag(tag))
}

@Composable
private fun HTitle(text: String) {
    Text(text, color = LocalKitPalette.current.accent, fontSize = KitStoreRow.meta,
        modifier = Modifier.padding(start = KitStoreRow.padH, top = KitStoreRow.gap, bottom = KitStoreRow.tight))
}

@Composable
private fun HLine(text: String, color: Color = LocalKitPalette.current.textSecondary, mono: Boolean = false, tag: String? = null) {
    Text(text, color = color, fontSize = KitStoreRow.caption, fontFamily = if (mono) FontFamily.Monospace else null,
        modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = 1.dp).then(if (tag == null) Modifier else Modifier.testTag(tag)))
}

private fun phaseColor(k: String, p: com.diegonmarcos.superapp.uikit.KitPalette) = when (k) { "dns" -> p.accent; "tcp" -> KitStoreRow.UP; "tls" -> KitStoreRow.UPDATE; else -> p.textPrimary }

/** The profiler bar of one probe: dns, tcp, tls, http in order, each as wide as its share of the total, with the times as text. */
@Composable
fun PhaseBar(c: HealthModel.Check) {
    val parts = HealthModel.bar(c)
    if (parts.isEmpty()) return
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = 2.dp).height(6.dp)) {
        parts.forEach { (k, share) -> Box(Modifier.weight(share.coerceAtLeast(0.02f)).height(6.dp).background(phaseColor(k, p))) }
    }
    HLine(c.phases.list().filter { it.second != null }.joinToString("  ") { "${it.first} ${it.second}" } + "  = ${c.phases.total} ms" + (c.code?.let { "  code $it" } ?: ""), mono = true)
}

/** One check row: glyph and word, name, reason, time (only for a status that carries a number), the phase bar, who explains it. */
@Composable
fun CheckRow(c: HealthModel.Check, showFacts: Boolean = false, onTap: (() -> Unit)? = null, tag: String = HealthTags.row(c.id)) {
    val p = LocalKitPalette.current
    val tap = if (onTap == null) Modifier else Modifier.clickable { onTap() }
    Column(Modifier.fillMaxWidth().testTag(tag).then(tap).padding(vertical = 3.dp)) {
        Row(Modifier.padding(horizontal = KitStoreRow.padH), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("${HealthModel.glyph(c.status)} ${HealthModel.word(c.status)}", color = inkOf(c.status), fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(end = 8.dp))
            Text(c.name, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (c.timeText.isNotBlank()) Text(c.timeText, color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
        }
        if (c.details.isNotBlank()) HLine(c.details)
        PhaseBar(c)
        if (showFacts) c.facts.filter { it.second.isNotBlank() && it.first != "scope" }.chunked(2).forEach { pair -> HLine(pair.joinToString("   ") { "${it.first}: ${it.second}" }, mono = true) }
        c.explainedBy?.let { HLine("caused by $it", color = KitStoreRow.UPDATE) }
    }
}

@Composable
private fun Overview(ui: HealthUi, onTab: (String) -> Unit) {
    val p = LocalKitPalette.current
    val checks = ui.checks
    val roots = ui.analysis?.roots.orEmpty()
    HTitle("This phone")
    checks.filter { it.layer == "vantage" }.forEach { CheckRow(it) }
    if (roots.isNotEmpty()) {
        roots.forEach { r ->
            val c = checks.firstOrNull { it.id == r }
            Column(Modifier.fillMaxWidth().padding(KitStoreRow.padH, 3.dp).background(KitStoreRow.BAD.copy(alpha = 0.12f)).padding(6.dp).testTag(HealthTags.BANNER)) {
                Text("ROOT CAUSE  ${c?.name ?: r}", color = KitStoreRow.BAD, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold)
                Text((c?.details.orEmpty()) + "   explains ${HealthModel.impact(checks, r).size} checks in ${HealthModel.impact(checks, r).map { it.layer }.distinct().size} layers", color = p.textPrimary, fontSize = KitStoreRow.caption)
            }
        }
    } else {
        val ok = checks.count { it.status == HealthModel.St.OK }
        val ns = checks.count { it.status == HealthModel.St.NOT_SERVED || it.status == HealthModel.St.BLIND || it.status == HealthModel.St.PENDING }
        HLine("No root cause: $ok checks ok, $ns not read or not served.", color = KitStoreRow.UP, tag = HealthTags.BANNER)
    }
    val problems = HealthModel.worstFirst(checks.filter { it.status == HealthModel.St.DOWN || it.status == HealthModel.St.WARN }).take(8)
    if (problems.isNotEmpty()) {
        HTitle("Top problems (${problems.size} of ${checks.count { it.status == HealthModel.St.DOWN || it.status == HealthModel.St.WARN }})")
        problems.forEach { CheckRow(it, tag = "health_problem_${it.id}") }
    }
    HTitle("Layers   ok  warn  down  caused  blocked  not served")
    val lights = ui.analysis?.lights.orEmpty().associateBy { it.layer }
    HealthModel.LAYERS.forEach { l ->
        val li = lights[l.id]
        val own = checks.count { it.layer == l.id }
        Row(Modifier.fillMaxWidth().clickable { onTab(tabOfLayer(l.id)) }.padding(horizontal = KitStoreRow.padH, vertical = 3.dp).testTag(HealthTags.layer(l.id)), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(if (li == null) "." else HealthModel.lightGlyph(li.light), color = if (li?.light == "green") KitStoreRow.UP else if (li?.light == "red" || li?.light == "red_hollow") KitStoreRow.BAD else p.textSecondary, fontFamily = FontFamily.Monospace, fontSize = KitStoreRow.body, modifier = Modifier.padding(end = 8.dp))
            Text(l.label, color = p.textPrimary, fontSize = KitStoreRow.body, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (li == null || own == 0) "no checks" else "${li.ok}  ${li.warn}  ${li.down}  ${li.caused}  ${li.blocked}  ${li.notServed}", color = p.textSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        li?.let { HLine(HealthModel.lightWord(it.light)) }
    }
}

private fun tabOfLayer(id: String) = when (id) { "lights", "containers", "vms", "mesh" -> id; else -> "more" }

/** The Lights: the old Health page's public and private services, every field of each row, a scope switch and the phased probe per row. */
@Composable
private fun Lights(ui: HealthUi, onOpenUrl: (String) -> Unit) {
    var scope by remember { mutableStateOf("All") }
    val all = ui.checks.filter { it.layer == "lights" }
    val pub = HealthModel.scoped(all, "Public"); val priv = HealthModel.scoped(all, "Private")
    HLine("${pub.size} public · ${priv.size} private", tag = "health_lights_counts")
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
        listOf("All" to all.size, "Public" to pub.size, "Private" to priv.size).forEach { (s, n) -> HChip(HealthTags.scope(s), "$s $n", scope == s) { scope = s } }
    }
    HealthModel.worstFirst(HealthModel.scoped(all, scope)).forEach { c ->
        val url = c.facts.firstOrNull { it.first == "public_url" }?.second.orEmpty()
        HLine(c.facts.firstOrNull { it.first == "scope" }?.second.orEmpty(), color = LocalKitPalette.current.accent)
        CheckRow(c, showFacts = true, onTap = if (url.isBlank()) null else ({ onOpenUrl(url) }), tag = HealthTags.lightsRow(c.name))
    }
    if (all.isEmpty()) HLine("No declared service.")
}

@Composable
private fun LayerList(ui: HealthUi, layers: List<String>) {
    layers.forEach { id ->
        val l = HealthModel.LAYERS.first { it.id == id }
        val li = ui.analysis?.lights.orEmpty().firstOrNull { it.layer == id }
        HTitle(l.label + (li?.let { "   ${HealthModel.lightGlyph(it.light)} ${HealthModel.lightWord(it.light)}" } ?: ""))
        val cs = ui.checks.filter { it.layer == id }
        if (cs.isEmpty()) HLine("no checks in this layer") else HealthModel.worstFirst(cs).forEach { CheckRow(it) }
    }
}

@Composable
private fun Profile(ui: HealthUi) {
    val timed = ui.checks.filter { HealthModel.bar(it).isNotEmpty() }.sortedByDescending { it.phases.total }
    HTitle("Phased timings, slowest first (${timed.size})")
    if (timed.isEmpty()) HLine("No timed probe yet: press Probe now. Only up, degraded and down probes carry a time.")
    timed.forEach { CheckRow(it) }
}

@Composable
private fun Cause(ui: HealthUi) {
    val roots = ui.analysis?.roots.orEmpty()
    HTitle("Root cause and impact")
    if (roots.isEmpty()) HLine("No check is a root cause: nothing is down with no failing dependency.", color = KitStoreRow.UP)
    roots.forEach { r ->
        val c = ui.checks.firstOrNull { it.id == r } ?: return@forEach
        CheckRow(c)
        val imp = HealthModel.impact(ui.checks, r)
        HLine("explains ${imp.size} checks:", color = KitStoreRow.UPDATE)
        imp.take(40).forEach { i -> HLine("  ${HealthModel.glyph(i.status)} ${i.layer} / ${i.name}  <- " + HealthModel.chain(ui.checks, i.id).drop(1).joinToString(" <- ") { it.name }, mono = true) }
        if (imp.size > 40) HLine("  and ${imp.size - 40} more")
    }
}

/** #2152 The report header: overall state, root cause, time of the last full run and the counts. */
@Composable
private fun ReportHeader(ui: HealthUi) {
    val h = HealthReport.header(ui.checks, ui.analysis, ui.lastRun)
    val ink = when (h.overall) { "OK" -> KitStoreRow.UP; "DOWN" -> KitStoreRow.BAD; "DEGRADED" -> KitStoreRow.UPDATE; else -> LocalKitPalette.current.textSecondary }
    Column(Modifier.fillMaxWidth().testTag(ReportTags.HEADER)) {
        Text("Health  ${h.overall}", color = ink, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = KitStoreRow.padH))
        HLine("root cause: ${h.root}")
        HLine("last full run: ${h.lastRun}")
        HLine(h.counts)
    }
}

private fun bucketOf(c: HealthModel.Check) = when (c.status) { HealthModel.St.DOWN -> "down"; HealthModel.St.WARN -> "warn"; HealthModel.St.OK -> "ok"; else -> "unread" }

/** #2152 ONE table of every check (target, layer, host, kind, last result, latency, since, history): filter by state and layer, search, sort. */
@Composable
private fun AllChecks(ui: HealthUi) {
    val p = LocalKitPalette.current
    var state by remember { mutableStateOf("all") }
    var layer by remember { mutableStateOf<String?>(null) }
    var sort by remember { mutableStateOf("status") }
    var query by remember { mutableStateOf("") }
    val shown = ui.checks.filter { c ->
        (state == "all" || bucketOf(c) == state) && (layer == null || c.layer == layer) &&
            (query.isBlank() || listOf(c.name, c.entity, c.details, c.kind, c.layer).any { it.contains(query, true) })
    }
    val sorted = when (sort) {
        "layer" -> shown.sortedWith(compareBy({ it.layer }, { it.name }))
        "name" -> shown.sortedBy { it.name.lowercase() }
        "latency" -> shown.sortedByDescending { it.durationMs ?: (if (it.phases.any) it.phases.total else -1L) }
        else -> HealthModel.worstFirst(shown)
    }
    HLine("${sorted.size} of ${ui.checks.size} checks", tag = "health_table_count")
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
        listOf("all", "down", "warn", "ok", "unread").forEach { k -> HChip("health_state_$k", "$k ${if (k == "all") ui.checks.size else ui.checks.count { bucketOf(it) == k }}", state == k) { state = k } }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
        HChip("health_layer_all", "all layers", layer == null) { layer = null }
        HealthModel.LAYERS.filter { l -> ui.checks.any { it.layer == l.id } }.forEach { l -> HChip("health_layerchip_${l.id}", "${l.id} ${ui.checks.count { it.layer == l.id }}", layer == l.id) { layer = if (layer == l.id) null else l.id } }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
        HLine("sort", color = p.textSecondary)
        listOf("status", "layer", "name", "latency").forEach { k -> HChip("health_sort_$k", k, sort == k) { sort = k } }
    }
    BasicTextField(query, { query = it }, singleLine = true, cursorBrush = SolidColor(p.accent),
        textStyle = TextStyle(color = p.textPrimary, fontSize = KitStoreRow.body, fontFamily = FontFamily.Monospace),
        modifier = Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH).border(1.dp, p.hairline, RoundedCornerShape(KitStoreRow.tight)).padding(KitStoreRow.gap).testTag("health_table_query"))
    sorted.take(400).forEach { c ->
        HLine("${c.layer} · ${c.kind.ifBlank { "-" }} · ${c.entity.ifBlank { "-" }}", mono = true)
        CheckRow(c, showFacts = true, tag = "health_table_row_${c.id}")
    }
    if (sorted.size > 400) HLine("and ${sorted.size - 400} more: narrow the filter")
}

/** The Health debugger: overview with the root cause and the layer lights, the Lights, Containers, VMs, Mesh, the other layers, the profiler and the cause view. */
@Composable
/* #2152 ONE view per declared page (Checks > Summary | All checks | Lights | ...): the shared navbar draws the strip, this screen draws no tab row. [onView] opens a sibling page by its view id. */
fun HealthScreen(ui: HealthUi, onProbe: () -> Unit, onOpenUrl: (String) -> Unit, view: String = "summary", onView: (String) -> Unit = {}) {
    val tab = view
    Column(Modifier.fillMaxSize().testTag(HealthTags.ROOT)) {
        ReportHeader(ui)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
            HChip(HealthTags.PROBE, if (ui.busy) "Probing..." else "Probe now", true) { if (!ui.busy) onProbe() }
        }
        if (ui.probedAt.isNotBlank()) HLine("probed ${ui.probedAt}")
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            when (tab) {
                "summary", "overview" -> Overview(ui) { onView(it) }
                "table" -> AllChecks(ui)
                "lights" -> Lights(ui, onOpenUrl)
                "containers" -> LayerList(ui, listOf("containers"))
                "vms" -> LayerList(ui, listOf("vms"))
                "mesh" -> LayerList(ui, listOf("mesh"))
                "more" -> LayerList(ui, HealthModel.LAYERS.map { it.id }.filter { it !in listOf("lights", "containers", "vms", "mesh", "vantage") })
                "profile" -> Profile(ui)
                "cause" -> Cause(ui)
            }
            if (ui.notes.isNotEmpty()) {
                HTitle("Notes")
                ui.notes.forEach { HLine(it, tag = HealthTags.NOTES) }
            }
        }
    }
}
