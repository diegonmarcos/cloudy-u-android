package com.diegonmarcos.superapp.network.mesh

import android.app.Application
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.diegonmarcos.superapp.fleetxray.mesh.C3MeshProbe
import com.diegonmarcos.superapp.network.mesh.ProbeV2.State
import com.diegonmarcos.superapp.network.mesh.ProbeV2.Verdict
import com.diegonmarcos.superapp.network.mesh.ProbeV2x.Got
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * #2014 follow-up: the rows measured beyond the A-F probes (L4 resolver / split / forward / IPv6, services by address, the
 * path MTU, the mesh certificate, the posture), the rows declared and NOT tested, and the verdict's certificate-trust case.
 * A scripted network and scripted device readers; addresses are TEST-NETs. Each classification has its mutation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProbeV2ExtraTest : KitPageHarness() {
    private val W0 = C3MeshProbe.Target("wg0", "Mesh-1", "192.0.2.0/25", "2001:db8:1::/64", "192.0.2.1", "2001:db8:1::1", "192.0.2.1", "a.mesh.test", "")
    private val W1 = C3MeshProbe.Target("wg-public", "Mesh-2", "192.0.2.128/25", "", "192.0.2.129", "", "192.0.2.129", "b.mesh.test", "")
    private val meshes = listOf(W0, W1)
    private val VAULT = MeshProber.Spec("private", "vault", "Vault", "name", "vault.mesh.test", 443, "https://vault.mesh.test/", C3MeshProbe.VIA_TUNNEL)
    private val API = MeshProber.Spec("private", "svc-wg0", "Mesh-1 service", "name", "a.mesh.test", 8081, "http://a.mesh.test:8081/", C3MeshProbe.VIA_TUNNEL)
    private val NOW = 1_700_000_000_000L
    private val DAY = 86_400_000L

    /** A scripted network: what each resolver answers, what Android resolves, which TCP targets are closed. */
    private class Net : C3MeshProbe.Io {
        val dns = ConcurrentHashMap<String, String>()          // "server name" -> answer, or "!" + error
        val system = ConcurrentHashMap<String, List<String>>()  // name -> addresses (absent = UnknownHostException)
        val closed = CopyOnWriteArrayList<String>()             // "host:port"
        val asked = CopyOnWriteArrayList<String>()
        var padLimit = Int.MAX_VALUE
        override fun query(server: String, name: String, timeoutMs: Int, padTo: Int): String {
            asked += "q $server $name"
            if (padTo + C3MeshProbe.IP_UDP_OVERHEAD > padLimit) throw java.net.SocketTimeoutException("timed out")
            val a = dns["$server $name"] ?: throw java.net.SocketTimeoutException("timed out")
            if (a.startsWith("!")) throw java.io.IOException(a.drop(1))
            return a
        }
        override fun systemResolve(name: String): List<String> { asked += "sys $name"; return system[name] ?: throw java.net.UnknownHostException(name) }
        override fun tcp(host: String, port: Int, timeoutMs: Int) { tcpFrom(host, port, timeoutMs, C3MeshProbe.VIA_TUNNEL) }
        override fun tcpFrom(host: String, port: Int, timeoutMs: Int, via: String): String {
            asked += "tcp $host:$port $via"
            if ("$host:$port" in closed) throw java.net.ConnectException("Connection refused")
            return "192.0.2.9"
        }
        override fun https(url: String, timeoutMs: Int) = 200
    }

    private fun healthyNet() = Net().apply {
        for (r in listOf("192.0.2.1", "192.0.2.129", "2001:db8:1::1")) {
            dns["$r a.mesh.test"] = "192.0.2.5"; dns["$r b.mesh.test"] = "192.0.2.140"; dns["$r vault.mesh.test"] = "192.0.2.7"; dns["$r example.org"] = "198.51.100.10"
        }
        system["a.mesh.test"] = listOf("192.0.2.5"); system["b.mesh.test"] = listOf("192.0.2.140"); system["example.org"] = listOf("198.51.100.10")
    }

    private fun reading(up: Boolean? = true, engLd: Boolean? = false, full: Boolean? = false, pdns: String? = "off", batEngine: Boolean? = true) =
        MeshPosture.Reading("app.pkg", "engine.pkg", true, true, up, MeshPosture.SOURCE_NONE, null, null, true, engLd, false, true, true, batEngine, pdns, null, false, full)

    private class Dev(var reading: MeshPosture.Reading, var mtu: Int? = 1380, var handshake: () -> ProbeV2x.TlsReading) : ProbeV2x.Readers {
        val shaken = CopyOnWriteArrayList<String>()
        override fun posture() = reading
        override fun vpnMtu() = mtu
        override fun tls(host: String, ip: String, port: Int, timeoutMs: Int): ProbeV2x.TlsReading { shaken += "$host@$ip:$port"; return handshake() }
    }
    private fun cert(issuer: String = "Let's Encrypt", sans: List<String> = listOf("*.mesh.test", "mesh.test"), days: Long = 60, anchor: String = "system") =
        ProbeV2x.TlsReading(issuer, sans, NOW + days * DAY, anchor, "ISRG Root X1")
    private fun dev(r: MeshPosture.Reading = reading(), tls: () -> ProbeV2x.TlsReading = { cert() }) = Dev(r, 1380, tls)

    private fun plan(up: Boolean = true, tier: String = "T1", activeSet: State? = State.PASS, specs: List<MeshProber.Spec> = listOf(VAULT, API),
                     allowed: List<String> = listOf("192.0.2.0/25, 2001:db8:1::/64", "192.0.2.128/25"), addresses: List<String> = listOf("192.0.2.9", "2001:db8:1::9")) =
        ProbeV2x.Plan(up, tier, meshes, allowed, addresses, specs, "example.org", listOf("test", "mesh.test"), listOf(1200, 1380), "1380", 150, activeSet,
            ActiveProfile.Result.Match("mesh", "wg-mesh"), false)

    private fun run(p: ProbeV2x.Plan = plan(), net: Net = healthyNet(), d: Dev = dev()) = ProbeV2x.measure(p, net, d, nowMs = { NOW })
    private fun List<ProbeV2.Item>.of(id: String) = single { it.id == id }

    // ── the run ──

    @Test fun `a healthy phone measures every row, and every target is a declared one`() {
        val net = healthyNet(); val d = dev()
        val items = run(net = net, d = d)
        assertEquals(listOf("posture.active_profile", "t3.l1.credentials", "posture.lockdown", "posture.vpn_slot", "posture.battery_exempt", "l4.dns.private_dns_mode",
            "l4.dns.resolver.wg0", "l4.dns.resolver.wg-public", "l4.dns.split_correctness", "l4.dns.v6_resolver", "l5.svc.hub.by_ip.wg0", "l5.svc.hub.by_ip.wg-public",
            "l4.dns.hub_forward", "l5.vault.by_ip", "l5.svc_wg0.by_ip", "t1.l1.mtu", "l6.tls.mesh_wildcard"), items.map { it.id })
        assertEquals("no id twice", items.size, items.map { it.id }.toSet().size)
        for (i in items) assertEquals("${i.id}: ${i.detail}", if (i.id == "t3.l1.credentials") State.NA else State.PASS, i.state)
        assertEquals(listOf("vault.mesh.test@192.0.2.7:443"), d.shaken)
        // nothing is asked that the plan did not declare: the two hub resolvers (and one IPv6), the mesh names, the public test name
        val servers = net.asked.filter { it.startsWith("q ") }.map { it.split(' ')[1] }.toSet()
        assertEquals(setOf("192.0.2.1", "192.0.2.129", "2001:db8:1::1"), servers)
        val names = net.asked.filter { it.startsWith("q ") || it.startsWith("sys ") }.map { it.substringAfterLast(' ') }.toSet()
        assertEquals(setOf("a.mesh.test", "b.mesh.test", "vault.mesh.test", "example.org"), names)
        assertTrue("a mesh name never goes to Android for the by-address rows", net.asked.none { it == "sys vault.mesh.test" })
        val tcp = net.asked.filter { it.startsWith("tcp ") }.toSet()
        assertEquals(setOf("tcp 192.0.2.1:53 tunnel", "tcp 192.0.2.129:53 tunnel", "tcp 192.0.2.7:443 tunnel", "tcp 192.0.2.5:8081 tunnel"), tcp)
        // tiers and layers: the device DNS and posture rows are tier independent, the rest sit on the carrying tier
        assertEquals("", items.of(ProbeV2x.SPLIT).tier); assertEquals("L4", items.of(ProbeV2x.SPLIT).layer)
        assertEquals("T1", items.of("l5.vault.by_ip").tier); assertEquals("L5", items.of("l5.vault.by_ip").layer)
        assertEquals("L6", items.of(ProbeV2.TLS).layer); assertEquals("L1", items.of("t1.l1.mtu").layer); assertEquals("POSTURE", items.of(MeshPosture.LOCKDOWN).layer)
        assertEquals("the by-address row is the twin of the legacy by-name row", ProbeV2.place(VAULT, "T1").first.removeSuffix(".by_name"), ProbeV2x.byIpId("vault").removeSuffix(".by_ip"))
    }

    @Test fun `Android's DNS wrong and the mesh healthy reads as that, by address everything passes`() {
        val net = healthyNet().apply { system.remove("a.mesh.test"); system.remove("b.mesh.test") }
        val items = run(plan(activeSet = State.FAIL), net)
        val split = items.of(ProbeV2x.SPLIT)
        assertEquals(State.BLOCKED, split.state); assertEquals(ProbeV2.ACTIVE_SET, split.dep); assertEquals("BLOCKED(l4.dns.active_set)", split.word)
        for (id in listOf("l4.dns.resolver.wg0", "l5.vault.by_ip", "l5.svc_wg0.by_ip", "l5.svc.hub.by_ip.wg0", ProbeV2.TLS, ProbeV2x.HUB_FORWARD)) assertEquals(id, State.PASS, items.of(id).state)
        assertEquals("the blocked row joins the device DNS cause, it is not a cause of its own", listOf(ProbeV2.CAUSE_DEVICE_DNS), ProbeV2.causes(items).map { it.id })
        // mutation: the same failure with a healthy resolver set is the row's own FAIL
        assertEquals(State.FAIL, run(plan(activeSet = State.PASS), net).of(ProbeV2x.SPLIT).state)
    }

    @Test fun `a hub resolver that does not answer blocks only what needed it`() {
        val net = healthyNet().apply { for (n in listOf("a.mesh.test", "b.mesh.test", "vault.mesh.test", "example.org")) dns.remove("192.0.2.1 $n") }
        val items = run(net = net)
        assertEquals(State.FAIL, items.of("l4.dns.resolver.wg0").state); assertEquals(State.PASS, items.of("l4.dns.resolver.wg-public").state)
        val fwd = items.of(ProbeV2x.HUB_FORWARD)
        assertEquals(State.BLOCKED, fwd.state); assertEquals("l4.dns.resolver.wg0", fwd.dep)
        val mtu = items.of("t1.l1.mtu")
        assertEquals(State.BLOCKED, mtu.state); assertEquals("l4.dns.resolver.wg0", mtu.dep)
        assertEquals("the other mesh's resolver still gives the address", State.PASS, items.of("l5.vault.by_ip").state)
        // both silent: the by-address rows have nothing to try, and the handshake has nobody to shake hands with
        val dead = healthyNet().apply { dns.clear() }
        val none = run(net = dead)
        assertEquals(State.BLOCKED, none.of("l5.vault.by_ip").state); assertEquals("l4.dns.resolver.wg0", none.of("l5.vault.by_ip").dep)
        assertEquals(State.BLOCKED, none.of(ProbeV2.TLS).state); assertEquals("l5.vault.by_ip", none.of(ProbeV2.TLS).dep)
    }

    @Test fun `a closed service port is the service row's own FAIL, and then there is no handshake`() {
        val net = healthyNet().apply { closed += "192.0.2.7:443" }
        val d = dev()
        val items = run(net = net, d = d)
        assertEquals(State.FAIL, items.of("l5.vault.by_ip").state); assertTrue(items.of("l5.vault.by_ip").detail, items.of("l5.vault.by_ip").detail.contains("Connection refused"))
        assertEquals(State.PASS, items.of("l5.svc_wg0.by_ip").state)
        assertEquals(State.BLOCKED, items.of(ProbeV2.TLS).state); assertTrue(d.shaken.isEmpty())
    }

    @Test fun `with the tunnel down nothing is probed and every row says so`() {
        val net = healthyNet(); val d = dev(reading(up = false))
        val items = run(plan(up = false, tier = ""), net, d)
        assertTrue("no query, no connect, no handshake", net.asked.isEmpty() && d.shaken.isEmpty())
        for (id in listOf(ProbeV2x.SPLIT, ProbeV2x.HUB_FORWARD, ProbeV2x.V6_RESOLVER, "l1.mtu", ProbeV2.TLS, "l5.vault.by_ip")) assertEquals(id, State.NA, items.of(id).state)
        assertTrue("no row of a down tunnel is red or green by default", items.none { it.state == State.FAIL })
        assertTrue(items.none { it.id.startsWith("l4.dns.resolver.") })
    }

    @Test fun `a cancelled run adds nothing`() {
        assertTrue(ProbeV2x.measure(plan(), healthyNet(), dev(), nowMs = { NOW }, cancelled = { true }).isEmpty())
    }

    // ── L4 ──

    @Test fun `split DNS needs the mesh name inside a mesh subnet and the public name outside one`() {
        fun got(vararg a: String) = Got(a.toList(), "")
        val bad = Got<List<String>>(null, "UnknownHostException: a.mesh.test")
        fun split(mesh: Got<List<String>>, pub: Got<List<String>>? = got("198.51.100.10"), active: State? = State.PASS) =
            ProbeV2x.split(true, meshes, listOf("a.mesh.test" to mesh), "example.org", pub, active)
        assertEquals(State.PASS, split(got("192.0.2.5")).state)
        assertEquals("a mesh name answered with a public address was answered by another resolver", State.FAIL, split(got("203.0.113.9")).state)
        assertEquals("the mesh resolver's wildcard answering a public name", State.FAIL, split(got("192.0.2.5"), got("192.0.2.1")).state)
        assertEquals(State.FAIL, split(got("192.0.2.5"), Got(null, "UnknownHostException: example.org")).state)
        assertEquals(State.FAIL, split(bad).state)
        assertEquals(State.BLOCKED, split(bad, active = State.FAIL).state)
        assertEquals(State.PROBE_ERROR, split(Got(null, "SocketException: socket failed: EPERM (Operation not permitted)")).state)
        assertEquals(State.NA, ProbeV2x.split(false, meshes, emptyList(), "example.org", null, null).state)
        assertEquals(State.NA, ProbeV2x.split(true, meshes, emptyList(), "example.org", null, null).state)
        assertEquals(State.PASS, split(got("2001:db8:1::5")).state)
    }

    @Test fun `the hub must forward a public name to a public address`() {
        fun fwd(answer: Got<String>?, rs: State = State.PASS) = ProbeV2x.hubForward(true, "T1", "example.org", meshes, listOf(Triple(W0, answer, rs)))
        assertEquals(State.PASS, fwd(Got("198.51.100.10", "")).state)
        assertEquals(State.FAIL, fwd(Got("NXDOMAIN", "")).state); assertEquals(State.FAIL, fwd(Got("rcode 5", "")).state)
        assertEquals("the wildcard answer", State.FAIL, fwd(Got("192.0.2.1", "")).state)
        assertEquals(State.FAIL, fwd(Got(null, "SocketTimeoutException: timed out")).state)
        val blocked = fwd(null, State.FAIL)
        assertEquals(State.BLOCKED, blocked.state); assertEquals("l4.dns.resolver.wg0", blocked.dep)
        assertEquals(State.NA, ProbeV2x.hubForward(true, "T1", "", meshes, listOf(Triple(W0, null, State.PASS))).state)
        assertEquals(State.NA, ProbeV2x.hubForward(false, "", "example.org", meshes, emptyList()).state)
    }

    @Test fun `the IPv6 resolver row is a real query, and not applicable without IPv6 in the tunnel`() {
        assertEquals(State.PASS, ProbeV2x.v6Resolver(true, "T1", true, listOf(W0 to Got("192.0.2.5", ""))).state)
        assertEquals(State.FAIL, ProbeV2x.v6Resolver(true, "T1", true, listOf(W0 to Got("NXDOMAIN", ""))).state)
        assertEquals(State.FAIL, ProbeV2x.v6Resolver(true, "T1", true, listOf(W0 to Got<String>(null, "SocketTimeoutException"))).state)
        assertEquals(State.NA, ProbeV2x.v6Resolver(true, "T1", false, listOf(W0 to Got("192.0.2.5", ""))).state)
        assertEquals(State.NA, ProbeV2x.v6Resolver(true, "T1", true, emptyList()).state)
        // in a run: a v4-only tunnel never asks the IPv6 resolver
        val net = healthyNet()
        assertEquals(State.NA, run(plan(addresses = listOf("192.0.2.9")), net).of(ProbeV2x.V6_RESOLVER).state)
        assertTrue(net.asked.none { it.startsWith("q 2001:db8:1::1") })
    }

    @Test fun `the path MTU row sits on the carrying tier and reads the sized path against the interface`() {
        val net = healthyNet().apply { padLimit = 1300 }
        val mtu = run(net = net).of("t1.l1.mtu")
        assertEquals(State.WARN, mtu.state); assertTrue(mtu.detail, mtu.detail.contains("1380 B not answered")); assertEquals("T1", mtu.tier)
        assertEquals("t2.l1.mtu", run(plan(tier = "T2")).of("t2.l1.mtu").id)
        assertEquals("with no tier known the row is still measured, on no tier", "", run(plan(tier = "")).of("l1.mtu").tier)
    }

    // ── L6 ──

    @Test fun `the mesh certificate row is the platform's trust, the anchor, the wildcard and the days left`() {
        fun tls(g: Got<ProbeV2x.TlsReading>?, blockedOn: String = "") = ProbeV2x.tls("T1", "vault.mesh.test", "mesh.test", blockedOn, g, NOW)
        assertEquals(State.PASS, tls(Got(cert(), "")).state)
        assertEquals(State.FAIL, tls(Got(cert(anchor = "user"), "")).state)
        assertEquals(State.FAIL, tls(Got(null, "SSLHandshakeException: java.security.cert.CertPathValidatorException: Trust anchor for certification path not found.")).state)
        assertEquals(State.FAIL, tls(Got(null, "SSLPeerUnverifiedException: the certificate does not name vault.mesh.test")).state)
        assertEquals("a handshake that did not complete says nothing about trust", State.PROBE_ERROR, tls(Got(null, "SocketTimeoutException: Read timed out")).state)
        assertEquals(State.PROBE_ERROR, tls(Got(null, "SocketException: socket failed: EPERM (Operation not permitted)")).state)
        assertEquals(State.WARN, tls(Got(cert(days = 5), "")).state)
        assertEquals(State.WARN, tls(Got(cert(sans = listOf("vault.mesh.test")), "")).state)
        assertEquals(State.WARN, tls(Got(cert(issuer = "Example CA"), "")).state)
        val blocked = tls(null, "l5.vault.by_ip")
        assertEquals(State.BLOCKED, blocked.state); assertEquals("l5.vault.by_ip", blocked.dep)
        assertEquals(State.NA, ProbeV2x.tls("T1", "", "", "", null, NOW).state)
        // in a run: no HTTPS host on 443 declared means no handshake at all
        val d = dev()
        assertEquals(State.NA, run(plan(specs = listOf(API)), d = d).of(ProbeV2.TLS).state); assertTrue(d.shaken.isEmpty())
        // the zone of the wildcard is the longest declared mesh zone the host is under
        val d2 = dev(tls = { cert(sans = listOf("*.test")) })
        assertEquals(State.WARN, run(d = d2).of(ProbeV2.TLS).state)
    }

    // ── posture ──

    @Test fun `the posture rows are the readers of the mesh report route`() {
        val items = run(d = dev(reading(engLd = true, full = false, pdns = "hostname", batEngine = false)))
        assertEquals(State.FAIL, items.of(MeshPosture.LOCKDOWN).state)
        assertEquals(State.WARN, items.of(MeshPosture.PRIVATE_DNS).state); assertEquals("L4", items.of(MeshPosture.PRIVATE_DNS).layer)
        assertEquals(State.WARN, items.of(MeshPosture.BATTERY).state)
        assertEquals(State.PASS, items.of(MeshPosture.VPN_SLOT).state)
        assertTrue(items.of(MeshPosture.LOCKDOWN).detail, items.of(MeshPosture.LOCKDOWN).detail.contains("source:"))
        val broken = ProbeV2x.posture(Got(null, "IllegalStateException: boom"))
        assertEquals(4, broken.size); assertTrue(broken.all { it.state == State.PROBE_ERROR })
        assertEquals(State.PASS, ProbeV2x.t3Credentials(true).state); assertEquals(State.NA, ProbeV2x.t3Credentials(false).state)
        assertEquals(State.WARN, ProbeV2x.activeProfile(ActiveProfile.Result.Unlisted("wg-x")).state)
        assertEquals(State.NA, ProbeV2x.activeProfile(ActiveProfile.Result.Down("")).state)
    }

    // ── declared, not tested ──

    @Test fun `what cannot be measured read-only or without a third party is declared untested with its reason`() {
        val u = ProbeV2x.untested("T1")
        val ids = u.map { it.id }
        for (id in listOf("l4.dns.leak", "l4.dns.split_correctness.public_nxdomain", "l6.auth.gate", "l5.expected_status", "t1.l5.e2e", "t2.l5.e2e", "t3.l5.e2e", "t2.l1.mtu", "t3.l1.mtu",
            "posture.failover.t1_to_t2", "posture.fail_closed", "posture.v6_parity", "t3.posture.no_cidr_advert")) assertTrue(id, id in ids)
        assertFalse("the carrying tier's MTU is measured, so it is not listed", "t1.l1.mtu" in ids)
        assertTrue("with no tier known every tier's MTU is listed", ProbeV2x.untested("").map { it.id }.containsAll(listOf("t1.l1.mtu", "t2.l1.mtu", "t3.l1.mtu")))
        assertTrue(u.all { it.reason.length > 20 && it.label.isNotBlank() && it.layer in ProbeV2.LAYERS })
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(u.single { it.id == "l4.dns.leak" }.reason.contains("third party"))
        // an untested row is in no tally and no verdict: it is not an Item at all
        val measured = run().map { it.id }.toSet()
        assertTrue("a row is measured or untested, never both", ids.none { it in measured })
    }

    // ── verdict ──

    @Test fun `an untrusted certificate is its own verdict, after the service and before the fallback`() {
        assertEquals(Verdict.DEGRADED_CERT_TRUST, ProbeV2.verdict(true, true, true, true, true, true, trust = false))
        assertEquals("DEGRADED (certificate trust)", Verdict.DEGRADED_CERT_TRUST.text); assertTrue(Verdict.DEGRADED_CERT_TRUST.up)
        assertEquals(Verdict.DEGRADED_SERVICE_DOWN, ProbeV2.verdict(true, true, true, true, false, true, trust = false))
        assertEquals(Verdict.UP_DEGRADED_DEVICE_DNS, ProbeV2.verdict(true, true, true, false, true, true, trust = false))
        assertEquals(Verdict.DEGRADED_CERT_TRUST, ProbeV2.verdict(true, true, true, true, true, false, trust = false))
        assertEquals(Verdict.UP, ProbeV2.verdict(true, true, true, true, true, true, trust = true))
        assertEquals(Verdict.UP_REDUCED_RESILIENCE, ProbeV2.verdict(true, true, true, true, true, false, trust = true))
    }

    @Test fun `with no L6 reading every verdict is exactly the one of before`() {
        val tri = listOf(true, false, null)
        var n = 0
        for (a in tri) for (b in tri) for (c in tri) for (d in tri) for (e in tri) for (f in tri) {
            val before = ProbeV2.verdict(a, b, c, d, e, f)
            assertEquals(before, ProbeV2.verdict(a, b, c, d, e, f, trust = null))
            assertEquals("a trusted certificate changes nothing", before, ProbeV2.verdict(a, b, c, d, e, f, trust = true))
            assertFalse("the new case never appears without a reading", before == Verdict.DEGRADED_CERT_TRUST)
            n++
        }
        assertEquals(729, n)
        // the entries of before keep their order; the new one is last
        assertEquals(listOf("DOWN_TRANSPORT", "DOWN_ROUTING", "DEGRADED_HUB_DNS", "UP_DEGRADED_DEVICE_DNS", "DEGRADED_SERVICE_DOWN", "UP_REDUCED_RESILIENCE", "UP", "NOT_PROBED", "DEGRADED_CERT_TRUST"), Verdict.values().map { it.name })
    }

    @Test fun `the trust input is the L6 row, and its failure is the certificate cause`() {
        fun tls(st: State) = ProbeV2.Item(ProbeV2.TLS, "T1", "L6", "x", st)
        assertEquals(true, ProbeV2.trustOk(listOf(tls(State.PASS)))); assertEquals(true, ProbeV2.trustOk(listOf(tls(State.WARN))))
        assertEquals(false, ProbeV2.trustOk(listOf(tls(State.FAIL))))
        for (st in listOf(State.BLOCKED, State.NA, State.PROBE_ERROR)) assertNull(st.name, ProbeV2.trustOk(listOf(tls(st))))
        assertNull(ProbeV2.trustOk(emptyList()))
        assertEquals(listOf(ProbeV2.CAUSE_CERT_TRUST), ProbeV2.causes(listOf(tls(State.FAIL))).map { it.id })
        assertEquals(State.FAIL, ProbeV2.matrix(listOf(tls(State.FAIL))).single { it.layer == "L6" }.cells["T1"])
    }

    // ── the store and the page ──

    private val decl = MeshDecl.baked
    private class QuietReach : MeshReach.Io {
        override fun resolve(host: String) = listOf("10.0.0.6")
        override fun connect(address: String, port: Int, timeoutMs: Int) {}
        override fun https(url: String, timeoutMs: Int) = 401
    }
    private fun store(port: FakePort) = MeshStore(port, decl, FakeHost(), exec = { it.run() }, meshIo = MeshProber1900Test.ScriptIo(), autoProbe = false, reachIo = QuietReach()).also { it.poll() }

    @Test fun `a run with device readers adds the rows after every earlier one, and a port without readers adds none`() {
        val plain = store(FakePort(up = true)); plain.run("prober.run")
        val before = plain.probeItems()
        assertTrue(plain.proberExtra.isEmpty() && plain.proberUntested.isEmpty())
        assertEquals(listOf("Profile", "Active tier", "DNS configured", "DNS in effect", "VPN resolvers", "Always-on", "Tunnel MTU"), plain.probeHeader().keys.toList())
        val port = FakePort(up = true).also { it.readers = dev() }
        val s = store(port); s.run("prober.run")
        val items = s.probeItems()
        assertEquals("every earlier row keeps its place and its state", before.map { it.id to it.state }, items.take(before.size).map { it.id to it.state })
        val added = items.drop(before.size)
        assertEquals(s.proberExtra, added); assertTrue(added.isNotEmpty())
        for (id in listOf(MeshPosture.LOCKDOWN, MeshPosture.VPN_SLOT, MeshPosture.BATTERY, MeshPosture.PRIVATE_DNS, ProbeV2x.SPLIT, ProbeV2x.HUB_FORWARD, ProbeV2x.V6_RESOLVER, ProbeV2.TLS, ProbeV2x.ACTIVE_PROFILE))
            assertEquals(id, 1, items.count { it.id == id })
        for (m in decl.meshes) { assertEquals(1, items.count { it.id == ProbeV2x.resolverId(m.id) }); assertEquals(1, items.count { it.id == ProbeV2x.hubByIpId(m.id) }) }
        // every legacy private-name row has its by-address twin
        val byName = items.filter { it.legacy.startsWith("private/") }.map { it.id.removeSuffix(".by_name") }
        assertTrue(byName.isNotEmpty()); assertEquals(byName.toSet(), added.filter { it.id.endsWith(".by_ip") && !it.id.startsWith("l5.svc.hub.") }.map { it.id.removeSuffix(".by_ip") }.toSet())
        assertEquals("no added id twice", added.size, added.map { it.id }.toSet().size)
        assertTrue("no added row takes the id of an earlier one", added.none { a -> before.any { it.id == a.id } })
        assertEquals(listOf("Profile", "Active tier", "DNS configured", "DNS in effect", "VPN resolvers", "Always-on", "Tunnel MTU", "Private DNS", "Lockdown"), s.probeHeader().keys.toList())
        assertEquals("off", s.probeHeader()["Private DNS"]); assertEquals("off", s.probeHeader()["Lockdown"])
        assertTrue(s.proberUntested.isNotEmpty())
        val text = s.reportText()
        assertTrue(text.contains("declared, not tested (${s.proberUntested.size})")); assertTrue(text.contains("UNTESTED")); assertTrue(text.contains("l4.dns.leak"))
        assertTrue("the A-F section is still dumped", text.contains("== Prober") && text.contains("== Probes v2"))
        // a new run clears them first
        s.run("prober.cancel")
        port.readers = null; s.run("prober.run")
        assertTrue(s.proberExtra.isEmpty() && s.proberUntested.isEmpty() && s.proberPosture == null)
    }

    @Test fun `the page lists the untested rows under the report, each with its reason`() {
        val s = store(FakePort(up = true).also { it.readers = dev() }); s.run("prober.run")
        showKit { MeshProbeV2Row(s, "mesh:row:probes_report") }
        compose.onNodeWithTag(ProbeV2Tags.UNTESTED).assertExists()
        for (u in s.proberUntested) compose.onNodeWithTag(ProbeV2Tags.untested(u.id)).assertExists()
        compose.onNodeWithText("UNTESTED · No mesh query leaves on the underlay").assertExists()
        for (i in s.probeItems()) compose.onNodeWithTag(ProbeV2Tags.item(i.id)).assertExists()
        compose.onNodeWithTag(ProbeV2Tags.fact("Private DNS")).assertExists(); compose.onNodeWithTag(ProbeV2Tags.fact("Lockdown")).assertExists()
        compose.onNodeWithTag(ProbeV2Tags.LEGACY).assertExists()
        // an untested row never wears the red light, and never the green one
        assertEquals(s.probeItems().count { it.state == State.FAIL }, s.probeItems().count { lightOf(it.state) == com.diegonmarcos.superapp.ui.StatusLight.State.OFF })
    }

    @Test fun `without device readers the page has no untested block`() {
        val s = store(FakePort(up = true)); s.run("prober.run")
        showKit { MeshProbeV2Row(s, "mesh:row:probes_report") }
        compose.onNodeWithTag(ProbeV2Tags.UNTESTED).assertDoesNotExist()
    }
}
