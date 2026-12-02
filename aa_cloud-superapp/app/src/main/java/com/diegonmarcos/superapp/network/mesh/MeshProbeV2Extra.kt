package com.diegonmarcos.superapp.network.mesh

import com.diegonmarcos.superapp.fleetxray.mesh.C3MeshProbe
import com.diegonmarcos.superapp.network.mesh.ProbeV2.Item
import com.diegonmarcos.superapp.network.mesh.ProbeV2.State
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * #2014 follow-up: the rows of the probes report that the A-F probes do not give, MEASURED from the phone. Add-only: they join
 * the end of [ProbeV2.items]; no A-F row and no v1 row changes.
 *
 * L4: the hub resolver of each mesh asked directly, split correctness through Android, the hub forwarding a public name, the
 * IPv6 resolver answering a real query, Android's Private DNS mode. L5: every private service BY ADDRESS (the address the hub
 * resolver gives, so Android's DNS is not involved) beside its legacy by-name row, and the hub of each mesh by address.
 * L1: the path MTU of the carrying tier. L6: the mesh certificate under the platform's trust. Posture: lockdown, the VPN slot,
 * the battery exemption, the active profile, the Cloudflare One enrolment.
 *
 * Every target is DECLARED (`ui.mesh_page.meshes`, `ui.mesh_page.prober`, `ui.dns.test_names`): nothing here names a host, and
 * only the fleet's own hubs and services are asked. A row that cannot be measured without re-establishing the tunnel, without
 * a declaration that does not exist, or without sending a mesh name to a third party is [Declared] with its reason and reads
 * UNTESTED: it is in no tally, no matrix cell and no verdict.
 */
object ProbeV2x {
    const val UNTESTED = "UNTESTED"
    const val SPLIT = "l4.dns.split_correctness"
    const val HUB_FORWARD = "l4.dns.hub_forward"
    const val V6_RESOLVER = "l4.dns.v6_resolver"
    const val ACTIVE_PROFILE = "posture.active_profile"
    const val T3_CREDENTIALS = "t3.l1.credentials"
    /** A certificate with fewer days left than this is the weak posture. */
    const val TLS_WARN_DAYS = 14L

    fun resolverId(mesh: String) = "l4.dns.resolver.$mesh"
    fun hubByIpId(mesh: String) = "l5.svc.hub.by_ip.$mesh"
    fun byIpId(specId: String) = "l5.${ProbeV2.slug(specId)}.by_ip"
    fun mtuId(tier: String) = if (tier.isBlank()) "l1.mtu" else "${tier.lowercase()}.l1.mtu"

    /** A row that is declared and not measured, with why. */
    data class Declared(val id: String, val tier: String, val layer: String, val label: String, val reason: String)

    /** What a TLS handshake under the platform's trust showed. [anchor]: system | user | unknown. */
    data class TlsReading(val issuer: String, val sans: List<String>, val notAfterMs: Long, val anchor: String, val anchorName: String)

    /** The Android edge of a run: what only the device can read. A test scripts it. */
    interface Readers {
        fun posture(): MeshPosture.Reading
        /** The MTU Android holds for the VPN network; null = not given. */
        fun vpnMtu(): Int?
        /** A TLS handshake with [host] at [ip]:[port] through the tunnel, the chain and the name checked by the platform; throws with the reason. */
        fun tls(host: String, ip: String, port: Int, timeoutMs: Int): TlsReading
    }

    /** One step's outcome: the value, or the error's text. */
    class Got<T : Any>(val value: T?, val error: String)

    fun <T : Any> got(body: () -> T): Got<T> = try { Got(body(), "") } catch (t: Throwable) {
        if (t is InterruptedException) throw t
        Got(null, t.javaClass.simpleName + (t.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""))
    }

    private fun inMesh(ip: String, meshes: List<C3MeshProbe.Target>): Boolean =
        meshes.any { C3MeshProbe.contains(it.cidr, ip) || (it.cidr6.isNotBlank() && C3MeshProbe.contains(it.cidr6, ip)) }

    private fun failOr(error: String): State = if (ProbeV2.proberFailed(error)) State.PROBE_ERROR else State.FAIL

    // ── L4 ──

