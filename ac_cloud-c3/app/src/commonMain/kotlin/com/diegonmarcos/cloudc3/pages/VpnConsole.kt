package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.serialization.json.JsonObject

/** #2015 Test tags of the framework console blocks of Network > VPN. */
object VpnConsoleTags {
    const val STRIP = "vpn_strip"
    const val CAUSES = "vpn_causes"
    const val DIFF = "vpn_diff"
    const val DECL = "vpn_decl"
    const val NOTICE = "vpn_notice"
    const val REPORT = "vpn_mesh_report"
    fun verdict(mesh: String) = "vpn_verdict_$mesh"
    fun select(id: String) = "vpn_mesh_$id"
    fun tier(id: String) = "vpn_tier_$id"
    fun matrix(mesh: String) = "vpn_matrix_$mesh"
    fun cell(mesh: String, layer: String, tier: String) = "vpn_cell_${mesh}_${layer}_$tier"
    fun strip(mesh: String, what: String) = "vpn_cell_${mesh}_$what"
    fun item(id: String) = "vpn_item_$id"
    fun action(id: String) = "vpn_action_$id"
    fun actionArg(id: String, arg: String) = "vpn_action_${id}_$arg"
    fun peer(mesh: String, name: String) = "vpn_peer_${mesh}_$name"
    fun key(id: String) = "vpn_key_$id"
    fun cause(id: String) = "vpn_cause_$id"
    fun input(mesh: String, id: String) = "vpn_input_${mesh}_$id"
    const val PEER_SUMMARY = "vpn_peer_summary"
    const val PEER_SEARCH = "vpn_peer_search"
    const val KEY_SUMMARY = "vpn_key_summary"
    const val KEY_SEARCH = "vpn_key_search"
    const val EVENTS = "vpn_events"
    fun summary(tier: String) = "vpn_summary_$tier"
    fun node(id: String) = "vpn_node_$id"
    fun telemetry(tier: String) = "vpn_tel_$tier"
    fun telemetryPeer(mesh: String, name: String) = "vpn_tel_peer_${mesh}_$name"
    fun dnsTag(part: String) = "vpn_dns_$part"
}

/**
 * What the console blocks of a VPN page draw from: the declaration, the readings, the mesh selector value and the stored baseline
 * (the header facts of the last run with no red row). [onAction] gets the declared action and its argument (a tier or layer id for
 * the scoped runs, else ""). Pure of Android, so the JVM suite renders it with injected readings.
 */
class VpnConsole(
    val decl: VpnFramework.Decl,
    val readings: VpnFramework.Readings,
    val sel: String = VpnFramework.BOTH,
    val baseline: String = "",
    val prevTransfers: Map<String, String>? = null,
    val notice: String = "",
    val running: Boolean = false,
    val onSelect: (String) -> Unit = {},
    val onAction: (VpnFramework.Action, String) -> Unit = { _, _ -> },
    /** A tap on a row bound to the tunnel app's mesh report: an explicit Run of that one read (the row id is passed). */
    val onReportRun: (String) -> Unit = {},
    /** #2167 Peers: the declared peers of the mesh SoT mirror, and the reconciler report of the c3 API (or why there is none). */
    val peerDecl: VpnPeers.Decl = VpnPeers.Decl(),
    val recon: VpnPeers.Recon? = null,
    val reconWhy: String = "",
    /** #2468 Status: the carrying-tier changes this app observed ([VpnStatus.record]). */
    val events: String = "",
    /** #2468 Magic DNS: the private DNS layers of data/net_decl.json. */
    val dnsLayers: List<com.diegonmarcos.cloudc3.cloud.NetDecl.Layer> = emptyList(),
)

@Composable
private fun ink(name: String): Color = when (name) {
    "up" -> KitStoreRow.UP
    "bad" -> KitStoreRow.BAD
    "warn" -> KitStoreRow.UPDATE
    "probe" -> KitStoreRow.MISSING
    else -> LocalKitPalette.current.textSecondary
}

@Composable
private fun Head(text: String) {
    Text(text, color = LocalKitPalette.current.accent, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = KitStoreRow.padH, top = KitStoreRow.gap, bottom = KitStoreRow.tight))
}

@Composable
private fun Line(text: String, color: Color = LocalKitPalette.current.textSecondary, mono: Boolean = false, modifier: Modifier = Modifier) {
    Text(text, color = color, fontSize = KitStoreRow.caption, fontFamily = if (mono) FontFamily.Monospace else null,
        modifier = modifier.padding(horizontal = KitStoreRow.padH, vertical = 1.dp))
}

