package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette

/**
 * #2167 One topology per page, each designed for what the page is about (pure: the JVM suite builds them from the real declarations):
 *  - Public: internet, edge (Cloudflare and the public edge address), Caddy, the gates, the services by VM;
 *  - Private: this device, the mesh, the hub, the VMs, the services by category;
 *  - DNS: clients, resolvers and forwarders, zones, records, targets;
 *  - Caddy: hosts, routes, gates, upstreams;
 *  - VPN Topo > Hub: devices, the meshes, the hub, the VMs.
 * A box is coloured only by what has been read (a probe result, a declaration), never by assumption.
 */
object RoutingTopo {

    private fun tone(rows: List<RoutingModel.Row>, results: Map<String, RoutingModel.Result>): Int {
        val v = rows.map { RoutingModel.verdict(it, results[it.key]) }
        val obs = rows.mapNotNull { results[it.key]?.observed }
        return when {
            v.any { it == RoutingModel.Verdict.LEAK } || (obs.isNotEmpty() && obs.all { it == RoutingModel.Observed.DOWN }) -> 3
            v.any { it == RoutingModel.Verdict.STRICTER } || obs.any { it == RoutingModel.Observed.DOWN } -> 2
            obs.isNotEmpty() -> 1
            else -> 0
        }
    }

    /** Internet -> edge -> Caddy -> gates -> services, with the gate each tier puts in the path. */
    fun publicTopology(rows: List<RoutingModel.Row>, results: Map<String, RoutingModel.Result>, edgeIp: String = ""): List<TopoLayer> {
        val tiers = rows.groupBy { it.auth }.toSortedMap()
        val hosts = rows.map { it.host }.distinct()
        val byVm = rows.groupBy { it.vm.ifBlank { "c3 endpoints" } }.toSortedMap()
        return listOf(
            TopoLayer("Internet", listOf(TopoNode("any client", "no credential"), TopoNode("this phone", "the prober"))),
            TopoLayer("Edge", listOf(TopoNode("Cloudflare DNS", "${hosts.size} public hosts"), TopoNode("public edge", edgeIp.ifBlank { "address not declared" }))),
            TopoLayer("Caddy", listOf(TopoNode("caddy-public", "TLS 443, layer 7"), TopoNode("caddy hub", "routes + gates"))),
            TopoLayer("Gates", tiers.map { (t, rs) ->
                val gated = RoutingModel.tierGated(t)
                TopoNode(t, "${rs.size} rows, " + when (gated) { true -> "gated"; false -> "open"; null -> "not declared" }, tone(rs, results))
            }),
            TopoLayer("Services", byVm.map { (vm, rs) -> TopoNode(vm, "${rs.size} services", tone(rs, results)) }),
        )
    }

    /** This device -> the mesh -> the hub -> the VMs -> the services. */
    fun privateTopology(rows: List<RoutingModel.Row>, results: Map<String, RoutingModel.Result>, hub: String = "", meshes: List<String> = emptyList()): List<TopoLayer> {
        val byVm = rows.groupBy { it.vm.ifBlank { "c3 endpoints" } }.toSortedMap()
        val byCat = rows.groupBy { it.category.ifBlank { "other" } }.toSortedMap()
        return listOf(
            TopoLayer("Device", listOf(TopoNode("this phone", "WireGuard / relay / CF One"))),
            TopoLayer("Mesh", if (meshes.isEmpty()) listOf(TopoNode("mesh", "not declared")) else meshes.map { TopoNode(it, "") }),
            TopoLayer("Hub", listOf(TopoNode(hub.ifBlank { "hub" }, "routes the mesh, holds the resolver"))),
            TopoLayer("VMs", byVm.map { (vm, rs) -> TopoNode(vm, "${rs.size} endpoints", tone(rs, results)) }),
            TopoLayer("Services", byCat.map { (c, rs) -> TopoNode(c, "${rs.size} services", tone(rs, results)) }),
        )
    }