    /** The hub resolver of one mesh, asked directly for the mesh's own name. */
    fun resolver(tier: String, m: C3MeshProbe.Target, g: Got<String>): Item {
        fun item(st: State, detail: String) = Item(resolverId(m.id), tier, "L4", "${m.label}: hub resolver answers, asked directly", st, detail = detail)
        val v = g.value
        return when {
            v == null -> item(failOr(g.error), "${m.resolver} did not answer for ${m.name}: ${g.error}")
            C3MeshProbe.isV4(v) -> item(State.PASS, "${m.resolver} answered ${m.name} = $v")
            else -> item(State.FAIL, "${m.resolver} answered $v for ${m.name}")
        }
    }

    /**
     * Split DNS through Android's own resolver: every mesh name must come back with an address inside a mesh subnet, and the
     * public name must resolve to an address that is NOT one (the hub's wildcard answering a public name is the failure).
     */
    fun split(up: Boolean, meshes: List<C3MeshProbe.Target>, mesh: List<Pair<String, Got<List<String>>>>, publicName: String, pub: Got<List<String>>?, activeSet: State?): Item {
        fun item(st: State, detail: String, dep: String = "") = Item(SPLIT, "", "L4", "Split DNS: mesh name to mesh address, public name resolves", st, dep, detail)
        if (!up) return item(State.NA, "the tunnel is down: there is no split to check")
        if (mesh.isEmpty()) return item(State.NA, "the profile routes no declared mesh")
        val parts = mutableListOf<String>()
        var worst: State = State.PASS
        var dep = ""
        fun note(st: State, text: String, d: String = "") { parts += text; if (ProbeV2.worst(listOf(worst, st)) == st && st != worst) { worst = st; dep = d } }
        for ((name, g) in mesh) {
            val a = g.value
            when {
                a == null && activeSet == State.FAIL -> note(State.BLOCKED, "$name did not resolve through Android (${g.error})", ProbeV2.ACTIVE_SET)
                a == null -> note(failOr(g.error), "$name did not resolve through Android: ${g.error}")
                a.none { inMesh(it, meshes) } -> note(State.FAIL, "$name resolved to ${a.take(2).joinToString(", ")}, outside every mesh subnet: a resolver that is not the fleet's answered")
                else -> note(State.PASS, "$name = ${a.first { inMesh(it, meshes) }} (mesh)")
            }
        }
        if (pub != null) {
            val a = pub.value
            when {
                a == null -> note(failOr(pub.error), "the public name $publicName did not resolve through Android: ${pub.error}")
                a.any { inMesh(it, meshes) } -> note(State.FAIL, "the public name $publicName resolved to the mesh address ${a.first { inMesh(it, meshes) }}: the mesh resolver answers public names with its own address")
                else -> note(State.PASS, "$publicName = ${a.first()} (public)")
            }
        }
        return item(worst, parts.joinToString(" · "), dep)
    }

    /** The hub resolver asked a public name: it must hand back a public address. [per]: the mesh, its answer, and the state of its resolver row. */
    fun hubForward(up: Boolean, tier: String, publicName: String, meshes: List<C3MeshProbe.Target>, per: List<Triple<C3MeshProbe.Target, Got<String>?, State>>): Item {
        fun item(st: State, detail: String, dep: String = "") = Item(HUB_FORWARD, tier, "L4", "Hub forwards a public name", st, dep, detail)
        if (!up) return item(State.NA, "the tunnel is down")
        if (publicName.isBlank()) return item(State.NA, "no public test name is declared (ui.dns.test_names)")
        if (per.isEmpty()) return item(State.NA, "the profile routes no declared mesh")
        val rows = per.map { (m, g, rs) ->
            val v = g?.value
            when {
                rs != State.PASS || g == null -> Triple(State.BLOCKED, resolverId(m.id), "${m.resolver}: not asked, its resolver row did not pass")
                v == null -> Triple(failOr(g.error), "", "${m.resolver} did not answer for $publicName: ${g.error}")
                C3MeshProbe.isV4(v) && !inMesh(v, meshes) -> Triple(State.PASS, "", "${m.resolver} answered $publicName = $v")
                C3MeshProbe.isV4(v) -> Triple(State.FAIL, "", "${m.resolver} answered $publicName with the mesh address $v")
                else -> Triple(State.FAIL, "", "${m.resolver} answered $v for $publicName: it does not forward public names")
            }
        }
        val worst = ProbeV2.worst(rows.map { it.first }) ?: State.NA
        return item(worst, rows.joinToString(" · ") { it.third }, rows.firstOrNull { it.first == worst && it.second.isNotBlank() }?.second.orEmpty())
    }

