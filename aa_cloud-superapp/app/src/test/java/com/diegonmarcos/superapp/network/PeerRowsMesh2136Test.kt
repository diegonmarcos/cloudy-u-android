package com.diegonmarcos.superapp.network

import com.diegonmarcos.superapp.network.NetworkBadgeModel.Act
import com.diegonmarcos.superapp.network.NetworkBadgeModel.PeerRow
import com.diegonmarcos.superapp.network.NetworkBadgeModel.Snapshot
import com.diegonmarcos.superapp.notificationcenter.CardGraphic
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2136 the Mesh card's per-peer rows with a sparkline, and the proof that the card lost nothing.
 *   R1 the dot: green fresh, amber stale, red was up and dropped, grey never / tunnel down; a declared retired or standby peer is grey
 *      with its status in brackets, never red, even with a fresh handshake
 *   R2 the age is "7 s" / "never"; the name is the fleet name resolved from declared data (key, then endpoint host); a hub on two meshes carries its mesh
 *   R3 collapsed: the first three rows and "+N"
 *   R4 the ring buffer: rates between samples, a counter reset is 0, the window and the sample cap hold, bursts are not sampled twice
 *   R5 the declaration: every wireguard_default and wireguard_profiles peer is a declared fleet peer; gcp-proxy is declared retired
 *   R6 the codec carries the rows and the sparkline
 *   P  field parity with the previous card: the title, the collapsed line, the expanded text (every field) and the three actions are exactly
 *      what the card said before the rows, whatever the new fields hold
 */
class PeerRowsMesh2136Test {
    private val now = 10_000_000L
    private val ui: JSONObject = JSONObject(File("../build.json").readText()).getJSONObject("ui")

    private fun peer(hs: Long = 0, name: String = "p", status: String = FleetPeers.ACTIVE, seen: Long = 0, rates: List<Double> = emptyList(), fleet: String = "", mesh: String = "") =
        PeerRow(name, "192.0.2.1:51820", "10.0.0.0/24", hs, 0, 0, fleetName = fleet, mesh = mesh, status = status, lastSeenMs = seen, rates = rates)

    private fun snap(connected: Boolean = true, vararg p: PeerRow) = Snapshot(true, connected, "wg-mesh", peers = p.toList(), nowMs = now)

    private fun rows(s: Snapshot) = NetworkBadgeModel.graphic(s) as CardGraphic.PeerRows

    // ── R1 / R2 ───────────────────────────────────────────────────────────

    @Test fun `R1 the dot is green fresh, amber stale, red dropped, grey never`() {
        val r = rows(snap(true, peer(now - 7_000), peer(now - 300_000), peer(now - 1_200_000), peer(0)))
        assertEquals(listOf(CardGraphic.GREEN, CardGraphic.AMBER, CardGraphic.RED, CardGraphic.GREY), r.peers.map { it.color })
        assertEquals(listOf("7 s", "5 min", "20 min", "never"), r.peers.map { it.age })
    }

    @Test fun `R1 a retired or standby peer is grey with its status, never red`() {
        val r = rows(snap(true, peer(0, "gcp-proxy", FleetPeers.RETIRED, fleet = "gcp-proxy"), peer(now - 2_000, "hub", FleetPeers.STANDBY),
            peer(now - 9_000_000, "old", FleetPeers.RETIRED)))
        assertEquals(listOf(CardGraphic.GREY, CardGraphic.GREY, CardGraphic.GREY), r.peers.map { it.color })
        assertEquals(listOf("(retired)", "(standby)", "(retired)"), r.peers.map { it.note })
        assertEquals("gcp-proxy", r.peers[0].name); assertEquals("never", r.peers[0].age)
    }

    @Test fun `R1 a peer seen earlier keeps its age, grey while the tunnel is down, amber when the engine reports none yet`() {
        val down = rows(snap(false, peer(0, seen = now - 20_000)))
        assertEquals(CardGraphic.GREY, down.peers.single().color); assertEquals("20 s", down.peers.single().age)
        val up = rows(snap(true, peer(0, seen = now - 20_000)))
        assertEquals(CardGraphic.AMBER, up.peers.single().color)
        assertEquals(CardGraphic.RED, rows(snap(true, peer(0, seen = now - 700_000))).peers.single().color)
    }

    @Test fun `R2 the row name is the fleet name, a hub on two meshes carries its mesh`() {
        val r = rows(snap(true, peer(now - 1_000, "peer-1", fleet = "oci-analytics", mesh = "wg0"), peer(now - 1_000, "peer-2", fleet = "oci-analytics", mesh = "wg-public"),
            peer(now - 1_000, "mine"), peer(now - 1_000, "")))
        assertEquals(listOf("oci-analytics · wg0", "oci-analytics · wg-public", "mine", "peer"), r.peers.map { it.name })
    }

