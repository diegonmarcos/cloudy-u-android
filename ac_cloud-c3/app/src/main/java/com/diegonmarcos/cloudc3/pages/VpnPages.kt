package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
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
    val VIEWS = listOf("tiers", "health", "peers", "probes", "keys")
    /** #2012 the single-tier sections of the merged Ops Network page Mesh WG WS CF1 (data/ops_maps.json nav_views.net_wgmesh): the relay tier and the Cloudflare One tier. */
    val TIER_VIEWS = listOf("ws", "cf1")
}

/** What the pillars observe: the API's wireguard read (or why it failed) and the probe results. Shared so a probe run colours every pillar. */
class VpnLiveState {
    var wg by mutableStateOf<List<NetLive.WgVm>?>(null)
    var wgWhy by mutableStateOf("not read yet")
    var probes by mutableStateOf<List<VpnModel.Probe>>(emptyList())
    var running by mutableStateOf(false)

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

/** One pillar's body. Pure of Android so the JVM suite renders it with injected readings. */
@Composable
fun VpnScreen(
    view: String, mesh: JsonObject, cfg: VpnModel.Cfg, wg: List<NetLive.WgVm>?, wgWhy: String, probes: List<VpnModel.Probe>,
    running: Boolean = false, onRun: () -> Unit = {}, onClear: () -> Unit = {},
) {
    val p = LocalKitPalette.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(VpnTags.page(view))) {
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

/** A Network > VPN pillar page (or an Ops Network section of the Mesh page): reads GET /security/wireguard through the C3 API on open; the probes run on demand. */
class VpnFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val view = remember { arguments?.getString(ARG_VIEW).orEmpty() }
        val st = VpnLiveState.shared
        val mesh = remember { Declarations.meshJson }
        val cfg = remember { VpnModel.cfg(Declarations.opsMaps) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) {
            when (val r = ApiFleetLive(ctx.applicationContext).get(NetLive.WIREGUARD_PATH)) {
                is FleetLive.Result.Body -> NetLive.parseWireguard(r.text).let { st.wg = it; st.wgWhy = if (it == null) "unreadable answer" else "" }
                is FleetLive.Result.Failed -> { st.wg = null; st.wgWhy = r.why }
            }
        }
        VpnScreen(view, mesh, cfg, st.wg, st.wgWhy, st.probes, st.running,
            onRun = {
                if (!st.running) scope.launch {
                    st.running = true
                    st.probes = withContext(Dispatchers.IO) { cfg.probes.map { VpnProbes.run(it, mesh, st.wg, cfg, VpnProbes.SystemIo) } }
                    st.running = false
                }
            },
            onClear = { st.probes = emptyList() })
    }

    companion object {
        private const val ARG_VIEW = "vpn_view"
        fun newInstance(view: String) = VpnFragment().apply { arguments = Bundle().apply { putString(ARG_VIEW, view) } }
    }
}