    /** The IPv6 address of each hub resolver, asked a real query (not a port check). */
    fun v6Resolver(up: Boolean, tier: String, hasV6: Boolean, per: List<Pair<C3MeshProbe.Target, Got<String>>>): Item {
        fun item(st: State, detail: String) = Item(V6_RESOLVER, tier, "L4", "IPv6 resolver answers a real query", st, detail = detail)
        if (!up) return item(State.NA, "the tunnel is down")
        if (!hasV6) return item(State.NA, "the tunnel has no IPv6 address")
        if (per.isEmpty()) return item(State.NA, "the profile routes no mesh with a declared IPv6 resolver")
        val rows = per.map { (m, g) ->
            val v = g.value
            when {
                v == null -> failOr(g.error) to "${m.hub6} did not answer for ${m.name}: ${g.error}"
                C3MeshProbe.isV4(v) -> State.PASS to "${m.hub6} answered ${m.name} = $v"
                else -> State.FAIL to "${m.hub6} answered $v for ${m.name}"
            }
        }
        return item(ProbeV2.worst(rows.map { it.first }) ?: State.NA, rows.joinToString(" · ") { it.second })
    }

    // ── L5 ──

    /** The hub of a mesh reached by its address through the tunnel (its resolver port). */
    fun hubByIp(tier: String, m: C3MeshProbe.Target, tcp: Got<Long>): Item {
        val st = if (tcp.value != null) State.PASS else failOr(tcp.error)
        return Item(hubByIpId(m.id), tier, "L5", "${m.label}: hub service by address", st,
            detail = if (tcp.value != null) "tcp ${m.hub}:53 open through the tunnel in ${tcp.value} ms" else "tcp ${m.hub}:53: ${tcp.error}")
    }

    /**
     * A private service by ADDRESS: the address is the hub resolver's own answer for the declared name, then a TCP connect
     * through the tunnel. Android's resolver is not involved, so a passing by-address row beside a blocked by-name row is the
     * device's DNS, and both failing is the service. [blockedOn] = the resolver row that did not pass (nothing could be asked).
     */
    fun byIp(tier: String, s: MeshProber.Spec, blockedOn: String, addr: Got<String>?, tcp: Got<Long>?): Item {
        fun item(st: State, detail: String, dep: String = "") = Item(byIpId(s.id), tier, "L5", "${s.label} by address", st, dep, detail)
        val a = addr?.value
        return when {
            blockedOn.isNotBlank() || addr == null -> item(State.BLOCKED, "no hub resolver answered, so ${s.host} has no address to try", blockedOn)
            a == null -> item(failOr(addr.error), "the hub resolver did not answer for ${s.host}: ${addr.error}")
            !C3MeshProbe.isV4(a) -> item(State.FAIL, "the hub resolver answered $a for ${s.host}")
            tcp?.value != null -> item(State.PASS, "hub resolver: ${s.host} = $a · tcp :${s.port} open in ${tcp?.value} ms · Android's resolver not involved")
            else -> item(failOr(tcp?.error.orEmpty()), "hub resolver: ${s.host} = $a · tcp $a:${s.port}: ${tcp?.error.orEmpty()}")
        }
    }

    // ── L1 ──

