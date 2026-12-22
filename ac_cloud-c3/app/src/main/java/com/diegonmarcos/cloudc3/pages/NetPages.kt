package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.NetDecl
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreDot
import com.diegonmarcos.superapp.uikit.KitStoreName
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.KitStoreRowLine
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.launch

/** #2218 Test tags of the declared pages of Network: HTTPS/TLS, the DNS layers and SSO. */
object NetDeclTags {
    const val TLS = "net_tls"
    const val TLS_RUN = "net_tls_run"
    const val DNS_PUBLIC = "net_dns_public"
    const val DNS_PRIVATE = "net_dns_private"
    fun sso(section: String) = "net_sso_$section"
    fun row(page: String, id: String) = "net_row_${page}_$id"

    /** The page ids of the Network section these pages answer, with the SSO section each one lists (the id after `sso_`). */
    val SSO_PAGES = listOf("sso_protocols", "sso_factors", "sso_tools", "sso_products", "sso_redis")
}

/** The live state of a declared container for these pages: one function over [TopologyModel.containerState], read against the shared `docker ps` reading. */
internal object NetDeclLive {
    fun state(i: TopologyModel.Inputs, c: NetDecl.Ctr): Pair<TopologyModel.Health, String> {
        if (!c.declared) return TopologyModel.Health.NONE to "not declared in the fleet"
        val e = i.catalog.entries.firstOrNull { it.name == c.name } ?: return TopologyModel.Health.UNKNOWN to "no catalog entry"
        return TopologyModel.containerState(i, e)
    }

    /** The state of an entry: its containers read together (every one OK = OK, one BAD = BAD), or not in the fleet when it declares none. */
    fun entry(i: TopologyModel.Inputs, e: NetDecl.Entry): Pair<TopologyModel.Health, String> {
        if (e.state == NetDecl.STATE_NOT_IN_FLEET) return TopologyModel.Health.NONE to "NOT IN THE FLEET: no container of it is declared"
        val rs = e.containers.filter { it.declared }.map { state(i, it) }
        val h = when {
            rs.isEmpty() -> TopologyModel.Health.UNKNOWN
            rs.any { it.first == TopologyModel.Health.BAD } -> TopologyModel.Health.BAD
            rs.any { it.first == TopologyModel.Health.WARN } -> TopologyModel.Health.WARN
            rs.all { it.first == TopologyModel.Health.OK } -> TopologyModel.Health.OK
            else -> TopologyModel.Health.UNKNOWN
        }
        return h to "${rs.count { it.first == TopologyModel.Health.OK }}/${rs.size} up"
    }
}

private fun ink(h: TopologyModel.Health, neutral: Color): Color = when (h) {
    TopologyModel.Health.OK -> KitStoreRow.UP
    TopologyModel.Health.WARN -> KitStoreRow.UPDATE
    TopologyModel.Health.BAD -> KitStoreRow.BAD
    else -> neutral
}

private fun glyph(h: TopologyModel.Health) = when (h) {
    TopologyModel.Health.OK -> "✓"; TopologyModel.Health.WARN -> "◐"; TopologyModel.Health.BAD -> "⚠"; TopologyModel.Health.UNKNOWN -> "?"; TopologyModel.Health.NONE -> "◌"
}

@Composable
private fun Head(text: String) {
    Text(text, color = LocalKitPalette.current.accent, fontSize = KitStoreRow.meta, modifier = Modifier.padding(start = KitStoreRow.padH, top = KitStoreRow.gap, bottom = KitStoreRow.tight))
}

@Composable
private fun Note(text: String) {
    Text(text, color = LocalKitPalette.current.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight))
}

@Composable
private fun Line(tag: String, health: TopologyModel.Health, title: String, word: String, vararg lines: String) {
    val p = LocalKitPalette.current
    KitStoreRowLine(Modifier.testTag(tag)) {
        KitStoreDot(glyph(health), ink(health, p.textSecondary))
        Column(Modifier.weight(1f)) {
            KitStoreName(title, color = p.textPrimary)
            lines.filter { it.isNotBlank() }.forEach { KitStoreCaption(it, color = p.textSecondary, mono = true) }
        }
        KitStoreCaption(word, color = ink(health, p.textSecondary))
    }
}

