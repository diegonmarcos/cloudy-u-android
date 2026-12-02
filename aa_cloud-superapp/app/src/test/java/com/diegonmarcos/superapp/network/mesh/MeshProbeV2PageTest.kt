package com.diegonmarcos.superapp.network.mesh

import android.app.Application
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.diegonmarcos.superapp.fleetxray.mesh.C3MeshProbe
import com.diegonmarcos.superapp.network.FleetDns
import com.diegonmarcos.superapp.network.mesh.ProbeV2.State
import com.diegonmarcos.superapp.ui.KitPageHarness
import com.diegonmarcos.superapp.ui.StatusLight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2014 The probes report v2 on the page: the store feeds it from a real prober run and the VPN network's resolvers, the row
 * draws the header, the causes, the diff, the matrix and every item, the legacy A-F view stays beside it, the dump gains its
 * section, and a profile that routes a mesh CIDR carries fleet-only DNS.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MeshProbeV2PageTest : KitPageHarness() {
    private val decl = MeshDecl.baked
    private val route = MeshProber.Route("i", "d", "r", "p", "f")
    private fun row(group: String, id: String, ok: Boolean?, detail: String = "", via: String = C3MeshProbe.VIA_DEFAULT) =
        MeshProber.Row(MeshProber.Spec(group, id, id, "x", via = via), route, ok, 1, "", detail, 1, true)

    /** Hermetic: a scripted network (no socket leaves the test) and work run inline. */
    private class QuietReach : MeshReach.Io {
        override fun resolve(host: String) = listOf("10.0.0.6")
        override fun connect(address: String, port: Int, timeoutMs: Int) {}
        override fun https(url: String, timeoutMs: Int) = 401
    }
    private fun store(port: FakePort = FakePort(up = true)) =
        MeshStore(port, decl, FakeHost(), exec = { it.run() }, meshIo = MeshProber1900Test.ScriptIo(), autoProbe = false, reachIo = QuietReach()).also { it.poll() }

    /** Today's phone, set straight into the store: Android's VPN set holds a public resolver and there is no relay key. */
    private fun today(s: MeshStore) {
        s.prober = listOf(row("private", "svc1", false, "dns svc1.mesh: UnknownHostException: no address", C3MeshProbe.VIA_TUNNEL),
            row("private", "svc2", false, "dns svc2.mesh: UnknownHostException: no address", C3MeshProbe.VIA_TUNNEL),
            row("public", "c3-pub", true, "https HTTP 403"), row("peers", "hub-a", true),
            row("fallbacks", "udp", true), row("fallbacks", "relay:v4", false, "no relay key"), row("fallbacks", "relay_key", false, "no relay key in the vault"),
            row("ipv4", "probe443", false, "socket failed: EPERM (Operation not permitted)"), row("ipv6", "google6", false, "Network is unreachable"))
        s.proberVpnDns = listOf("10.0.0.1", "1.1.1.1")
        s.proberActiveSet = ProbeV2.activeSet(true, s.proberVpnDns, listOf("10.0.0.1", "10.1.0.1"))
    }

    // ── the store ──
    @Test fun `before a run the report is empty and every mesh reads not probed`() {
        val s = store()
        assertTrue(s.probeItems().isEmpty())
        assertEquals(decl.meshes.map { it.label }, s.probeVerdicts().map { it.first })
        assertTrue(s.probeVerdicts().all { it.second == ProbeV2.Verdict.NOT_PROBED })
        assertNull("no baseline, no diff", s.probeDiff())
    }

    @Test fun `a run reads the VPN network's resolvers, a public one beside the fleet's is the red row, and no baseline is kept`() {
        val port = FakePort(up = true).also { it.vpnDns = listOf("10.0.0.1", "1.1.1.1") }
        val s = store(port)
        s.run("prober.run")
        val active = s.probeItems().single { it.id == ProbeV2.ACTIVE_SET }
        assertEquals(State.FAIL, active.state); assertTrue(active.detail, active.detail.contains("1.1.1.1"))
        assertEquals(listOf("10.0.0.1", "1.1.1.1"), s.proberVpnDns)
        assertEquals("a run with a red row never becomes the baseline", "", port.baseline)
        // add-only: every A-F row of the run is in the report, and the A-F rows themselves are still there
        val legacy = s.prober.filter { it.done }.map { "${it.spec.group}/${it.spec.id}" }
        assertEquals(legacy, s.probeItems().filter { it.legacy.isNotBlank() }.map { it.legacy })
        assertTrue(s.prober.isNotEmpty())
        // mutation: the same phone with fleet resolvers only passes that row
        val ok = FakePort(up = true).also { it.vpnDns = listOf("10.0.0.1", "10.1.0.1") }
        val s2 = store(ok); s2.run("prober.run")
        assertEquals(State.PASS, s2.probeItems().single { it.id == ProbeV2.ACTIVE_SET }.state)
        assertEquals("the baseline is kept exactly when no row is red", ProbeV2.allGreen(s2.probeItems()), ok.baseline.isNotBlank())
    }

    @Test fun `Android giving no VPN link is a prober error, a tunnel down is not applicable`() {
        val s = store(FakePort(up = true).also { it.vpnDns = null }); s.run("prober.run")
        assertEquals(State.PROBE_ERROR, s.probeItems().single { it.id == ProbeV2.ACTIVE_SET }.state)
        val down = store(FakePort(up = false)); down.run("prober.run")
        assertEquals(State.NA, down.proberActiveSet!!.state)
    }

    @Test fun `the diff names what moved since the stored all-green run`() {
        val s = store(); today(s)
        val now = s.probeHeader()
        s.probeBaseline = ProbeV2.encode(now + ("DNS configured" to "fleet_only"), 1_000L)
        val d = s.probeDiff()!!
        assertEquals(1_000L, d.first)
        assertEquals(listOf("DNS configured: fleet_only → ${now.getValue("DNS configured")}"), d.second)
        s.probeBaseline = ProbeV2.encode(now, 2_000L)
        assertTrue(s.probeDiff()!!.second.isEmpty())
    }

    @Test fun `the dump gains the v2 section and keeps the A-F one`() {
        val s = store(); today(s)
        val t = s.reportText()
        val a = t.indexOf("== Prober"); val b = t.indexOf("== Probes v2"); val c = t.indexOf("== Log (")
        assertTrue("A-F first, then v2, then the log: $a $b $c", a in 0 until b && b < c)
        for (w in listOf(ProbeV2.ACTIVE_SET, "BLOCKED(l4.dns.active_set)", "PROBE-ERROR", "2 causes: DEVICE_DNS 3 rows, NO_RELAY_KEY 2 rows", "device DNS", "[private/svc1]")) assertTrue(w, t.contains(w))
        assertTrue("the legacy rows are still dumped", t.contains("A private") && t.contains("FAIL svc1"))
        assertTrue(store().reportText().contains("== Probes v2\n(not run)"))
    }

    // ── the row ──
    @Test fun `the report draws header, tally, causes, diff, matrix and every item with its state word`() {
        val s = store(); today(s)
        showKit { MeshProbeV2Row(s, "mesh:row:probes_report") }
        compose.onNodeWithTag(ProbeV2Tags.HEADER).assertExists()
        for (k in s.probeHeader().keys) compose.onNodeWithTag(ProbeV2Tags.fact(k)).assertExists()
        compose.onNodeWithText("2 FAIL · 1 WARN · 1 N/A · 3 BLOCKED · 1 PROBE-ERROR · 3 PASS").assertExists()
        compose.onNodeWithText("2 causes: DEVICE_DNS 3 rows, NO_RELAY_KEY 2 rows").assertExists()
        compose.onNodeWithTag(ProbeV2Tags.cause(ProbeV2.CAUSE_DEVICE_DNS)).assertExists(); compose.onNodeWithTag(ProbeV2Tags.cause(ProbeV2.CAUSE_NO_RELAY_KEY)).assertExists()
        compose.onNodeWithTag(ProbeV2Tags.DIFF).assertExists()
        compose.onNodeWithTag(ProbeV2Tags.MATRIX).assertExists()
        for (l in ProbeV2.LAYERS.filter { it != "POSTURE" }) for (t in ProbeV2.TIERS) compose.onNodeWithTag(ProbeV2Tags.cell(l, t)).assertExists()
        compose.onNodeWithTag(ProbeV2Tags.DEVICE_DNS).assertExists(); compose.onNodeWithTag(ProbeV2Tags.POSTURE).assertExists()
        for (i in s.probeItems()) compose.onNodeWithTag(ProbeV2Tags.item(i.id)).assertExists()
        compose.onNodeWithText("BLOCKED(l4.dns.active_set) · svc1").assertExists()
        compose.onNodeWithText("PROBE-ERROR · probe443").assertExists()
        compose.onNodeWithText("N/A · google6").assertExists()
        compose.onNodeWithText("FAIL · relay_key").assertExists()
        assertEquals("only the two broken rows are red", 2, s.probeItems().count { lightOf(it.state) == StatusLight.State.OFF })
        compose.onNodeWithTag(ProbeV2Tags.LEGACY).assertExists()
        for (m in decl.meshes) compose.onNodeWithTag(ProbeV2Tags.verdict(m.label)).assertExists()
    }

    @Test fun `only FAIL wears the red light`() {
        for (st in State.values()) assertEquals(st == State.FAIL, lightOf(st) == StatusLight.State.OFF)
        assertEquals(StatusLight.State.ON, lightOf(State.PASS))
    }

    @Test fun `not run yet says so and draws no matrix`() {
        val s = store()
        showKit { MeshProbeV2Row(s, "mesh:row:probes_report") }
        compose.onNodeWithTag(ProbeV2Tags.HEADER).assertExists()
        compose.onNodeWithTag(ProbeV2Tags.MATRIX).assertDoesNotExist()
        assertEquals(1, compose.onAllNodesWithText("Not run yet", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun `the Probes subpage draws the report and still the legacy A-F prober under it`() {
        val probes = decl.sections.first { it.id == "probes" }.rows
        assertTrue(probes.contains("probes_report") && probes.contains("prober"))
        assertTrue("the report sits right above the legacy view", probes.indexOf("probes_report") + 1 == probes.indexOf("prober"))
        assertTrue(decl.page("status")!!.rows.contains("probes_report"))
        // nothing that was on the subpage left it
        assertTrue(probes.containsAll(listOf("lights", "meshes", "fallbacks", "profiler", "reachability", "prober", "log")))
        assertEquals(MeshProber.GROUPS, listOf("private", "public", "peers", "fallbacks", "ipv4", "ipv6"))
    }

    // ── DNS hardening ──
    @Test fun `a profile that routes a mesh CIDR carries fleet-only DNS under a Public preset, an exit profile keeps it public`() {
        val d = FleetDns.decl
        val fleet = listOf("10.0.0.1", "10.1.0.1")
        val pub = d.presets.first { it.kind == FleetDns.KIND_PUBLIC && it.available }
        val open = FleetDns.vpnServers(d, pub.id, emptyList(), fleet, true, false, meshRouted = false)
        assertTrue("an exit profile keeps the preset's own servers", open.none { it in fleet })
        assertEquals(fleet, FleetDns.vpnServers(d, pub.id, emptyList(), fleet, true, false, meshRouted = true))
        // with the hub resolver unhealthy the #1924 list stands (no SERVFAIL for every name), and the failover list still wins
        assertEquals(open, FleetDns.vpnServers(d, pub.id, emptyList(), fleet, false, false, meshRouted = true))
        if (d.publicResolvers.isNotEmpty()) assertEquals(d.publicResolvers.distinct(), FleetDns.vpnServers(d, pub.id, emptyList(), fleet, true, true, meshRouted = true))
        // what the DNS page promises follows the same rule, so it does not call the forced list "not in effect"
        assertEquals(fleet, FleetDns.promised(d, pub.id, emptyList(), true, fleet, meshUp = true, meshRouted = true))
        assertNotEquals(fleet, FleetDns.promised(d, pub.id, emptyList(), true, fleet, meshUp = true, meshRouted = false))
    }

    @Test fun `meshRouted is true for a route that holds a mesh or sits inside one, false for an exit that names none`() {
        val meshes = listOf("10.0.0.0/24", "fd0c:1d00::/64", "")
        assertTrue(FleetDns.meshRouted(listOf("0.0.0.0/0"), meshes)); assertTrue(FleetDns.meshRouted(listOf("10.0.0.0/16"), meshes))
        assertTrue(FleetDns.meshRouted(listOf("192.168.1.0/24", "10.0.0.1/32"), meshes)); assertTrue(FleetDns.meshRouted(listOf("fd0c:1d00::1/128"), meshes))
        assertFalse(FleetDns.meshRouted(listOf("192.168.1.0/24", "172.16.0.0/12"), meshes)); assertFalse(FleetDns.meshRouted(emptyList(), meshes))
        assertFalse(FleetDns.meshRouted(listOf("0.0.0.0/0"), emptyList()))
    }
}