    /** The path MTU of the tier that carries the tunnel: the interface's MTU against the padded queries each hub resolver answered. */
    fun mtu(up: Boolean, tier: String, declared: String, iface: Int?, sized: List<MeshReportRoute.MtuIn>): Item {
        fun item(st: State, detail: String, dep: String = "") = Item(mtuId(tier), tier, "L1", "Path MTU of the carrying tier", st, dep, detail)
        if (!up) return item(State.NA, "the tunnel is down")
        if (sized.isEmpty()) return item(State.NA, "the profile routes no declared mesh")
        val limit = iface?.takeIf { it > 0 } ?: declared.trim().toIntOrNull()
        val rows = sized.map { p -> MeshReportRoute.mtuVerdict(p, limit).let { Triple(it.first, it.second, "${p.meshId}: ${it.third}") } }
        val worst = ProbeV2.worst(rows.map { it.first }) ?: State.NA
        return item(worst, "declared ${declared.ifBlank { "engine default" }} · interface ${iface ?: "not given"} · " + rows.joinToString(" · ") { it.third },
            rows.firstOrNull { it.first == worst && it.second.isNotBlank() }?.second.orEmpty())
    }

    // ── L6 ──

    private val TRUST_ERROR = Regex("SSL|Certificate|CertPath", RegexOption.IGNORE_CASE)

    /**
     * The mesh certificate, read from a TLS handshake under the platform's trust: a handshake the platform refuses, or a chain
     * anchored in a user-installed CA, is the FAIL; few days left, no wildcard for the mesh zone or another issuer is the weak
     * posture. [blockedOn] = the by-address row of the host when it did not pass (there is nothing to shake hands with).
     */
    fun tls(tier: String, host: String, zone: String, blockedOn: String, g: Got<TlsReading>?, nowMs: Long): Item {
        fun item(st: State, detail: String, dep: String = "") = Item(ProbeV2.TLS, tier, "L6", "Mesh certificate: trust, wildcard, days to expiry", st, dep, detail)
        if (host.isBlank()) return item(State.NA, "no HTTPS mesh host on port 443 is declared (ui.mesh_page.prober.private_names)")
        if (blockedOn.isNotBlank() || g == null) return item(State.BLOCKED, "$host was not reached by address, so there was no handshake", blockedOn)
        val r = g.value ?: return when {
            ProbeV2.proberFailed(g.error) -> item(State.PROBE_ERROR, "$host: ${g.error}")
            TRUST_ERROR.containsMatchIn(g.error) -> item(State.FAIL, "$host: the platform refused the handshake: ${g.error}")
            else -> item(State.PROBE_ERROR, "$host: the handshake did not complete, which says nothing about trust: ${g.error}")
        }
        val days = (r.notAfterMs - nowMs) / 86_400_000L
        val wildcard = zone.isNotBlank() && r.sans.any { it.equals("*.$zone", ignoreCase = true) }
        val letsEncrypt = r.issuer.contains("Let's Encrypt", ignoreCase = true)
        val detail = "$host · issuer ${r.issuer.ifBlank { "?" }} · " + (if (wildcard) "SAN *.$zone" else "no wildcard SAN for ${zone.ifBlank { "the mesh zone" }} (${r.sans.take(3).joinToString(", ")})") +
            " · expires in $days days · anchor ${r.anchor}" + (if (r.anchorName.isNotBlank()) " (${r.anchorName})" else "")
        return when {
            r.anchor == "user" -> item(State.FAIL, "$detail: the chain is anchored in a user-installed CA")
            days < TLS_WARN_DAYS -> item(State.WARN, "$detail: fewer than $TLS_WARN_DAYS days left")
            !wildcard -> item(State.WARN, detail)
            !letsEncrypt -> item(State.WARN, "$detail: the issuer is not Let's Encrypt")
            else -> item(State.PASS, detail)
        }
    }

    // ── posture ──

    fun activeProfile(r: ActiveProfile.Result): Item {
        fun item(st: State, detail: String) = Item(ACTIVE_PROFILE, "", "POSTURE", "Active WireGuard profile", st, detail = detail)
        return when (r) {
            is ActiveProfile.Result.Down -> item(State.NA, "no tunnel is up" + (if (r.applied.isNotBlank()) "; last applied: ${r.applied}" else ""))
            is ActiveProfile.Result.Match -> item(State.PASS, "${r.configName}: the running tunnel is the listed profile ${r.id}")
            is ActiveProfile.Result.Unlisted -> item(State.WARN, "${r.configName}: the running tunnel maps to no listed profile")
        }
    }