@Composable
private fun VpnChip(label: String, on: Boolean, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitDensity.small)
    Text(label, color = if (!enabled) p.textSecondary else if (on) p.tileInk else p.accent, fontSize = KitStoreRow.meta, fontWeight = if (on) FontWeight.Bold else null, maxLines = 1,
        modifier = Modifier.padding(end = KitStoreRow.tight).background(if (on) p.accent else Color.Transparent, shape).border(1.dp, if (enabled) p.accent else p.hairline, shape)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(tag))
}

/** The console blocks of one page, in the order the declaration gives; `legacy` is drawn by the caller. */
@Composable
fun VpnConsoleBlock(block: String, view: String, c: VpnConsole, mesh: JsonObject, layers: List<String>? = null, skipActions: Set<String> = emptySet()) {
    val d = c.decl
    val cells = VpnFramework.evaluate(d, c.readings, c.sel)
    when (block) {
        "strip" -> Strip(c, cells)
        "selector" -> Selector(c)
        "tier_cards" -> TierCards(c, cells, d.page(view)?.tier.orEmpty())
        "tier_rows" -> TierRows(c, cells, d.page(view)?.tier.orEmpty())
        "matrix" -> d.selected(c.sel).forEach { Matrix(c, cells, it) }
        "rows" -> Rows(c, cells, layers ?: d.page(view)?.layers.orEmpty())
        "verdict" -> VerdictDetail(c, cells)
        "causes" -> Causes(c, cells)
        "diff" -> Diff(c, cells)
        "actions" -> Actions(c, "vpn_$view", skipActions)
        "peers" -> Peers(c, mesh)
        "keys" -> Keys(c, cells, mesh)
        "summary" -> VpnSummary(c.decl)
        "status" -> VpnStatusBlock(c, cells, mesh)
        "magic_dns" -> VpnMagicDns(c)
    }
}

@Composable
private fun Strip(c: VpnConsole, cells: List<VpnFramework.Cell>) {
    val d = c.decl; val r = c.readings
    Column(Modifier.fillMaxWidth().testTag(VpnConsoleTags.STRIP)) {
        d.selected(c.sel).forEach { m ->
            val v = VpnFramework.verdict(d, cells, m.id)
            Text("${m.id} (${m.label}): ${v.text}", color = ink(v.ink), fontSize = KitStoreRow.title, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(VpnConsoleTags.verdict(m.id)))
        }
        val causes = VpnFramework.causes(d, cells)
        Line(VpnFramework.causesLine(causes), color = if (causes.isEmpty()) LocalKitPalette.current.textSecondary else KitStoreRow.BAD, modifier = Modifier.testTag(VpnConsoleTags.CAUSES))
        Line(VpnFramework.tally(d, cells))
        val base = VpnFramework.decodeBaseline(c.baseline)
        val moved = base?.let { VpnFramework.diff(it.second, VpnFramework.facts(d, cells, r, c.sel)) }
        Line(when {
            base == null -> "Since last OK: no run without a red row recorded yet"
            moved.isNullOrEmpty() -> "Since last OK (${VpnFramework.age(base.first, r.nowMs)}): nothing moved"
            else -> "Since last OK (${VpnFramework.age(base.first, r.nowMs)}): ${moved.joinToString("; ")}"
        }, modifier = Modifier.testTag(VpnConsoleTags.DIFF))
        Line("Declaration v${d.version}, declared ${d.declaredAt} · hub read ${VpnFramework.age(r.wgAtMs, r.nowMs)} · tunnel app report ${VpnFramework.age(r.tunnel?.atMs ?: 0, r.nowMs)} · links ${VpnFramework.age(r.link?.atMs ?: 0, r.nowMs)} · probes ${VpnFramework.age(r.probesAtMs, r.nowMs)}",
            modifier = Modifier.testTag(VpnConsoleTags.DECL))
        Line(VpnFramework.reportLine(d, r), modifier = Modifier.testTag(VpnConsoleTags.REPORT))
        if (c.notice.isNotBlank()) Line(c.notice, color = LocalKitPalette.current.accent, modifier = Modifier.testTag(VpnConsoleTags.NOTICE))
    }
}

@Composable
private fun Selector(c: VpnConsole) {
    Row(Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).horizontalScroll(rememberScrollState())) {
        (c.decl.meshes.map { it.id } + VpnFramework.BOTH).forEach { id ->
            VpnChip(id, on = c.sel == id, tag = VpnConsoleTags.select(id)) { c.onSelect(id) }
        }
    }
}