    /** Clients -> resolvers and forwarders -> zones -> records -> targets. */
    fun dnsTopology(decl: DeclEdit.Dns): List<TopoLayer> {
        val setting = decl.settings.associate { it.id to it.value }
        val listen = listOfNotNull(setting["hickory.listen_ipv4"], setting["hickory.listen_ipv6"]).filter { it.isNotBlank() }.joinToString(" , ")
        val forwarders = decl.settings.filter { it.id.startsWith("hickory.forwarders.") }.map { it.value }
        val targets = decl.records.filter { it.type.uppercase() in setOf("A", "AAAA") && !it.value.startsWith("->") }.groupBy { it.value }.entries.sortedByDescending { it.value.size }.take(8)
        return listOf(
            TopoLayer("Clients", listOf(TopoNode("mesh devices", "dns = hub"), TopoNode("public clients", "Cloudflare"))),
            TopoLayer("Resolvers", listOf(TopoNode("hickory-dns", listen.ifBlank { "listen not declared" })) + forwarders.map { TopoNode("forwarder", it) } + listOf(TopoNode("Cloudflare", "authoritative, public zone"))),
            TopoLayer("Zones", decl.zones.map { z -> TopoNode(z.name, "${z.server}, ${z.kind}, ${decl.records.count { it.zone == z.id }} records") }),
            TopoLayer("Records", decl.records.groupBy { it.type.uppercase() }.toSortedMap().map { (t, rs) -> TopoNode(t, "${rs.size} records (${rs.count { it.origin == "declared" }} declared)") }),
            TopoLayer("Targets", targets.map { (v, rs) -> TopoNode(v, "${rs.size} names") }),
        )
    }

    /** Hosts -> routes -> gates -> upstreams. */
    fun caddyTopology(decl: DeclEdit.Caddy): List<TopoLayer> {
        val routes = decl.routes
        val tiers = routes.groupBy { r -> if (r.wgOnly) "mesh only" else (r.auth ?: "default gate") }.toSortedMap()
        val ups = routes.filter { it.upstream.isNotBlank() && it.kind in setOf("route", "path") }.groupBy { it.upstream.substringBefore(':') }.entries.sortedByDescending { it.value.size }.take(8)
        return listOf(
            TopoLayer("Hosts", listOf(TopoNode("${routes.map { it.host }.distinct().size} hosts", "${routes.count { it.kind == "route" }} vhosts, ${routes.count { it.kind == "path" }} path routes"))),
            TopoLayer("Routes", routes.groupBy { it.kind }.toSortedMap().map { (k, rs) -> TopoNode(k, "${rs.size}") }),
            TopoLayer("Gates", tiers.map { (t, rs) -> TopoNode(t, "${rs.size} routes", if (t == "none" || t == "bypass") 2 else 0) } +
                listOf(TopoNode("public_open", "${decl.gates.count { it.list == "public_open" }} hosts anonymous"), TopoNode("bearer_passthrough", "${decl.gates.count { it.list == "bearer_passthrough" }} hosts"))),
            TopoLayer("Upstreams", ups.map { (ip, rs) -> TopoNode(ip, "${rs.size} routes") }),
        )
    }

    /** Devices -> the meshes -> the hub -> the VMs, from the VPN declaration; a peer is coloured by its last handshake read. */
    fun vpnTopology(decl: VpnFramework.Decl, peers: List<VpnFramework.PeerRow>): List<TopoLayer> {
        fun t(p: VpnFramework.PeerRow) = when { p.present == true && p.state == VpnFramework.St.PASS -> 1; p.present == false -> 3; p.state == VpnFramework.St.WARN -> 2; else -> 0 }
        val devices = peers.filter { it.role == "client" || it.role == "device" || it.role == "phone" }.distinctBy { it.name }
        val vms = peers.filter { it.role != "hub" && it !in devices }.distinctBy { it.name }
        return listOf(
            TopoLayer("Devices", devices.map { TopoNode(it.name + if (it.thisPhone) " (this phone)" else "", it.wgIp, t(it)) }.ifEmpty { listOf(TopoNode("no client declared")) }),
            TopoLayer("Meshes", decl.meshes.map { TopoNode(it.id, "${it.cidr} :${it.port}") }),
            TopoLayer("Hub", decl.meshes.map { TopoNode(it.hubAlias, "${it.hub} ${it.id}") }),
            TopoLayer("VMs", vms.map { TopoNode(it.name, it.wgIp + " " + it.mesh, t(it)) }),
        )
    }
}

/** VPN > Topo > Hub: the hub, the VMs and the devices drawn over the two meshes, coloured by the last hub read (Health reads it). */
class VpnTopoFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val decl = androidx.compose.runtime.remember { VpnFramework.parse(Declarations.vpnFramework) }
        val st = VpnLiveState.shared
        val peers = VpnFramework.peers(decl, Declarations.meshJson, st.readings())
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("vpn_topo_hub")) {
            RHead("VPN topology: devices, the meshes, the hub, the VMs (${peers.size} peers over ${decl.meshes.size} meshes)")
            RCap(if (st.wg == null) "colours: the hub is not read (${st.wgWhy}); open Health to read it" else "colours: the last hub read, ${VpnFramework.age(st.wgAtMs, st.nowMs)}")
            TopoDiagram(RoutingTopo.vpnTopology(decl, peers), "vpn_topo_diagram")
        }
    }

    companion object {
        fun newInstance() = VpnTopoFragment().apply { arguments = Bundle() }
    }
}
