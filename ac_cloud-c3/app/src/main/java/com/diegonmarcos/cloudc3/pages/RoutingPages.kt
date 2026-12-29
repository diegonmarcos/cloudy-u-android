package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.os.Bundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreDot
import com.diegonmarcos.superapp.uikit.KitStoreName
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.KitStoreRowLine
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** #2167 Test tags of the Routing pages. */
object RoutingTags {
    const val ROOT = "routing_page"
    const val HEADER = "routing_header"
    const val STAMP = "routing_stamp"
    const val RUN = "routing_run"
    const val ERRORS = "routing_errors"
    const val TOPO_TOGGLE = "routing_topo_toggle"
    const val TOPO = "routing_topo"
    const val SHEET = "routing_sheet"
    const val RETEST = "routing_retest"
    const val STAGED = "routing_staged"
    const val REVIEW = "routing_review"
    const val DIFF = "routing_diff"
    const val CONFIRM = "routing_confirm"
    const val COPY_PATCH = "routing_copy_patch"
    const val COMMIT = "routing_commit"
    const val COMMIT_STATE = "routing_commit_state"
    const val CLEAR_STAGED = "routing_clear_staged"
    const val ISSUES = "routing_issues"
    const val PIPELINE = "routing_pipeline"
    const val WRITE_PATH = "routing_write_path"
    const val STAGE = "routing_stage"
    const val STAGE_DELETE = "routing_stage_delete"
    const val ADD = "routing_add"
    fun row(key: String) = "routing_row_$key"
    fun filter(id: String) = "routing_filter_$id"
    fun field(id: String) = "routing_field_$id"
    fun zone(id: String) = "routing_zone_$id"
}

/** Where a change goes: said on the page, never hidden. */
const val WRITE_PATH_NOTE = "Edits change the DECLARATION only, never the live server. Commit sends the change list (never a patch) to the c3 API, which starts a CI workflow that re-plans it on the declaration this build was made from and refuses it if those files moved; the app holds no GitHub credential. A delete is not committed (Copy patch). DNS is commit only: applying it is a separate confirmed step outside this app. Caddy deploys only through Ship, behind its validate gate."

/** What the Routing tab shows for each of its four pages. */
class RoutingFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val kind = remember { runCatching { RoutingModel.Kind.valueOf(arguments?.getString(ARG_KIND).orEmpty()) }.getOrDefault(RoutingModel.Kind.PUBLIC) }
        val ctx = LocalContext.current.applicationContext
        // #2171 the Topology tab draws ONLY the topology section of the page (the same TopoDiagram over the same builders), nothing else of it
        if (remember { arguments?.getBoolean(ARG_TOPO_ONLY) == true }) { RoutingTopoOnly(kind); return }
        // the report of all four Routing pages: loads what has not run yet (or keeps the cached run, marked with its as-of), then reads exactly what the pages hold
        val report = rememberReport(RoutingReport.KIND) { routingReport(ctx) }
        Column(Modifier.fillMaxSize()) {
            ReportBar(report, Modifier.padding(horizontal = KitStoreRow.padH))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (kind) {
                    RoutingModel.Kind.PUBLIC -> {
                        val rows = remember { RoutingReport.publicRows() }
                        val decl = remember { Declarations.routingDecl }
                        ProbeTablePage(kind, rows, RoutingProbeStore.publicStore, SystemRoutingIo, topology = { res -> RoutingReport.publicTopology(decl, rows, res) })
                    }
                    RoutingModel.Kind.PRIVATE -> {
                        val rows = remember { RoutingReport.privateRows() }
                        val vd = remember { VpnFramework.parse(Declarations.vpnFramework) }
                        ProbeTablePage(kind, rows, RoutingProbeStore.privateStore, SystemRoutingIo, topology = { res -> RoutingReport.privateTopology(vd, rows, res) })
                    }
                    RoutingModel.Kind.DNS -> DnsPage(Declarations.routingDecl, ctx)
                    RoutingModel.Kind.CADDY -> CaddyPage(Declarations.routingDecl, ctx)
                }
            }
        }
    }

    companion object {
        private const val ARG_KIND = "routing_kind"
        private const val ARG_TOPO_ONLY = "routing_topo_only"
        fun newInstance(kind: RoutingModel.Kind) = RoutingFragment().apply { arguments = Bundle().apply { putString(ARG_KIND, kind.name) } }
        /** #2171 the topology section of the [kind] page alone (Topology > Routing). */
        fun topology(kind: RoutingModel.Kind) = newInstance(kind).apply { arguments!!.putBoolean(ARG_TOPO_ONLY, true) }
    }
}

/** #2171 the topology section of one Routing page on its own: the page's own TopoDiagram builders, no table (Public and Private probe once when never run, as the page does). */
@Composable
internal fun RoutingTopoOnly(kind: RoutingModel.Kind) {
    val decl = remember { Declarations.routingDecl }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(RoutingTags.ROOT)) {
        when (kind) {
            RoutingModel.Kind.PUBLIC -> {
                val rows = remember { RoutingReport.publicRows() }
                val store = RoutingProbeStore.publicStore
                LaunchedEffect(Unit) { if (store.asOfMs.value == 0L && rows.isNotEmpty() && !store.running.value) store.run(rows, SystemRoutingIo) }
                TopoDiagram(RoutingReport.publicTopology(decl, rows, store.results.toMap()), RoutingTags.TOPO)
            }
            RoutingModel.Kind.PRIVATE -> {
                val rows = remember { RoutingReport.privateRows() }
                val vd = remember { VpnFramework.parse(Declarations.vpnFramework) }
                val store = RoutingProbeStore.privateStore
                LaunchedEffect(Unit) { if (store.asOfMs.value == 0L && rows.isNotEmpty() && !store.running.value) store.run(rows, SystemRoutingIo) }
                TopoDiagram(RoutingReport.privateTopology(vd, rows, store.results.toMap()), RoutingTags.TOPO)
            }
            RoutingModel.Kind.DNS -> { TopoDiagram(RoutingTopo.dnsTopology(decl.dns), RoutingTags.TOPO); NetMapSection() }
            RoutingModel.Kind.CADDY -> { TopoDiagram(RoutingTopo.caddyTopology(decl.caddy), RoutingTags.TOPO); NetMapSection() }
        }
    }
}

