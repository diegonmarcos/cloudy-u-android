package com.diegonmarcos.cloudc3.pages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** #2011 Test tags of the Ops > VPN pillars. */
object VpnTags {
    fun page(view: String) = "vpn_$view"
    fun row(view: String, name: String) = "vpn_row_${view}_$name"
    const val RUN = "vpn_probe_run"
    const val CLEAR = "vpn_probe_clear"
    /** The pillar views, in nav order (build.json network > vpn). */
    val VIEWS = listOf("health", "tiers", "peers", "keys", "probes")
    /** #2012 the single-tier sections of the merged Ops Network page Mesh WG WS CF1 (data/ops_maps.json nav_views.net_wgmesh): the relay tier and the Cloudflare One tier. */
    val TIER_VIEWS = listOf("ws", "cf1")
    /** #2015 the block id of the #2011 view inside a declared page, and the tag of its heading. */
    const val LEGACY = "legacy"
    /** #2167 the section of a page included in another (Probes inside Health): its heading and its tag. */
    fun section(view: String) = "vpn_section_$view"
    val SECTION_TITLES = mapOf("probes" to "Probes")
    const val LEGACY_HEAD = "vpn_legacy_head"
}

/** What the pillars observe: the API's wireguard read (or why it failed) and the probe results. Shared so a probe run colours every pillar. */
class VpnLiveState {
    var wg by mutableStateOf<List<NetLive.WgVm>?>(null)
    var wgWhy by mutableStateOf("not read yet")
    var probes by mutableStateOf<List<VpnModel.Probe>>(emptyList())
    var running by mutableStateOf(false)

    // #2015 the readings of the framework console, each with when it was read
    var wgAtMs by mutableStateOf(0L)
    var probesAtMs by mutableStateOf(0L)
    var link by mutableStateOf<VpnFramework.Link?>(null)
    var linkWhy by mutableStateOf("not read yet")
    var tunnel by mutableStateOf<VpnFramework.TunnelDns?>(null)
    var tunnelWhy by mutableStateOf("not read yet")
    var nowMs by mutableStateOf(0L)
    /** The tunnel app's mesh report (one fleet IPC read for every row bound to it), why there is none, and when it was last ASKED for. */
    var report by mutableStateOf<VpnFramework.TunnelReport?>(null)
    var reportWhy by mutableStateOf("not read yet")
    var reportAskedMs = 0L
    /** When a Run last called for the report, the call in flight (null = none, true = a Run's, false = an automatic one), and a Run waiting behind an automatic call. */
    var reportRunMs = 0L
    var reportInFlight: Boolean? = null
    var reportRunQueued = false
    /** The mesh selector: a mesh id, or both. */
    var sel by mutableStateOf(VpnFramework.BOTH)
    /** The header facts of the last run with no red row (kept across restarts by the fragment). */
    var baseline by mutableStateOf("")
    /** Peer transfer counters of the previous hub read, and of this one: two samples say whether a peer's counters move. */
    var prevTransfers by mutableStateOf<Map<String, String>?>(null)
    var lastTransfers: Map<String, String>? = null
    var notice by mutableStateOf("")
    /** #2468 the carrying-tier changes this app observed (kept across restarts). */
    var events by mutableStateOf("")
    /** #2167 the reconciler report of the c3 API (GET /security/wireguard/reconcile) and why there is none. */
    var recon by mutableStateOf<VpnPeers.Recon?>(null)
    var reconWhy by mutableStateOf("not read yet")

    fun readings() = VpnFramework.Readings(wg, wgWhy, wgAtMs, probes, probesAtMs, link, linkWhy, tunnel, tunnelWhy, nowMs, report = report, reportWhy = reportWhy)

    companion object { val shared = VpnLiveState() }
}

private fun ink(s: VpnModel.State, neutral: Color): Color = when (s) {
    VpnModel.State.UP -> KitStoreRow.UP
    VpnModel.State.READY -> KitStoreRow.UPDATE
    VpnModel.State.DOWN -> KitStoreRow.BAD
    VpnModel.State.UNKNOWN, VpnModel.State.PLANNED -> neutral
}