    /** Tier 3's credential, status only: enrolled or not. */
    fun t3Credentials(enrolled: Boolean): Item = Item(T3_CREDENTIALS, "T3", "L1", "Cloudflare One credential enrolled", if (enrolled) State.PASS else State.NA,
        detail = if (enrolled) "a Cloudflare One device is enrolled on this phone (status only)" else "no Cloudflare One device is enrolled on this phone: tier 3 is not set up here")

    fun posture(r: Got<MeshPosture.Reading>): List<Item> {
        val v = r.value ?: return listOf(MeshPosture.LOCKDOWN to "Lockdown (block connections without VPN)", MeshPosture.VPN_SLOT to "VPN slot owner", MeshPosture.BATTERY to "Exempt from battery optimisation")
            .map { (id, label) -> Item(id, "", "POSTURE", label, State.PROBE_ERROR, detail = "the posture could not be read: ${r.error}") } +
            Item(MeshPosture.PRIVATE_DNS, "", "L4", "Device DNS: Android Private DNS mode", State.PROBE_ERROR, detail = "the posture could not be read: ${r.error}")
        return listOf(MeshPosture.lockdown(v).item("", "POSTURE"), MeshPosture.vpnSlot(v).item("", "POSTURE"), MeshPosture.batteryExempt(v).item("", "POSTURE"), MeshPosture.privateDns(v).item("", "L4"))
    }