/** The blocks of a detail sheet as the report builders give them ([RoutingReport]): the page and the report draw the same fields. */
@Composable
internal fun SheetSections(sections: List<RoutingReport.Sec>) {
    val p = LocalKitPalette.current
    sections.forEach { s ->
        if (s.title.isNotBlank()) RHead(s.title)
        s.facts.forEach { f -> RFact(f.key, f.value, if (f.tone < 0) p.textPrimary else toneColor(f.tone, p.textPrimary)) }
        if (s.code.isNotBlank()) Text(s.code, color = p.textPrimary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace,
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.gap).testTag("routing_caddyfile"))
        if (s.note.isNotBlank()) RCap(s.note, color = if (s.facts.isEmpty() && s.code.isBlank()) KitStoreRow.UPDATE else p.textSecondary)
    }
}

// ───────────────────────── Public and Private: one probed table ─────────────────────────

private fun verdictTone(v: RoutingModel.Verdict, r: RoutingModel.Result?): Int = RoutingReport.verdictTone(v, r)

private fun matches(filter: String, row: RoutingModel.Row, r: RoutingModel.Result?): Boolean = when (filter) {
    "auth" -> row.gated == true
    "open" -> row.gated == false
    "mismatch" -> RoutingModel.verdict(row, r).let { it == RoutingModel.Verdict.LEAK || it == RoutingModel.Verdict.STRICTER }
    "down" -> r?.observed == RoutingModel.Observed.DOWN
    else -> true
}

/**
 * Network > Routing > Public and > Private (#2167): ONE table of every endpoint (Public: Public Auth and Public Open merged, with the auth/open column), pinged
 * from the phone with no credential, every row, parallel and bounded; per row the HTTP status, latency, TLS days left, the gate as declared and as observed,
 * and when it was checked. Cache first: the last run is shown with its "as of" and Run refreshes it. The topology section is this page's own drawing.
 */
@Composable
fun ProbeTablePage(
    kind: RoutingModel.Kind, rows: List<RoutingModel.Row>, store: RoutingProbeStore, io: RoutingIo, autoRunWhenNever: Boolean = true,
    now: () -> Long = com.diegonmarcos.cloudc3.cloud.C3Clock::nowMs, topology: (Map<String, RoutingModel.Result>) -> List<TopoLayer>,
) {
    val p = LocalKitPalette.current
    val scope = rememberCoroutineScope()
    var filter by remember(kind) { mutableStateOf("all") }
    var open by remember(kind) { mutableStateOf<RoutingModel.Row?>(null) }
    var topoOpen by remember(kind) { mutableStateOf(true) }
    LaunchedEffect(kind) { if (autoRunWhenNever && store.asOfMs.value == 0L && rows.isNotEmpty() && !store.running.value) store.run(rows, io, now = now) }
    val results = store.results.toMap()
    val tally = RoutingModel.tally(rows, results)
    val shown = rows.filter { matches(filter, it, results[it.key]) }
    val errors = results.values.filter { it.error.isNotBlank() }.groupBy { it.error.substringBefore(':') }.entries.sortedByDescending { it.value.size }
    val title = if (kind == RoutingModel.Kind.PUBLIC) "Public" else "Private"
    LazyColumn(Modifier.fillMaxSize().testTag(RoutingTags.ROOT)) {
        item("header") {
            Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.padV).testTag(RoutingTags.HEADER)) {
                Text("$title: ${rows.size} endpoints, ${tally.probed} probed", color = p.textPrimary, fontSize = KitStoreRow.title, fontWeight = FontWeight.Bold)
                Text(
                    if (store.running.value) "probing ${store.done.value} of ${store.total.value}..."
                    else "as of ${RoutingModel.ago(store.asOfMs.value, now())} (${RK.at(store.asOfMs.value)})" + if (store.asOfMs.value > 0) ", cached until Run" else ", not run yet",
                    color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.testTag(RoutingTags.STAMP),
                )
                Text(
                    if (kind == RoutingModel.Kind.PUBLIC) "as declared ${tally.match}, declared gated but OPEN ${tally.leak}, declared open but gated ${tally.stricter}, down ${tally.down}"
                    else "answered ${results.values.count { it.observed != RoutingModel.Observed.DOWN }}, down ${tally.down} (a mesh name answers only from the mesh)",
                    color = if (tally.leak > 0) KitStoreRow.BAD else p.textSecondary, fontSize = KitStoreRow.caption,
                )
                if (errors.isNotEmpty()) Text("errors: " + errors.take(3).joinToString("; ") { "${it.key} x${it.value.size}" }, color = KitStoreRow.UPDATE, fontSize = KitStoreRow.caption, modifier = Modifier.testTag(RoutingTags.ERRORS))
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RButton(if (store.running.value) "running" else if (store.asOfMs.value > 0) "Refresh" else "Run", RoutingTags.RUN, enabled = !store.running.value) { scope.launch { store.run(rows, io, now = now) } }
                    RPill("All ${rows.size}", filter == "all", RoutingTags.filter("all")) { filter = "all" }
                    if (kind == RoutingModel.Kind.PUBLIC) {
                        RPill("Auth ${rows.count { it.gated == true }}", filter == "auth", RoutingTags.filter("auth")) { filter = "auth" }
                        RPill("Open ${rows.count { it.gated == false }}", filter == "open", RoutingTags.filter("open")) { filter = "open" }
                        RPill("Mismatch ${tally.leak + tally.stricter}", filter == "mismatch", RoutingTags.filter("mismatch")) { filter = "mismatch" }
                    }
                    RPill("Down ${tally.down}", filter == "down", RoutingTags.filter("down")) { filter = "down" }
                }
            }
        }
        item("topo") {
            Column {
                Text((if (topoOpen) "\u25BE " else "\u25B8 ") + "Topology", color = p.accent, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).clickable { topoOpen = !topoOpen }.testTag(RoutingTags.TOPO_TOGGLE))
                if (topoOpen) TopoDiagram(topology(results), RoutingTags.TOPO)
            }
        }
        items(shown, key = { it.key }) { row ->
            val r = results[row.key]
            val v = RoutingModel.verdict(row, r)
            val tone = verdictTone(v, r)
            KitStoreRowLine(Modifier.testTag(RoutingTags.row(row.key)), onClick = { open = row }) {
                KitStoreDot(when (tone) { 3 -> "\u26A0"; 2 -> "\u25D0"; 1 -> "\u2713"; else -> "\u00B7" }, toneColor(tone, p.textSecondary))
                Column(Modifier.weight(1f)) {
                    KitStoreName(row.name, color = p.textPrimary)
                    KitStoreCaption(
                        (if (kind == RoutingModel.Kind.PUBLIC) "${RoutingModel.authColumn(row)} ${row.auth} | " else "") + row.host + " | " +
                            (r?.let { "observed ${it.observed.word}" } ?: "not probed") + (r?.let { " | ${v.word}" } ?: "") + (r?.let { " | ${RoutingModel.ago(it.atMs, now())}" } ?: ""),
                        color = p.textSecondary, mono = true,
                    )
                }
                Column {
                    KitStoreCaption(r?.status?.toString() ?: (if (r?.observed == RoutingModel.Observed.NONE) "tcp" else "-"), color = toneColor(tone, p.textSecondary))
                    KitStoreCaption((r?.ms?.let { "$it ms" } ?: "-") + (r?.tlsDays?.let { " | tls ${RoutingModel.tlsText(it)}" } ?: ""), color = p.textSecondary)
                }
            }
        }
        if (shown.isEmpty()) item("empty") { RCap("no row matches this filter", tag = "routing_empty") }
    }
    open?.let { row ->
        RSheet(RoutingTags.SHEET, onDismiss = { open = null }) {
            val r = results[row.key]
            val v = RoutingModel.verdict(row, r)
            RHead(row.name)
            SheetSections(RoutingReport.probeSheet(row, r, now()))
            Row(Modifier.padding(horizontal = KitStoreRow.padH)) {
                RButton("Re-test", RoutingTags.RETEST) { scope.launch { store.retest(row, io, now = now) } }
            }
        }
    }
}