private fun glyph(s: VpnModel.State) = when (s) {
    VpnModel.State.UP -> "✓"; VpnModel.State.READY -> "◐"; VpnModel.State.DOWN -> "⚠"; VpnModel.State.UNKNOWN -> "?"; VpnModel.State.PLANNED -> "◌"
}

@Composable
private fun Title(text: String) {
    Text(text, color = LocalKitPalette.current.accent, fontSize = KitStoreRow.meta,
        modifier = Modifier.padding(start = KitStoreRow.padH, top = KitStoreRow.gap, bottom = KitStoreRow.tight))
}

@Composable
private fun Note(text: String) {
    Text(text, color = LocalKitPalette.current.textSecondary, fontSize = KitStoreRow.caption,
        modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight))
}

@Composable
private fun StateRow(view: String, label: String, state: VpnModel.State, detail: String, word: String = state.name.lowercase()) {
    val p = LocalKitPalette.current
    KitStoreRowLine(Modifier.testTag(VpnTags.row(view, label))) {
        KitStoreDot(glyph(state), ink(state, p.textSecondary))
        Column(Modifier.weight(1f)) {
            KitStoreName(label, color = p.textPrimary)
            if (detail.isNotBlank()) KitStoreCaption(detail, color = p.textSecondary, mono = true)
        }
        KitStoreCaption(word, color = ink(state, p.textSecondary))
    }
}

/**
 * One pillar's page. Pure of Android so the JVM suite renders it with injected readings. With a [console] (#2015) the page is the
 * blocks its declaration lists (data/vpn_framework.json pages), the #2011 view among them as `legacy`, kept whole; without one, and
 * for a view the declaration does not bind (the Ops tier sections), it is the #2011 view alone.
 */
@Composable
fun VpnScreen(
    view: String, mesh: JsonObject, cfg: VpnModel.Cfg, wg: List<NetLive.WgVm>?, wgWhy: String, probes: List<VpnModel.Probe>,
    running: Boolean = false, onRun: () -> Unit = {}, onClear: () -> Unit = {}, console: VpnConsole? = null, report: ReportController? = null,
) {
    val blocks = console?.decl?.page(view)?.blocks.orEmpty()
    // #2167 a page that includes another (Health includes Probes) draws that page's sections after its own, in the same scroll
    val included = if (view == "health") listOf("vpn_probes") else console?.decl?.page(view)?.include.orEmpty()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(VpnTags.page(view))) {
        // #2167 the report of every VPN page (Export .md, Copy), in the header of each one
        if (report != null) ReportBar(report, Modifier.padding(horizontal = KitStoreRow.padH))
        VpnViewBody(view, mesh, cfg, wg, wgWhy, probes, running, onRun, onClear, console, blocks)
        included.forEach { inc ->
            val iv = inc.removePrefix("vpn_")
            Text(VpnTags.SECTION_TITLES[iv] ?: iv, color = LocalKitPalette.current.accent, fontSize = KitStoreRow.title, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                modifier = Modifier.padding(start = KitStoreRow.padH, top = KitStoreRow.gap * 2, bottom = KitStoreRow.tight).testTag(VpnTags.section(iv)))
            Column(Modifier.testTag(VpnTags.page(iv))) {
                // the strip and the mesh selector are the page's own (drawn once); the included page adds the rest of its blocks
                val own = console?.decl?.page(view)
                val inc = console?.decl?.page(iv)
                val ib = inc?.blocks.orEmpty().filter { it != "strip" && it != "selector" && it != "diff" }
                // a row, an action or a block the parent page already draws is drawn once (the same ids and tags): the section adds the rest
                val ownActions = console?.decl?.actions.orEmpty().filter { "vpn_$view" in it.pages }.map { it.id }.toSet()
                VpnViewBody(iv, mesh, cfg, wg, wgWhy, probes, running, onRun, onClear, console, ib, layers = inc?.layers.orEmpty().filter { it !in own?.layers.orEmpty() }, skipActions = ownActions)
            }
        }
    }
}

