package com.diegonmarcos.superapp.network

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2136 every member of the mesh, not only the phone's own tunnel peers. The roster is declared (build.json::ui.mesh_page.fleet_peers.members:
 * name, sort `order`, WireGuard addresses, lifecycle `state`), never a literal here. The phone peers only with the hub(s), so the status of
 * the other members comes from the hub's own `wg show` (the c3 API's GET /security/wireguard, read over the mesh with no bearer): its
 * latest handshake and transfer counters per peer. A member the phone is itself peered with is read DIRECT; the others are read VIA HUB.
 * Pure, so the roster order, the merge and the two parsers are unit tested.
 */
object MeshMembers {

    const val DIRECT = "direct"
    const val VIA_HUB = "via hub"
    const val HUB_UNREAD = "hub unread"

    /** A declared mesh member. [state] is its lifecycle (active, standby, relaunching, retired); anything but active is grey with that word. */
    data class Member(val name: String, val order: Int, val kind: String, val ips: List<String>, val state: String)

    /** One peer of the hub's `wg show`. */
    data class HubPeer(val iface: String, val allowedIps: List<String>, val handshakeAgeS: Long?, val bytes: Long)

    /** What the hub answered at [atMs] (the phone's clock when it was read). */
    data class HubRead(val atMs: Long, val peers: List<HubPeer>)

    /** One row of the card before its traffic history is attached. [bytes] is the cumulative rx+tx counter (null = none read). */
    data class Row(val name: String, val order: Int, val state: String, val path: String, val handshakeMs: Long, val bytes: Long?, val mesh: String = "",
                   /** rx+tx bytes per second, oldest first (PeerHistory) */ val rates: List<Double> = emptyList(),
                   /** the newest handshake this process saw for the member (PeerHistory); 0 = never */ val seenMs: Long = 0L)

    fun hubVms(json: String): List<String> = runCatching {
        val a = JSONObject(json).optJSONArray("hubs") ?: return emptyList()
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    fun parseMembers(json: String): List<Member> = runCatching {
        val a = JSONObject(json).optJSONArray("members") ?: return emptyList()
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val ips = o.optJSONArray("ips")?.let { x -> (0 until x.length()).map { x.getString(it) } }.orEmpty()
            Member(o.optString("name"), o.optInt("order", Int.MAX_VALUE), o.optString("kind"), ips, o.optString("state").ifBlank { FleetPeers.ACTIVE })
        }.filter { it.name.isNotBlank() }.sortedBy { it.order }
    }.getOrDefault(emptyList())

    /** "1.20 MiB received, 3.40 MiB sent" -> bytes received + sent; unreadable = 0. */
    fun transferBytes(t: String): Long {
        val re = Regex("""([0-9.]+)\s*(B|KiB|MiB|GiB|TiB)\s+(received|sent)""")
        return re.findAll(t).sumOf { m ->
            val v = m.groupValues[1].toDoubleOrNull() ?: 0.0
            val mul = when (m.groupValues[2]) { "KiB" -> 1024.0; "MiB" -> 1024.0 * 1024; "GiB" -> 1024.0 * 1024 * 1024; "TiB" -> 1024.0 * 1024 * 1024 * 1024; else -> 1.0 }
            (v * mul).toLong()
        }
    }

    /** The c3 API's GET /security/wireguard body (an array of per-VM rows): the rows of the [hubs] that answered, as one read; null when none did. */
    fun parseHub(body: String, hubs: List<String>, nowMs: Long): HubRead? = runCatching {
        val a = JSONArray(body)
        val peers = mutableListOf<HubPeer>()
        var any = false
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (o.optString("vm") !in hubs || !o.optBoolean("ok")) continue
            any = true
            val ps = o.optJSONArray("peers") ?: continue
            for (j in 0 until ps.length()) {
                val p = ps.optJSONObject(j) ?: continue
                peers += HubPeer(p.optString("interface"), p.optString("allowedIps").split(',').map { it.trim().substringBefore('/') }.filter { it.isNotEmpty() },
                    if (p.isNull("handshake_age_s")) null else p.optLong("handshake_age_s"), transferBytes(p.optString("transfer")))
            }
        }
        if (any) HubRead(nowMs, peers) else null
    }.getOrNull()

    /**
     * Every declared member in its declared order, then the phone's own peers no member explains. [direct] are the phone's tunnel peers
     * (their [NetworkBadgeModel.PeerRow.fleetName] names the member); [hub] is the hub's last read or null.
     */
    fun merge(members: List<Member>, direct: List<NetworkBadgeModel.PeerRow>, hub: HubRead?, connected: Boolean, nowMs: Long): List<Row> {
        val used = mutableSetOf<NetworkBadgeModel.PeerRow>()
        val rows = members.sortedBy { it.order }.map { m ->
            val mine = direct.filter { it.fleetName == m.name }
            used += mine
            val viaHub = hub?.peers?.filter { hp -> hp.allowedIps.any { it in m.ips } }.orEmpty()
            when {
                mine.isNotEmpty() -> Row(m.name, m.order, m.state, DIRECT,
                    mine.maxOf { maxOf(it.lastHandshakeMs, it.lastSeenMs) }, if (connected) mine.sumOf { it.rx + it.tx } else null,
                    mine.map { it.mesh }.filter { it.isNotBlank() }.distinct().joinToString("+"))
                hub == null -> Row(m.name, m.order, m.state, HUB_UNREAD, 0L, null)
                else -> Row(m.name, m.order, m.state, VIA_HUB,
                    viaHub.mapNotNull { it.handshakeAgeS }.minOrNull()?.let { hub.atMs - it * 1000 } ?: 0L,
                    if (viaHub.isEmpty()) null else viaHub.sumOf { it.bytes })
            }
        }
        val extra = direct.filter { it !in used }.mapIndexed { i, p ->
            Row(p.fleetName.ifBlank { p.name.ifBlank { "peer" } }, 10_000 + i, p.status, DIRECT, maxOf(p.lastHandshakeMs, p.lastSeenMs),
                if (connected) p.rx + p.tx else null, p.mesh)
        }
        return rows + extra
    }

    /** "12 s" / "never" for a row: the same words as the direct rows. */
    fun ageText(handshakeMs: Long, nowMs: Long, unread: Boolean): String =
        if (unread) "unread" else if (handshakeMs <= 0L) "never" else WgLink.ago((nowMs - handshakeMs).coerceAtLeast(0L))

}