// ───────────────────────── staging: the panel, the diff, the pipeline ─────────────────────────

/** The staged changes of the DNS page and of the Caddy page: kept for the process, so leaving the page does not lose them. */
object RoutingStaged {
    val dns = mutableStateListOf<DeclEdit.Change>()
    val caddy = mutableStateListOf<DeclEdit.Change>()
}

/** #2468 The commits sent from these pages (kept for the process): each dispatched batch and the last pipeline read of it. */
object RoutingCommits {
    val sent = mutableStateListOf<DeclCommit.Sent>()
    val state = mutableStateMapOf<String, DeclCommit.Pipeline>()
    var last by mutableStateOf<List<DeclEdit.Change>>(emptyList())
    var busy by mutableStateOf(false)

    /** One dispatch per target; the server holds the GitHub token. A failed dispatch is shown with the API's own first line. */
    suspend fun commit(ctx: Context, decl: DeclEdit.Decl, changes: List<DeclEdit.Change>) {
        busy = true
        var ok = true
        DeclCommit.batches(decl, changes).forEach { b ->
            val id = "c3-${com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()}-${b.target}"
            val s = DeclCommit.Sent(b.target, b.repo, b.workflow, id)
            val out = withContext(Dispatchers.IO) {
                com.diegonmarcos.cloudc3.cloud.OpsClient.dispatchShip(DeclCommit.body(b, id), "commit ${b.target}", com.diegonmarcos.cloudc3.cloud.C3Bearer.token(ctx.applicationContext))
            }
            sent.add(s)
            state[id] = if (out is com.diegonmarcos.cloudc3.cloud.OpsOutcome.Failed) {
                ok = false
                DeclCommit.Pipeline(false, false, "${b.target}: not sent (${out.kind.name}): ${out.message.lineSequence().first().take(160)}")
            } else DeclCommit.Pipeline(null, null, "${b.target}: dispatched, read the pipeline for its state")
        }
        if (ok) last = changes
        busy = false
    }

    suspend fun read() {
        sent.toList().filter { state[it.requestId]?.committed != false }.forEach { s ->
            state[s.requestId] = DeclCommit.read(s) { com.diegonmarcos.cloudc3.cloud.C3Http.get(it, accept = "application/vnd.github+json") }
        }
    }
}

/** The latest Ship run, read from the c3 API (the pipeline a committed declaration goes through), or why it could not be read. */
class PipelineState {
    var line by mutableStateOf("not read")
    var atMs by mutableStateOf(0L)
    var busy by mutableStateOf(false)

    suspend fun read(ctx: Context) {
        busy = true
        line = when (val r = ApiFleetLive(ctx.applicationContext).get("/ship/progress?limit=1")) {
            is FleetLive.Result.Body -> ShipProgress.parse(r.text)?.runs?.firstOrNull()?.let { run ->
                "Ship #${run.number}: ${run.status}${if (run.conclusion.isNotBlank()) " / ${run.conclusion}" else ""}, ${run.sha.take(8)}"
            } ?: "the c3 API answered no Ship run"
            is FleetLive.Result.Failed -> "not read: ${r.why}"
        }
        atMs = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        busy = false
    }

    companion object { val shared = PipelineState() }
}