    @Test fun `R2 names resolve by public key, then endpoint host (v4 and v6), and a blank key never matches`() {
        val known = listOf(FleetPeers.Known("oci-analytics", "wg0", "129.151.228.66", "KEY0="),
            FleetPeers.Known("v6hub", "wg-public", "2603:c026:c104:8f00:0:c704:63b:6eee", ""),
            FleetPeers.Known("gcp-proxy", "wg0", "35.226.147.64", "", FleetPeers.RETIRED))
        assertEquals("oci-analytics", FleetPeers.resolve("KEY0=", "203.0.113.9:1", known)!!.name)
        assertEquals("oci-analytics", FleetPeers.resolve("other", "129.151.228.66:51821", known)!!.name)
        assertEquals("v6hub", FleetPeers.resolve("", "[2603:c026:c104:8f00:0:c704:63b:6eee]:51821", known)!!.name)
        assertEquals(FleetPeers.RETIRED, FleetPeers.resolve("", "35.226.147.64:443", known)!!.status)
        assertNull(FleetPeers.resolve("", "198.51.100.7:51820", known)); assertNull(FleetPeers.resolve("", "", known))
        assertEquals("1.2.3.4", FleetPeers.hostOf("1.2.3.4:5")); assertEquals("2001:db8::1", FleetPeers.hostOf("[2001:db8::1]:5"))
    }

    // ── R3 ────────────────────────────────────────────────────────────────

    @Test fun `R3 collapsed shows the first three rows and +N`() {
        val five = rows(snap(true, *(1..5).map { peer(now - it * 1000L, "p$it") }.toTypedArray()))
        assertEquals(5, five.peers.size)
        assertEquals(listOf("p1", "p2", "p3"), five.shown(CardGraphic.COLLAPSED_MAX).map { it.name }); assertEquals(2, five.hidden(CardGraphic.COLLAPSED_MAX))
        val three = rows(snap(true, peer(0, "a"), peer(0, "b"), peer(0, "c")))
        assertEquals(0, three.hidden(CardGraphic.COLLAPSED_MAX)); assertEquals(3, three.shown(CardGraphic.COLLAPSED_MAX).size)
    }

    // ── R4 ────────────────────────────────────────────────────────────────

    @Test fun `R4 rates are bytes per second between samples, a counter reset is zero`() {
        val h = PeerHistory()
        h.record("k", 0, 100_000, 100_000); h.record("k", 200_000, 200_000, 200_000)      // +200000 B in 200 s = 1000 B/s
        h.record("k", 400_000, 0, 1000)                                                    // the counter went backwards
        h.record("k", 600_000, 0, 201_000)                                                 // +200000 B in 200 s
        assertEquals(listOf(1000.0, 0.0, 1000.0), h.rates("k", 600_000))
        assertEquals(emptyList<Double>(), h.rates("none", 600_000))
        assertEquals(listOf(0f, 1f), CardGraphic.spark(listOf(0.0, 5.0)))
        assertEquals(listOf(0f, 0f), CardGraphic.spark(listOf(0.0, 0.0)))
    }

    @Test fun `R4 the window, the sample cap and the minimum gap hold`() {
        val h = PeerHistory(windowMs = 600_000, maxSamples = 4, minGapMs = 60_000)
        h.record("k", 0, 0, 0); h.record("k", 10_000, 99, 0)                               // a burst: the second is not sampled
        assertEquals(emptyList<Double>(), h.rates("k", 10_000))
        for (i in 1..6) h.record("k", i * 100_000L, i * 1000L, 0)
        assertEquals("capped at four samples, three rates", 3, h.rates("k", 600_000).size)
        h.record("k", 5_000_000, 1, 1)
        assertEquals("everything older than the window is gone", emptyList<Double>(), h.rates("k", 5_000_000))
        h.record("k", 5_200_000, 1, 1, handshakeMs = 77); h.record("k", 5_400_000, 1, 1, handshakeMs = 50)
        assertEquals(77L, h.lastSeen("k")); assertEquals(0L, h.lastSeen("other"))
    }

    @Test fun `R4 the rows carry the sparkline of the peer's own peak`() {
        val r = rows(snap(true, peer(now - 1_000, rates = listOf(10.0, 20.0, 40.0)), peer(now - 1_000)))
        assertEquals(listOf(0.25f, 0.5f, 1f), r.peers[0].spark); assertEquals(emptyList<Float>(), r.peers[1].spark)
    }

    // ── R5 ────────────────────────────────────────────────────────────────