/** One view's body: the console blocks its declaration lists (the #2011 view among them as `legacy`), or the #2011 view alone. */
@Composable
private fun VpnViewBody(
    view: String, mesh: JsonObject, cfg: VpnModel.Cfg, wg: List<NetLive.WgVm>?, wgWhy: String, probes: List<VpnModel.Probe>,
    running: Boolean, onRun: () -> Unit, onClear: () -> Unit, console: VpnConsole?, blocks: List<String>,
    layers: List<String>? = null, skipActions: Set<String> = emptySet(),
) {
    if (console == null || blocks.isEmpty()) VpnLegacyBody(view, mesh, cfg, wg, wgWhy, probes, running, onRun, onClear)
    else blocks.forEach { b ->
        if (b == VpnTags.LEGACY) {
            Text("Legacy view (#2011), kept whole", color = LocalKitPalette.current.textSecondary, fontSize = KitStoreRow.meta,
                modifier = Modifier.padding(start = KitStoreRow.padH, top = KitStoreRow.gap).testTag(VpnTags.LEGACY_HEAD))
            VpnLegacyBody(view, mesh, cfg, wg, wgWhy, probes, running, onRun, onClear)
        } else VpnConsoleBlock(b, view, console, mesh, layers, skipActions)
    }
}

/** The #2011 body of a pillar, unchanged: every row, field and tag it drew before #2015. */
@Composable
private fun VpnLegacyBody(
    view: String, mesh: JsonObject, cfg: VpnModel.Cfg, wg: List<NetLive.WgVm>?, wgWhy: String, probes: List<VpnModel.Probe>,
    running: Boolean, onRun: () -> Unit, onClear: () -> Unit,
) {
    val p = LocalKitPalette.current
    Column {
        when (view) {
            "tiers" -> {
                val tiers = VpnModel.tiers(mesh, wg, wgWhy, probes, cfg)
                Note("Active path: ${VpnModel.activePath(tiers)}")
                Title("Carry tiers (${tiers.size})")
                tiers.forEach { StateRow(view, it.label, it.state, it.detail, if (it.active) "active" else it.state.name.lowercase()) }
            }
            "health" -> {
                val lines = VpnModel.health(mesh, wg, wgWhy, probes, cfg)
                Title("Health from real readings (${lines.size})")
                lines.forEach { StateRow(view, it.label, it.state, it.detail) }
            }
            "peers" -> {
                val peers = VpnModel.peers(mesh, wg, cfg)
                if (wg == null) Note("Peers not read: $wgWhy")
                Title("Peers (${peers.size}), freshest first, fresh = handshake within ${cfg.freshS}s")
                peers.forEach {
                    StateRow(view, "${it.name} (${it.vm})", if (it.fresh) VpnModel.State.UP else VpnModel.State.DOWN,
                        "handshake ${it.ageS?.let { a -> "${a}s" } ?: "never"} | endpoint ${it.endpoint.ifBlank { "-" }} | allowed ${it.allowedIps.joinToString(",")} | last seen ${it.lastSeen} | ${it.transfer} | via ${it.tier}",
                        if (it.fresh) "fresh" else "stale")
                }
            }
            "probes" -> {
                Row(Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
                    KitStoreCaption(if (running) "running..." else "Run", color = p.accent, modifier = Modifier.padding(end = KitStoreRow.padH).clickable(enabled = !running, onClick = onRun).testTag(VpnTags.RUN))
                    KitStoreCaption("Clear", color = p.accent, modifier = Modifier.clickable(onClick = onClear).testTag(VpnTags.CLEAR))
                }
                Title("Probe suite (${cfg.probes.size})")
                cfg.probes.forEach { id ->
                    val r = probes.firstOrNull { it.id == id }
                    val st = when (r?.ok) { true -> VpnModel.State.UP; false -> VpnModel.State.DOWN; null -> VpnModel.State.UNKNOWN }
                    StateRow(view, id, st, r?.detail ?: "not run", r?.let { "${it.ms} ms" } ?: "-")
                }
            }
            "ws", "cf1" -> {
                val tiers = VpnModel.tiers(mesh, wg, wgWhy, probes, cfg)
                val t = if (view == "ws") tiers[1] else tiers[2]
                Note(if (view == "ws") "wstunnel WSS on TLS-443: the fallback that carries the mesh when UDP is blocked." else "Cloudflare One (Zero Trust): the gateway tier; enrollment is a status, never a secret value.")
                Title("Tier")
                StateRow(view, t.label, t.state, t.detail, if (t.active) "active" else t.state.name.lowercase())
                if (view == "ws") {
                    val carried = VpnModel.peers(mesh, wg, cfg).filter { it.tier == VpnModel.RELAY }
                    if (wg == null) Note("Peers not read: $wgWhy")
                    Title("Peers carried by the relay (${carried.size})")
                    carried.forEach {
                        StateRow(view, "${it.name} (${it.vm})", if (it.fresh) VpnModel.State.UP else VpnModel.State.DOWN,
                            "handshake ${it.ageS?.let { a -> "${a}s" } ?: "never"} | endpoint ${it.endpoint.ifBlank { "-" }}", if (it.fresh) "fresh" else "stale")
                    }
                }
                val keys = VpnModel.keys(mesh, probes).filter { if (view == "ws") it.name.startsWith("TLS-443") else it.name.startsWith("Cloudflare One") }
                Title("Key and enrollment status")
                keys.forEach { k -> StateRow(view, k.name, VpnModel.State.UNKNOWN, k.status, "") }
            }
            "keys" -> {
                val keys = VpnModel.keys(mesh, probes)
                Note("Status and fingerprints only; a secret value is never read or shown here.")
                Title("Keys and enrollment (${keys.size})")
                keys.forEach { k ->
                    StateRow(view, k.name, if (k.fingerprint == "-") VpnModel.State.UNKNOWN else VpnModel.State.READY,
                        (if (k.fingerprint == "-") "" else "fingerprint ${k.fingerprint} | ") + k.status, "")
                }
            }
        }
    }
}