/** The staged-changes bar of a page: what is staged, the validation, the diff behind a review, the confirmation, the copyable patch and the pipeline. */
@Composable
internal fun StagedPanel(decl: DeclEdit.Decl, staged: androidx.compose.runtime.snapshots.SnapshotStateList<DeclEdit.Change>, chain: List<DeclEdit.ChainStep>, ctx: Context, onLiveRefresh: () -> Unit) {
    val p = LocalKitPalette.current
    val scope = rememberCoroutineScope()
    var review by remember { mutableStateOf(false) }
    var confirmed by remember { mutableStateOf(false) }
    val changes = staged.toList()
    val plan = remember(changes) { if (changes.isEmpty()) null else DeclEdit.plan(decl, changes) }
    if (plan == null) return
    Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.padV).testTag(RoutingTags.STAGED)) {
        Text("${changes.size} staged change(s) to the declaration" + (if (plan.issues.any { it.error }) ", ${plan.issues.count { it.error }} refused" else ", valid"), color = if (plan.issues.any { it.error }) KitStoreRow.BAD else KitStoreRow.UP,
            fontSize = KitStoreRow.title, fontWeight = FontWeight.Bold)
        plan.summary.forEach { RCap("+ $it", mono = true, pad = false) }
        RoutingCommits.sent.takeLast(4).forEach { s -> RCap(RoutingCommits.state[s.requestId]?.line.orEmpty(), mono = true, pad = false, tag = RoutingTags.COMMIT_STATE + "_" + s.target) }
        Row {
            RButton("Review diff", RoutingTags.REVIEW) { review = true; confirmed = false }
            RButton("Clear", RoutingTags.CLEAR_STAGED) { staged.clear() }
        }
    }
    if (review) RSheet(RoutingTags.DIFF, onDismiss = { review = false }) {
        RHead("Review: the exact diff of the declaration")
        if (plan.issues.isNotEmpty()) {
            RHead("Validation (${plan.issues.count { it.error }} refused, ${plan.issues.count { !it.error }} noted)", RoutingTags.ISSUES)
            plan.issues.forEach { RCap((if (it.error) "REFUSED " else "note ") + it.target + ": " + it.message, color = if (it.error) KitStoreRow.BAD else KitStoreRow.UPDATE) }
        }
        if (plan.ok) {
            Text(plan.patchText(), color = p.textPrimary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace, modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.gap).testTag(RoutingTags.DIFF + "_text"))
            RPill(if (confirmed) "\u2611 I confirm: this edits the declaration files above, not the live server" else "\u2610 I confirm: this edits the declaration files above, not the live server", confirmed, RoutingTags.CONFIRM) { confirmed = !confirmed }
            val refusal = DeclCommit.refusal(decl, changes)
            Row(Modifier.padding(horizontal = KitStoreRow.padH)) {
                RButton(if (RoutingCommits.busy) "sending" else "Commit", RoutingTags.COMMIT, enabled = confirmed && refusal == null && !RoutingCommits.busy && RoutingCommits.last != changes) {
                    scope.launch { RoutingCommits.commit(ctx, decl, changes) }
                }
                RButton("Copy patch", RoutingTags.COPY_PATCH, enabled = confirmed) { RKAndroid.copy(ctx, "patch", plan.patchText()) }
            }
            refusal?.let { RCap("no Commit: $it", color = KitStoreRow.UPDATE) }
        } else RCap("no patch while a change is refused or nothing differs", color = KitStoreRow.BAD)
        RHead("Where it goes")
        RCap(WRITE_PATH_NOTE, tag = RoutingTags.WRITE_PATH)
        RoutingCommits.sent.takeLast(4).forEach { s ->
            val st = RoutingCommits.state[s.requestId]
            RCap((st?.line ?: s.target) + st?.url?.takeIf { it.isNotBlank() }?.let { " | $it" }.orEmpty(), mono = true, tag = "routing_commit_line_${s.target}")
        }
        RHead("Pipeline after the commit", RoutingTags.PIPELINE)
        chain.forEachIndexed { n, c -> RCap("${n + 1}. ${c.step}: ${c.what} (${c.file})", mono = false) }
        val pipe = PipelineState.shared
        RCap("latest Ship run: ${pipe.line}" + if (pipe.atMs > 0) ", read ${RK.at(pipe.atMs)}" else "")
        Row(Modifier.padding(horizontal = KitStoreRow.padH)) {
            RButton(if (pipe.busy) "reading" else "Read pipeline", "routing_read_pipeline", enabled = !pipe.busy) { scope.launch { RoutingCommits.read(); pipe.read(ctx) } }
            RButton("Refresh live answers", "routing_refresh_live") { onLiveRefresh() }
        }
    }
}

// ───────────────────────── DNS ─────────────────────────

/** The live answers beside the declared values: the device's own resolver for A and AAAA, the c3 API's Cloudflare read for the rest; the real error per name. */
class DnsLiveStore {
    val answers = mutableStateMapOf<String, List<String>>()
    val why = mutableStateMapOf<String, String>()
    val running = mutableStateOf(false)
    val asOf = mutableStateOf(0L)
    val apiWhy = mutableStateOf("")

    suspend fun run(records: List<DeclEdit.Record>, api: List<FleetModel.DnsRecord>?, apiError: String, resolve: suspend (String, String) -> Result<List<String>>) {
        if (running.value) return
        running.value = true
        apiWhy.value = apiError
        try {
            coroutineScope {
                val gate = Semaphore(8)
                records.filter { it.type.uppercase() in setOf("A", "AAAA") && !it.fqdn.startsWith("*") }.map { r ->
                    async {
                        val res = gate.withPermit { resolve(r.fqdn, r.type) }
                        res.onSuccess { answers[r.id] = it; why.remove(r.id) }.onFailure { answers.remove(r.id); why[r.id] = "${it.javaClass.simpleName}: ${it.message.orEmpty()}".trim() }
                    }
                }.forEach { it.await() }
            }
            if (api != null) records.filter { it.type.uppercase() !in setOf("A", "AAAA") }.forEach { r ->
                val name = r.fqdn
                val hit = api.filter { it.name.equals(name, true) && it.type.equals(r.type, true) }.map { it.content }
                answers[r.id] = hit; why.remove(r.id)
            }
            asOf.value = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        } finally {
            running.value = false
        }
    }

    companion object { val shared = DnsLiveStore() }
}

/** One read of the live DNS answers: the device's resolver for A and AAAA, the c3 API's Cloudflare read for the rest (the DNS page's Refresh live, and the report's load). */
internal suspend fun refreshDnsLive(ctx: Context, dns: DeclEdit.Dns, live: DnsLiveStore = DnsLiveStore.shared) {
    val api = ApiFleetLive(ctx)
    var list: List<FleetModel.DnsRecord>? = null
    var err = ""
    when (val r = api.get("/cloud-data/cloudflare-dns")) {
        is FleetLive.Result.Body -> list = FleetModel.parseLiveDns(r.text)
        is FleetLive.Result.Failed -> err = "c3 API Cloudflare read: ${r.why}"
    }
    live.run(dns.records, list, err, ::systemResolve)
}

/** Waits (at most [maxMs]) for a run that is already in flight, so the report never reads a table half-filled. */
private suspend fun awaitIdle(running: androidx.compose.runtime.State<Boolean>, maxMs: Long = 120_000L) {
    var waited = 0L
    while (running.value && waited < maxMs) { kotlinx.coroutines.delay(200); waited += 200 }
}