@Composable
private fun TierCards(c: VpnConsole, cells: List<VpnFramework.Cell>, tier: String = "") {
    val p = LocalKitPalette.current
    val cards = VpnFramework.tierCards(c.decl, cells, c.readings, c.sel).filter { tier.isBlank() || it.tier.id == tier }
    Head("Tiers, declared and live (${cards.size}); fallback order ${c.decl.fallbackOrder.joinToString(" > ")}")
    cards.forEach { k ->
        Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH).testTag(VpnConsoleTags.tier(k.tier.id))) {
            C3Card {
                Row(Modifier.fillMaxWidth()) {
                    Text("${k.tier.id}  ${k.tier.label}", color = p.textPrimary, fontSize = KitStoreRow.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(k.state, color = ink(k.ink), fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold)
                }
                Text(k.tier.what, color = p.textSecondary, fontSize = KitStoreRow.caption)
                Text("declared: ${if (k.tier.enabled) "enabled" else "disabled"} · priority ${k.tier.priority} · ${if (k.tier.provisioned) "provisioned" else "not provisioned"} · MTU ${k.mtuDeclared}",
                    color = p.textPrimary, fontSize = KitStoreRow.caption)
                Text("endpoints: ${k.endpoints.joinToString(", ").ifBlank { "none declared" }}", color = p.textPrimary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
                Text("prerequisites: ${k.tier.prereq.joinToString(", ").ifBlank { "none" }}", color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
                Text("live: ${k.state} · link MTU ${k.mtuLive}", color = ink(k.ink), fontSize = KitStoreRow.caption)
                k.evidence.forEach { Text(it, color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace) }
                k.drift.forEach { Text("drift: $it", color = KitStoreRow.BAD, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun MatrixCellText(d: VpnFramework.Decl, x: VpnFramework.MatrixCell, tag: String, modifier: Modifier = Modifier) {
    val s = x.state
    Text(if (s == null) "·" else d.state(s).short + if (x.total > 1) " ${x.pass}/${x.total}" else "", color = if (s == null) LocalKitPalette.current.hairline else ink(d.state(s).ink),
        fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace, fontWeight = if (s == VpnFramework.St.FAIL) FontWeight.Bold else null, maxLines = 1,
        modifier = modifier.testTag(tag))
}

@Composable
private fun Matrix(c: VpnConsole, cells: List<VpnFramework.Cell>, m: VpnFramework.Mesh) {
    val d = c.decl; val p = LocalKitPalette.current
    val mx = VpnFramework.matrix(d, cells, m.id)
    Head("Tier x layer: ${m.id} (${m.label}, ${m.cidr}, ${m.cidr6}, hub ${m.hubAlias})")
    Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH).testTag(VpnConsoleTags.matrix(m.id))) {
        Row(Modifier.fillMaxWidth()) {
            Text("layer", color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.weight(1.3f))
            d.tiers.forEach { Text(it.id, color = p.textSecondary, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)) }
        }
        mx.rows.forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                Text("${row.layer.id} ${row.layer.label}", color = p.textPrimary, fontSize = KitStoreRow.caption, maxLines = 1, modifier = Modifier.weight(1.3f))
                d.tiers.forEach { t -> MatrixCellText(d, row.cells[t.id] ?: VpnFramework.MatrixCell(null, 0, 0), VpnConsoleTags.cell(m.id, row.layer.id, t.id), Modifier.weight(1f)) }
            }
        }
        mx.strips.forEach { (s, x) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                Text(s.label, color = p.textPrimary, fontSize = KitStoreRow.caption, maxLines = 1, modifier = Modifier.weight(1.3f))
                MatrixCellText(d, x, VpnConsoleTags.strip(m.id, s.id), Modifier.weight(d.tiers.size.toFloat()))
            }
        }
    }
}

@Composable
private fun ItemRow(c: VpnConsole, x: VpnFramework.Cell) {
    val d = c.decl; val p = LocalKitPalette.current
    val color = ink(d.state(x.state).ink)
    val fromReport = x.row.field.isNotBlank()
    Column(Modifier.fillMaxWidth().then(if (fromReport) Modifier.clickable { c.onReportRun(x.id) } else Modifier).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(VpnConsoleTags.item(x.id))) {
        Row(Modifier.fillMaxWidth()) {
            Text(x.label + if (x.mesh.isBlank()) "" else " (${x.mesh})", color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(d.word(x.state, x.dep), color = color, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold)
        }
        Text("${x.id} · ${x.tier.ifBlank { "any tier" }} ${x.layer}" + if (x.row.legacy.isBlank()) "" else " · legacy ${x.row.legacy}", color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
        if (x.evidence.isNotBlank()) Text(x.evidence, color = p.textSecondary, fontSize = KitStoreRow.caption)
        Text("source: ${x.source} · ${VpnFramework.age(x.atMs, c.readings.nowMs)}", color = p.textSecondary, fontSize = KitStoreRow.caption)
        if (fromReport) Text("tap to read the tunnel app's report again now (a Run, with the path MTU)", color = p.accent, fontSize = KitStoreRow.caption)
    }
}

@Composable
private fun Rows(c: VpnConsole, cells: List<VpnFramework.Cell>, layers: List<String>) {
    val d = c.decl
    d.layers.filter { it.id in layers }.forEach { l ->
        val mine = cells.filter { it.layer == l.id }
        if (mine.isNotEmpty()) {
            Head("${l.id} ${l.label} (${mine.size}): ${VpnFramework.tally(d, mine)}")
            (d.tiers.map { it.id } + listOf("", VpnFramework.UNKNOWN_TIER)).forEach { t -> mine.filter { it.tier == t }.forEach { ItemRow(c, it) } }
        }
    }
}

/** #2218 a tier page (T0 Underlay .. T3 CF Zero Trust): every row of the declared [tier], layer by layer, the same rows the Probes and Tiers pages list. */
@Composable
private fun TierRows(c: VpnConsole, cells: List<VpnFramework.Cell>, tier: String) {
    val d = c.decl
    d.layers.forEach { l ->
        val mine = cells.filter { it.layer == l.id && it.tier == tier }
        if (mine.isNotEmpty()) {
            Head("${l.id} ${l.label} (${mine.size}): ${VpnFramework.tally(d, mine)}")
            mine.forEach { ItemRow(c, it) }
        }
    }
}

@Composable
private fun VerdictDetail(c: VpnConsole, cells: List<VpnFramework.Cell>) {
    val d = c.decl; val p = LocalKitPalette.current
    d.selected(c.sel).forEach { m ->
        val v = VpnFramework.verdict(d, cells, m.id)
        Head("Layered verdict: ${m.id}, bottom-up, first failing layer wins")
        v.inputs.forEach { (i, value) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = 1.dp).testTag(VpnConsoleTags.input(m.id, i.id))) {
                Text(i.label, color = p.textPrimary, fontSize = KitStoreRow.caption, modifier = Modifier.weight(1f))
                Text(i.rows.joinToString(", ") { it.replace("{mesh}", m.id) }, color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(3f))
                Text(when (value) { true -> "holds"; false -> "FAILED"; null -> d.word(VpnFramework.St.UNTESTED) },
                    color = when (value) { true -> KitStoreRow.UP; false -> KitStoreRow.BAD; null -> p.textSecondary }, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold)
            }
        }
        Line("verdict ${v.id}: ${v.text}", color = ink(v.ink))
    }
}

@Composable
private fun Causes(c: VpnConsole, cells: List<VpnFramework.Cell>) {
    val d = c.decl; val p = LocalKitPalette.current
    val causes = VpnFramework.causes(d, cells)
    Head("Root causes (${causes.size}), de-duplicated")
    if (causes.isEmpty()) Line("No failing row. Rows with no reading are UNTESTED, not healthy: see the rows below.")
    causes.forEach { k ->
        val action = d.actions.firstOrNull { it.id == k.action }
        Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(VpnConsoleTags.cause(k.id))) {
            Text("${k.id}: ${k.label} (${k.rows.size} row${if (k.rows.size == 1) "" else "s"})", color = KitStoreRow.BAD, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold)
            Text(k.rows.joinToString(", "), color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
            if (k.fix.isNotBlank()) Text(k.fix, color = p.textPrimary, fontSize = KitStoreRow.caption)
            if (action != null) Row(Modifier.padding(top = KitStoreRow.tight)) {
                VpnChip(action.label, on = false, tag = VpnConsoleTags.actionArg(action.id, k.id), enabled = action.backing.isNotBlank()) { c.onAction(action, "") }
            }
        }
    }
}

@Composable
private fun Diff(c: VpnConsole, cells: List<VpnFramework.Cell>) {
    val d = c.decl; val r = c.readings
    val facts = VpnFramework.facts(d, cells, r, c.sel)
    val base = VpnFramework.decodeBaseline(c.baseline)
    Head("This run against the last run with no red row" + (base?.let { " (${VpnFramework.age(it.first, r.nowMs)})" } ?: " (none recorded yet)"))
    facts.forEach { (k, v) ->
        val was = base?.second?.get(k)
        Line("${k.padEnd(24)} $v" + if (was != null && was != v) "   (was $was)" else "", color = if (was != null && was != v) KitStoreRow.UPDATE else LocalKitPalette.current.textSecondary, mono = true)
    }
}

@Composable
private fun Actions(c: VpnConsole, page: String, skip: Set<String> = emptySet()) {
    val d = c.decl; val p = LocalKitPalette.current
    val list = d.actions.filter { page in it.pages && it.id !in skip }
    Head("Management (${list.size}); effect boundary: " + d.effects.entries.joinToString(", ") { "${it.key} ${it.value}" })
    list.forEach { a ->
        val src = if (a.source.isBlank()) null else d.source(a.source)
        val live = a.backing.isNotBlank()
        Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(VpnConsoleTags.action(a.id))) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                when (a.backing) {
                    "run:tier" -> d.tiers.forEach { t -> VpnChip("${a.label} ${t.id}", false, VpnConsoleTags.actionArg(a.id, t.id), enabled = !c.running && VpnFramework.probesFor(d, tier = t.id).isNotEmpty()) { c.onAction(a, t.id) } }
                    "run:layer" -> d.layers.forEach { l -> VpnChip("${a.label} ${l.id}", false, VpnConsoleTags.actionArg(a.id, l.id), enabled = !c.running && VpnFramework.probesFor(d, layer = l.id).isNotEmpty()) { c.onAction(a, l.id) } }
                    else -> VpnChip(if (c.running && a.backing == "run:all") "running..." else a.label, false, VpnConsoleTags.actionArg(a.id, "go"), enabled = live && !(c.running && a.backing.startsWith("run:"))) { c.onAction(a, "") }
                }
                Text("${a.effect} ${d.effects[a.effect].orEmpty()}" + (if (a.confirm) " · confirm" else ""), color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.padding(start = KitStoreRow.tight))
            }
            Text(a.what, color = p.textSecondary, fontSize = KitStoreRow.caption)
            if (!live) Text("${d.word(VpnFramework.St.NOT_PROVISIONED)}: " + (src?.missing?.ifBlank { null } ?: "declaration only, not available from the app"), color = p.textSecondary, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold)
            else if (src != null && !src.provisioned) Text("one tap ${d.word(VpnFramework.St.NOT_PROVISIONED)}: ${src.missing}", color = p.textSecondary, fontSize = KitStoreRow.caption)
            if (a.readback.isNotBlank()) Text("read back: ${a.readback}", color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun Peers(c: VpnConsole, mesh: JsonObject) {
    val d = c.decl; val p = LocalKitPalette.current
    val pd = c.peerDecl
    var sheet by remember { mutableStateOf<VpnFramework.PeerRow?>(null) }
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf<VpnPeers.Group?>(null) }
    var only1 by remember { mutableStateOf<VpnFramework.St?>(null) }
    val rows = VpnFramework.peers(d, mesh, c.readings, c.sel, c.prevTransfers)
    // the header: what declares the peers (the mesh SoT, with its sha) and what the reconciler found live
    Head(if (pd.declared) "Declared by the mesh SoT ${pd.sotFile} (${pd.schema}, sha ${pd.sotSha.take(12)}): ${pd.peers.size} peers, hub ${pd.peers.count { it.cls == "hub" }}, VMs ${pd.peers.count { it.cls == "vm" }}, devices ${pd.peers.count { it.cls == "device" && it.status != "retired" }}, retired ${pd.peers.count { it.status == "retired" }}"
        else "Mesh peer SoT not read: data/mesh_peers.json is missing or unreadable; peers are grouped by their declared role")
    if (pd.rule.isNotBlank()) Line(pd.rule)
    pd.peers.filter { it.status == "standby" }.forEach { Line("Standby, not a peer: ${it.id} (declared in the mesh SoT, no tunnel is expected)", modifier = Modifier.testTag("vpn_peers_standby")) }
    val recon = c.recon
    if (recon == null) Line("Reconciler: not read: ${c.reconWhy.ifBlank { "not read yet" }}", modifier = Modifier.testTag("vpn_peers_recon"))
    else VpnPeers.reconLines(recon).forEach { Line("Reconciler $it", color = if (it.contains("Not read")) KitStoreRow.UPDATE else p.textSecondary, modifier = Modifier.testTag("vpn_peers_recon")) }
    Line("${rows.size} peers · ${d.states.mapNotNull { s -> rows.count { it.state.name == s.id }.takeIf { it > 0 }?.let { "$it ${s.word}" } }.joinToString(" · ")}", modifier = Modifier.testTag(VpnConsoleTags.PEER_SUMMARY))
    VpnSearch(query, VpnConsoleTags.PEER_SEARCH) { query = it }
    VpnFilter(VpnPeers.Group.values().map { it.name to it.label }, group?.name, "vpn_peer_filter") { pick -> group = VpnPeers.Group.values().firstOrNull { it.name == pick } }
    VpnFilter(rows.map { it.state }.distinct().map { it.name to d.word(it) }, only1?.name, "vpn_peer_state") { pick -> only1 = VpnFramework.St.values().firstOrNull { it.name == pick } }
    d.selected(c.sel).forEach { m ->
        val mine = rows.filter { it.mesh == m.id }
        Head("Peers of ${m.id} (${mine.size}): ${m.cidr}, ${m.cidr6}, hub ${m.hubAlias} ${m.hub} / ${m.hub6}, port ${m.port}; verdict = handshake and counters only")
        VpnPeers.Group.values().forEach { g ->
            if (group != null && g != group) return@forEach
            val inG = mine.filter { VpnPeers.groupOf(it, pd) == g }.filter { (only1 == null || it.state == only1) && vpnMatches(query, it.name, it.wgIp, it.role, it.endpoint, it.fingerprint, it.allowedIps.joinToString(" ")) }
            // a declared peer no hub holds has no state: a state filter hides it
            val only = VpnPeers.declaredOnly(mine, pd, g).filter { it.meshes.containsKey(m.id) && only1 == null && vpnMatches(query, it.id, it.cls, it.status, it.note, it.meshes[m.id]?.ip4.orEmpty()) }
            if (inG.isEmpty() && only.isEmpty()) return@forEach
            Text("${g.label} (${inG.size + only.size})", color = p.accent, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag("vpn_peer_group_${m.id}_${g.name}"))
            inG.forEach { x ->
            val color = ink(d.state(x.state).ink)
            val badge = VpnPeers.badge(x, pd)
            Column(Modifier.fillMaxWidth().clickable { sheet = x }.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(VpnConsoleTags.peer(m.id, x.name))) {
                Row(Modifier.fillMaxWidth()) {
                    Text(x.name + (if (x.thisPhone) "  (this phone)" else "") + (if (badge.isNotBlank()) "  [$badge]" else ""), color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(d.word(x.state), color = color, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold)
                }
                Text("v4 ${x.wgIp.ifBlank { "-" }} · ULA ${x.allowedIps.firstOrNull { ':' in it } ?: "not in the hub's allowed IPs"} · role ${x.role.ifBlank { "-" }} · key ${x.fingerprint.ifBlank { "-" }}",
                    color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
                Text("declared ${if (x.declared) "yes" else "NO"} · present ${when (x.present) { true -> "yes"; false -> "NO"; null -> "not read" }} · endpoint ${x.endpoint.ifBlank { "-" }} · arriving via ${x.via.ifBlank { "-" }}",
                    color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
                Text("handshake ${x.ageS?.let { "${it}s ago" } ?: "none"} · rx/tx ${x.transfer.ifBlank { "-" }} · moving ${when (x.moving) { true -> "yes"; false -> "no"; null -> "one sample" }} · keepalive ${x.keepalive.ifBlank { "-" }} · allowed ${x.allowedIps.joinToString(",").ifBlank { "-" }}",
                    color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
                Text(x.evidence, color = color, fontSize = KitStoreRow.caption)
            }
            }
            only.forEach { o ->
                val f = o.meshes[m.id]
                Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag("vpn_peer_declared_${m.id}_${o.id}")) {
                    Text(o.id + (if (o.legacyCi) "  [CI identity, retiring" + (o.retireStep?.let { " (step $it)" } ?: "") + "]" else ""), color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold)
                    Text("${o.cls} · ${o.status} · v4 ${f?.ip4.orEmpty().ifBlank { "-" }} · key ${f?.fingerprint.orEmpty().ifBlank { "-" }} · declared in the mesh SoT, not in this console's peer list", color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
                    if (o.note.isNotBlank()) Text(o.note, color = p.textSecondary, fontSize = KitStoreRow.caption)
                }
            }
        }
    }
    Line("source: ${d.source("hub_wg").label} · ${VpnFramework.age(c.readings.wgAtMs, c.readings.nowMs)}")
    sheet?.let { x ->
        RSheet("vpn_peer_sheet", onDismiss = { sheet = null }) {
            RHead(x.name + " (" + x.mesh + ")")
            VpnPeers.sheet(x, pd).forEach { (k, v) -> RFact(k, v) }
        }
    }
}

@Composable
private fun Keys(c: VpnConsole, cells: List<VpnFramework.Cell>, mesh: JsonObject) {
    val d = c.decl; val p = LocalKitPalette.current
    val rows = VpnFramework.keys(d, mesh, cells, c.readings)
    var query by remember { mutableStateOf("") }
    var only by remember { mutableStateOf<VpnFramework.St?>(null) }
    val shown = rows.filter { k -> (only == null || k.state == only) && vpnMatches(query, k.label, k.fingerprint, k.fields.joinToString(" ") { it.second }) }
    Head("Keys and credentials (${rows.size}): fingerprint and status only, never a value; screenshots of this page are blocked")
    Line(d.states.mapNotNull { s -> rows.count { it.state.name == s.id }.takeIf { it > 0 }?.let { "$it ${s.word}" } }.joinToString(" · "), modifier = Modifier.testTag(VpnConsoleTags.KEY_SUMMARY))
    Line("Key age is not declared by any source; rotation is the declared field of a key, where it has one.")
    VpnSearch(query, VpnConsoleTags.KEY_SEARCH) { query = it }
    VpnFilter(rows.map { it.state }.distinct().map { it.name to d.word(it) }, only?.name, "vpn_key_state") { pick -> only = VpnFramework.St.values().firstOrNull { it.name == pick } }
    shown.forEach { k ->
        val color = ink(d.state(k.state).ink)
        Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(VpnConsoleTags.key(k.id))) {
            Row(Modifier.fillMaxWidth()) {
                Text(k.label, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(d.word(k.state), color = color, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold)
            }
            Text(k.fields.joinToString(" · ") { "${it.first}: ${it.second}" }, color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
            Text(k.evidence, color = p.textSecondary, fontSize = KitStoreRow.caption)
            Text("source: ${k.source}", color = p.textSecondary, fontSize = KitStoreRow.caption)
        }
    }
}

// ── #2468 search and filter chips, Summary, Status, Magic DNS ──

@Composable
private fun VpnSearch(query: String, tag: String, onQuery: (String) -> Unit) {
    OutlinedTextField(query, onQuery, Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH).testTag(tag), label = { Text("Search") }, singleLine = true)
}

@Composable
private fun VpnFilter(options: List<Pair<String, String>>, on: String?, tag: String, onPick: (String?) -> Unit) {
    Row(Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).horizontalScroll(rememberScrollState())) {
        VpnChip("All", on == null, "${tag}_all") { onPick(null) }
        options.forEach { (id, label) -> VpnChip(label, on == id, "${tag}_$id") { onPick(if (on == id) null else id) } }
    }
}

@Composable
private fun VpnSummary(d: VpnFramework.Decl) {
    val p = LocalKitPalette.current
    Head("Fallback order: ${d.fallbackOrder.joinToString(" > ")} (over ${d.tiers.filter { it.id !in d.fallbackOrder }.joinToString(", ") { it.id }})")
    d.tierSummary.forEach { t ->
        Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(VpnConsoleTags.summary(t.tier)).semantics(mergeDescendants = true) {}) {
            C3Card {
                Text("${t.tier}  ${t.name}", color = p.textPrimary, fontSize = KitStoreRow.title, fontWeight = FontWeight.Bold)
                Text("Transport / protocol: ${t.transport}", color = p.accent, fontSize = KitStoreRow.caption)
                Text("Carries: ${t.carries}", color = p.textSecondary, fontSize = KitStoreRow.caption)
            }
        }
    }
    Head("Notes")
    d.summaryNotes.forEach { (title, text) -> Line("$title: $text") }
}

@Composable
private fun VpnStatusBlock(c: VpnConsole, cells: List<VpnFramework.Cell>, mesh: JsonObject) {
    val d = c.decl; val r = c.readings; val p = LocalKitPalette.current
    val peers = VpnFramework.peers(d, mesh, r, c.sel, c.prevTransfers)
    Head("Path")
    VpnStatus.diagram(d, r, cells, peers, c.sel).forEachIndexed { i, n ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (i > 0) Text("|", color = p.textSecondary, fontSize = KitStoreRow.caption)
            Column(Modifier.fillMaxWidth().border(2.dp, ink(n.ink), RoundedCornerShape(8.dp)).padding(6.dp).testTag(VpnConsoleTags.node(n.id)).semantics(mergeDescendants = true) {},
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(n.label, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold)
                Text(n.sub, color = ink(n.ink), fontSize = KitStoreRow.caption)
            }
        }
    }
    Head("Telemetry per tier")
    VpnFramework.tierCards(d, cells, r, c.sel).forEach { k ->
        val carried = peers.filter { it.via == k.tier.id && it.state == VpnFramework.St.PASS }
        Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(VpnConsoleTags.telemetry(k.tier.id)).semantics(mergeDescendants = true) {}) {
            Text("${k.tier.id} ${k.tier.label}: ${k.state}", color = ink(k.ink), fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold)
            Text("peers carried ${carried.size} · newest handshake ${carried.mapNotNull { it.ageS }.minOrNull()?.let { "${it}s ago" } ?: "none"} · latency " +
                VpnStatus.latency(d, r, k.tier.id).joinToString(", ") { "${it.first} ${it.second} ms" }.ifBlank { "not probed" }, color = p.textSecondary, fontSize = KitStoreRow.caption)
            carried.forEach { Text("rx/tx ${it.name} (${it.mesh}): ${it.transfer.ifBlank { "-" }}", color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace) }
        }
    }
    Head("Telemetry per peer (${peers.size})")
    peers.forEach { x ->
        Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = 1.dp).testTag(VpnConsoleTags.telemetryPeer(x.mesh, x.name)).semantics(mergeDescendants = true) {}) {
            Text("${x.name} (${x.mesh}): ${d.word(x.state)}", color = ink(d.state(x.state).ink), fontSize = KitStoreRow.meta)
            Text("tier ${x.via.ifBlank { "-" }} · handshake ${x.ageS?.let { "${it}s ago" } ?: "none"} · rx/tx ${x.transfer.ifBlank { "-" }} · endpoint ${x.endpoint.ifBlank { "-" }} · latency " +
                VpnStatus.latency(d, r, x.via).joinToString(", ") { "${it.first} ${it.second} ms (probe of the tier, not of this peer)" }.ifBlank { "not measured" },
                color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
        }
    }
    val events = VpnStatus.events(c.events)
    Head("Fallback events (${events.size}), observed on this device")
    Column(Modifier.testTag(VpnConsoleTags.EVENTS)) {
        if (events.isEmpty()) Line("No change of carrying tier observed")
        events.forEach { Line("${VpnFramework.age(it.atMs, r.nowMs)}: ${it.from} to ${it.to}", mono = true) }
    }
}

