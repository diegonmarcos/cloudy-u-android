package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * #2011 Ops > VPN: the pillars of the multi-tier VPN/mesh framework as pure functions (the JVM suite runs the exact code the phone
 * runs). Inputs are REAL readings only: the c3 API's `GET /security/wireguard` (`wg show` of every VM), the declared mesh snapshot
 * (data/mesh.json, derived by cloudy-t-infra derive-mesh-snapshot.ts) and the probe results of [VpnProbes]. A source that did not
 * answer yields [State.UNKNOWN] with the reason, never a colour borrowed from another source. SECURITY: only status and the
 * public-key FINGERPRINT of mesh.json are ever shown; no secret value is read or held here.
 */
object VpnModel {

    enum class State { UP, READY, DOWN, UNKNOWN, PLANNED }

    /** Tier ids, in carry order. */
    const val DIRECT = "direct"
    const val RELAY = "relay"
    const val CLOUDFLARE = "cloudflare"

    data class Cfg(
        val freshS: Long = 180, val timeoutMs: Int = 4000, val relayHost: String = "", val dnsName: String = "",
        val cloudflareTrace: String = "", val probes: List<String> = emptyList(),
    )

    data class Tier(val id: String, val label: String, val state: State, val detail: String, val active: Boolean = false)
    data class Peer(
        val name: String, val vm: String, val endpoint: String, val allowedIps: List<String>, val ageS: Long?, val fresh: Boolean,
        val lastSeen: String, val transfer: String, val tier: String,
    )
    data class Probe(val id: String, val ok: Boolean?, val ms: Long, val detail: String)
    data class Key(val name: String, val fingerprint: String, val status: String)
    data class Line(val label: String, val state: State, val detail: String)