/**
 * The Routing report of the phone: loads what no page has run yet (every table is probed once, the live DNS answers are read once), keeps what a page
 * already holds (the cached run, its as-of printed), and builds the report from the very stores and rows the pages draw.
 */
internal suspend fun routingReport(ctx: Context): String {
    val decl = Declarations.routingDecl
    val pub = RoutingReport.publicRows()
    val priv = RoutingReport.privateRows()
    val cad = RoutingReport.caddyRows(decl.caddy)
    val live = DnsLiveStore.shared
    listOf(RoutingProbeStore.publicStore to pub, RoutingProbeStore.privateStore to priv, RoutingProbeStore.caddyStore to cad).forEach { (store, rows) ->
        awaitIdle(store.running)
        if (store.asOfMs.value == 0L && rows.isNotEmpty()) store.run(rows, SystemRoutingIo)
    }
    awaitIdle(live.running)
    if (live.asOf.value == 0L) refreshDnsLive(ctx, decl.dns, live)
    return RoutingReport.build(RoutingReport.In(
        com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs(), decl, VpnFramework.parse(Declarations.vpnFramework),
        pub, RoutingProbeStore.publicStore.results.toMap(), RoutingProbeStore.publicStore.asOfMs.value,
        priv, RoutingProbeStore.privateStore.results.toMap(), RoutingProbeStore.privateStore.asOfMs.value,
        live.answers.toMap(), live.why.toMap(), live.asOf.value, live.apiWhy.value,
        cad, RoutingProbeStore.caddyStore.results.toMap(), RoutingProbeStore.caddyStore.asOfMs.value,
        RoutingStaged.dns.toList(), RoutingStaged.caddy.toList(),
    ))
}

private suspend fun systemResolve(fqdn: String, type: String): Result<List<String>> = withContext(Dispatchers.IO) {
    runCatching {
        val all = java.net.InetAddress.getAllByName(fqdn).toList()
        when (type.uppercase()) {
            "A" -> all.filterIsInstance<java.net.Inet4Address>().map { it.hostAddress.orEmpty() }
            "AAAA" -> all.filterIsInstance<java.net.Inet6Address>().map { it.hostAddress.orEmpty() }
            else -> emptyList()
        }
    }
}

@Composable
internal fun DnsPage(decl: DeclEdit.Decl, ctx: Context) {
    val p = LocalKitPalette.current
    val scope = rememberCoroutineScope()
    val live = DnsLiveStore.shared
    val dns = decl.dns
    val staged = RoutingStaged.dns
    var sheet by remember { mutableStateOf<DeclEdit.Record?>(null) }
    var addZone by remember { mutableStateOf<DeclEdit.Zone?>(null) }
    var settingSheet by remember { mutableStateOf<DeclEdit.Setting?>(null) }
    var topoOpen by remember { mutableStateOf(true) }
    suspend fun refreshLive() = refreshDnsLive(ctx, dns, live)
    LaunchedEffect(Unit) { if (live.asOf.value == 0L) refreshLive() }
    val drifts = RoutingReport.drifts(dns, live.answers.toMap())
    val nDrift = drifts.values.count { it == DeclEdit.Drift.DRIFT }
    LazyColumn(Modifier.fillMaxSize().testTag(RoutingTags.ROOT)) {
        item("header") {
            Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.padV).testTag(RoutingTags.HEADER)) {
                Text("DNS declarations: ${dns.zones.size} zones, ${dns.records.size} records (${dns.records.count { it.origin == "declared" }} declared, ${dns.records.count { it.origin == "derived" }} derived by the engine)", color = p.textPrimary, fontSize = KitStoreRow.title, fontWeight = FontWeight.Bold)
                Text("sources: " + decl.sources.entries.joinToString(", ") { "${it.key} ${it.value.take(8)}" }, color = p.textSecondary, fontSize = KitStoreRow.caption)
                Text(if (live.running.value) "reading live answers..." else "live answers as of ${RoutingModel.ago(live.asOf.value, com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs())}; drift ${nDrift}, not read ${drifts.values.count { it == DeclEdit.Drift.NOT_READ }}" , color = if (nDrift > 0) KitStoreRow.UPDATE else p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.testTag(RoutingTags.STAMP))
                if (live.apiWhy.value.isNotBlank()) Text(live.apiWhy.value, color = KitStoreRow.UPDATE, fontSize = KitStoreRow.caption, modifier = Modifier.testTag(RoutingTags.ERRORS))
                Text("Edits stage the diff of the declaration; nothing touches the live server.", color = p.textSecondary, fontSize = KitStoreRow.caption)
                Row { RButton(if (live.running.value) "reading" else "Refresh live", RoutingTags.RUN, enabled = !live.running.value) { scope.launch { refreshLive() } } }
            }
        }
        item("staged") { StagedPanel(decl, staged, dns.zones.firstOrNull()?.chain.orEmpty(), ctx) { scope.launch { refreshLive() } } }
        item("topo") {
            Column {
                Text((if (topoOpen) "\u25BE " else "\u25B8 ") + "Topology: resolver chain, zones, records, targets", color = p.accent, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).clickable { topoOpen = !topoOpen }.testTag(RoutingTags.TOPO_TOGGLE))
                if (topoOpen) {
                    TopoDiagram(RoutingTopo.dnsTopology(dns), RoutingTags.TOPO)
                    NetMapSection()
                }
            }
        }
        item("settings") {
            Column {
                RHead("Resolver settings (${dns.settings.size})")
                dns.settings.forEach { s ->
                    KitStoreRowLine(Modifier.testTag("routing_setting_${s.id}"), onClick = { settingSheet = s }) {
                        Column(Modifier.weight(1f)) {
                            KitStoreName(s.label, color = p.textPrimary)
                            KitStoreCaption("${s.source} | ${s.note.ifBlank { s.file.substringAfter(':') }}", color = p.textSecondary, mono = true)
                        }
                        KitStoreCaption(s.value, color = p.textPrimary, mono = true)
                    }
                }
            }
        }
        dns.zones.forEach { z ->
            val recs = dns.records.filter { it.zone == z.id }
            item("zone_${z.id}") {
                Column(Modifier.padding(top = KitStoreRow.gap).testTag(RoutingTags.zone(z.id))) {
                    RHead("${z.name}: ${z.server}, ${z.kind}, ${recs.size} records (${z.declared} declared)" + (z.ttl?.let { ", ttl $it" } ?: ""))
                    RCap("source ${z.sourceFile}" + if (z.generatedFile.isNotBlank()) " -> generated ${z.generatedFile}" else "", mono = true)
                    Row(Modifier.padding(horizontal = KitStoreRow.padH)) { RButton("Add record", RoutingTags.ADD + "_" + z.id) { addZone = z } }
                }
            }
            items(recs, key = { it.id }) { r ->
                val d = drifts[r.id] ?: DeclEdit.Drift.NOT_READ
                val tone = when (d) { DeclEdit.Drift.MATCH -> 1; DeclEdit.Drift.DRIFT -> 3; else -> 0 }
                val stagedHere = staged.any { it.target == r.id }
                KitStoreRowLine(Modifier.testTag(RoutingTags.row(r.id)), onClick = { sheet = r }) {
                    KitStoreDot(if (stagedHere) "\u270E" else when (tone) { 1 -> "\u2713"; 3 -> "\u26A0"; else -> "\u00B7" }, toneColor(tone, p.textSecondary))
                    Column(Modifier.weight(1f)) {
                        KitStoreName("${r.name}  ${r.type}", color = p.textPrimary)
                        KitStoreCaption("${r.value} | ttl ${r.ttl ?: "-"} | ${r.origin}", color = p.textSecondary, mono = true)
                        KitStoreCaption("live " + (live.answers[r.id]?.joinToString(", ")?.ifBlank { "no answer" } ?: live.why[r.id]?.let { "not read: $it" } ?: "not read"), color = toneColor(tone, p.textSecondary), mono = true)
                    }
                    KitStoreCaption(d.word, color = toneColor(tone, p.textSecondary))
                }
            }
        }
    }
    sheet?.let { r ->
        val z = dns.zones.firstOrNull { it.id == r.zone }
        RecordSheet(decl, r, z, drifts[r.id] ?: DeclEdit.Drift.NOT_READ, live.answers[r.id], live.why[r.id], staged, onDismiss = { sheet = null })
    }
    addZone?.let { z -> AddRecordSheet(decl, z, staged, onDismiss = { addZone = null }) }
    settingSheet?.let { s -> SettingSheet(s, staged, onDismiss = { settingSheet = null }) }
}