private fun at(file: String, line: Int) = if (line > 0) "$file:$line" else file

/** HTTPS/TLS (Reverse Proxy): the issuer of each scope, the edge TLS settings and one row per route with its certificate's days left, read by the route probes. */
@Composable
fun NetTlsScreen(decl: NetDecl.Decl, pub: List<RoutingModel.Row>, priv: List<RoutingModel.Row>, pubRes: Map<String, RoutingModel.Result>, privRes: Map<String, RoutingModel.Result>, running: Boolean, onRun: () -> Unit) {
    val p = LocalKitPalette.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(NetDeclTags.TLS)) {
        Note("Declared in the Caddyfile and the Cloudflare terraform; the days left are read by the route probes (Run) and are as old as the last run.")
        KitStoreCaption(if (running) "running..." else "Run the probes", color = p.accent, modifier = Modifier.padding(horizontal = KitStoreRow.padH).clickable(enabled = !running, onClick = onRun).testTag(NetDeclTags.TLS_RUN))
        Head("Issuers (${decl.tls.issuers.size})")
        decl.tls.issuers.forEach { Line(NetDeclTags.row("tls", "issuer_" + it.scope), TopologyModel.Health.OK, "${it.scope}: ${it.issuer}", it.scope, it.applies, at(it.file, it.line)) }
        Head("Edge (Cloudflare)")
        decl.tls.edge.forEach { Line(NetDeclTags.row("tls", "edge_" + it.label), TopologyModel.Health.OK, it.label, it.value, at(it.file, it.line)) }
        Line(NetDeclTags.row("tls", "hsts"), if (decl.tls.hsts) TopologyModel.Health.OK else TopologyModel.Health.UNKNOWN, "HSTS on the proxied names", if (decl.tls.hsts) "declared" else "not declared")
        listOf("public" to (pub to pubRes), "private" to (priv to privRes)).forEach { (scope, rr) ->
            val issuer = decl.tls.issuers.firstOrNull { it.scope == scope }?.issuer.orEmpty()
            Head("Certificates by route, $scope (${rr.first.size})")
            rr.first.forEach { r ->
                val d = rr.second[r.key]?.tlsDays
                val h = when { d == null -> TopologyModel.Health.UNKNOWN; d < 0 -> TopologyModel.Health.BAD; d < 14 -> TopologyModel.Health.WARN; else -> TopologyModel.Health.OK }
                Line(NetDeclTags.row("tls", scope + "_" + r.key), h, r.host, RoutingModel.tlsText(d), "$scope | $issuer", r.url)
            }
        }
    }
}

/** DNS > Public Layers | Private Layers: every layer of the resolution path, each fact with the file it was read from. */
@Composable
fun NetLayersScreen(tag: String, layers: List<NetDecl.Layer>) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(tag)) {
        if (layers.isEmpty()) Note("The declaration (data/net_decl.json) lists no layer: run data/gen_net_decl.py.")
        layers.forEachIndexed { n, l ->
            Head("L${n + 1} ${l.label}: ${l.what}")
            l.facts.forEach { f -> Line(NetDeclTags.row(tag, l.id + "_" + f.label), TopologyModel.Health.OK, f.label, f.value, f.file) }
        }
    }
}