/**
 * A Network > VPN pillar page (or an Ops Network section of the Mesh page). On open and on every return to the page it reads the hub
 * (GET /security/wireguard through the C3 API), this phone's links (Android) and the tunnel app's report (fleet IPC); the on-device
 * probes run on demand. #2015: a page the declaration marks `secure` (Keys) blocks screenshots while it is shown.
 */
class VpnFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    private val pillar: String get() = arguments?.getString(ARG_VIEW).orEmpty()
    private val decl: VpnFramework.Decl by lazy { VpnFramework.parse(Declarations.vpnFramework) }
    private var resumes by mutableStateOf(0)

    private fun secure() = decl.page(pillar)?.secure == true

    override fun onResume() {
        super.onResume()
        if (secure()) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        resumes++
    }

    override fun onPause() {
        if (secure()) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onPause()
    }

    /**
     * One read of every source; a run with no red row becomes the baseline the next runs are compared with. The tunnel app's report
     * is costly for it (it probes every resolver and asks every fleet app), so a report younger than the declared interval is reused
     * unless [force] (Run all). Its mesh report feeds every row bound to it from ONE call, at most one per declared interval.
     */
    private suspend fun refresh(ctx: Context, st: VpnLiveState, force: Boolean = false) {
        val now = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        when (val r = ApiFleetLive(ctx).get(NetLive.WIREGUARD_PATH)) {
            is FleetLive.Result.Body -> NetLive.parseWireguard(r.text).let { st.wg = it; st.wgWhy = if (it == null) "unreadable answer" else "" }
            is FleetLive.Result.Failed -> { st.wg = null; st.wgWhy = r.why }
        }
        st.wgAtMs = if (st.wg == null) 0L else now
        when (val r = ApiFleetLive(ctx).get("/security/wireguard/reconcile")) {
            is FleetLive.Result.Body -> VpnPeers.parseReconcile(r.text).let { st.recon = it; st.reconWhy = if (it == null) "unreadable answer" else "" }
            is FleetLive.Result.Failed -> { st.recon = null; st.reconWhy = r.why }
        }
        // the probes that are a pure function of the hub read are evaluated with it (no network of their own)
        val cfg = VpnModel.cfg(Declarations.opsMaps)
        val auto = VpnFramework.autoProbes(decl).map { VpnProbes.run(it, Declarations.meshJson, st.wg, cfg, VpnProbes.SystemIo) }
        if (auto.isNotEmpty()) st.probes = st.probes.filter { old -> auto.none { it.id == old.id } } + auto
        VpnDevice.readLink(ctx, now).let { st.link = it.first; st.linkWhy = it.second }
        if (force || st.tunnel == null || now - (st.tunnel?.atMs ?: 0L) >= decl.tunnelMinIntervalMs)
            withContext(Dispatchers.IO) { VpnDevice.readTunnelDns(ctx, decl, now) }.let { st.tunnel = it.first; st.tunnelWhy = it.second }
        // the mesh report: an explicit Run always asks, with the path MTU; an automatic refresh asks without it, within the declared interval
        askReport(ctx, st, explicit = force)
        st.nowMs = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        val readings = st.readings()
        val transfers = VpnFramework.transfers(VpnFramework.peers(decl, Declarations.meshJson, readings))
        if (st.wg != null) { st.prevTransfers = st.lastTransfers; st.lastTransfers = transfers }
        val cells = VpnFramework.evaluate(decl, readings)
        val tier = VpnStatus.activeTier(decl, readings, VpnFramework.peers(decl, Declarations.meshJson, readings))
        VpnStatus.record(st.events, tier, st.nowMs).let { if (it != st.events) { st.events = it; ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_EVENTS, it).apply() } }
        if (VpnFramework.allGreen(decl, cells)) {
            st.baseline = VpnFramework.encodeBaseline(VpnFramework.facts(decl, cells, readings), st.nowMs)
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_BASELINE, st.baseline).apply()
        }
    }

    /**
     * One request for the tunnel app's mesh report, as [VpnFramework.reportPlan] decides: a Run calls with the path MTU (two Runs
     * within the declared debounce are one call, a Run while a Run call is in flight joins it and reads its answer when it lands,
     * a Run while an automatic call is in flight is made right after it); an automatic refresh calls without the path MTU, at most
     * once per declared interval. Main thread; the call itself is on the IO dispatcher.
     */
    private suspend fun askReport(ctx: Context, st: VpnLiveState, explicit: Boolean) {
        val now = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        val plan = VpnFramework.reportPlan(decl, now, st.reportAskedMs, explicit, st.reportRunMs, st.reportInFlight)
        if (plan.what == VpnFramework.ReportDo.QUEUE) st.reportRunQueued = true
        if (!plan.ask) return
        st.reportAskedMs = now
        if (plan.pathMtu) st.reportRunMs = now
        st.reportInFlight = plan.pathMtu
        try {
            withContext(Dispatchers.IO) { VpnDevice.readMeshReport(ctx, decl, now, plan.pathMtu) }.let { st.report = it.first; st.reportWhy = it.second }
        } finally { st.reportInFlight = null }
        st.nowMs = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        if (st.reportRunQueued) { st.reportRunQueued = false; askReport(ctx, st, explicit = true) }
    }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val app = ctx.applicationContext
        val view = remember { pillar }
        val st = VpnLiveState.shared
        val mesh = remember { Declarations.meshJson }
        val cfg = remember { VpnModel.cfg(Declarations.opsMaps) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(resumes) {
            if (st.baseline.isBlank()) st.baseline = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_BASELINE, "").orEmpty()
            if (st.events.isBlank()) st.events = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_EVENTS, "").orEmpty()
            refresh(app, st)
        }
        fun runProbes(ids: List<String>) {
            if (!st.running) scope.launch {
                st.running = true
                val done = withContext(Dispatchers.IO) { ids.map { VpnProbes.run(it, mesh, st.wg, cfg, VpnProbes.SystemIo) } }
                st.probes = st.probes.filter { old -> done.none { it.id == old.id } } + done
                st.probesAtMs = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
                st.running = false
                refresh(app, st, force = true)
            }
        }
        val console = VpnConsole(decl, st.readings(), st.sel, st.baseline, st.prevTransfers, st.notice, st.running,
            onSelect = { st.sel = it },
            onReportRun = { scope.launch { askReport(app, st, explicit = true) } },
            peerDecl = Declarations.meshPeers, recon = st.recon, reconWhy = st.reconWhy, events = st.events, dnsLayers = Declarations.netDecl.privateLayers,
            onAction = { a, arg ->
                val b = a.backing
                st.notice = when {
                    b == "run:clear" -> { st.probes = emptyList(); st.probesAtMs = 0L; "probe results cleared" }
                    b == "run:tier" -> { runProbes(VpnFramework.probesFor(decl, tier = arg)); "running the on-device probes of $arg" }
                    b == "run:layer" -> { runProbes(VpnFramework.probesFor(decl, layer = arg)); "running the on-device probes of $arg" }
                    b.startsWith("run:") -> { runProbes(cfg.probes); "reading every source and running the on-device probes" }
                    b == "copy:report" -> {
                        val text = VpnFramework.text(decl, VpnFramework.evaluate(decl, st.readings(), st.sel), st.readings(), st.sel, st.baseline)
                        (app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("cloud-c3-vpn-report", text))
                        "report copied, public addresses masked (${text.lines().size} lines)"
                    }
                    b == "view:diff" -> "the comparison with the last run with no red row is the block below"
                    b.startsWith("page:") -> { (activity as? com.diegonmarcos.cloudc3.cloud.C3StackFragment.TargetListener)?.onTargetClicked(b); "" }
                    b.startsWith("intent:") -> runCatching { startActivity(Intent(b.removePrefix("intent:")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "opened Android settings; ${a.readback.ifBlank { "the page" }} is read again on return" }
                        .getOrElse { "Android has no screen for ${b.removePrefix("intent:")}" }
                    b == "app:tunnel" -> app.packageManager.getLaunchIntentForPackage(decl.tunnelPackage)?.let { i ->
                        runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "opened the tunnel app; ${a.readback.ifBlank { "the page" }} is read again on return" }.getOrElse { "the tunnel app did not open" }
                    } ?: "the tunnel app (${decl.tunnelPackage}) is not installed"
                    else -> "${a.label}: not available from the app"
                }
            })
        // the report of all VPN pages: loads what has not been read yet (or keeps the cached readings, aged against now), then reads exactly what the pages read
        val report = rememberReport(VpnReport.KIND) {
            if (st.nowMs == 0L) refresh(app, st)
            VpnReport.build(VpnReport.In(decl, st.readings().copy(nowMs = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()), st.baseline, st.prevTransfers, mesh, cfg, Declarations.meshPeers, st.recon, st.reconWhy))
        }
        VpnScreen(view, mesh, cfg, st.wg, st.wgWhy, st.probes, st.running,
            onRun = { runProbes(cfg.probes) },
            onClear = { st.probes = emptyList(); st.probesAtMs = 0L },
            console = if (decl.rows.isEmpty()) null else console, report = report)
    }

    companion object {
        private const val ARG_VIEW = "vpn_view"
        private const val PREFS = "vpn_console"
        private const val KEY_BASELINE = "baseline"
        private const val KEY_EVENTS = "tier_events"
        fun newInstance(view: String) = VpnFragment().apply { arguments = Bundle().apply { putString(ARG_VIEW, view) } }
    }
}