/** The former DNS & Caddy page (net_dns: the graph and the table of the DNS and Caddy layer), kept whole inside the topology section of the two Routing pages that carry it. */
@Composable
private fun NetMapSection() {
    var open by remember { mutableStateOf(false) }
    val p = LocalKitPalette.current
    val ctx = LocalContext.current
    Text((if (open) "\u25BE " else "\u25B8 ") + "DNS & Caddy map (graph and table, the former net_dns page)", color = p.accent, fontSize = KitStoreRow.meta,
        modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).clickable { open = !open }.testTag("routing_netmap_toggle"))
    if (open) Box(Modifier.fillMaxWidth().height(480.dp).testTag("routing_netmap")) {
        val viewers = remember { NetGraph.parseViewers(Declarations.opsMaps) }
        val prefs = remember { NetViewerPrefs(ctx.applicationContext) }
        NetViewerScreen("net_dns", viewers, prefs,
            table = { focus -> OpsMapBody(NetPages.mapOf("dns").orEmpty(), focus) },
            graph = { openTable -> NetGraphHost("net_dns", viewers) { n -> openTable(n) } })
    }
}

@Composable
private fun RecordSheet(decl: DeclEdit.Decl, r: DeclEdit.Record, z: DeclEdit.Zone?, d: DeclEdit.Drift, live: List<String>?, liveWhy: String?, staged: androidx.compose.runtime.snapshots.SnapshotStateList<DeclEdit.Change>, onDismiss: () -> Unit) {
    val p = LocalKitPalette.current
    val editable = r.edit != null
    val hickory = z?.server == "hickory"
    val inputs = remember(r.id) {
        mutableStateMapOf<String, String>().also { m ->
            if (hickory) { m["name"] = r.name; m["type"] = r.type; m["value"] = r.value }
            else r.fields.filter { !it.first.startsWith("_") }.forEach { (k, v) -> m[k] = v.trim().let { t -> if (t.startsWith("\"") && t.endsWith("\"") && t.length >= 2) t.substring(1, t.length - 1) else t } }
        }
    }
    RSheet(RoutingTags.SHEET, onDismiss) {
        RHead("${r.name} ${r.type}  (${z?.name.orEmpty()})")
        SheetSections(RoutingReport.recordSheet(r, z, d, live, liveWhy))
        if (editable) {
            RHead("Edit the declaration (stages a diff, never the live server)")
            inputs.keys.sorted().forEach { k -> RField(k, inputs[k].orEmpty(), RoutingTags.field(k)) { inputs[k] = it } }
            Row(Modifier.padding(horizontal = KitStoreRow.padH)) {
                RButton("Stage change", RoutingTags.STAGE) {
                    val changed = inputs.filter { (k, v) -> if (hickory) v != (when (k) { "name" -> r.name; "type" -> r.type; else -> r.value }) else v != (r.fields.firstOrNull { it.first == k }?.second?.trim()?.removeSurrounding("\"") ?: "") }
                    staged.removeAll { it.target == r.id }
                    if (changed.isNotEmpty()) staged.add(DeclEdit.Change(DeclEdit.Kind.RECORD_SET, r.id, changed.toMap()))
                    onDismiss()
                }
                if (r.edit?.onlyChange != true) RButton("Stage removal", RoutingTags.STAGE_DELETE) {
                    staged.removeAll { it.target == r.id }
                    staged.add(DeclEdit.Change(DeclEdit.Kind.RECORD_DELETE, r.id))
                    onDismiss()
                }
            }
        } else RCap("not editable here: a derived record comes from the engine; change the declaration it derives from", color = p.textSecondary)
    }
}