    private fun JsonObject.str(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull.orEmpty()
    private fun JsonObject.arr(k: String): List<JsonObject> = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    private fun JsonObject.strs(k: String): List<String> = (this[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    fun cfg(opsMaps: JsonObject): Cfg {
        val o = opsMaps["vpn"] as? JsonObject ?: return Cfg()
        return Cfg(
            ((o["fresh_s"] as? JsonPrimitive)?.intOrNull ?: 180).toLong(), (o["timeout_ms"] as? JsonPrimitive)?.intOrNull ?: 4000,
            o.str("relay_host"), o.str("dns_name"), o.str("cloudflare_trace"),
            (o["probes"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
        )
    }

    /** True for a WireGuard endpoint that is the local wstunnel client (loopback), i.e. the peer is carried by the TLS-443 relay. */
    fun viaRelay(endpoint: String): Boolean {
        val h = endpoint.substringBeforeLast(':').trim('[', ']')
        return h == "127.0.0.1" || h == "::1" || h == "localhost"
    }

    /** The mesh node alias that owns a WG address, from the declared nodes (wg_ip). */
    private fun aliasOf(mesh: JsonObject, allowedIps: List<String>): String {
        val nodes = mesh.arr("nodes")
        val ips = allowedIps.map { it.substringBefore('/') }
        return nodes.firstOrNull { n -> n.str("wg_ip").isNotBlank() && n.str("wg_ip") in ips }?.str("alias").orEmpty()
    }

    /** Peers Watch: one row per peer of every VM that answered; [wg] null = the API read failed. */
    fun peers(mesh: JsonObject, wg: List<NetLive.WgVm>?, cfg: Cfg): List<Peer> =
        wg.orEmpty().flatMap { vm ->
            vm.peers.map { p ->
                val age = NetLive.handshakeAgeS(p.latestHandshake)
                val name = aliasOf(mesh, p.allowedIps).ifBlank { p.allowedIps.firstOrNull().orEmpty() }
                Peer(name, vm.vm, p.endpoint, p.allowedIps, age, age != null && age <= cfg.freshS,
                    age?.let { "${it}s ago" } ?: "never (no handshake)", p.transfer, if (viaRelay(p.endpoint)) RELAY else DIRECT)
            }
        }.sortedWith(compareBy({ !it.fresh }, { it.name }))

    private fun probe(ps: List<Probe>, id: String): Probe? = ps.firstOrNull { it.id == id }

    /** The three carry tiers. [wg] null = unread (the reason is [wgWhy]). A tier is UP only on a fresh handshake it carries. */
    fun tiers(mesh: JsonObject, wg: List<NetLive.WgVm>?, wgWhy: String, probes: List<Probe>, cfg: Cfg): List<Tier> {
        val ps = peers(mesh, wg, cfg)
        val read = wg != null
        val declared = mesh.arr("transports")
        val direct = declared.firstOrNull { it.str("protocol") == "udp" }
        val tcp = declared.firstOrNull { it.str("protocol") == "tcp" }
        fun carried(t: String) = ps.filter { it.tier == t && it.fresh }
        val dUp = carried(DIRECT); val rUp = carried(RELAY)
        val t1 = when {
            !read -> Tier(DIRECT, "Direct WireGuard (UDP)", State.UNKNOWN, "not read: $wgWhy")
            dUp.isNotEmpty() -> Tier(DIRECT, "Direct WireGuard (UDP)", State.UP, "${dUp.size} of ${ps.count { it.tier == DIRECT }} peers with a fresh handshake; ${direct?.str("endpoint").orEmpty()}", true)
            else -> Tier(DIRECT, "Direct WireGuard (UDP)", State.DOWN, "no fresh handshake over UDP in the last ${cfg.freshS}s")
        }
        val relayProbe = probe(probes, "relay")
        val t2 = when {
            rUp.isNotEmpty() -> Tier(RELAY, "wstunnel / WSS TLS-443 relay", State.UP, "${rUp.size} peers carried through the loopback wstunnel client", true)
            relayProbe != null && relayProbe.ok == true -> Tier(RELAY, "wstunnel / WSS TLS-443 relay", State.READY, "reachable (${relayProbe.ms} ms), carrying no peer: standby")
            relayProbe != null && relayProbe.ok == false -> Tier(RELAY, "wstunnel / WSS TLS-443 relay", State.DOWN, "relay probe failed: ${relayProbe.detail}")
            else -> Tier(RELAY, "wstunnel / WSS TLS-443 relay", State.UNKNOWN, "not probed: run the relay probe in Probes" + (tcp?.let { " (declared ${it.str("label")})" } ?: ""))
        }
        val cf = probe(probes, "cloudflare")
        val t3 = when {
            cf == null -> Tier(CLOUDFLARE, "Cloudflare One / Zero Trust Gateway", State.PLANNED, "tier being added (#2009); not probed yet: run the cloudflare probe")
            cf.ok == true -> Tier(CLOUDFLARE, "Cloudflare One / Zero Trust Gateway", State.UP, cf.detail)
            else -> Tier(CLOUDFLARE, "Cloudflare One / Zero Trust Gateway", State.DOWN, cf.detail)
        }
        return listOf(t1, t2, t3)
    }

    /** The active path: the tier that carries a fresh handshake; direct wins when both do. */
    fun activePath(tiers: List<Tier>): String = tiers.firstOrNull { it.active }?.label ?: "none (no tier carries a fresh handshake)"

    /** Health System: per-tier lines, then per-peer lines, then the probe-backed checks (DNS reachability, cert trust). */
    fun health(mesh: JsonObject, wg: List<NetLive.WgVm>?, wgWhy: String, probes: List<Probe>, cfg: Cfg): List<Line> {
        val out = mutableListOf<Line>()
        tiers(mesh, wg, wgWhy, probes, cfg).forEach { out += Line("tier: ${it.label}", it.state, it.detail) }
        peers(mesh, wg, cfg).forEach {
            out += Line("peer: ${it.name} (${it.vm})", if (it.fresh) State.UP else State.DOWN,
                if (it.ageS == null) "no handshake" else "handshake ${it.ageS}s ago via ${it.tier}")
        }
        if (wg == null) out += Line("peers", State.UNKNOWN, "not read: $wgWhy")
        fun p(id: String, label: String) {
            val r = probe(probes, id)
            out += Line(label, when (r?.ok) { true -> State.UP; false -> State.DOWN; null -> State.UNKNOWN }, r?.let { "${it.ms} ms: ${it.detail}" } ?: "not probed")
        }
        p("dns", "DNS reachability"); p("doh", "DNS over HTTPS (mesh app rung)"); p("relay", "relay TLS / cert trust"); p("pinned", "pinned IP")
        return out
    }

    /** Auth / Keys Management: status and FINGERPRINT only. The relay key and the Cloudflare One enrollment are states, not values. */
    fun keys(mesh: JsonObject, probes: List<Probe>): List<Key> {
        val out = mesh.arr("nodes").map { n ->
            val fp = n.str("public_key_fp")
            Key("wg key: ${n.str("alias")}", fp.ifBlank { "-" }, if (fp.isBlank()) "no key declared for this node" else "declared (fingerprint only)")
        }.toMutableList()
        // #2166 a standby member (gcp-proxy) is no node of the mesh any more, but its key row stays (nothing the page drew is removed)
        out += mesh.strs("standby").map { Key("wg key: $it", "-", "standby member: out of the mesh path, holds no declared key") }
        out += Key("TLS-443 relay key", "-", "held by the mesh app on the device, never read or shown here; relay reachability: " +
            (probe(probes, "relay")?.let { if (it.ok == true) "reachable" else "unreachable" } ?: "not probed"))
        val cf = probe(probes, "cloudflare")
        out += Key("Cloudflare One enrollment", "-", cf?.let { it.detail } ?: "not read: run the cloudflare probe")
        return out
    }
}