@Composable
private fun VpnMagicDns(c: VpnConsole) {
    val d = c.decl; val p = LocalKitPalette.current
    @Composable
    fun part(id: String, title: String, lines: List<String>) {
        Column(Modifier.fillMaxWidth().testTag(VpnConsoleTags.dnsTag(id)).semantics(mergeDescendants = true) {}) {
            Head(title)
            lines.ifEmpty { listOf("none declared") }.forEach { Line(it) }
        }
    }
    part("presets", "DNS presets (declared tunnel profiles)", d.profiles.map { "${it.label}: resolvers ${it.dns.joinToString(", ")} · ${it.routing} tunnel" })
    part("resolvers", "Resolvers", d.meshes.map { "${it.id}: ${it.resolver} (hub ${it.hubAlias})" } + "All declared resolvers: ${d.resolvers.joinToString(", ")}")
    part("split", "Split DNS", c.dnsLayers.flatMap { l -> listOf("${l.label}: ${l.what}") + l.facts.map { "  ${it.label}: ${it.value}" } })
    part("search", "Search domains", d.profiles.map { "${it.label}: ${VpnDns.searchDomains(it).joinToString(", ").ifBlank { "none declared" }}" } + "Mesh zone (not a search domain): ${d.meshZone}")
    part("exit", "Exit nodes, full vs split", d.profiles.map { x ->
        "${x.label}: IPv4 ${VpnDns.exitNodes(x, v6 = false).joinToString(", ").ifBlank { "split, no exit node" }} · IPv6 ${VpnDns.exitNodes(x, v6 = true).joinToString(", ").ifBlank { "split, no exit node" }}"
    })
    part("subnet", "Subnet routers", d.profiles.flatMap { x -> VpnDns.subnetRoutes(d, x).map { "${x.label}: ${it.first} routes ${it.second}" } })
    Column(Modifier.fillMaxWidth().testTag(VpnConsoleTags.dnsTag("routes"))) {
        Head("Routes per profile")
        d.profiles.forEach { x -> x.peers.forEach { q ->
            Line("${x.label} · ${q.name} (${q.mesh}) ${q.endpoint}: ${q.routes.size} routes", color = p.textPrimary)
            Line(q.routes.joinToString(", "), mono = true)
        } }
    }
    Head("Live device DNS")
}