    @Test fun `R5 every wireguard_default and wireguard_profiles peer is a declared fleet peer, and the gcp VM is relaunching`() {
        val decl = FleetPeers.parse(ui.getJSONObject("mesh_page").getJSONObject("fleet_peers").toString())
        assertTrue(decl.isNotEmpty())
        fun check(o: JSONObject, where: String) {
            val k = FleetPeers.resolve(o.getString("public_key"), o.getString("endpoint"), decl)
            assertNotNull("$where ${o.getString("name")} ${o.getString("endpoint")} is not a declared fleet peer", k)
            assertEquals("$where: the declared name", o.getString("name"), k!!.name)
        }
        val dp = ui.getJSONObject("wireguard_default").getJSONArray("peers")
        for (i in 0 until dp.length()) check(dp.getJSONObject(i), "wireguard_default")
        val ps = ui.getJSONObject("wireguard_profiles").getJSONArray("profiles")
        for (i in 0 until ps.length()) { val a = ps.getJSONObject(i).getJSONArray("peers"); for (j in 0 until a.length()) check(a.getJSONObject(j), "profile " + ps.getJSONObject(i).getString("id")) }
        val gcp = FleetPeers.resolve("", "35.226.147.64:443", decl)
        assertEquals("gcp-vm", gcp!!.name); assertEquals("a relaunching VM, not a retired one", FleetPeers.RELAUNCHING, gcp.status)
        assertEquals("peer_rows", ui.getJSONObject("notification_center").getJSONObject("card_graphics").getJSONObject("network_mesh").getString("kind"))
    }

    // ── R6 ────────────────────────────────────────────────────────────────

    @Test fun `R6 the codec carries every row and its sparkline`() {
        val g = rows(snap(true, peer(now - 7_000, rates = listOf(1.0, 3.0), fleet = "oci\tanalytics"), peer(0, "gcp-proxy", FleetPeers.RETIRED)))
        val back = CardGraphic.decode(CardGraphic.encode(g)) as CardGraphic.PeerRows
        assertEquals(2, back.peers.size)
        assertEquals(listOf("oci analytics", "gcp-proxy"), back.peers.map { it.name })
        assertEquals(g.peers[0].spark, back.peers[0].spark); assertEquals(g.peers.map { it.color }, back.peers.map { it.color })
        assertEquals("(retired)", back.peers[1].note); assertEquals(emptyList<Float>(), back.peers[1].spark)
        assertEquals(CardGraphic.PeerRows(emptyList(), "x"), CardGraphic.decode(CardGraphic.encode(CardGraphic.PeerRows(emptyList(), "x"))))
    }

    // ── P ─────────────────────────────────────────────────────────────────

    private fun full() = Snapshot(
        engineInstalled = true, connected = true, tunnel = "wg-mesh", profile = "work",
        addresses = listOf("10.0.0.5/32", "fd00::5/128"), dns = listOf("10.0.0.1", "10.0.0.2"),
        peers = listOf(
            PeerRow("oci-analytics", "192.0.2.1:51820", "10.0.0.0/24, fd00::/64", now - 12_000, 1536, 2048),
            PeerRow("peer-2", "198.51.100.7:51820", "10.0.0.7/32", 0, 0, 1024 * 1024)),
        alwaysOn = true, upSinceMs = now - 7_500_000, upSinceExact = true, nowMs = now,
        resolvers = listOf("10.0.0.1"), resolversOnVpn = true, bridge = "127.0.0.1:2053 listening, no query yet", privateDns = "off",
        path = "Direct UDP", pathDetail = "oci-analytics.mesh")

    @Test fun `P the card says exactly what it said before the rows, field by field`() {
        val c = NetworkBadgeModel.card(full())
        assertEquals("Mesh · Connected", c.title)
        assertEquals("wg-mesh · 10.0.0.5 · 2 peers · Direct UDP · ↓1.5 KB ↑1.0 MB", c.text)
        assertEquals(listOf(
            "Tunnel: wg-mesh (profile work)",
            "Mesh: On mesh — handshake 12 s ago",
            "Interface: 10.0.0.5/32, fd00::5/128",
            "Path: Direct UDP (oci-analytics.mesh)",
            "Mesh DNS: 10.0.0.1, 10.0.0.2",
            "Resolvers: 10.0.0.1 (via VPN)",
            "Bridge: 127.0.0.1:2053 listening, no query yet",
            "Private DNS: off",
            "Always On: on",
            "Uptime: 2h 5m",
            "Peers (2):",
            "• oci-analytics · handshake 12s ago",
            "   endpoint 192.0.2.1:51820",
            "   allowed 10.0.0.0/24, fd00::/64",
            "• peer-2 · handshake never",
            "   endpoint 198.51.100.7:51820",
            "   allowed 10.0.0.7/32"), c.expanded.split("\n"))
        assertEquals(listOf(Act.ALWAYS_ON to "Always On: ON", Act.TOGGLE to "Disconnect", Act.MORE to "More"), c.actions.map { it.act to it.label })
        val off = NetworkBadgeModel.card(full().copy(connected = false, alwaysOn = false))
        assertEquals("Mesh · Disconnected", off.title)
        assertEquals(listOf(Act.ALWAYS_ON to "Always On: OFF", Act.TOGGLE to "Connect", Act.MORE to "More"), off.actions.map { it.act to it.label })
    }

    @Test fun `P the new row fields change no word of the card`() {
        val plain = full()
        val rich = plain.copy(peers = plain.peers.map { it.copy(fleetName = "renamed", mesh = "wg0", status = FleetPeers.RETIRED, lastSeenMs = now - 5, rates = listOf(1.0, 2.0)) })
        assertEquals(NetworkBadgeModel.card(plain), NetworkBadgeModel.card(rich))
    }
}