    /** The header lines a run adds once it has read the posture, after the seven of [ProbeV2.headerFacts]. */
    fun headerExtras(r: MeshPosture.Reading): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        out["Private DNS"] = MeshPosture.privateDns(r).value?.toString() ?: "unreadable"
        out["Lockdown"] = when (MeshPosture.lockdown(r).value) { true -> "on"; false -> "off"; else -> "unknown" }
        return out
    }

    // ── declared, not tested ──

    /** The rows that stay unmeasured, each with the reason. [tier] is the carrying tier ("" = none known). */
    fun untested(tier: String): List<Declared> {
        val deep = "needs the tunnel re-established on that tier (a deep probe): not read-only, not built"
        val out = mutableListOf(
            Declared("l4.dns.leak", "", "L4", "No mesh query leaves on the underlay",
                "seeing the underlay needs a packet capture this app does not have; the only probe available would send a mesh name to the underlay's resolver, a third party, so it is not sent"),
            Declared("$SPLIT.public_nxdomain", "", "L4", "A public resolver answers NXDOMAIN for a mesh name",
                "asking a public resolver for a mesh name would send that name to a third party; not sent"),
            Declared("l6.auth.gate", "", "L6", "Auth gate: an unauthenticated request returns no content",
                "no declaration names the protected service and the response an unauthenticated request must get"),
            Declared("l5.expected_status", "", "L5", "Each service answers its expected HTTP status",
                "no expected status is declared per service; the by-name rows show the status that came back"),
        )
        for (t in listOf("T1", "T2", "T3")) {
            out += Declared("${t.lowercase()}.l5.e2e", t, "L5", "End to end through tier ${t.removePrefix("T")}",
                if (t == tier) "not built as one row: the L5 rows of this run are measured through this tier" else deep)
            if (t != tier) out += Declared(mtuId(t), t, "L1", "Path MTU through tier ${t.removePrefix("T")}", deep)
        }
        out += Declared("posture.failover.t1_to_t2", "", "POSTURE", "Failover tier 1 to tier 2, timed", deep)
        out += Declared("posture.fail_closed", "", "POSTURE", "Mesh ports closed on the hub's public address", "the ports to test on the hub's public address are not declared")
        out += Declared("posture.v6_parity", "", "POSTURE", "Same posture over IPv6 and the NAT64 prefix", "needs the fail-closed row and a declared NAT64 audit; neither exists")
        out += Declared("t3.posture.no_cidr_advert", "T3", "POSTURE", "No mesh CIDR advertised to Cloudflare", "tier 3 is not declared yet (#2009)")
        return out
    }

    // ── the run ──

    /** What a run is given. Every host and address in it comes from the declaration or from the stored tunnel config. */
    data class Plan(
        val up: Boolean,
        val tier: String,
        val meshes: List<C3MeshProbe.Target>,
        /** The AllowedIPs of every configured peer. */
        val allowedIps: List<String>,
        /** The tunnel's own addresses. */
        val addresses: List<String>,
        /** The legacy private-name probes: their by-address twins are measured here. */
        val privateSpecs: List<MeshProber.Spec>,
        val publicName: String,
        val meshZones: List<String>,
        val mtuSizes: List<Int>,
        val mtuDeclared: String,
        val timeoutMs: Int,
        val activeSet: State?,
        val profile: ActiveProfile.Result,
        val cloudflareOne: Boolean,
    )

    private fun routed(p: Plan, cidr: String): Boolean = cidr.isNotBlank() && p.allowedIps.any { a -> C3MeshProbe.cidrs(a).any { C3MeshProbe.covers(it, cidr) } }

    private fun daemons() = java.util.concurrent.ThreadFactory { r -> Thread(r, "mesh-probe-v2").apply { isDaemon = true } }

    /**
     * Measure every row. Three rounds, each run in parallel under its own limit so a dead resolver costs one timeout, not one
     * per row: (1) the posture, the resolvers, Android's resolution, the hubs; (2) what needs a resolver that answered; (3) the
     * handshake with a host that was reached. Blocking: call it from a probe worker. [cancelled] is asked between rounds.
     */
    fun measure(p: Plan, io: C3MeshProbe.Io, readers: Readers, work: ExecutorService = Executors.newCachedThreadPool(daemons()),
                nowMs: () -> Long = System::currentTimeMillis, cancelled: () -> Boolean = { false }): List<Item> {
        val limit = 2L * p.timeoutMs + 500
        fun <T : Any> start(body: () -> T): Future<Got<T>> = work.submit(Callable { got(body) })
        fun <T : Any> Future<Got<T>>.await(ms: Long = limit): Got<T> = try { get(ms, TimeUnit.MILLISECONDS) } catch (e: TimeoutException) {
            cancel(true); Got(null, "no answer within $ms ms")
        } catch (e: java.util.concurrent.ExecutionException) { Got(null, e.cause?.javaClass?.simpleName ?: "failed") }
        try {
            val out = mutableListOf<Item>()
            val postureF = start { readers.posture() }
            out += activeProfile(p.profile)
            out += t3Credentials(p.cloudflareOne)
            val https = p.privateSpecs.firstOrNull { it.url.startsWith("https://") && it.port == 443 }
            if (!p.up) {
                out += posture(postureF.await())
                out += split(false, p.meshes, emptyList(), p.publicName, null, p.activeSet)
                out += hubForward(false, p.tier, p.publicName, p.meshes, emptyList())
                out += v6Resolver(false, p.tier, false, emptyList())
                out += mtu(false, p.tier, p.mtuDeclared, null, emptyList())
                for (sp in p.privateSpecs) out += Item(byIpId(sp.id), p.tier, "L5", "${sp.label} by address", State.NA, detail = "the tunnel is down")
                out += if (https == null) tls(p.tier, "", "", "", null, nowMs())
                else Item(ProbeV2.TLS, p.tier, "L6", "Mesh certificate: trust, wildcard, days to expiry", State.NA, detail = "the tunnel is down")
                return out
            }
            val carried = p.meshes.filter { routed(p, it.cidr) }
            val carried6 = p.meshes.filter { it.hub6.isNotBlank() && routed(p, it.cidr6) }
            val hasV6 = p.addresses.any { ':' in it }
            // round 1
            val resolverF = carried.map { m -> m to start { io.query(m.resolver, m.name, p.timeoutMs) } }
            val names = carried.map { it.name }.filter { it.isNotBlank() }.distinct()
            val nameF = names.map { n -> n to start { io.systemResolve(n).also { check(it.isNotEmpty()) { "no address" } } } }
            val publicF = if (p.publicName.isBlank()) null else start { io.systemResolve(p.publicName).also { check(it.isNotEmpty()) { "no address" } } }
            val v6F = if (hasV6) carried6.map { m -> m to start { io.query(m.hub6, m.name, p.timeoutMs) } } else emptyList()
            val hubF = carried.map { m -> m to start { val t0 = nowMs(); io.tcpFrom(m.hub, 53, p.timeoutMs, C3MeshProbe.VIA_TUNNEL); nowMs() - t0 } }
            val resolvers = resolverF.map { (m, f) -> m to resolver(p.tier, m, f.await()) }
            out += posture(postureF.await())
            out += resolvers.map { it.second }
            out += split(true, p.meshes, nameF.map { (n, f) -> n to f.await() }, p.publicName, publicF?.await(), p.activeSet)
            out += v6Resolver(true, p.tier, hasV6, v6F.map { (m, f) -> m to f.await() })
            out += hubF.map { (m, f) -> hubByIp(p.tier, m, f.await()) }
            if (cancelled()) return emptyList()
            // round 2: only a resolver that answered is asked again
            val answering = resolvers.filter { it.second.state == State.PASS }.map { it.first }
            val forwardF = resolvers.map { (m, item) -> Triple(m, if (item.state == State.PASS && p.publicName.isNotBlank()) start { io.query(m.resolver, p.publicName, p.timeoutMs) } else null, item.state) }
            val blockedOn = if (answering.isEmpty()) resolverId(carried.firstOrNull()?.id ?: "none") else ""
            val byIpF = p.privateSpecs.map { s ->
                s to if (answering.isEmpty()) null else start {
                    val addr = got { answering.firstNotNullOfOrNull { m -> runCatching { io.query(m.resolver, s.host, p.timeoutMs) }.getOrNull()?.takeIf { C3MeshProbe.isV4(it) } } ?: io.query(answering.first().resolver, s.host, p.timeoutMs) }
                    val a = addr.value
                    val tcp = if (a != null && C3MeshProbe.isV4(a)) got { val t0 = nowMs(); io.tcpFrom(a, s.port, p.timeoutMs, C3MeshProbe.VIA_TUNNEL); nowMs() - t0 } else null
                    addr to tcp
                }
            }
            val pool = Executors.newFixedThreadPool(8, daemons())
            val sizedF = try {
                carried.map { m ->
                    m to if (m in answering) start {
                        MeshReportRoute.sizePath(io, m.id, m.resolver, m.name, p.mtuSizes, p.timeoutMs) { tasks ->
                            tasks.map { t -> pool.submit(Callable { t() }) }.map { f -> runCatching { f.get() }.getOrDefault(false) }
                        }
                    } else null
                }
            } catch (t: Throwable) { pool.shutdownNow(); throw t }
            out += hubForward(true, p.tier, p.publicName, p.meshes, forwardF.map { (m, f, st) -> Triple(m, f?.await(), st) })
            val byIpRows = byIpF.map { (s, f) ->
                val r = f?.await((3L * answering.size + 2) * p.timeoutMs + 500)
                val pair = r?.value
                val addr: Got<String>? = pair?.first ?: r?.let { Got<String>(null, it.error) }
                val row = byIp(p.tier, s, blockedOn, addr, pair?.second)
                Triple(s, row, if (row.state == State.PASS) addr?.value.orEmpty() else "")
            }
            out += byIpRows.map { it.second }
            val sized = try {
                sizedF.map { (m, f) -> f?.await(3L * p.timeoutMs + 500)?.value ?: MeshReportRoute.MtuIn(m.id, false, "its resolver row did not pass", emptyMap()) }
            } finally { pool.shutdownNow() }
            out += mtu(true, p.tier, p.mtuDeclared, runCatching { readers.vpnMtu() }.getOrNull(), sized)
            if (cancelled()) return emptyList()
            // round 3: the handshake with the first declared HTTPS host, at the address the hub resolver gave
            val zone = https?.let { h -> p.meshZones.filter { h.host.endsWith(".$it") }.maxByOrNull { it.length } }.orEmpty()
            val ip = byIpRows.firstOrNull { it.first == https }?.third
            out += when {
                https == null -> tls(p.tier, "", zone, "", null, nowMs())
                ip.isNullOrBlank() -> tls(p.tier, https.host, zone, byIpId(https.id), null, nowMs())
                else -> tls(p.tier, https.host, zone, "", start { readers.tls(https.host, ip, https.port, p.timeoutMs) }.await(), nowMs())
            }
            return out
        } finally { work.shutdownNow() }
    }
}
