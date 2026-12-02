package com.diegonmarcos.superapp.network.mesh

import com.diegonmarcos.superapp.fleetxray.mesh.C3MeshProbe
import com.diegonmarcos.superapp.network.mesh.ProbeV2.State
import com.diegonmarcos.superapp.network.mesh.ProbeV2.Verdict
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
 * #2014 The probes report v2, pure: the six states (only FAIL red), the layered verdict, the device-DNS row, the de-duplicated
 * root causes, the diff against the last all-green run, the matrix, and add-only parity with the A-F rows. Each has its mutation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ProbeV2Test {
    private val route = MeshProber.Route("i", "d", "r", "p", "f")
    private fun row(group: String, id: String, ok: Boolean?, detail: String = "", via: String = C3MeshProbe.VIA_DEFAULT, done: Boolean = true) =
        MeshProber.Row(MeshProber.Spec(group, id, id, "x", via = via), route, ok, 1, "", detail, 1, done)
    private fun facts(activeSet: State? = null, relayKey: Boolean? = null, v6: Boolean? = null) = ProbeV2.Facts("T1", activeSet, relayKey, v6)
    private fun st(r: MeshProber.Row, f: ProbeV2.Facts = facts()) = ProbeV2.classify(r, f)!!

    /** Today's run, as the ticket describes it: Android's DNS set is wrong and there is no relay key. */
    private fun today(): List<ProbeV2.Item> {
        val rows = (1..4).map { row("private", "svc$it", false, "dns svc$it.mesh: UnknownHostException: no address", C3MeshProbe.VIA_TUNNEL) } +
            row("public", "c3-pub", true, "https HTTP 403") +
            row("peers", "hub-a", true) +
            listOf(row("fallbacks", "udp", true), row("fallbacks", "dns", true), row("fallbacks", "relay", false, "no relay key"), row("fallbacks", "relay:v4", false, "no relay key"),
                row("fallbacks", "relay:v6", null, "no relay key"), row("fallbacks", "relay_key", false, "no relay key in the vault"), row("fallbacks", "cloudflare", true)) +
            row("ipv4", "hub", true, via = C3MeshProbe.VIA_TUNNEL) + row("ipv4", "probe443", false, "tcp 1.1.1.1:443: SocketException: socket failed: EPERM (Operation not permitted)") +
            row("ipv6", "google6", false, "tcp [2001:4860:4860::8888]:443: ConnectException: Network is unreachable") + row("ipv6", "hub6", true, via = C3MeshProbe.VIA_TUNNEL)
        val active = ProbeV2.activeSet(true, listOf("10.0.0.1", "1.1.1.1"), listOf("10.0.0.1", "10.1.0.1"))
        return ProbeV2.items(rows, active, ProbeV2.alwaysOn(false), "T1")
    }

    // ── states ──
    @Test fun `only FAIL is red, and the six states have their words`() {
        assertEquals(listOf("PASS", "FAIL", "WARN", "N/A", "BLOCKED(l4.dns.active_set)", "PROBE-ERROR"), State.values().map { ProbeV2.word(it, if (it == State.BLOCKED) ProbeV2.ACTIVE_SET else "") })
        for (s in State.values()) assertEquals(s == State.FAIL, ProbeV2.Item("x", "", "L0", "x", s).red)
    }

    @Test fun `a private name that never resolved is BLOCKED on the device DNS row, and FAIL when that row is fine`() {
        val r = row("private", "authelia", false, "dns authelia.mesh: UnknownHostException", C3MeshProbe.VIA_TUNNEL)
        val blocked = st(r, facts(activeSet = State.FAIL))
        assertEquals(State.BLOCKED, blocked.state); assertEquals(ProbeV2.ACTIVE_SET, blocked.dep); assertEquals("BLOCKED(l4.dns.active_set)", blocked.word)
        // mutation: with a healthy resolver set the same row is the broken one
        assertEquals(State.FAIL, st(r, facts(activeSet = State.PASS)).state)
        assertTrue(ProbeV2.dnsStepFailed("dns authelia.mesh: UnknownHostException")); assertFalse(ProbeV2.dnsStepFailed("dns 10.0.0.5 (3 ms) \u00b7 tcp 10.0.0.5:443: timeout"))
        // a name that resolved and then failed on TCP is its own failure, whatever the DNS row says
        assertEquals(State.FAIL, st(row("private", "vault", false, "dns 10.0.0.5 (3 ms) · tcp 10.0.0.5:443: timeout"), facts(activeSet = State.FAIL)).state)
    }

    @Test fun `relay rows are BLOCKED on the relay key, the key row itself is the FAIL`() {
        val f = facts(relayKey = false)
        assertEquals(State.FAIL, st(row("fallbacks", "relay_key", false), f).state)
        for (id in listOf("relay", "relay:v4", "relay:v6")) { val i = st(row("fallbacks", id, false), f); assertEquals(State.BLOCKED, i.state); assertEquals(ProbeV2.RELAY_KEY, i.dep) }
        // mutation: with a key, a failing relay rung is a real FAIL
        assertEquals(State.FAIL, st(row("fallbacks", "relay:v4", false), facts(relayKey = true)).state)
    }

    @Test fun `EPERM is the prober's failure, not the target's`() {
        assertEquals(State.PROBE_ERROR, st(row("ipv4", "probe443", false, "tcp 1.1.1.1:443: SocketException: socket failed: EPERM (Operation not permitted)")).state)
        assertEquals(State.PROBE_ERROR, st(row("public", "x", false, "bind: EACCES (Permission denied)")).state)
        // mutation: a refused connection is the target
        assertEquals(State.FAIL, st(row("ipv4", "probe443", false, "tcp 1.1.1.1:443: ConnectException: Connection refused")).state)
    }

    @Test fun `public IPv6 on a v4-only network is N_A, a mesh IPv6 hub that fails is still FAIL`() {
        assertEquals(State.NA, st(row("ipv6", "google6", false, "ConnectException: Network is unreachable")).state)
        assertEquals(State.NA, st(row("ipv6", "google6", false, "timeout"), facts(v6 = false)).state)
        assertEquals(State.FAIL, st(row("ipv6", "google6", false, "timeout"), facts(v6 = true)).state)
        assertEquals(State.FAIL, st(row("ipv6", "hub6", false, "Network is unreachable", C3MeshProbe.VIA_TUNNEL)).state)
        assertEquals(State.NA, st(row("peers", "hub", null)).state)
        assertNull("a queued row is not classified", ProbeV2.classify(row("public", "x", null, done = false), facts()))
    }

    @Test fun `always-on off is a WARN, never red`() {
        assertEquals(State.WARN, ProbeV2.alwaysOn(false).state); assertFalse(ProbeV2.alwaysOn(false).red)
        assertEquals(State.PASS, ProbeV2.alwaysOn(true).state); assertEquals(State.NA, ProbeV2.alwaysOn(null).state)
    }

    // ── the device DNS row ──
    @Test fun `active_set passes only with fleet resolvers and no other`() {
        val fleet = listOf("10.0.0.1", "10.1.0.1")
        assertEquals(State.PASS, ProbeV2.activeSet(true, listOf("10.0.0.1", "10.1.0.1"), fleet).state)
        assertEquals(State.PASS, ProbeV2.activeSet(true, listOf("10.0.0.1"), fleet).state)
        val red = ProbeV2.activeSet(true, listOf("10.0.0.1", "1.1.1.1"), fleet)
        assertEquals(State.FAIL, red.state); assertTrue(red.detail.contains("1.1.1.1")); assertEquals("L4", red.layer); assertEquals("", red.tier)
        assertEquals("public only", State.FAIL, ProbeV2.activeSet(true, listOf("1.1.1.1", "8.8.8.8"), fleet).state)
        assertEquals(State.FAIL, ProbeV2.activeSet(true, emptyList(), fleet).state)
        assertEquals(State.NA, ProbeV2.activeSet(false, null, fleet).state)
        assertEquals(State.PROBE_ERROR, ProbeV2.activeSet(true, null, fleet).state)
        assertEquals(State.NA, ProbeV2.activeSet(true, listOf("1.1.1.1"), emptyList()).state)
    }

    // ── placement ──
    @Test fun `every legacy group lands on a tier, a layer and a dotted id`() {
        fun at(group: String, id: String, via: String = C3MeshProbe.VIA_DEFAULT) = ProbeV2.place(MeshProber.Spec(group, id, id, "x", via = via), "T1")
        assertEquals(Triple("l5.authelia.by_name", "T1", "L5"), at("private", "authelia"))
        assertEquals(Triple("t0.l5.c3_pub", "T0", "L5"), at("public", "c3-pub"))
        assertEquals(Triple("l2.peer.hub_a", "T1", "L2"), at("peers", "hub-a"))
        assertEquals(Triple("t1.l1.udp", "T1", "L1"), at("fallbacks", "udp"))
        assertEquals(Triple("t2.l1.relay_v4", "T2", "L1"), at("fallbacks", "relay:v4"))
        assertEquals(Triple(ProbeV2.RELAY_KEY, "T2", "L1"), at("fallbacks", "relay_key"))
        assertEquals(Triple("t3.l1.cf_edge", "T3", "L1"), at("fallbacks", "cloudflare"))
        for (id in listOf("dns", "pinned", "doh")) assertEquals(Triple("t0.bootstrap.$id", "T0", "L0"), at("fallbacks", id))
        assertEquals(Triple("l3.hub.v4", "T1", "L3"), at("ipv4", "hub", C3MeshProbe.VIA_TUNNEL))
        assertEquals(Triple("t0.l0.google6.v6", "T0", "L0"), at("ipv6", "google6"))
        assertEquals("T2", ProbeV2.tierOfPath("relay")); assertEquals("T1", ProbeV2.tierOfPath("direct")); assertEquals("", ProbeV2.tierOfPath("none"))
    }

    @Test fun `add-only, every legacy row maps to exactly one item and none is dropped`() {
        val rows = MeshProber.GROUPS.flatMap { g -> listOf(row(g, "a", true), row(g, "b", false), row(g, "c", null)) }
        val items = ProbeV2.items(rows, null, null, "T1")
        assertEquals(rows.map { "${it.spec.group}/${it.spec.id}" }, items.map { it.legacy })
        assertEquals("ids are unique", items.size, items.map { it.id }.toSet().size)
        assertTrue(items.all { it.layer in ProbeV2.LAYERS && (it.tier.isBlank() || it.tier in ProbeV2.TIERS) })
        // the two v2 rows are added after them, never instead of them
        assertEquals(rows.size + 2, ProbeV2.items(rows, ProbeV2.activeSet(false, null, emptyList()), ProbeV2.alwaysOn(true), "T1").size)
    }

    // ── verdict ──
    @Test fun `the layered verdict stops at the first failing layer`() {
        assertEquals(Verdict.DOWN_TRANSPORT, ProbeV2.verdict(false, false, false, false, false, false))
        assertEquals(Verdict.DOWN_ROUTING, ProbeV2.verdict(true, false, false, false, false, false))
        assertEquals(Verdict.DEGRADED_HUB_DNS, ProbeV2.verdict(true, true, false, false, true, true))
        assertEquals(Verdict.UP_DEGRADED_DEVICE_DNS, ProbeV2.verdict(true, true, true, false, true, true))
        assertEquals(Verdict.DEGRADED_SERVICE_DOWN, ProbeV2.verdict(true, true, true, true, false, true))
        assertEquals(Verdict.UP_REDUCED_RESILIENCE, ProbeV2.verdict(true, true, true, true, true, false))
        assertEquals(Verdict.UP, ProbeV2.verdict(true, true, true, true, true, true))
        assertEquals(Verdict.NOT_PROBED, ProbeV2.verdict(null, null, null, null, null, null))
    }

    @Test fun `plumbing healthy and Android's DNS wrong reads UP - DEGRADED (device DNS), not DOWN`() {
        val v = ProbeV2.verdict(session = true, routing = true, resolver = true, system = false, serviceByIp = true, fallback = false)
        assertEquals("UP — DEGRADED (device DNS)", v.text); assertTrue(v.up)
        // mutation: the hub resolver itself silent is a different verdict; a dead session is DOWN
        assertNotEquals(v, ProbeV2.verdict(true, true, false, false, true, false))
        assertFalse(ProbeV2.verdict(false, true, true, false, true, false).up)
    }

    @Test fun `the verdict of a per-mesh table row reads its cells`() {
        val t = C3MeshProbe.Target("m", "Mesh", "10.0.0.0/24", "", "10.0.0.1", "", "10.0.0.1", "a.mesh", "")
        fun cells(system: Boolean, inside: Boolean = true) = C3MeshProbe.Row(t, mapOf("inside" to C3MeshProbe.Cell(inside, "", ""), "path" to C3MeshProbe.Cell(true, "", ""),
            "route" to C3MeshProbe.Cell(true, "", ""), "resolver" to C3MeshProbe.Cell(true, "", ""), "system" to C3MeshProbe.Cell(system, "", ""), "hub" to C3MeshProbe.Cell(true, "", "")), 1)
        assertEquals(Verdict.UP_DEGRADED_DEVICE_DNS, ProbeV2.verdict(cells(system = false), true))
        assertEquals(Verdict.UP, ProbeV2.verdict(cells(system = true), true))
        assertEquals(Verdict.UP_REDUCED_RESILIENCE, ProbeV2.verdict(cells(system = true), false))
        assertEquals(Verdict.DOWN_TRANSPORT, ProbeV2.verdict(cells(system = true, inside = false), true))
    }

    // ── today's run: the header ──
    @Test fun `today's run is two red rows and two root causes, the rest blocked, warned, n_a or prober error`() {
        val items = today()
        assertEquals(listOf(ProbeV2.RELAY_KEY, ProbeV2.ACTIVE_SET), items.filter { it.red }.map { it.id })
        assertEquals(1, ProbeV2.count(items, State.WARN)); assertEquals(1, ProbeV2.count(items, State.PROBE_ERROR))
        assertEquals(7, ProbeV2.count(items, State.BLOCKED)); assertEquals(1, ProbeV2.count(items, State.NA))
        val causes = ProbeV2.causes(items)
        assertEquals(listOf(ProbeV2.CAUSE_DEVICE_DNS to 5, ProbeV2.CAUSE_NO_RELAY_KEY to 4), causes.map { it.id to it.rows })
        assertEquals("2 causes: DEVICE_DNS 5 rows, NO_RELAY_KEY 4 rows", ProbeV2.causesLine(causes))
        assertEquals(false, ProbeV2.fallbackOk(items))
        // mutation: a clean run has no cause
        assertEquals("no failing row", ProbeV2.causesLine(ProbeV2.causes(items.filter { it.state == State.PASS })))
    }

    @Test fun `the diff names what moved since the last all-green run, and only a run with no red row becomes the baseline`() {
        val green = ProbeV2.headerFacts("home", "T1", "Fleet only", "Fleet only: 10.0.0.1", listOf("10.0.0.1"), true, "1280")
        val now = ProbeV2.headerFacts("home", "T1", "Public open", "Public open: 1.1.1.1", listOf("1.1.1.1"), true, "1280")
        assertEquals(listOf("DNS configured: Fleet only → Public open", "DNS in effect: Fleet only: 10.0.0.1 → Public open: 1.1.1.1", "VPN resolvers: 10.0.0.1 → 1.1.1.1"), ProbeV2.diff(green, now))
        assertEquals(emptyList<String>(), ProbeV2.diff(green, green))
        val (at, facts) = ProbeV2.decode(ProbeV2.encode(green, 42L))!!
        assertEquals(42L, at); assertEquals(green, facts); assertNull(ProbeV2.decode("")); assertNull(ProbeV2.decode("{"))
        assertFalse(ProbeV2.allGreen(today())); assertTrue(ProbeV2.allGreen(today().filter { !it.red })); assertFalse(ProbeV2.allGreen(emptyList()))
    }

    // ── matrix ──
    @Test fun `the matrix is tiers by layers, device DNS its own tier-independent row`() {
        val items = today()
        val m = ProbeV2.matrix(items)
        assertEquals(listOf("L0", "L1", "L2", "L3", "L4", "L5", "L6"), m.map { it.layer })
        assertTrue(m.all { it.cells.keys.toList() == ProbeV2.TIERS })
        fun cell(layer: String, tier: String) = m.first { it.layer == layer }.cells[tier]
        assertEquals(State.FAIL, cell("L1", "T2")); assertEquals(State.PASS, cell("L1", "T1")); assertEquals(State.PASS, cell("L1", "T3"))
        assertEquals(State.BLOCKED, cell("L5", "T1")); assertEquals(State.PASS, cell("L5", "T0")); assertEquals(State.PASS, cell("L2", "T1"))
        assertEquals("the prober error outranks the n/a and the pass beside it", State.PROBE_ERROR, cell("L0", "T0"))
        assertNull("no row, no state", cell("L6", "T1")); assertNull("device DNS is not a tier cell", cell("L4", "T1"))
        assertEquals(State.FAIL, ProbeV2.deviceDns(items)); assertEquals(State.WARN, ProbeV2.posture(items))
        assertEquals(State.FAIL, ProbeV2.worst(listOf(State.PASS, State.BLOCKED, State.FAIL))); assertEquals(State.NA, ProbeV2.worst(listOf(State.NA))); assertNull(ProbeV2.worst(emptyList()))
    }

    @Test fun `the text carries the header, the verdict, the causes, the matrix and every row with its legacy id`() {
        val items = today()
        val t = ProbeV2.text(items, ProbeV2.headerFacts("home", "T1", "Public open", "Public open: 1.1.1.1", listOf("10.0.0.1", "1.1.1.1"), false, "1280"),
            listOf("Mesh" to Verdict.UP_DEGRADED_DEVICE_DNS), listOf("DNS configured: Fleet only → Public open"), "10:00")
        for (w in listOf("Profile", "verdict Mesh", "UP — DEGRADED (device DNS)", "2 causes: DEVICE_DNS 5 rows, NO_RELAY_KEY 4 rows", "DNS configured: Fleet only → Public open (last all-green 10:00)",
            "device DNS", "BLOCKED(l4.dns.active_set)", "PROBE-ERROR", "[private/svc1]", "[fallbacks/relay_key]", ProbeV2.ACTIVE_SET)) assertTrue(w, t.contains(w))
        assertEquals(items.size, t.lines().count { l -> items.any { l.contains(" ${it.id} ") } })
        assertEquals("(not run)", ProbeV2.text(emptyList(), emptyMap(), emptyList(), emptyList(), ""))
    }
}
