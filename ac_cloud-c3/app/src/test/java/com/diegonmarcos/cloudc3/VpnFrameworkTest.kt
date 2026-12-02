package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.NetLive
import com.diegonmarcos.cloudc3.pages.VpnFramework
import com.diegonmarcos.cloudc3.pages.VpnFramework.St
import com.diegonmarcos.cloudc3.pages.VpnModel
import java.io.File
import kotlinx.serialization.json.Json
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

    /** The two hubs, each holding this phone's peer (10.0.0.9 / 10.1.0.9) and one spoke. */
    private fun hubs(handshake: String = "12 seconds ago", endpoint: String = "203.0.113.7:40000") = listOf(
        NetLive.WgVm("gcp-proxy", listOf(peer("10.0.0.9", handshake, endpoint), peer("10.0.0.3", "20 seconds ago", "203.0.113.9:51820"))),
        NetLive.WgVm("oci-analytics", listOf(peer("10.1.0.9", handshake, endpoint), peer("10.1.0.3", "20 seconds ago", "203.0.113.9:51821"))),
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
        assertEquals(listOf("T0", "T1", "T2", "T3"), d.tiers.map { it.id })
        assertEquals(listOf("L0", "L1", "L2", "L3", "L4", "L5", "L6", "POSTURE"), d.layers.map { it.id })
        assertEquals(St.values().map { it.name }, d.states.map { it.id })
        assertEquals(listOf("wg0", "wg-public"), d.meshes.map { it.id })
        assertEquals(listOf("10.0.0.0/24" to "fd0c:1d00::/64", "10.1.0.0/24" to "fd0c:1d01::/64"), d.meshes.map { it.cidr to it.cidr6 })
        assertEquals(listOf("gcp-proxy", "oci-analytics"), d.meshes.map { it.hubAlias })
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
        assertEquals(listOf("ACTIVE", "ACTIVE", "UNTESTED", "NOT-PROVISIONED"), cards.map { it.state })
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
        val rows = VpnFramework.peers(d, mesh, healthy())
        val me = rows.first { it.mesh == "wg0" && it.wgIp == "10.0.0.9" }
        assertEquals(St.PASS, me.state); assertTrue(me.thisPhone); assertEquals(true, me.present); assertEquals("T1", me.via); assertEquals(12L, me.ageS)
        assertNull("one sample cannot say whether the counters move", me.moving)
        assertEquals(St.NA, rows.first { it.mesh == "wg0" && it.role == "hub" }.state)
        val mail = rows.first { it.mesh == "wg0" && it.name == "oci-mail" }
        assertEquals(St.PASS, mail.state); assertTrue(mail.fingerprint.contains("…")); assertEquals("25", mail.keepalive)
        assertEquals(St.FAIL, rows.first { it.mesh == "wg0" && it.name == "oci-apps" }.state)
        assertEquals("declared, absent on the hub", rows.first { it.mesh == "wg0" && it.name == "oci-apps" }.evidence)
        // the answer carries only wg0: the other mesh's interface was not read, which is not the same as absent
        val wg0Only = VpnFramework.peers(d, mesh, healthy(wg = hubs().take(1)))
        assertTrue(wg0Only.filter { it.mesh == "wg-public" && it.role != "hub" }.all { it.state == St.UNTESTED })
        val unread = VpnFramework.peers(d, mesh, healthy(wg = null))
        assertTrue(unread.filter { it.role != "hub" }.all { it.state == St.UNTESTED && it.present == null })
        // a peer the hub holds that nobody declared is listed, not dropped
        val extra = VpnFramework.peers(d, mesh, healthy(wg = hubs().let { h -> listOf(h[0].copy(peers = h[0].peers + peer("10.0.0.77", "5 seconds ago", "203.0.113.1:1")), h[1]) }))
        assertEquals(St.WARN, extra.first { it.wgIp == "10.0.0.77" }.state); assertFalse(extra.first { it.wgIp == "10.0.0.77" }.declared)
        // two samples say whether the counters move
        val prev = VpnFramework.transfers(rows).toMutableMap().apply { put("wg0|10.0.0.9", "1 KiB received, 1 KiB sent") }
        assertEquals(true, VpnFramework.peers(d, mesh, healthy(), prev = prev).first { it.mesh == "wg0" && it.wgIp == "10.0.0.9" }.moving)
        assertEquals(false, VpnFramework.peers(d, mesh, healthy(), prev = VpnFramework.transfers(rows)).first { it.mesh == "wg0" && it.wgIp == "10.0.0.9" }.moving)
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
        val known = setOf("strip", "selector", "tier_cards", "matrix", "rows", "verdict", "causes", "diff", "actions", "peers", "keys", "legacy")
        val nav = read("build.json")["ui"]!!.jsonObject["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "network" }["pages"]!!.jsonArray
            .map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "vpn" }["pages"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }
        assertEquals(nav.toSet(), d.pages.keys)
        d.pages.forEach { (id, p) ->
            assertTrue("$id binds an unknown block", known.containsAll(p.blocks)); assertTrue("$id dropped the legacy view", "legacy" in p.blocks)
            assertTrue("$id binds an unknown layer", d.layers.map { it.id }.containsAll(p.layers))
        }
        val ids = VpnFramework.evaluate(d, VpnFramework.Readings()).map { it.id }.toSet()
        d.inputs.flatMap { it.rows }.forEach { p -> d.meshes.forEach { m -> assertTrue("verdict row $p", p.replace("{mesh}", m.id) in ids) } }
        d.rows.forEach { row -> assertTrue("${row.id} has no declared source", d.sources.containsKey(row.source)); assertTrue(d.tier(row.tier) != null || row.tier in listOf("", VpnFramework.ACTIVE)) }
        d.rows.filter { it.eval == "none" }.forEach { assertFalse("${it.id} has a source and no evaluator", d.source(it.source).provisioned) }
        d.causes.forEach { c -> assertTrue("cause ${c.id} names action ${c.action}", d.actions.any { it.id == c.action }) }
        d.actions.forEach { a -> assertTrue(a.id, d.effects.containsKey(a.effect)); assertTrue(a.id, a.pages.all { d.pages.containsKey(it) }); if (a.backing.isBlank()) assertTrue("${a.id} has no backing and says nothing", a.what.isNotBlank()) }
    }
}