/** Network > SSO: one section of the declaration (Protocols, Factors, Tools, Products, Redis), each entry with its live container state and where each fact is read from. */
@Composable
fun NetSsoScreen(section: String, decl: NetDecl.Decl, inputs: TopologyModel.Inputs) {
    val entries = NetDecl.ssoSections(decl).firstOrNull { it.first == section }?.second.orEmpty()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(NetDeclTags.sso(section))) {
        if (entries.isEmpty()) Note("The declaration lists nothing for this section: run data/gen_net_decl.py.")
        if (section == "factors") {
            Head("Policy (${decl.sso.source})")
            decl.sso.policy.forEach { f -> Line(NetDeclTags.row("sso_policy", f.label), TopologyModel.Health.OK, f.label, f.value, at(f.file, f.line)) }
        }
        entries.forEach { e ->
            val (h, word) = NetDeclLive.entry(inputs, e)
            Head(e.label)
            Line(NetDeclTags.row(section, e.id), h, e.label, word, e.what, if (e.enforced.isNotBlank()) "enforced: ${e.enforced}" else "", if (e.issuer.isNotBlank()) "issuer: ${e.issuer}" else "")
            e.containers.forEach { c ->
                val (ch, text) = NetDeclLive.state(inputs, c)
                Line(NetDeclTags.row(section, e.id + "_" + c.name), ch, c.name, if (c.declared) text.take(40) else "not in the fleet", if (c.declared) "${c.host} | ${c.image}" else "")
            }
            e.facts.forEach { f -> Line(NetDeclTags.row(section, e.id + "_" + f.label), TopologyModel.Health.OK, f.label, f.value, at(f.file, f.line)) }
            e.evidence.forEach { v -> Line(NetDeclTags.row(section, e.id + "_ev_" + v.needle), if (v.found) TopologyModel.Health.OK else TopologyModel.Health.BAD, "declared at", if (v.found) "found" else "NOT FOUND", at(v.file, v.line), v.needle) }
            if (e.clients.isNotEmpty()) {
                Head("Clients of ${e.label} (${e.clients.size})")
                e.clients.forEach { c ->
                    Line(NetDeclTags.row(section, e.id + "_client_" + c.id), if (c.enabled) TopologyModel.Health.OK else TopologyModel.Health.NONE, c.name, if (c.enabled) c.policy.ifBlank { "default" } else "disabled",
                        "${c.id} | scopes ${c.scopes.joinToString(" ")} | pkce ${c.pkce.ifBlank { "-" }}", c.redirects.joinToString(", "), if (c.secretVar.isNotBlank()) "secret ${c.secretVar}" else "")
                }
            }
        }
    }
}

/** The declared pages of Network that read data/net_decl.json: `tls`, `dns_public`, `dns_private` and the five `sso_*` sections. */
class NetFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val page = remember { arguments?.getString(ARG_PAGE).orEmpty() }
        val ctx = LocalContext.current.applicationContext
        val decl = remember { Declarations.netDecl }
        val slice = remember { Declarations.fleet }
        val liveState = TopologyLiveState.shared
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) {
            ContainersSource.refresh(ApiFleetLive(ctx))
            runCatching { liveState.refresh(slice, ApiFleetLive(ctx), { emptyList<TopologyModel.Run>() to null }) }
        }
        when (page) {
            "tls" -> {
                val pub = remember { RoutingReport.publicRows() }
                val priv = remember { RoutingReport.privateRows() }
                val ps = RoutingProbeStore.publicStore
                val vs = RoutingProbeStore.privateStore
                NetTlsScreen(decl, pub, priv, ps.results, vs.results, ps.running.value || vs.running.value) {
                    scope.launch { ps.run(pub, SystemRoutingIo); vs.run(priv, SystemRoutingIo) }
                }
            }
            "dns_public" -> NetLayersScreen(NetDeclTags.DNS_PUBLIC, decl.publicLayers)
            "dns_private" -> NetLayersScreen(NetDeclTags.DNS_PRIVATE, decl.privateLayers)
            else -> NetSsoScreen(page.removePrefix("sso_"), decl, TopologyModel.Inputs(ContainersSource.current(), slice, TopologyModel.parseInfra(Declarations.infraSlice), liveState.live, Declarations.topology))
        }
    }

    companion object {
        private const val ARG_PAGE = "net_page"
        fun newInstance(page: String) = NetFragment().apply { arguments = Bundle().apply { putString(ARG_PAGE, page) } }
    }
}
