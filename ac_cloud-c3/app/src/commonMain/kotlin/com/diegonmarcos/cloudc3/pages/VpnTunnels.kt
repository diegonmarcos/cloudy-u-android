package com.diegonmarcos.cloudc3.pages

/*
 * #2468 Network > VPN: the pure models of the Status page (diagram, fallback events), of Magic DNS, and the search match of Peers and Keys.
 * Every id, word and row comes from the declaration.
 */

internal fun vpnMatches(query: String, vararg fields: String): Boolean = query.isBlank() || fields.any { it.contains(query.trim(), ignoreCase = true) }

object VpnStatus {
    /** One box of the path diagram; [ink] is a declared state ink (up, bad, warn, neutral). */
    data class Node(val id: String, val label: String, val sub: String, val ink: String)
    data class Event(val atMs: Long, val from: String, val to: String)

    private const val KEEP = 50

    /** The tier carrying this phone: what the hub saw of its own peer first, else what the tunnel app reports; "" = not known. */
    fun activeTier(d: VpnFramework.Decl, r: VpnFramework.Readings, peers: List<VpnFramework.PeerRow>): String =
        peers.firstOrNull { it.thisPhone && it.state == VpnFramework.St.PASS && it.via.isNotBlank() }?.via ?: VpnFramework.reportedTier(d, r)

    /** [log] with the change to [tier] appended. An unknown tier is no change; the first tier seen is the start, not an event. */
    fun record(log: String, tier: String, nowMs: Long): String {
        if (tier.isBlank()) return log
        val lines = log.lines().filter { it.isNotBlank() }
        val last = lines.lastOrNull()?.substringAfterLast('|').orEmpty()
        return if (last == tier) log else (lines + "$nowMs|$last|$tier").takeLast(KEEP).joinToString("\n")
    }

    /** The changes of tier in [log], newest first. */
    fun events(log: String): List<Event> = log.lines().mapNotNull { l ->
        val p = l.split('|')
        p.getOrNull(0)?.toLongOrNull()?.takeIf { p.size == 3 && p[1].isNotBlank() }?.let { Event(it, p[1], p[2]) }
    }.reversed()

    /** The on-device probe times of a tier's rows: probe id to milliseconds. */
    fun latency(d: VpnFramework.Decl, r: VpnFramework.Readings, tier: String): List<Pair<String, Long>> =
        d.rows.filter { it.tier == tier && it.probe.isNotBlank() }.mapNotNull { row -> r.probes.firstOrNull { it.id == row.probe }?.let { it.id to it.ms } }.distinct()

    /** Device > underlay > active tier > hub per mesh > mesh, each coloured by its own reading; unread is never green or red. */
    fun diagram(d: VpnFramework.Decl, r: VpnFramework.Readings, cells: List<VpnFramework.Cell>, peers: List<VpnFramework.PeerRow>, sel: String): List<Node> {
        val cards = VpnFramework.tierCards(d, cells, r, sel)
        val link = r.link
        val device = when {
            link == null -> Node("device", "Device (this phone)", "not read: ${r.linkWhy}", "neutral")
            link.vpn -> Node("device", "Device (this phone)", "VPN network up: ${link.addresses.joinToString(", ")}", "up")
            else -> Node("device", "Device (this phone)", "no VPN network", "bad")
        }
        val under = cards.filter { it.tier.priority == 0 }.map { Node("underlay", "${it.tier.id} ${it.tier.label}", it.state, it.ink) }
        val active = activeTier(d, r, peers)
        val others = cards.filter { it.tier.priority > 0 && it.tier.id != active }.joinToString(" · ") { "${it.tier.id} ${it.state}" }
        val carrying = cards.firstOrNull { it.tier.id == active }
        val tier = if (carrying == null) Node("tier", "Active tier: not known", others, "neutral")
            else Node("tier", "${carrying.tier.id} ${carrying.tier.label} (carrying)", "${carrying.state} · $others", carrying.ink)
        val hubs = d.selected(sel).map { m ->
            val v = VpnFramework.verdict(d, cells, m.id)
            Node("hub_${m.id}", "Hub ${m.hubAlias} (${m.id})", v.text, v.ink)
        }
        val meshes = d.selected(sel).map { m ->
            val mine = peers.filter { it.mesh == m.id && it.declared }
            val fresh = mine.count { it.state == VpnFramework.St.PASS }
            val ink = if (r.wg == null || mine.isEmpty()) "neutral" else if (fresh == mine.size) "up" else if (fresh > 0) "warn" else "bad"
            Node("mesh_${m.id}", "Mesh ${m.cidr}", if (r.wg == null) "hub not read: ${r.wgWhy}" else "$fresh of ${mine.size} declared peers fresh", ink)
        }
        return listOf(device) + under + tier + hubs + meshes
    }
}

object VpnDns {
    /** The declared DNS entries that are names, not addresses: the wg-quick search domains. */
    fun searchDomains(p: VpnFramework.Profile): List<String> = p.dns.filter { VpnFramework.ipBytes(it) == null }

    private fun bits(route: String) = route.substringAfter('/', "").toIntOrNull() ?: 0

    /** The peers a profile sends the default route of one family to (IPv4: a /0../2 prefix; IPv6: ::/0). */
    fun exitNodes(p: VpnFramework.Profile, v6: Boolean): List<String> =
        p.peers.filter { q -> q.routes.any { (':' in it) == v6 && bits(it) <= if (v6) 0 else 2 } }.map { "${it.name} (${it.mesh})" }.distinct()

    /** Prefixes outside the meshes that a peer routes: what a subnet router advertises (IPv4 carve-outs of a full profile are not one). */
    fun subnetRoutes(d: VpnFramework.Decl, p: VpnFramework.Profile): List<Pair<String, String>> {
        val v4Exit = exitNodes(p, v6 = false).isNotEmpty()
        fun inMesh(route: String) = d.meshes.any { VpnFramework.inCidr(route.substringBefore('/'), it.cidr) || VpnFramework.inCidr(route.substringBefore('/'), it.cidr6) }
        return p.peers.flatMap { q ->
            q.routes.filter { !inMesh(it) && if (':' in it) bits(it) >= 32 else !v4Exit && bits(it) > 0 }.map { q.name to it }
        }.distinct()
    }
}