@Composable
private fun AddRecordSheet(decl: DeclEdit.Decl, z: DeclEdit.Zone, staged: androidx.compose.runtime.snapshots.SnapshotStateList<DeclEdit.Change>, onDismiss: () -> Unit) {
    val hickory = z.server == "hickory"
    val lists = remember { decl.dns.records.filter { it.zone == z.id && it.list.isNotBlank() && it.edit?.onlyChange != true }.map { it.list }.distinct().filter { it in setOf("a_records", "cname_records", "txt_records") } }
    var list by remember { mutableStateOf(lists.firstOrNull().orEmpty()) }
    val inputs = remember(list) {
        mutableStateMapOf<String, String>().also { m ->
            if (hickory) { m["name"] = ""; m["type"] = "A"; m["value"] = "" }
            else decl.dns.records.firstOrNull { it.zone == z.id && it.list == list }?.fields?.map { it.first }?.filter { !it.startsWith("_") }?.forEach { m[it] = "" }
        }
    }
    RSheet(RoutingTags.SHEET + "_add", onDismiss) {
        RHead("Add a record to ${z.name} (stages a diff of ${z.sourceFile.substringAfterLast('/')})")
        if (!hickory) Row(Modifier.padding(horizontal = KitStoreRow.padH)) { lists.forEach { l -> RPill(l, l == list, "routing_list_$l") { list = l } } }
        if (hickory) Row(Modifier.padding(horizontal = KitStoreRow.padH)) { listOf("A", "AAAA", "CNAME", "TXT").forEach { t -> RPill(t, inputs["type"] == t, "routing_type_$t") { inputs["type"] = t } } }
        inputs.keys.sorted().filter { !hickory || it != "type" }.forEach { k -> RField(k, inputs[k].orEmpty(), RoutingTags.field(k)) { inputs[k] = it } }
        Row(Modifier.padding(horizontal = KitStoreRow.padH)) {
            RButton("Stage addition", RoutingTags.STAGE) {
                staged.add(DeclEdit.Change(DeclEdit.Kind.RECORD_ADD, z.id, inputs.filter { it.value.isNotBlank() }.toMap() + (if (hickory) emptyMap() else mapOf("list" to list))))
                onDismiss()
            }
        }
    }
}

@Composable
private fun SettingSheet(s: DeclEdit.Setting, staged: androidx.compose.runtime.snapshots.SnapshotStateList<DeclEdit.Change>, onDismiss: () -> Unit) {
    var value by remember(s.id) { mutableStateOf(s.value) }
    RSheet(RoutingTags.SHEET + "_setting", onDismiss) {
        RHead("${s.label} (${s.source})")
        SheetSections(RoutingReport.settingSheet(s))
        if (s.edit != null) {
            RField(s.label, value, RoutingTags.field(s.id)) { value = it }
            Row(Modifier.padding(horizontal = KitStoreRow.padH)) {
                RButton("Stage change", RoutingTags.STAGE) {
                    staged.removeAll { it.target == s.id }
                    if (value != s.value) staged.add(DeclEdit.Change(DeclEdit.Kind.SETTING_SET, s.id, mapOf("value" to value)))
                    onDismiss()
                }
            }
        }
    }
}

// ───────────────────────── Caddy ─────────────────────────

