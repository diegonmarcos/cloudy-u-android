package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.NetLive
import com.diegonmarcos.cloudc3.pages.VpnFramework
import com.diegonmarcos.cloudc3.pages.VpnFramework.St
import com.diegonmarcos.cloudc3.pages.VpnModel
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2015 The 3-tier VPN framework console as pure functions over this repository's own declaration (data/vpn_framework.json) and
 * REAL-shaped readings (the hub's wg show answer, Android's link properties, the tunnel app's DNS report, the probe suite).
 * The property that matters most: a row with no reading is UNTESTED or NOT-PROVISIONED and nothing ever falls back to green.
 */
class VpnFrameworkTest {

    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private fun read(p: String) = Json.parseToJsonElement(File(appDir(), p).readText()).jsonObject
    private val d by lazy { VpnFramework.parse(read("data/vpn_framework.json")) }
    private val mesh by lazy { read("data/mesh.json") }
    private val now = 1_800_000_000_000L

    private fun peer(ip: String, handshake: String, endpoint: String) = NetLive.WgPeer(endpoint, listOf("$ip/32"), handshake, "1.2 MiB received, 3.4 MiB sent")

    /** The hub of BOTH meshes (oci-analytics since the hub move, #2166), holding this phone's peer (10.0.0.9 / 10.1.0.9) and one spoke on each mesh. */
    private fun hubs(handshake: String = "12 seconds ago", endpoint: String = "203.0.113.7:40000") = listOf(
        NetLive.WgVm("oci-analytics", listOf(peer("10.0.0.9", handshake, endpoint), peer("10.0.0.3", "20 seconds ago", "203.0.113.9:51820"),
            peer("10.1.0.9", handshake, endpoint), peer("10.1.0.3", "20 seconds ago", "203.0.113.9:51821"))),
    )

    private fun link(vpn: Boolean = true, mtu: Int = 1380) = VpnFramework.Link(
        vpn, true, if (vpn) listOf("10.0.0.9", "10.1.0.9", "fd0c:1d00::9", "fd0c:1d01::9") else emptyList(),
        if (vpn) listOf("10.0.0.0/24", "10.1.0.0/24", "fd0c:1d00::/64", "fd0c:1d01::/64") else emptyList(), mtu, now,
    )

    private fun tunnel(active: List<String> = listOf("10.0.0.1", "10.1.0.1"), ok: Boolean = true, mode: String? = "opportunistic") = VpnFramework.TunnelDns(
        onVpn = true, meshUp = true, activeServers = active, privateMode = mode, privateActive = false, privateServer = null,
        presetId = "fleet", presetLabel = "Fleet only", verdictOk = ok, needsConsent = false, verdictWhy = if (ok) "" else "the VPN's resolvers are not the preset's",
        promised = listOf("10.0.0.1", "10.1.0.1"), actual = active,
        servers = mapOf("10.0.0.1" to (true to "c3.mesh -> 10.0.0.6"), "10.1.0.1" to (true to "c3.mesh -> 10.1.0.4")), answering = active.firstOrNull(), atMs = now,
    )

    private fun healthy(wg: List<NetLive.WgVm>? = hubs(), link: VpnFramework.Link? = link(), tunnel: VpnFramework.TunnelDns? = tunnel(), probes: List<VpnModel.Probe> = emptyList()) =
        VpnFramework.Readings(wg, if (wg == null) "HTTP 401" else "", if (wg == null) 0 else now, probes, if (probes.isEmpty()) 0 else now, link, if (link == null) "not read" else "", tunnel, if (tunnel == null) "the tunnel app is not installed" else "", now)

    private fun cell(cells: List<VpnFramework.Cell>, id: String) = cells.first { it.id == id }

    @Test
    fun `the declaration carries the framework - four tiers, eight layers, eight states, both meshes with their v6 prefix`() {
        assertEquals(listOf("T0", "T1", "T2", "T3", "T4"), d.tiers.map { it.id })
        assertEquals(listOf("L0", "L1", "L2", "L3", "L4", "L5", "L6", "POSTURE"), d.layers.map { it.id })
        assertEquals(St.values().map { it.name }, d.states.map { it.id })
        assertEquals(listOf("wg0", "wg-public"), d.meshes.map { it.id })
        assertEquals(listOf("10.0.0.0/24" to "fd0c:1d00::/64", "10.1.0.0/24" to "fd0c:1d01::/64"), d.meshes.map { it.cidr to it.cidr6 })
        assertEquals("#2166 oci-analytics is the hub of both meshes; gcp-proxy is a standby member, never a peer", listOf("oci-analytics", "oci-analytics"), d.meshes.map { it.hubAlias })
        assertTrue(d.meshes.all { m -> m.peers.none { it.name == "gcp-proxy" } })
        assertTrue(d.resolvers.containsAll(listOf("10.0.0.1", "10.1.0.1")))
        assertFalse("tier 3 is declared not provisioned", d.tier("T3")!!.provisioned)
        assertEquals("com.diegonmarcos.superapp", d.tunnelPackage)
        assertEquals("net/dns/overview", d.tunnelDnsRoute)
    }

    @Test
    fun `add-only - every legacy probe of the suite is the legacy of exactly one row`() {
        val legacy = read("data/ops_maps.json")["vpn"]!!.jsonObject["probes"]!!.jsonArray.map { it.jsonPrimitive.content }
        legacy.forEach { id -> assertEquals("legacy probe $id", 1, d.rows.count { it.legacy == id && it.probe == id }) }
        assertEquals(legacy, VpnFramework.probesFor(d).sortedBy { legacy.indexOf(it) })
        assertEquals(listOf(VpnModel.DIRECT, VpnModel.RELAY, VpnModel.CLOUDFLARE), d.tiers.map { it.legacy }.filter { it.isNotBlank() })
    }

    @Test
    fun `with nothing read no row, no matrix cell and no verdict is green`() {
        val r = VpnFramework.Readings(nowMs = now)
        val cells = VpnFramework.evaluate(d, r)
        assertTrue(cells.size >= d.rows.size)
        assertEquals(emptyList<String>(), cells.filter { it.state == St.PASS }.map { it.id })
        assertTrue(cells.all { it.state == St.UNTESTED || it.state == St.NOT_PROVISIONED })
        d.meshes.forEach { m ->
            val v = VpnFramework.verdict(d, cells, m.id)
            assertEquals("UNTESTED", v.id); assertNull(v.up); assertEquals("neutral", v.ink)
            val mx = VpnFramework.matrix(d, cells, m.id)
            assertTrue((mx.rows.flatMap { it.cells.values } + mx.strips.map { it.second }).none { it.state == St.PASS })
        }
        assertTrue(VpnFramework.tierCards(d, cells, r).none { it.state == "ACTIVE" || it.state == "AVAILABLE" })
        assertEquals("NOT-PROVISIONED", VpnFramework.tierCards(d, cells, r).first { it.tier.id == "T3" }.state)
        assertFalse(VpnFramework.allGreen(d, cells))
    }

    @Test
    fun `a healthy direct session reads PASS on tier 1 and the verdict stays unverified while inputs have no source`() {
        val r = healthy()
        val cells = VpnFramework.evaluate(d, r)
        d.meshes.forEach { m ->
            assertEquals(St.PASS, cell(cells, "t1.l2.session.${m.id}").state)
            assertEquals(St.NA, cell(cells, "t2.l2.session.${m.id}").state)
            assertEquals(St.PASS, cell(cells, "l3.addr.${m.id}").state)
            assertEquals(St.PASS, cell(cells, "l3.route.${m.id}").state)
            assertEquals("T1", cell(cells, "l3.route.${m.id}").tier)
            assertEquals(St.PASS, cell(cells, "l4.dns.resolver.${m.id}").state)
            val v = VpnFramework.verdict(d, cells, m.id)
            assertEquals("UP_UNVERIFIED", v.id)
            assertTrue("the unverified inputs are named", v.unverified.containsAll(listOf("service", "trust", "fallback tier 2")))
            assertTrue(v.text.contains("untested"))
        }
        assertEquals(St.PASS, cell(cells, "l4.dns.active_set").state)
        assertEquals(St.PASS, cell(cells, "posture.link_mtu").state)
        assertEquals(St.UNTESTED, cell(cells, "posture.always_on").state)
        assertEquals(St.UNTESTED, cell(cells, "t2.l1.relay_key").state)
        assertEquals(St.NOT_PROVISIONED, cell(cells, "t3.l1.credentials").state)
        val cards = VpnFramework.tierCards(d, cells, r)
        assertEquals(listOf("ACTIVE", "ACTIVE", "UNTESTED", "NOT-PROVISIONED", "NOT-PROVISIONED"), cards.map { it.state })
        assertEquals("1380", cards[1].mtuLive)
        assertTrue(cards.all { it.drift.isEmpty() })
        assertTrue(VpnFramework.allGreen(d, cells))
        // every evaluated row says where it came from and when
        cells.filter { it.state == St.PASS }.forEach { assertTrue(it.id, it.source.isNotBlank() && it.atMs == now) }
    }

    @Test
    fun `mesh healthy and Android DNS wrong - tier 1 stays green and one device DNS strip row is red`() {
        val r = healthy(tunnel = tunnel(active = listOf("10.0.0.1", "192.0.2.53"), ok = false), probes = listOf(VpnModel.Probe("udp", true, 0, "2 peers, newest 12s ago")))
        val cells = VpnFramework.evaluate(d, r)
        assertEquals(listOf("udp"), VpnFramework.autoProbes(d))
        assertEquals("a probe derived from the hub read is as old as that read", now, cell(cells, "t1.l2.fleet_handshake").atMs)
        assertEquals(St.FAIL, cell(cells, "l4.dns.active_set").state)
        val blocked = cell(cells, "l4.dns.preset_in_effect")
        assertEquals(St.BLOCKED, blocked.state); assertEquals("l4.dns.active_set", blocked.dep)
        assertEquals("BLOCKED(l4.dns.active_set)", d.word(blocked.state, blocked.dep))
        assertEquals("only the root is red", listOf("l4.dns.active_set"), cells.filter { it.state == St.FAIL }.map { it.id })
        d.meshes.forEach { m ->
            val mx = VpnFramework.matrix(d, cells, m.id)
            assertEquals(St.PASS, mx.rows.first { it.layer.id == "L2" }.cells["T1"]!!.state)
            assertEquals(St.FAIL, mx.strip("device_dns").state)
            val v = VpnFramework.verdict(d, cells, m.id)
            assertEquals("UP_DEGRADED_DEVICE_DNS", v.id); assertEquals(true, v.up); assertEquals("warn", v.ink)
        }
        val causes = VpnFramework.causes(d, cells)
        assertEquals(listOf("DEVICE_DNS"), causes.map { it.id })
        assertEquals(2, causes[0].rows.size); assertEquals("set_fleet_resolvers", causes[0].action)
        assertEquals("1 cause: DEVICE_DNS 2 rows", VpnFramework.causesLine(causes))
        assertFalse(VpnFramework.allGreen(d, cells))
    }

    @Test
    fun `a loopback endpoint is the relay tier, a stale handshake is DOWN (transport)`() {
        val relay = VpnFramework.evaluate(d, healthy(wg = hubs(endpoint = "127.0.0.1:51830")))
        assertEquals(St.PASS, cell(relay, "t2.l2.session.wg0").state); assertEquals(St.NA, cell(relay, "t1.l2.session.wg0").state)
        assertEquals("T2", cell(relay, "l3.route.wg0").tier)
        assertEquals("ACTIVE", VpnFramework.tierCards(d, relay, healthy(wg = hubs(endpoint = "127.0.0.1:51830"))).first { it.tier.id == "T2" }.state)
        val stale = VpnFramework.evaluate(d, healthy(wg = hubs(handshake = "3 hours ago")))
        assertEquals(St.FAIL, cell(stale, "t1.l2.session.wg0").state)
        assertEquals("DOWN_TRANSPORT", VpnFramework.verdict(d, stale, "wg0").id)
        assertEquals("bad", VpnFramework.verdict(d, stale, "wg0").ink)
        assertEquals(VpnFramework.UNKNOWN_TIER, cell(stale, "l3.route.wg0").tier)
        val card = VpnFramework.tierCards(d, stale, healthy(wg = hubs(handshake = "3 hours ago"))).first { it.tier.id == "T1" }
        assertEquals("UNAVAILABLE", card.state); assertTrue("declared enabled and live unavailable is drift", card.drift.isNotEmpty())
    }

    @Test
    fun `no VPN network for this app - the address row fails, the route row is blocked on it, the session cannot be read`() {
        val cells = VpnFramework.evaluate(d, healthy(link = link(vpn = false)))
        assertEquals(St.FAIL, cell(cells, "l3.addr.wg0").state)
        assertEquals(St.BLOCKED, cell(cells, "l3.route.wg0").state); assertEquals("l3.addr.wg0", cell(cells, "l3.route.wg0").dep)
        assertEquals(St.UNTESTED, cell(cells, "t1.l2.session.wg0").state)
        assertEquals(St.WARN, cell(cells, "posture.vpn_network").state)
        assertEquals("DOWN_ROUTING", VpnFramework.verdict(d, cells, "wg0").id)
        assertEquals("NO_MESH_ADDRESS", VpnFramework.causes(d, cells).first().id)
    }

    @Test
    fun `an unread hub is UNTESTED, a refused prober is PROBE-ERROR, tier 3 rows are NOT-PROVISIONED, a skipped probe is never green`() {
        val unread = VpnFramework.evaluate(d, healthy(wg = null))
        assertEquals(St.UNTESTED, cell(unread, "t1.l2.session.wg0").state); assertTrue(cell(unread, "t1.l2.session.wg0").evidence.contains("HTTP 401"))
        val probes = listOf(
            VpnModel.Probe("relay", false, 12, "socket failed: EPERM (Operation not permitted)"), VpnModel.Probe("pinned", true, 30, "TCP connected"),
            VpnModel.Probe("cloudflare", false, 80, "gateway=off: this device is not enrolled in Cloudflare One"),
            VpnModel.Probe("doh", null, 0, "not probed here: DoH is the mesh app's rung, Cloud C3 resolves through Android only"),
            VpnModel.Probe("udp", null, 0, "not read: the API's wireguard read failed"), VpnModel.Probe("dns", false, 9, "no address"),
        )
        val cells = VpnFramework.evaluate(d, healthy(probes = probes))
        assertEquals(St.PROBE_ERROR, cell(cells, "t2.l1.relay_reach").state)
        assertEquals(St.PASS, cell(cells, "t0.bootstrap.pinned").state)
        assertEquals(St.NOT_PROVISIONED, cell(cells, "t3.l1.cf_edge").state)
        assertEquals(St.NA, cell(cells, "t0.bootstrap.doh").state)
        assertEquals(St.UNTESTED, cell(cells, "t1.l2.fleet_handshake").state)
        assertEquals(St.FAIL, cell(cells, "t0.bootstrap.dns").state)
        assertEquals(St.UNTESTED, cell(VpnFramework.evaluate(d, healthy()), "t0.bootstrap.dns").state)
        assertTrue(VpnFramework.tally(d, cells).contains("1 PROBE-ERROR"))
    }

    @Test
    fun `the mesh selector narrows rows, verdicts and peers to one mesh`() {
        val both = VpnFramework.evaluate(d, healthy())
        val one = VpnFramework.evaluate(d, healthy(), "wg0")
        assertTrue(one.none { it.mesh == "wg-public" }); assertTrue(both.any { it.mesh == "wg-public" })
        assertEquals(listOf("wg0"), d.selected("wg0").map { it.id }); assertEquals(2, d.selected(VpnFramework.BOTH).size)
        assertTrue(VpnFramework.peers(d, mesh, healthy(), "wg0").all { it.mesh == "wg0" })
    }

    @Test
    fun `peers are declared against present - handshake and counters only, the hub is not judged, an unread interface is UNTESTED`() {
        // as the live hub is (2026-12-23): this phone (termux) is declared standby on wg0; its wg-public peer also routes its wg0 address
        val live = hubs().map { h -> h.copy(peers = h.peers.filterNot { "10.0.0.9/32" in it.allowedIps }
            .map { p -> if ("10.1.0.9/32" in p.allowedIps) p.copy(allowedIps = p.allowedIps + "10.0.0.9/32", iface = "wg-public") else p }) }
        val rows = VpnFramework.peers(d, mesh, healthy(wg = live))
        val standby = rows.first { it.mesh == "wg0" && it.wgIp == "10.0.0.9" }
        assertEquals(St.STANDBY, standby.state); assertTrue(standby.declared); assertTrue(standby.thisPhone); assertEquals(false, standby.present)
        assertEquals("declared standby: the hub holds no wg0 peer for this address; its wg-public peer routes it", standby.evidence)
        val held = VpnFramework.peers(d, mesh, healthy()).first { it.mesh == "wg0" && it.wgIp == "10.0.0.9" }
        assertEquals(St.WARN, held.state); assertEquals("declared standby, present on the hub", held.evidence); assertTrue(held.declared)
        assertEquals(St.UNTESTED, VpnFramework.peers(d, mesh, healthy(wg = null)).first { it.mesh == "wg0" && it.wgIp == "10.0.0.9" }.state)
        val me = rows.first { it.mesh == "wg-public" && it.wgIp == "10.1.0.9" }
        assertEquals(St.PASS, me.state); assertTrue(me.thisPhone); assertEquals(true, me.present); assertEquals("T1", me.via); assertEquals(12L, me.ageS)
        assertNull("one sample cannot say whether the counters move", me.moving)
        assertEquals(St.NA, rows.first { it.mesh == "wg0" && it.role == "hub" }.state)
        val mail = rows.first { it.mesh == "wg0" && it.name == "oci-mail" }
        assertEquals(St.PASS, mail.state); assertTrue(mail.fingerprint.contains("…")); assertEquals("25", mail.keepalive)
        assertEquals(St.FAIL, rows.first { it.mesh == "wg0" && it.name == "oci-apps" }.state)
        assertEquals("declared, absent on the hub", rows.first { it.mesh == "wg0" && it.name == "oci-apps" }.evidence)
        // the answer carries only wg0: the other mesh's interface was not read, which is not the same as absent
        val wg0Only = VpnFramework.peers(d, mesh, healthy(wg = hubs().map { h -> h.copy(peers = h.peers.filter { p -> p.allowedIps.all { it.startsWith("10.0.0.") } }) }))   // the one hub (oci-analytics) answers with wg0 peers only
        assertTrue(wg0Only.filter { it.mesh == "wg-public" && it.role != "hub" }.all { it.state == St.UNTESTED })
        val unread = VpnFramework.peers(d, mesh, healthy(wg = null))
        assertTrue(unread.filter { it.role != "hub" }.all { it.state == St.UNTESTED && it.present == null })
        // a peer the hub holds that nobody declared is listed, not dropped
        val extra = VpnFramework.peers(d, mesh, healthy(wg = hubs().let { h -> listOf(h[0].copy(peers = h[0].peers + peer("10.0.0.77", "5 seconds ago", "203.0.113.1:1"))) }))
        assertEquals(St.WARN, extra.first { it.wgIp == "10.0.0.77" }.state); assertFalse(extra.first { it.wgIp == "10.0.0.77" }.declared)
        // two samples say whether the counters move
        val prev = VpnFramework.transfers(rows).toMutableMap().apply { put("wg-public|10.1.0.9", "1 KiB received, 1 KiB sent"); put("wg0|10.0.0.3", "1 KiB received, 1 KiB sent") }
        listOf("wg-public" to "10.1.0.9", "wg0" to "10.0.0.3").forEach { (m, ip) ->
            assertEquals(true, VpnFramework.peers(d, mesh, healthy(wg = live), prev = prev).first { it.mesh == m && it.wgIp == ip }.moving)
            assertEquals(false, VpnFramework.peers(d, mesh, healthy(wg = live), prev = VpnFramework.transfers(rows)).first { it.mesh == m && it.wgIp == ip }.moving)
        }
    }

    @Test
    fun `keys are a fingerprint or a status, never a value, and an absent source is never green`() {
        val keys = VpnFramework.keys(d, mesh, VpnFramework.evaluate(d, healthy()))
        assertTrue(keys.none { it.state == St.PASS })
        assertTrue(keys.any { it.id == "wg_peers.oci-mail" && it.fingerprint.contains("…") })
        keys.forEach { assertTrue(it.id, it.fingerprint.length <= 16) }
        assertEquals(St.UNTESTED, keys.first { it.id == "relay_key" }.state)
        assertEquals(St.NOT_PROVISIONED, keys.first { it.id == "cloudflare_one" }.state)
        assertEquals(St.NOT_PROVISIONED, keys.first { it.id == "device_mtls" }.state)
        assertTrue(keys.first { it.id == "relay_key" }.fields.map { it.first }.containsAll(listOf("loaded", "fingerprint", "loaded at", "source", "matches hub fingerprint")))
        val text = File(appDir(), "data/vpn_framework.json").readText()
        listOf("private_key", "preshared", "PrivateKey", "PresharedKey").forEach { assertFalse("$it in the declaration", text.contains(it)) }
    }

    @Test
    fun `the tunnel app report is parsed from its real shape and an answer that is not the report is refused`() {
        val body = """{"preset":{"id":"fleet","label":"Fleet only","chosen":true},"mesh_up":true,"engine_idle":false,
            "verdict":{"ok":false,"needs_consent":false,"why":"not the preset","promised":["10.0.0.1"],"actual":["192.0.2.53"],"engine":"x"},
            "android":{"private_dns_mode":"hostname","specifier":"dns.example","private_dns_active":true,"private_dns_server":"dns.example","on_vpn":true,"active_servers":["192.0.2.53"],"network_dns":["192.0.2.1"]},
            "apps":[],"servers":[{"address":"10.0.0.1","protocol":"plain","roles":["mesh-only"],"presets":[],"reachable":false,"ms":null,"probe":"SocketTimeoutException","in_use_now":false,"answering_now":false}],"answering":null}"""
        val t = VpnFramework.parseTunnelDns(Json.parseToJsonElement(body).jsonObject, now)
        assertNotNull(t); t!!
        assertEquals(listOf("192.0.2.53"), t.activeServers); assertEquals("hostname", t.privateMode); assertEquals(false, t.verdictOk); assertNull(t.answering)
        assertNull(VpnFramework.parseTunnelDns(JsonObject(emptyMap()), now))
        val cells = VpnFramework.evaluate(d, healthy(tunnel = t))
        assertEquals(St.FAIL, cell(cells, "l4.dns.active_set").state)
        assertEquals(St.WARN, cell(cells, "l4.dns.private_dns_mode").state)
        assertEquals(St.FAIL, cell(cells, "l4.dns.resolver.wg0").state)
        assertEquals(St.UNTESTED, cell(cells, "l4.dns.resolver.wg-public").state)
        assertEquals("DEGRADED_HUB_DNS", VpnFramework.verdict(d, cells, "wg0").id)
        val none = VpnFramework.evaluate(d, healthy(tunnel = null))
        assertEquals(St.UNTESTED, cell(none, "l4.dns.active_set").state); assertTrue(cell(none, "l4.dns.active_set").evidence.contains("not installed"))
    }

    @Test
    fun `addresses are matched without any lookup`() {
        assertTrue(VpnFramework.inCidr("10.0.0.9", "10.0.0.0/24")); assertFalse(VpnFramework.inCidr("10.1.0.9", "10.0.0.0/24"))
        assertTrue(VpnFramework.inCidr("fd0c:1d00::9", "fd0c:1d00::/64")); assertFalse(VpnFramework.inCidr("fd0c:1d01::9", "fd0c:1d00::/64"))
        assertTrue(VpnFramework.inCidr("10.0.0.3/32", "10.0.0.0/24")); assertFalse(VpnFramework.inCidr("mesh.example", "10.0.0.0/24"))
        assertTrue(VpnFramework.covers("0.0.0.0/0", "10.0.0.0/24")); assertTrue(VpnFramework.covers("10.0.0.0/24", "10.0.0.0/24"))
        assertFalse(VpnFramework.covers("10.0.0.0/25", "10.0.0.0/24")); assertFalse(VpnFramework.covers("::/0", "10.0.0.0/24"))
        assertNull(VpnFramework.ipBytes("300.1.1.1")); assertEquals(16, VpnFramework.ipBytes("2603:c026:c104:8f00:0:c704:63b:6eee")!!.size)
    }

    @Test
    fun `the baseline is the facts of a run with no red row and the diff names what moved`() {
        val r = healthy(); val cells = VpnFramework.evaluate(d, r)
        val stored = VpnFramework.encodeBaseline(VpnFramework.facts(d, cells, r), now)
        val back = VpnFramework.decodeBaseline(stored)!!
        assertEquals(now, back.first); assertEquals(VpnFramework.facts(d, cells, r), back.second)
        assertNull(VpnFramework.decodeBaseline("")); assertNull(VpnFramework.decodeBaseline("not json"))
        val r2 = healthy(tunnel = tunnel(active = listOf("192.0.2.53"), ok = false)); val c2 = VpnFramework.evaluate(d, r2)
        val moved = VpnFramework.diff(back.second, VpnFramework.facts(d, c2, r2))
        assertTrue(moved.toString(), moved.any { it.startsWith("VPN resolvers: 10.0.0.1, 10.1.0.1 -> 192.0.2.53") })
        assertTrue(moved.any { it.startsWith("Verdict wg0:") })
        assertEquals(emptyList<String>(), VpnFramework.diff(back.second, VpnFramework.facts(d, cells, r)))
    }

    @Test
    fun `the exported report masks public addresses and keeps mesh ones`() {
        val r = healthy(); val cells = VpnFramework.evaluate(d, r)
        val text = VpnFramework.text(d, cells, r, VpnFramework.BOTH, "")
        assertFalse(text.contains("203.0.113.7")); assertTrue(text.contains("x.x.x.x")); assertTrue(text.contains("10.0.0.9"))
        assertTrue(text.contains("t1.l2.session.wg0")); assertTrue(text.contains("matrix wg0")); assertTrue(text.contains("no run without a red row recorded yet"))
        assertEquals("[v6]:51821 x.x.x.x:443 10.0.0.1", VpnFramework.redact("[2603:c026:c104:8f00:0:c704:63b:6eee]:51821 35.226.147.64:443 10.0.0.1"))
        assertEquals("no reading", VpnFramework.age(0, now)); assertEquals("30s ago", VpnFramework.age(now - 30_000, now))
    }

    @Test
    fun `management - every action names its effect boundary, a hub write is not wired, the device DNS fix is read back`() {
        assertEquals(listOf("DEV", "HUB", "DECL", "RO"), d.effects.keys.toList())
        d.actions.filter { it.effect == "HUB" || it.effect == "DECL" }.forEach { assertTrue("${it.id} is wired", it.backing.isBlank()) }
        val fix = d.actions.first { it.id == "set_fleet_resolvers" }
        assertEquals("l4.dns.active_set", fix.readback); assertEquals("app:tunnel", fix.backing)
        assertFalse("the one tap needs a tunnel app write route that does not exist yet", d.source(fix.source).provisioned)
        assertEquals("set_fleet_resolvers", d.causes.first { it.id == "DEVICE_DNS" }.action)
        // every page of the declaration that shows key rows blocks screenshots, and the pages show their management block
        d.pages.forEach { (id, p) -> if ("keys" in p.blocks) assertTrue("$id shows keys and allows screenshots", p.secure) }
        assertTrue(d.page("keys")!!.secure); assertTrue("keys" in d.page("keys")!!.blocks)
        listOf("tiers", "health", "peers", "probes", "keys").forEach { assertTrue("$it has no management block", "actions" in d.page(it)!!.blocks) }
        // the on-device runs are scoped by the declaration: tier 2 owns the relay probe, layer 0 the bootstrap probes
        assertEquals(listOf("relay"), VpnFramework.probesFor(d, tier = "T2")); assertEquals(listOf("dns", "pinned", "doh"), VpnFramework.probesFor(d, layer = "L0"))
        assertEquals(emptyList<String>(), VpnFramework.probesFor(d, layer = "L6"))
    }

    @Test
    fun `every page binds blocks the console knows and every declared reference resolves`() {
        val known = setOf("strip", "selector", "tier_cards", "matrix", "rows", "verdict", "causes", "diff", "actions", "peers", "keys", "legacy", "tier_rows", "status", "summary", "magic_dns")
        fun ids(a: kotlinx.serialization.json.JsonArray): List<String> = a.flatMap { listOf(it.jsonObject["id"]!!.jsonPrimitive.content) + ids(it.jsonObject["pages"]?.jsonArray ?: kotlinx.serialization.json.JsonArray(emptyList())) }
        val nav = ids(read("build.json")["ui"]!!.jsonObject["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "network" }["pages"]!!.jsonArray)
            .filter { it.startsWith("vpn_") && it != "vpn_tunnels" }   // #2468 the tunnels page only holds its sub-pages; #2218 the pillars and the tier pages, nested ones included (VPN Tiers in Topo, VPN Health in Health)
        assertEquals((nav + d.pages.values.flatMap { it.include }).toSet(), d.pages.keys)   // Probes is INCLUDED in Health: it keeps its own binding
        d.pages.forEach { (id, p) ->
            assertTrue("$id binds an unknown block", known.containsAll(p.blocks)); assertTrue("$id dropped the legacy view", "legacy" in p.blocks || p.tier.isNotBlank() || id in setOf("vpn_status", "vpn_summary", "vpn_magicdns"))
            assertTrue("$id binds an unknown layer", d.layers.map { it.id }.containsAll(p.layers))
        }
        val ids = VpnFramework.evaluate(d, VpnFramework.Readings()).map { it.id }.toSet()
        d.inputs.flatMap { it.rows }.forEach { p -> d.meshes.forEach { m -> assertTrue("verdict row $p", p.replace("{mesh}", m.id) in ids) } }
        d.rows.forEach { row -> assertTrue("${row.id} has no declared source", d.sources.containsKey(row.source)); assertTrue(d.tier(row.tier) != null || row.tier in listOf("", VpnFramework.ACTIVE)) }
        d.rows.filter { it.eval == "none" }.forEach { assertFalse("${it.id} has a source and no evaluator", d.source(it.source).provisioned) }
        d.causes.forEach { c -> assertTrue("cause ${c.id} names action ${c.action}", d.actions.any { it.id == c.action }) }
        d.actions.forEach { a -> assertTrue(a.id, d.effects.containsKey(a.effect)); assertTrue(a.id, a.pages.all { d.pages.containsKey(it) }); if (a.backing.isBlank()) assertTrue("${a.id} has no backing and says nothing", a.what.isNotBlank()) }
    }

    // ── #2015 follow-up: the rows bound to the tunnel app's mesh report (fleet IPC net/mesh/report, #2014) ──

    private fun fixture(name: String) = read("test/fixtures/mesh-report-2015-$name.json")
    private fun body(name: String): String = fixture(name)["body"]!!.let { if (it is JsonObject) it.toString() else it.jsonPrimitive.content }
    private fun status(name: String) = fixture(name)["status"]!!.jsonPrimitive.content.toInt()
    private fun asked(name: String) = fixture(name)["path_mtu"]!!.jsonPrimitive.content.toBoolean()
    private fun reply(name: String, text: String = body(name)) = VpnFramework.readReportReply(d, status(name), text, now, asked(name))
    private fun withReport(r: VpnFramework.Readings, rep: Pair<VpnFramework.TunnelReport?, String>) = r.copy(report = rep.first, reportWhy = rep.second)
    private val bound by lazy { d.rows.filter { it.eval == "report_field" } }
    private fun boundCells(cells: List<VpnFramework.Cell>) = cells.filter { it.row.eval == "report_field" }
    private val relayUp = listOf(VpnModel.Probe("relay", true, 40, "TLS-443 trusted"))

    /** Every text the console can draw or export from these readings, in one string. */
    private fun drawn(r: VpnFramework.Readings): String {
        val cells = VpnFramework.evaluate(d, r)
        val keys = VpnFramework.keys(d, mesh, cells, r)
        return (cells.map { it.evidence + it.label + it.source } + keys.map { k -> k.fingerprint + k.evidence + k.fields.joinToString { it.first + it.second } } +
            VpnFramework.facts(d, cells, r).map { it.key + it.value } + VpnFramework.tierCards(d, cells, r).flatMap { it.evidence } +
            listOf(VpnFramework.text(d, cells, r, VpnFramework.BOTH, ""), VpnFramework.reportLine(d, r), r.report.toString())).joinToString("\n")
    }

    @Test
    fun `the mesh report binding is the declaration's - one route, eleven fields, every waiting row bound, the automatic query skips the path MTU`() {
        assertEquals("net/mesh/report", d.report.route); assertEquals("mesh.report.v1", d.report.schema)
        assertEquals(11, d.report.fields.size)
        assertEquals(mapOf("path_mtu" to "0"), VpnFramework.reportQuery(d, pathMtu = false)); assertEquals(emptyMap<String, String>(), VpnFramework.reportQuery(d, pathMtu = true))
        assertTrue(d.source("tunnel_report").provisioned)
        assertEquals("every field of the report feeds a row", d.report.fields.keys, bound.map { it.field }.toSet())
        assertTrue("no row still waits for a mesh report route", d.rows.none { it.source == "tunnel_report" && it.eval == "none" })
        listOf("posture.always_on", "posture.lockdown", "posture.vpn_slot", "posture.battery_exempt", "posture.active_profile", "posture.meshes_carried", "posture.carrying_tier",
            "t2.l1.relay_key", "keys.wg_device", "l2.handshake.{mesh}", "l1.mtu").forEach { id -> assertTrue("$id is not bound", bound.any { it.id == id }) }
        // the report's own row id of a field is the row this console binds it to
        val rep = reply("full").first!!
        bound.forEach { row -> assertEquals(row.id.removeSuffix(".{mesh}"), rep.fields[row.field]!!.row) }
    }

    @Test
    fun `a full report - one read feeds every bound row with the report's own state, detail and source`() {
        val (rep, why) = reply("full")
        assertNotNull(why, rep); rep!!
        assertEquals(11, rep.given); assertEquals(0, rep.dropped); assertTrue(rep.pathMtu)
        val r = withReport(healthy(probes = relayUp), rep to why)
        val cells = VpnFramework.evaluate(d, r)
        val want = mapOf("posture.always_on" to St.PASS, "posture.lockdown" to St.PASS, "posture.vpn_slot" to St.PASS, "posture.battery_exempt" to St.WARN,
            "posture.active_profile" to St.PASS, "posture.meshes_carried" to St.PASS, "posture.carrying_tier" to St.PASS, "t2.l1.relay_key" to St.PASS,
            "keys.wg_device" to St.PASS, "l2.handshake.wg0" to St.PASS, "l2.handshake.wg-public" to St.WARN, "l1.mtu" to St.PASS)
        assertEquals(want.keys, boundCells(cells).map { it.id }.toSet())
        want.forEach { (id, st) -> assertEquals(id, st, cell(cells, id).state) }
        boundCells(cells).forEach { c -> assertEquals(c.id, now, c.atMs); assertTrue(c.id, c.evidence.contains("reported source: ")); assertTrue(c.id, c.source.contains("net/mesh/report")) }
        assertTrue(cell(cells, "posture.battery_exempt").evidence.contains("engine NOT exempt"))
        assertTrue(cell(cells, "posture.vpn_slot").evidence.contains("holder_package: com.diegonmarcos.cloudlib.netwg"))
        assertTrue(cell(cells, "l2.handshake.wg-public").evidence.startsWith("last handshake 233 s ago")); assertTrue(cell(cells, "l2.handshake.wg0").evidence.contains("age_s: 41"))
        val mtu = cell(cells, "l1.mtu").evidence
        listOf("declared_text: 1380", "interface: 1380", "largest_answered: 1380", "1420=false").forEach { assertTrue("$it in $mtu", mtu.contains(it)) }
        assertEquals("T1", cell(cells, "l1.mtu").tier)
        // the phone side of the session has its own strip under the matrix and colours no tier cell
        assertEquals(St.PASS, VpnFramework.matrix(d, cells, "wg0").strip("phone_session").state); assertEquals(St.WARN, VpnFramework.matrix(d, cells, "wg-public").strip("phone_session").state)
        assertTrue("no tier cell holds the phone-side row", cells.filter { it.row.field == "handshake" }.all { it.tier.isEmpty() })
        // the verdict: the fallback input now has both of its rows read, so it leaves the unverified list; service and trust have no source and keep it UNVERIFIED
        d.meshes.forEach { m ->
            val v = VpnFramework.verdict(d, cells, m.id)
            assertEquals("UP_UNVERIFIED", v.id)
            assertFalse("fallback is read", "fallback tier 2" in v.unverified); assertTrue(v.unverified.containsAll(listOf("service", "trust")))
        }
        // without the relay reach probe the fallback input is still not read: one row is not the input
        val noProbe = VpnFramework.evaluate(d, withReport(healthy(), rep to why))
        assertTrue("fallback tier 2" in VpnFramework.verdict(d, noProbe, "wg0").unverified)
        // the same readings without the report are the verdict of before
        val beforeIt = VpnFramework.evaluate(d, healthy(probes = relayUp))
        assertTrue("fallback tier 2" in VpnFramework.verdict(d, beforeIt, "wg0").unverified)
        assertEquals(St.UNTESTED, cell(beforeIt, "posture.always_on").state)
        assertTrue(VpnFramework.reportLine(d, r).contains("11 of 11 fields given")); assertTrue(VpnFramework.reportLine(d, r).contains("0 undeclared keys dropped"))
        val facts = VpnFramework.facts(d, cells, r)
        assertEquals("T1", facts["Carrying tier (tunnel app)"]); assertEquals("true", facts["Always-on (tunnel app)"]); assertEquals("wg0, wg-public", facts["Meshes carried (tunnel app)"])
        assertEquals("T1", facts["Carrying tier wg0"])
        assertTrue(VpnFramework.tierCards(d, cells, r).first { it.tier.id == "T1" }.evidence.any { it.startsWith("tunnel app: reports this tier") })
    }

    @Test
    fun `the report places the rows of the carrying tier when the hub cannot say, and the hub's answer still comes first`() {
        val rep = reply("full")
        val hubUnread = VpnFramework.evaluate(d, withReport(healthy(wg = null), rep))
        d.meshes.forEach { m ->
            assertEquals("T1", cell(hubUnread, "l3.route.${m.id}").tier)
            assertEquals("nothing is left on the 'carrying tier not known' strip", 0, VpnFramework.matrix(d, hubUnread, m.id).strip("unplaced").total)
        }
        val before = VpnFramework.evaluate(d, healthy(wg = null))
        assertEquals(VpnFramework.UNKNOWN_TIER, cell(before, "l3.route.wg0").tier); assertTrue(VpnFramework.matrix(d, before, "wg0").strip("unplaced").total > 0)
        // the hub sees the session through the relay: its answer places the rows, whatever the report says
        val relay = VpnFramework.evaluate(d, withReport(healthy(wg = hubs(endpoint = "127.0.0.1:51830")), rep))
        assertEquals("T2", cell(relay, "l3.route.wg0").tier)
        // a report that does not know the tier places nothing
        val unknown = VpnFramework.evaluate(d, withReport(healthy(wg = null), reply("not-given")))
        assertEquals(VpnFramework.UNKNOWN_TIER, cell(unknown, "l3.route.wg0").tier)
        assertEquals("", VpnFramework.reportedTier(d, withReport(healthy(), reply("not-given"))))
        // a mesh the report does not list as carried is not placed by it
        val one = reply("full", body("full").replace("\"value\":[\"wg0\",\"wg-public\"]", "\"value\":[\"wg0\"]"))
        val partial = VpnFramework.evaluate(d, withReport(healthy(wg = null), one))
        assertEquals("T1", cell(partial, "l3.route.wg0").tier); assertEquals(VpnFramework.UNKNOWN_TIER, cell(partial, "l3.route.wg-public").tier)
    }

    @Test
    fun `a field the report marks not given is PROBE-ERROR with the report's own reason and is never green`() {
        val (rep, why) = reply("not-given")
        assertNotNull(why, rep); rep!!
        assertFalse(rep.pathMtu); assertEquals(8, rep.given)
        val r = withReport(healthy(probes = relayUp), rep to why)
        val cells = VpnFramework.evaluate(d, r)
        listOf("posture.always_on" to "always_on_vpn_app", "posture.lockdown" to "always_on_vpn_lockdown", "posture.battery_exempt" to "engine not given").forEach { (id, said) ->
            val c = cell(cells, id)
            assertEquals(id, St.PROBE_ERROR, c.state)
            assertTrue(c.evidence, c.evidence.startsWith("not given by the tunnel app: ")); assertTrue(c.evidence, c.evidence.contains(said))
            assertFalse("a not-given field shows no value", c.evidence.contains("value: "))
        }
        assertEquals(St.WARN, cell(cells, "posture.vpn_slot").state)
        listOf("posture.active_profile", "posture.meshes_carried", "posture.carrying_tier", "l2.handshake.wg0", "l2.handshake.wg-public", "l1.mtu").forEach { assertEquals(it, St.NA, cell(cells, it).state) }
        assertTrue(cell(cells, "l1.mtu").evidence.contains("path_note: skipped by the caller (path_mtu=0)"))
        assertEquals(emptyList<String>(), boundCells(cells).filter { it.state == St.PASS && it.id != "keys.wg_device" }.map { it.id })
        // the relay key is absent: the existing ladder case, with its existing cause and action
        assertEquals(St.FAIL, cell(cells, "t2.l1.relay_key").state)
        assertEquals("UP_REDUCED_RESILIENCE", VpnFramework.verdict(d, cells, "wg0").id)
        assertEquals("load_relay_key", VpnFramework.causes(d, cells).first { it.id == "NO_RELAY_KEY" }.action)
        val facts = VpnFramework.facts(d, cells, r)
        assertEquals("not given", facts["Always-on (tunnel app)"]); assertEquals("N/A", facts["Carrying tier (tunnel app)"])
        // whatever word comes with known:false, the row is the not-given state; a word the declaration does not map is UNTESTED
        val lying = reply("not-given", body("not-given").replaceFirst("\"state\":\"PROBE-ERROR\",\"known\":false", "\"state\":\"PASS\",\"known\":false"))
        assertEquals(St.PROBE_ERROR, cell(VpnFramework.evaluate(d, withReport(healthy(), lying)), "posture.always_on").state)
        val noKnown = reply("full", body("full").replaceFirst("\"state\":\"PASS\",\"known\":true", "\"state\":\"PASS\""))
        assertEquals("a field that does not say it is known is not given", St.PROBE_ERROR, cell(VpnFramework.evaluate(d, withReport(healthy(), noKnown)), "posture.always_on").state)
        val odd = reply("full", body("full").replaceFirst("\"state\":\"PASS\",\"known\":true", "\"state\":\"GREAT\",\"known\":true"))
        assertEquals(St.UNTESTED, cell(VpnFramework.evaluate(d, withReport(healthy(), odd)), "posture.always_on").state)
        St.values().forEach { st -> assertFalse(VpnFramework.reportState(d.report, d.word(st), known = false).first == St.PASS) }
        assertEquals(St.BLOCKED to "l4.dns.resolver.wg0", VpnFramework.reportState(d.report, "BLOCKED(l4.dns.resolver.wg0)", known = true))
        assertEquals(St.NA to "", VpnFramework.reportState(d.report, "N/A", known = true))
        // lockdown on with a split profile is the report's FAIL, with its own cause
        val split = reply("full", body("full").replace("\"state\":\"PASS\",\"known\":true,\"value\":false", "\"state\":\"FAIL\",\"known\":true,\"value\":true"))
        val sc = VpnFramework.evaluate(d, withReport(healthy(), split))
        assertEquals(St.FAIL, cell(sc, "posture.lockdown").state); assertEquals("open_always_on", VpnFramework.causes(d, sc).first { it.id == "LOCKDOWN_SPLIT" }.action)
    }

    @Test
    fun `a tunnel app older than the route - every bound row says to update the SuperApp and nothing fails`() {
        val (rep, why) = reply("op-unknown")
        assertNull(rep)
        assertEquals("tunnel app does not expose net/mesh/report (update the SuperApp)", why)
        assertEquals(fixture("op-unknown")["expect"]!!.jsonPrimitive.content, why)
        val r = withReport(healthy(probes = relayUp), rep to why)
        val cells = VpnFramework.evaluate(d, r)
        boundCells(cells).forEach { c -> assertEquals(c.id, St.UNTESTED, c.state); assertTrue(c.id, c.evidence.endsWith(why)); assertEquals(0L, c.atMs) }
        // everything else is the page of before
        assertEquals(St.PASS, cell(cells, "t1.l2.session.wg0").state); assertEquals("UP_UNVERIFIED", VpnFramework.verdict(d, cells, "wg0").id)
        assertTrue("fallback tier 2" in VpnFramework.verdict(d, cells, "wg0").unverified)
        assertTrue(VpnFramework.reportLine(d, r).endsWith("not read: $why"))
        assertEquals("not read", VpnFramework.facts(d, cells, r)["Always-on (tunnel app)"])
        val keys = VpnFramework.keys(d, mesh, cells, r)
        assertEquals(St.UNTESTED, keys.first { it.id == "wg_device" }.state); assertEquals("-", keys.first { it.id == "wg_device" }.fingerprint)
        assertTrue(keys.first { it.id == "relay_key" }.evidence.contains(why))
        // other answers that are not the report: each is a reason, none an exception
        assertEquals("the tunnel app answered 403 for net/mesh/report", VpnFramework.readReportReply(d, 403, "refused", now, false).second)
        assertTrue(VpnFramework.readReportReply(d, 200, "not json", now, false).second.contains("is not a report"))
        assertTrue(VpnFramework.readReportReply(d, 200, "{\"schema\":\"mesh.report.v9\",\"fields\":{}}", now, false).second.contains("this console reads mesh.report.v1"))
        val withheld = VpnFramework.readReportReply(d, 200, "{\"schema\":\"mesh.report.v1\",\"error\":\"withheld: a secret value reached the report text; nothing was sent\"}", now, false)
        assertNull(withheld.first); assertTrue(withheld.second.startsWith("the tunnel app withheld its mesh report"))
    }

    @Test
    fun `the tunnel app absent - the bound rows are UNTESTED with that reason`() {
        val why = "the tunnel app (${d.tunnelPackage}) " + fixture("absent")["expect_contains"]!!.jsonPrimitive.content
        val r = healthy().copy(report = null, reportWhy = why)
        val cells = VpnFramework.evaluate(d, r)
        boundCells(cells).forEach { c -> assertEquals(c.id, St.UNTESTED, c.state); assertTrue(c.evidence.contains("is not installed")) }
        // and with nothing said at all (the default readings) no bound row is anything but UNTESTED
        assertTrue(boundCells(VpnFramework.evaluate(d, VpnFramework.Readings(nowMs = now))).all { it.state == St.UNTESTED })
    }

    @Test
    fun `an unexpected field of the report is dropped, never drawn - no secret can reach the console`() {
        val key = "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVowMTIzNDU2Nzg=".take(43) + "="
        val dirty = body("full")
            .replace("\"origin\":\"fleet\"", "\"origin\":\"fleet\",\"key\":\"LEAK-RELAY-VALUE\",\"psk\":{\"deep\":\"LEAK-NESTED\"}")
            .replace("\"sha256_16\":", "\"private_key\":\"LEAK-PRIVATE\",\"sha256_16\":")
            .replace("\"peer\":\"gcp-proxy\"", "\"peer\":\"gcp-proxy\",\"preshared\":\"LEAK-ITEM\"")
            .replace("\"fields\":{", "\"token\":\"LEAK-TOP\",\"fields\":{\"extra\":{\"state\":\"PASS\",\"known\":true,\"value\":\"LEAK-FIELD\",\"detail\":\"LEAK-DETAIL\"},")
            .replace("\"path_detail\":\"UDP to the hub endpoint answered\"", "\"path_detail\":\"UDP ok, private key = LEAK-KV and $key\"")
            .replace("\"576\":true", "\"576\":true,\"note\":\"LEAK-SIZES\"")
            .replace("\"configured\":[\"wg0\",\"wg-public\"]", "\"configured\":[\"wg0\",{\"x\":\"LEAK-ARRAY\"},\"wg-public\"]")
        assertTrue("the fixture was not made dirty", listOf("LEAK-RELAY-VALUE", "LEAK-NESTED", "LEAK-PRIVATE", "LEAK-ITEM", "LEAK-TOP", "LEAK-FIELD", "LEAK-KV", "LEAK-SIZES", "LEAK-ARRAY", key).all { dirty.contains(it) })
        val (rep, why) = reply("full", dirty)
        assertNotNull(why, rep); rep!!
        assertTrue("the dropped keys are counted: ${rep.dropped}", rep.dropped >= 5)
        assertNull(rep.fields["extra"]); assertEquals(d.report.fields.keys, rep.fields.keys)
        val all = drawn(withReport(healthy(probes = relayUp), rep to why))
        assertFalse("something undeclared was drawn", all.contains("LEAK")); assertFalse("a key-shaped text was drawn", all.contains(key))
        assertTrue(all.contains("[redacted]")); assertTrue("the declared keys are still drawn", all.contains("origin: fleet") && all.contains("1a2b3c4d"))
        // a full key where a fingerprint belongs is masked, and is not shown as a fingerprint
        val fat = reply("full", body("full").replace("\"fingerprint\":\"AbCdE…wxy=\"", "\"fingerprint\":\"$key\"").replace("\"value\":\"AbCdE…wxy=\"", "\"value\":\"$key\""))
        val fr = withReport(healthy(), fat)
        assertFalse(drawn(fr).contains(key))
        VpnFramework.keys(d, mesh, VpnFramework.evaluate(d, fr), fr).forEach { assertTrue(it.id, it.fingerprint.length <= 16) }
        assertEquals("psk=[redacted] and [redacted]", VpnFramework.scrub("psk=abc and $key"))
    }

    @Test
    fun `keys from the report - fingerprint and status only, compared only in the same form`() {
        val rep = reply("full")
        val r = withReport(healthy(probes = relayUp), rep)
        val keys = VpnFramework.keys(d, mesh, VpnFramework.evaluate(d, r), r)
        keys.forEach { assertTrue(it.id, it.fingerprint.length <= 16) }
        val dev = keys.first { it.id == "wg_device" }
        fun f(k: VpnFramework.KeyRow, name: String) = k.fields.first { it.first == name }.second
        assertEquals(St.PASS, dev.state); assertEquals("AbCdE…wxy=", dev.fingerprint)
        assertEquals("AbCdE…wxy=", f(dev, "fingerprint")); assertEquals("0123456789abcdef", f(dev, "sha256 (first 16 hex)"))
        // a fingerprint that equals no declared NODE key is not a mismatch: a phone is not a declared node, so this is UNTESTED with the reason, never "no"
        assertTrue(f(dev, "matches declaration"), f(dev, "matches declaration").startsWith("UNTESTED: equals none of the 3 declared node fingerprints") && f(dev, "matches declaration").contains("a phone is not a node there"))
        assertFalse(f(dev, "matches declaration").startsWith("no"))
        // the hub answered in the shape before its fingerprint fields: not compared, with the reason, on each mesh
        assertTrue(f(dev, "matches hub"), f(dev, "matches hub").startsWith("UNTESTED: not compared") && f(dev, "matches hub").contains("no key or fingerprint"))
        assertTrue(f(dev, "matches hub"), f(dev, "matches hub").contains("[Mesh-1]") && f(dev, "matches hub").contains("[Mesh-2]"))
        assertTrue(f(dev, "rotate").startsWith("UNTESTED"))
        val relay = keys.first { it.id == "relay_key" }
        assertEquals(St.PASS, relay.state); assertEquals("1a2b3c4d", relay.fingerprint)
        assertEquals("present", f(relay, "loaded")); assertEquals("fleet", f(relay, "source")); assertTrue(f(relay, "loaded at").startsWith("UNTESTED"))
        assertTrue(f(relay, "matches hub fingerprint").startsWith("UNTESTED: ") && f(relay, "matches hub fingerprint").contains("hub fingerprint read endpoint"))
        // the same form as the declaration and equal: named; another form: said, not compared
        val declared = mesh["nodes"]!!.jsonArray.map { it.jsonObject }.first { it["alias"]!!.jsonPrimitive.content == "oci-mail" }["public_key_fp"]!!.jsonPrimitive.content
        val same = withReport(healthy(), reply("full", body("full").replace("AbCdE…wxy=", declared)))
        assertEquals("yes: declared as oci-mail", f(VpnFramework.keys(d, mesh, VpnFramework.evaluate(d, same), same).first { it.id == "wg_device" }, "matches declaration"))
        val hex = withReport(healthy(), reply("full", body("full").replace("AbCdE…wxy=", "0a1b2c3d4e5f")))
        assertTrue(f(VpnFramework.keys(d, mesh, VpnFramework.evaluate(d, hex), hex).first { it.id == "wg_device" }, "matches declaration").startsWith("not compared: the forms differ"))
        assertEquals("short public key", VpnFramework.fingerprintForm(declared)); assertEquals("hex digest", VpnFramework.fingerprintForm("1a2b3c4d"))
        // an absent relay key: a status, no fingerprint, never green
        val ng = withReport(healthy(), reply("not-given"))
        val absent = VpnFramework.keys(d, mesh, VpnFramework.evaluate(d, ng), ng).first { it.id == "relay_key" }
        assertEquals(St.FAIL, absent.state); assertEquals("-", absent.fingerprint); assertEquals("absent", f(absent, "loaded")); assertEquals("not given", f(absent, "fingerprint"))
        // the keys the report does not feed are as before
        assertEquals(St.NOT_PROVISIONED, keys.first { it.id == "cloudflare_one" }.state); assertEquals(St.NOT_PROVISIONED, keys.first { it.id == "device_mtls" }.state)
        assertTrue(keys.any { it.id == "wg_peers.oci-mail" && it.fingerprint.contains("…") })
    }

    @Test
    fun `one call per interval - an automatic refresh skips the path MTU, a Run asks for it, a Run inside the interval reuses the report`() {
        // (the name is the first version's; since the limits were split, a Run inside the automatic interval CALLS: see the tests below)
        assertEquals(60_000L, d.report.autoMinIntervalMs); assertEquals(5_000L, d.report.runDebounceMs)
        assertEquals(VpnFramework.ReportAsk(true, false, 0), VpnFramework.reportPlan(d, now, 0L, explicit = false))
        assertEquals(VpnFramework.ReportAsk(true, true, 0), VpnFramework.reportPlan(d, now, 0L, explicit = true))
        assertEquals(VpnFramework.ReportAsk(true, false, 0), VpnFramework.reportPlan(d, now, now - 60_000, explicit = false))
        assertEquals(mapOf("path_mtu" to "0"), VpnFramework.reportQuery(d, VpnFramework.reportPlan(d, now, 0L, explicit = false).pathMtu))
        assertEquals(emptyMap<String, String>(), VpnFramework.reportQuery(d, VpnFramework.reportPlan(d, now, 0L, explicit = true).pathMtu))
    }

    /** The page's bookkeeping of the report calls, as VpnFragment.askReport keeps it, with an instant call unless [hold]. */
    private class Asker(val d: VpnFramework.Decl) {
        var lastAsk = 0L; var lastRun = 0L; var inFlight: Boolean? = null; var queued = false
        val calls = ArrayList<Pair<Long, Boolean>>()
        fun ask(at: Long, explicit: Boolean, hold: Boolean = false): VpnFramework.ReportDo {
            val plan = VpnFramework.reportPlan(d, at, lastAsk, explicit, lastRun, inFlight)
            if (plan.what == VpnFramework.ReportDo.QUEUE) queued = true
            if (!plan.ask) return plan.what
            lastAsk = at; if (plan.pathMtu) lastRun = at
            calls += at to plan.pathMtu
            if (hold) inFlight = plan.pathMtu
            return plan.what
        }
        fun land(at: Long) { inFlight = null; if (queued) { queued = false; ask(at, explicit = true) } }
    }

    @Test
    fun `a Run inside the automatic window calls, with the path MTU`() {
        val a = Asker(d)
        assertEquals(VpnFramework.ReportDo.CALL, a.ask(now, explicit = false))
        assertEquals("a Run 10 s after an automatic read calls", VpnFramework.ReportDo.CALL, a.ask(now + 10_000, explicit = true))
        assertEquals(listOf(now to false, now + 10_000 to true), a.calls)
        // a Run right after an automatic read calls too: the debounce is between Runs only
        val b = Asker(d); b.ask(now, explicit = false)
        assertEquals(VpnFramework.ReportDo.CALL, b.ask(now + 1, explicit = true)); assertTrue(b.calls.last().second)
        // and every later Run outside the debounce calls again
        assertEquals(VpnFramework.ReportDo.CALL, a.ask(now + 15_000, explicit = true)); assertEquals(VpnFramework.ReportDo.CALL, a.ask(now + 20_000, explicit = true))
        assertEquals(4, a.calls.size)
    }

    @Test
    fun `a double tap makes one call, and a Run while a call is in flight joins it`() {
        val a = Asker(d)
        assertEquals(VpnFramework.ReportDo.CALL, a.ask(now, explicit = true))
        assertEquals(VpnFramework.ReportDo.DEBOUNCED, a.ask(now + 300, explicit = true))
        assertEquals(VpnFramework.ReportDo.DEBOUNCED, a.ask(now + 4_999, explicit = true))
        assertEquals(1, a.calls.size)
        assertEquals(5L, VpnFramework.reportPlan(d, now + 300, now, explicit = true, lastRunMs = now).waitS)
        assertEquals(VpnFramework.ReportDo.CALL, a.ask(now + 5_000, explicit = true)); assertEquals(2, a.calls.size)
        // a slow Run call (the path MTU queries): a second Run joins it whatever the time since the first, and starts nothing
        val b = Asker(d)
        assertEquals(VpnFramework.ReportDo.CALL, b.ask(now, explicit = true, hold = true))
        assertEquals(VpnFramework.ReportDo.JOIN, b.ask(now + 9_000, explicit = true)); assertEquals(VpnFramework.ReportDo.JOIN, b.ask(now + 9_500, explicit = false))
        b.land(now + 12_000); assertEquals(1, b.calls.size)
        // a Run while an AUTOMATIC call is in flight is not lost: it is made right after it, with the path MTU
        val c = Asker(d)
        assertEquals(VpnFramework.ReportDo.CALL, c.ask(now, explicit = false, hold = true))
        assertEquals(VpnFramework.ReportDo.QUEUE, c.ask(now + 500, explicit = true)); assertEquals(VpnFramework.ReportDo.QUEUE, c.ask(now + 600, explicit = true))
        assertEquals(1, c.calls.size)
        c.land(now + 2_000); assertEquals(listOf(now to false, now + 2_000 to true), c.calls)
    }

    @Test
    fun `an automatic refresh inside the window does not call, whatever kind of call came before`() {
        val a = Asker(d)
        assertEquals(VpnFramework.ReportDo.CALL, a.ask(now, explicit = false))
        assertEquals(VpnFramework.ReportDo.WAIT, a.ask(now + 1_000, explicit = false)); assertEquals(VpnFramework.ReportDo.WAIT, a.ask(now + 59_999, explicit = false))
        assertEquals(50L, VpnFramework.reportPlan(d, now + 10_000, now, explicit = false).waitS)
        assertEquals(VpnFramework.ReportDo.CALL, a.ask(now + 60_000, explicit = false))
        assertEquals(listOf(now to false, now + 60_000 to false), a.calls)
        // a Run restarts the automatic window: the page already holds values fresher than a refresh would bring
        assertEquals(VpnFramework.ReportDo.CALL, a.ask(now + 70_000, explicit = true))
        assertEquals(VpnFramework.ReportDo.WAIT, a.ask(now + 100_000, explicit = false)); assertEquals(VpnFramework.ReportDo.CALL, a.ask(now + 130_000, explicit = false))
        // refreshes every 5 s for 5 minutes with no Run: never two automatic calls inside one window, and none asks for the path MTU
        val b = Asker(d)
        for (s in 0L..300L step 5L) b.ask(now + s * 1000, explicit = false)
        assertEquals(6, b.calls.size); assertTrue(b.calls.none { it.second }); assertTrue(b.calls.zipWithNext().all { (x, y) -> y.first - x.first >= d.report.autoMinIntervalMs })
    }

    @Test
    fun `the page says which kind of read produced the values, when, and how old`() {
        val run = withReport(healthy(), reply("full")).copy(nowMs = now + 12_000)
        val auto = withReport(healthy(), reply("not-given")).copy(nowMs = now + 30_000)
        val at = VpnFramework.clock(now)
        assertTrue(Regex("\\d\\d:\\d\\d:\\d\\d").matches(at))
        assertTrue(VpnFramework.reportLine(d, run), VpnFramework.reportLine(d, run).contains("read by a Run at $at (12s ago), path MTU asked"))
        assertTrue(VpnFramework.reportLine(d, auto), VpnFramework.reportLine(d, auto).contains("read by an automatic refresh at $at (30s ago), path MTU not asked"))
        assertEquals("Run", VpnFramework.reportKind(run.report!!)); assertEquals("automatic refresh", VpnFramework.reportKind(auto.report!!))
        // every bound row says it too
        VpnFramework.evaluate(d, run).filter { it.row.eval == "report_field" }.forEach { assertTrue(it.id, it.evidence.endsWith("read by a Run at $at")) }
        VpnFramework.evaluate(d, auto).filter { it.row.eval == "report_field" }.forEach { assertTrue(it.id, it.evidence.endsWith("read by an automatic refresh at $at")) }
        assertTrue(VpnFramework.reportLine(d, run).contains("automatic at most every 60s, a Run always (two within 5s are one)"))
    }

    // ── #2015 follow-up 1: the hub's key fingerprints (GET /security/wireguard public_key_fp + interface_keys, cloudy-u-containers f1208e49) ──

    private fun keyed(ip: String, fp: String, iface: String = "wg0", handshake: String = "12 seconds ago", endpoint: String = "203.0.113.7:40000") =
        peer(ip, handshake, endpoint).copy(publicKeyFp = fp, iface = iface)
    private fun declaredFp(alias: String) = mesh["nodes"]!!.jsonArray.map { it.jsonObject }.first { it["alias"]!!.jsonPrimitive.content == alias }["public_key_fp"]!!.jsonPrimitive.content
    private val phoneFp = "AbCdE…wxy="

    /** The one hub (oci-analytics) holding this phone's peer with [fp0] / [fp1] on each mesh, with its own interface key per mesh; oci-mail's own VM with [mailOwn]. */
    private fun keyedHubs(fp0: String = phoneFp, fp1: String = phoneFp, mailOnHub: String = declaredFp("oci-mail"), mailOwn: String = declaredFp("oci-mail"), hubOwn: String = declaredFp("oci-analytics")) = listOf(
        NetLive.WgVm("oci-analytics", listOf(keyed("10.0.0.9", fp0), keyed("10.0.0.3", mailOnHub, handshake = "20 seconds ago", endpoint = "203.0.113.9:51820"),
            keyed("10.1.0.9", fp1, iface = "wg-public"), keyed("10.1.0.3", "XxXxX…abc=", iface = "wg-public", handshake = "20 seconds ago", endpoint = "203.0.113.9:51821")),
            listOf(NetLive.WgIfaceKey("wg0", hubOwn), NetLive.WgIfaceKey("wg-public", "WwWwW…abc="))),
        NetLive.WgVm("oci-mail", listOf(keyed("10.0.0.1", hubOwn).copy(allowedIps = listOf("10.0.0.0/24"))), listOf(NetLive.WgIfaceKey("wg0", mailOwn))),
    )

    @Test
    fun `the hub's wg read is parsed with its key fingerprints, and only the short form is kept`() {
        val full = "A".repeat(42) + "A=" // a well-formed public key shape, built at run time: it must never be kept as a fingerprint
        val body = """[{"vm":"gcp-proxy","ok":true,"error":null,"interface":"wg0","interfaces":["wg0"],
            "peers":[{"interface":"wg0","endpoint":"203.0.113.7:40000","allowedIps":"10.0.0.9/32","latestHandshake":"12 seconds ago","transfer":"1 KiB","handshake_age_s":12,"public_key_fp":"$phoneFp"},
                     {"interface":"wg0","endpoint":"","allowedIps":"10.0.0.3/32","latestHandshake":"","transfer":"","handshake_age_s":null,"public_key_fp":"$full"},
                     {"interface":"wg0","endpoint":"","allowedIps":"10.0.0.4/32","latestHandshake":"","transfer":"","handshake_age_s":null,"public_key_fp":""}],
            "interface_keys":[{"interface":"wg0","public_key_fp":"vV/ph…mDc="}]},
            {"vm":"oci-apps","ok":false,"error":"ssh failed","interface":null,"interfaces":[],"peers":[],"interface_keys":[]}]"""
        val vms = NetLive.parseWireguard(body)!!
        assertEquals(listOf(phoneFp, "", ""), vms[0].peers.map { it.publicKeyFp })
        assertEquals(listOf("wg0", "wg0", "wg0"), vms[0].peers.map { it.iface })
        assertEquals(listOf(NetLive.WgIfaceKey("wg0", "vV/ph…mDc=")), vms[0].interfaceKeys)
        assertEquals(emptyList<NetLive.WgIfaceKey>(), vms[1].interfaceKeys)
        assertFalse(vms.toString().contains(full))
        // the shape before the fingerprint fields: no fingerprint, and the interface keys are said absent (null), not empty
        val old = NetLive.parseWireguard("""[{"vm":"gcp-proxy","peers":[{"endpoint":"x:1","allowedIps":"10.0.0.9/32","latestHandshake":"now","transfer":""}]}]""")!!
        assertEquals("", old[0].peers[0].publicKeyFp); assertNull(old[0].interfaceKeys)
        assertEquals("", NetLive.shortFpOnly(full)); assertEquals("", NetLive.shortFpOnly("AbCdE...wxy=")); assertEquals(phoneFp, NetLive.shortFpOnly(" $phoneFp "))
    }

    @Test
    fun `this phone's key against the hub - yes per mesh, a different key on one mesh is red, an older hub is not compared`() {
        fun dev(r: VpnFramework.Readings) = VpnFramework.keys(d, mesh, VpnFramework.evaluate(d, r), r).first { it.id == "wg_device" }
        fun f(k: VpnFramework.KeyRow) = k.fields.first { it.first == "matches hub" }.second
        val ok = withReport(healthy(wg = keyedHubs(), probes = relayUp), reply("full"))
        val yes = dev(ok)
        assertEquals("yes: oci-analytics peer 10.0.0.9 [Mesh-1]; oci-analytics peer 10.1.0.9 [Mesh-2]", f(yes))
        assertEquals(St.PASS, yes.state)
        // the hub holds another key for this phone's Mesh-2 address: NO, and the key row is red whatever the report said
        val bad = dev(withReport(healthy(wg = keyedHubs(fp1 = "QqQqQ…abc="), probes = relayUp), reply("full")))
        assertTrue(f(bad), f(bad).startsWith("NO: oci-analytics peer 10.1.0.9 holds QqQqQ…abc=, this phone's is $phoneFp [Mesh-2]"))
        assertTrue(f(bad), f(bad).contains("yes: oci-analytics peer 10.0.0.9 [Mesh-1]"))
        assertEquals(St.FAIL, bad.state); assertTrue(bad.evidence.contains("The hub holds another key for this phone"))
        // this phone's addresses not read: a hub peer holding the same key is still a yes; none holding it is UNTESTED, never NO
        val noLink = withReport(healthy(wg = keyedHubs(), link = null), reply("full"))
        assertTrue(f(dev(noLink)), f(dev(noLink)).startsWith("yes: held by oci-analytics peer 10.0.0.9/32 (this phone's address not read)"))
        val noLinkOther = withReport(healthy(wg = keyedHubs(fp0 = "QqQqQ…abc=", fp1 = "QqQqQ…abc="), link = null), reply("full"))
        assertTrue(f(dev(noLinkOther)), f(dev(noLinkOther)).startsWith("UNTESTED: this phone's address in 10.0.0.0/24 is not read"))
        // the hub not read: UNTESTED with the reason
        assertTrue(f(dev(withReport(healthy(wg = null), reply("full")))).startsWith("UNTESTED: hub not read: HTTP 401"))
        // a phone fingerprint of another form is not compared
        val hex = withReport(healthy(wg = keyedHubs()), reply("full", body("full").replace(phoneFp, "0a1b2c3d4e5f")))
        assertTrue(f(dev(hex)).startsWith("not compared: the forms differ"))
    }

    @Test
    fun `declared node keys against the hub - the hub's peer entry and the node's own interface key, a mismatch is red, nothing read is UNTESTED`() {
        // the declaration now holds only keyed nodes (the retired vast-ollama is gone from mesh.json): a declared node WITHOUT a key is added here to pin its NOT-PROVISIONED row
        val keyless = JsonObject(mesh + ("nodes" to JsonArray(mesh["nodes"]!!.jsonArray + Json.parseToJsonElement("""{"alias":"vast-ollama","wg_ip":"10.0.0.8","public_key_fp":""}"""))))
        fun rows(wg: List<NetLive.WgVm>?) = healthy(wg = wg).let { r -> VpnFramework.keys(d, keyless, VpnFramework.evaluate(d, r), r).filter { it.id.startsWith("wg_peers.") }.associateBy { it.id } }
        fun f(k: VpnFramework.KeyRow, name: String) = k.fields.first { it.first == name }.second
        val mail = declaredFp("oci-mail"); val hub = declaredFp("oci-analytics")
        val ok = rows(keyedHubs())
        val m = ok.getValue("wg_peers.oci-mail")
        assertEquals(St.PASS, m.state)
        assertEquals(listOf("fingerprint", "matches declaration", "held by the hub", "held by the node"), m.fields.map { it.first })
        assertEquals("yes: oci-analytics peer 10.0.0.3; oci-mail's own interface", f(m, "matches declaration"))
        assertEquals("oci-analytics peer 10.0.0.3: $mail", f(m, "held by the hub")); assertEquals("oci-mail interface wg0: $mail", f(m, "held by the node"))
        val h = ok.getValue("wg_peers.oci-analytics")
        assertEquals(St.PASS, h.state); assertEquals("yes: oci-analytics's own interface", f(h, "matches declaration"))
        // a node not in the answer and with no peer on the hub reads UNTESTED with both reasons, never NO
        val apps = ok.getValue("wg_peers.oci-apps")
        assertEquals(St.UNTESTED, apps.state); assertTrue(f(apps, "matches declaration"), f(apps, "matches declaration").startsWith("UNTESTED: no peer of 10.0.0.6 on oci-analytics"))
        // the node's own interface holds another key: NO, red
        val bad = rows(keyedHubs(mailOwn = "QqQqQ…abc=")).getValue("wg_peers.oci-mail")
        assertEquals(St.FAIL, bad.state); assertEquals("NO: oci-mail's own interface holds QqQqQ…abc=, declared $mail", f(bad, "matches declaration"))
        // the hub's peer entry holds another key: NO, red
        assertEquals(St.FAIL, rows(keyedHubs(mailOnHub = "QqQqQ…abc=")).getValue("wg_peers.oci-mail").state)
        assertEquals(St.FAIL, rows(keyedHubs(hubOwn = "QqQqQ…abc=")).getValue("wg_peers.oci-analytics").state)
        // an older hub (no fingerprint fields) and an unread hub: UNTESTED, never green
        val old = rows(hubs())
        assertTrue(old.values.none { it.state == St.PASS })
        assertTrue(f(old.getValue("wg_peers.oci-mail"), "held by the hub").contains("older than the fingerprint fields"))
        assertTrue(rows(null).values.all { it.state == St.UNTESTED || it.state == St.NOT_PROVISIONED })
        assertEquals("declared node without a key stays NOT-PROVISIONED", St.NOT_PROVISIONED, ok.getValue("wg_peers.vast-ollama").state)
    }
}