@Composable
internal fun CaddyPage(decl: DeclEdit.Decl, ctx: Context) {
    val p = LocalKitPalette.current
    val scope = rememberCoroutineScope()
    val caddy = decl.caddy
    val staged = RoutingStaged.caddy
    val store = remember { RoutingProbeStore.caddyStore }
    val probeRows = remember { RoutingReport.caddyRows(caddy) }
    var sheet by remember { mutableStateOf<DeclEdit.Route?>(null) }
    var gateSheet by remember { mutableStateOf(false) }
    var topoOpen by remember { mutableStateOf(true) }
    var filter by remember { mutableStateOf("all") }
    LaunchedEffect(Unit) { if (store.asOfMs.value == 0L && !store.running.value) store.run(probeRows, SystemRoutingIo) }
    val results = store.results.toMap()
    val shown = caddy.routes.filter { r ->
        when (filter) {
            "public" -> !r.wgOnly && r.kind in setOf("route", "path")
            "mesh" -> r.wgOnly
            "open" -> !r.wgOnly && (r.auth == "none" || r.auth == "bypass")
            "editable" -> r.source != null
            else -> true
        }
    }
    LazyColumn(Modifier.fillMaxSize().testTag(RoutingTags.ROOT)) {
        item("header") {
            Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.padV).testTag(RoutingTags.HEADER)) {
                Text("Caddy declarations: ${caddy.routes.size} routes on ${caddy.routes.map { it.host }.distinct().size} hosts, ${caddy.gates.size} gate entries", color = p.textPrimary, fontSize = KitStoreRow.title, fontWeight = FontWeight.Bold)
                Text("sources: " + decl.sources.entries.joinToString(", ") { "${it.key} ${it.value.take(8)}" }, color = p.textSecondary, fontSize = KitStoreRow.caption)
                Text(if (store.running.value) "probing ${store.done.value} of ${store.total.value}..." else "live status as of ${RoutingModel.ago(store.asOfMs.value, com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs())} (from this phone: a mesh-only route answers 403 off the mesh)", color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.testTag(RoutingTags.STAMP))
                Text("Edits stage the diff of the declaration; nothing touches the live server.", color = p.textSecondary, fontSize = KitStoreRow.caption)
                Row {
                    RButton(if (store.running.value) "running" else "Refresh live", RoutingTags.RUN, enabled = !store.running.value) { scope.launch { store.run(probeRows, SystemRoutingIo) } }
                    listOf("all" to "All", "public" to "Public", "mesh" to "Mesh only", "open" to "Open tier", "editable" to "Editable").forEach { (id, label) -> RPill(label, filter == id, RoutingTags.filter(id)) { filter = id } }
                }
            }
        }
        item("staged") { StagedPanel(decl, staged, caddy.chain, ctx) { scope.launch { store.run(probeRows, SystemRoutingIo) } } }
        item("topo") {
            Column {
                Text((if (topoOpen) "\u25BE " else "\u25B8 ") + "Topology: host, route, gates, upstream", color = p.accent, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).clickable { topoOpen = !topoOpen }.testTag(RoutingTags.TOPO_TOGGLE))
                if (topoOpen) { TopoDiagram(RoutingTopo.caddyTopology(caddy), RoutingTags.TOPO); NetMapSection() }
            }
        }
        item("gates") {
            Column {
                RHead("Auth gates: edge_auth (${caddy.gates.size})")
                RCap(caddy.tiers.take(400), pad = true)
                Row(Modifier.padding(horizontal = KitStoreRow.padH)) { RButton("Add to public_open", RoutingTags.ADD + "_gate") { gateSheet = true } }
            }
        }
        items(caddy.gates, key = { it.id }) { g ->
            KitStoreRowLine(Modifier.testTag(RoutingTags.row(g.id))) {
                KitStoreDot(if (staged.any { it.target == g.id }) "\u270E" else "\u00B7", p.textSecondary)
                Column(Modifier.weight(1f)) {
                    KitStoreName("${g.host}  ${g.scope}", color = p.textPrimary)
                    KitStoreCaption("${g.list} | ${g.reason.take(120)}", color = p.textSecondary)
                    if (g.paths.isNotEmpty()) KitStoreCaption(g.paths.joinToString(" "), color = p.textSecondary, mono = true)
                }
                RButton("Remove", RoutingTags.STAGE_DELETE + "_" + g.id) { staged.removeAll { it.target == g.id }; staged.add(DeclEdit.Change(DeclEdit.Kind.GATE_DELETE, g.id)) }
            }
        }
        item("routes_head") { RHead("Routes (${shown.size} of ${caddy.routes.size}): host, route, upstream, gate, live status") }
        items(shown, key = { it.id }) { r ->
            val res = results[r.id]
            val tone = when { res == null -> 0; res.observed == RoutingModel.Observed.DOWN -> 3; r.wgOnly && res.status == 403 -> 1; res.observed == RoutingModel.Observed.GATED || res.observed == RoutingModel.Observed.OPEN -> 1; else -> 2 }
            KitStoreRowLine(Modifier.testTag(RoutingTags.row(r.id)), onClick = { sheet = r }) {
                KitStoreDot(if (staged.any { it.target == r.id }) "\u270E" else when (tone) { 3 -> "\u26A0"; 2 -> "\u25D0"; 1 -> "\u2713"; else -> "\u00B7" }, toneColor(tone, p.textSecondary))
                Column(Modifier.weight(1f)) {
                    KitStoreName(r.host + r.basePath, color = p.textPrimary)
                    KitStoreCaption("${r.kind} | ${if (r.wgOnly) "mesh only" else "public"} | auth ${r.auth ?: "default"}" + (if (r.publicOpen) " | public_open" else "") + (if (r.stripAuthorization) " | strips Authorization" else ""), color = p.textSecondary, mono = true)
                    KitStoreCaption("-> ${r.upstream.take(60)}", color = p.textSecondary, mono = true)
                }
                KitStoreCaption(res?.status?.toString() ?: (if (res != null) "no answer" else "-"), color = toneColor(tone, p.textSecondary))
            }
        }
    }
    sheet?.let { r -> RouteSheet(decl, r, results[r.id], staged, onDismiss = { sheet = null }) }
    if (gateSheet) GateSheet(staged, onDismiss = { gateSheet = false })
}

@Composable
private fun RouteSheet(decl: DeclEdit.Decl, r: DeclEdit.Route, res: RoutingModel.Result?, staged: androidx.compose.runtime.snapshots.SnapshotStateList<DeclEdit.Change>, onDismiss: () -> Unit) {
    val p = LocalKitPalette.current
    var auth by remember(r.id) { mutableStateOf(r.auth) }
    var wg by remember(r.id) { mutableStateOf(r.wgOnly) }
    var strip by remember(r.id) { mutableStateOf(r.stripAuthorization) }
    RSheet(RoutingTags.SHEET, onDismiss) {
        RHead("${r.host}${r.basePath}  (${r.kind})")
        SheetSections(RoutingReport.routeSheet(r, res))
        if (r.source != null) {
            RHead("Edit the declaration (stages a diff, never the live server)")
            Row(Modifier.padding(horizontal = KitStoreRow.padH)) { (DeclEdit.ALL_TIERS.sorted()).forEach { t -> RPill(t, auth == t, "routing_auth_$t") { auth = t } } }
            Row(Modifier.padding(horizontal = KitStoreRow.padH)) {
                RPill("mesh only", wg, "routing_wg_on") { wg = true }
                RPill("public", !wg, "routing_wg_off") { wg = false }
                RPill("strip Authorization", strip, "routing_strip") { strip = !strip }
            }
            Row(Modifier.padding(horizontal = KitStoreRow.padH)) {
                RButton("Stage change", RoutingTags.STAGE) {
                    val v = LinkedHashMap<String, String>()
                    if (auth != r.auth && auth != null) v["auth"] = auth.orEmpty()
                    if (wg != r.wgOnly) v["wg_only"] = wg.toString()
                    if (strip != r.stripAuthorization) v["strip_authorization"] = strip.toString()
                    staged.removeAll { it.target == r.id }
                    if (v.isNotEmpty()) staged.add(DeclEdit.Change(DeclEdit.Kind.ROUTE_SET, r.id, v))
                    onDismiss()
                }
            }
        } else RCap("not editable here: the declaration of this route was not found as a plain proxy.primary block", color = p.textSecondary)
    }
}

@Composable
private fun GateSheet(staged: androidx.compose.runtime.snapshots.SnapshotStateList<DeclEdit.Change>, onDismiss: () -> Unit) {
    var host by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    RSheet(RoutingTags.SHEET + "_gate", onDismiss) {
        RHead("Add a host to edge_auth.public_open (anonymous)")
        RCap("The only way to make a public host anonymous; the reason is the owner decision. The host must be a declared route and must not be mesh-only.")
        RField("host", host, RoutingTags.field("gate_host")) { host = it }
        RField("reason", reason, RoutingTags.field("gate_reason")) { reason = it }
        Row(Modifier.padding(horizontal = KitStoreRow.padH)) {
            RButton("Stage addition", RoutingTags.STAGE) { staged.add(DeclEdit.Change(DeclEdit.Kind.GATE_ADD, "public_open", mapOf("host" to host, "reason" to reason, "scope" to "host"))); onDismiss() }
        }
    }
}
