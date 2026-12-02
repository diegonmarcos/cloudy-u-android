package com.diegonmarcos.superapp.network.mesh

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import com.diegonmarcos.superapp.fleetxray.mesh.C3MeshProbe
import com.diegonmarcos.superapp.net.AidlBackend
import com.diegonmarcos.superapp.network.AlwaysOnVpn
import com.diegonmarcos.superapp.network.FleetDns
import com.diegonmarcos.superapp.network.MeshTransport
import com.diegonmarcos.superapp.network.TunnelBinder
import com.diegonmarcos.superapp.network.WgState
import com.diegonmarcos.superapp.network.WireGuardProfiles
import com.diegonmarcos.superapp.network.mesh.MeshPosture.Fact
import com.diegonmarcos.superapp.network.mesh.ProbeV2.State
import com.wireguard.android.backend.Tunnel
import com.wireguard.crypto.Key
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * #2014 THE MESH REPORT of the tunnel holder, as a READ-ONLY fleet IPC route: `net/mesh/report`, registered beside
 * `net/dns/overview` ([com.diegonmarcos.superapp.network.DnsOverview.register]) and served the same way (libs:devtools
 * AppDebugServer: the signature-guarded `<pkg>.fleet` provider for a fleet member, the fleet token on loopback). It changes
 * nothing: no write or management op lives here.
 *
 * Every field is `{state, known, value, source, detail, row}` with `state` one of the six row states. A value Android or the
 * engine did not give is `known:false`, `value:null`, state PROBE-ERROR; it is never defaulted to a passing value.
 *
 * NO SECRET can be in the payload: the relay key enters as a [MeshPosture.Secret] (present / absent / fingerprint only), no
 * private key and no pre-shared key is read into [Inputs] at all, public keys leave in the fleet's short form, every free text
 * that came from outside is scrubbed, and [payload] refuses to emit a text that still carries the secret (MeshReportRouteTest).
 */
object MeshReportRoute {
    const val OP = "mesh/report"
    const val ROUTE = "net/mesh/report"
    const val SCHEMA = "mesh.report.v1"

    const val ACTIVE_PROFILE = "posture.active_profile"
    const val MESHES = "posture.meshes_carried"
    const val TIER = "posture.carrying_tier"
    const val DEVICE_KEY = "keys.wg_device"
    const val HANDSHAKE = "l2.handshake"
    const val MTU = "l1.mtu"

    /** The keys of `fields`, in order. */
    val FIELDS = listOf("always_on", "lockdown", "vpn_slot", "battery_exempt", "active_profile", "meshes", "carrying_tier",
        "relay_key", "device_public_key", "handshake", "mtu")

    /** One configured peer: its name, its public key in the short form, what it routes, its last handshake (null = none or not read). */
    data class PeerIn(val name: String, val keyFp: String, val allowedIps: String, val handshakeEpochMs: Long?)

    /** The padded queries one mesh's resolver answered: [baseline] false = it did not answer an unpadded one either. */
    data class MtuIn(val meshId: String, val baseline: Boolean, val baselineDetail: String, val answered: Map<Int, Boolean>)

    /** Everything the payload is built from. It has no field for a private key, a pre-shared key or a token. */
    data class Inputs(
        val atMs: Long,
        val posture: MeshPosture.Reading,
        /** Null = the engine did not answer, so the running tunnel is not known. */
        val profile: ActiveProfile.Result?,
        val meshes: List<C3MeshProbe.Target>,
        val peers: List<PeerIn>,
        val transportMode: String,
        val path: String,
        val pathDetail: String,
        /** The engine's relay legs that are up; null = not asked (the path is not the relay) or not answered. */
        val relayLegsUp: Int?,
        val cloudflareOne: Boolean,
        val relayKey: MeshPosture.Secret,
        /** manual_override | fleet | none. */
        val relayKeyOrigin: String,
        val relayKeyNote: String,
        /** This device's WireGuard PUBLIC key ("" = no key pair). */
        val publicKey: String,
        val mtuDeclared: String,
        /** The MTU Android holds for the VPN network; null = no VPN network or not given. */
        val mtuInterface: Int?,
        /** Null = the path was not sized ([mtuNote] says why). */
        val mtuPath: List<MtuIn>?,
        val mtuNote: String,
        val freshS: Long,
        val staleS: Long,
    )

    // ── the facts (pure) ──

    private fun carries(allowedIps: String, cidr: String): Boolean = cidr.isNotBlank() && C3MeshProbe.cidrs(allowedIps).any { C3MeshProbe.covers(it, cidr) }

    fun activeProfile(i: Inputs): Fact {
        val source = "the engine's tunnel state and the name it runs under, matched to the listed profiles (ui.wireguard_profiles)"
        fun f(st: State, v: String?, detail: String, more: Map<String, Any?>) = Fact(ACTIVE_PROFILE, "Active WireGuard profile", st, v, source, detail, more)
        return when (val p = i.profile) {
            null -> Fact(ACTIVE_PROFILE, "Active WireGuard profile", State.PROBE_ERROR, null, "none", "the engine did not answer, so the running tunnel is not known")
            is ActiveProfile.Result.Down -> f(State.NA, null, "no tunnel is up" + (if (p.applied.isNotBlank()) "; last applied: ${p.applied}" else ""), mapOf("last_applied" to p.applied.ifBlank { null }))
            is ActiveProfile.Result.Match -> f(State.PASS, p.configName, "the running tunnel is the listed profile ${p.id}", mapOf("id" to p.id, "listed" to true))
            is ActiveProfile.Result.Unlisted -> f(State.WARN, p.configName, "the running tunnel maps to no listed profile", mapOf("listed" to false))
        }
    }

    fun meshes(i: Inputs): Fact {
        val up = i.posture.tunnelUp
        val rows = i.meshes.map { m ->
            val v4 = i.peers.any { carries(it.allowedIps, m.cidr) }
            val v6 = i.peers.any { carries(it.allowedIps, m.cidr6) }
            mapOf("mesh" to m.id, "label" to m.label, "cidr" to m.cidr, "cidr6" to m.cidr6, "v4" to v4, "v6" to v6, "carried" to (up == true && (v4 || v6)))
        }
        val routed = rows.filter { it["v4"] == true || it["v6"] == true }.map { it["mesh"].toString() }
        val carried = if (up == true) routed else emptyList()
        val more = mapOf("items" to rows, "configured" to routed)
        val source = "the stored tunnel config's AllowedIPs against the declared meshes (ui.mesh_page.meshes), and the engine's tunnel state"
        fun f(st: State, v: Any?, detail: String) = Fact(MESHES, "Meshes the active profile carries", st, v, source, detail, more)
        return when {
            up == null -> Fact(MESHES, "Meshes the active profile carries", State.PROBE_ERROR, null, "none", "the engine did not answer, so nothing is known to be carried", more)
            !up -> f(State.NA, carried, "no tunnel is up; the stored config routes ${routed.joinToString(", ").ifBlank { "no declared mesh" }}")
            carried.isEmpty() -> f(State.WARN, carried, "the running profile routes no declared mesh")
            else -> f(State.PASS, carried, "carries ${carried.joinToString(", ")}")
        }
    }

    fun carryingTier(i: Inputs): Fact {
        val up = i.posture.tunnelUp
        val tier = ProbeV2.tierOfPath(i.path)
        val more = mapOf("path" to i.path.ifBlank { null }, "mode" to i.transportMode.ifBlank { null }, "path_detail" to i.pathDetail.ifBlank { null }, "relay_legs_up" to i.relayLegsUp)
        fun f(st: State, v: String?, source: String, detail: String) = Fact(TIER, "Carrying tier", st, v, source, detail, more)
        return when {
            up == null -> f(State.PROBE_ERROR, null, "none", "unknown: the engine did not answer")
            !up -> f(State.NA, null, "the engine's tunnel state (DOWN)", "no tunnel is up: no tier carries it")
            i.cloudflareOne -> f(State.PASS, "T3", "the active profile is the declared Cloudflare One profile", "tier 3: the tunnel is the Cloudflare One profile")
            tier == "T2" && i.relayLegsUp == 0 -> f(State.WARN, "T2", "the path the last connect chose (MeshTransport plan) and the engine's relay status",
                "the plan says the TLS-443 relay, but the engine reports no relay leg up")
            tier.isNotBlank() -> f(State.PASS, tier, "the path the last connect chose (MeshTransport plan: ${i.path})" + (if (i.relayLegsUp != null) " and the engine's relay status" else ""),
                "tier ${tier.removePrefix("T")} carries the tunnel" + (if (i.relayLegsUp != null) " · ${i.relayLegsUp} relay leg(s) up" else ""))
            else -> f(State.PROBE_ERROR, null, "none", "unknown: the tunnel is up, but this install recorded no path for it" + (if (i.path.isNotBlank()) " (plan: ${i.path})" else ""))
        }
    }

    fun relayKey(i: Inputs): Fact {
        val present = i.relayKey.present
        val more = mapOf("fingerprint" to if (present) i.relayKey.fingerprint() else null, "origin" to i.relayKeyOrigin,
            "fingerprint_of" to "sha256(\"${MeshPosture.FP_SALT}:\" + key), first 8 hex digits")
        fun f(st: State, v: String?, source: String, detail: String) = Fact(ProbeV2.RELAY_KEY, "TLS-443 relay key", st, v, source, detail, more)
        return when {
            present -> f(State.PASS, "present", if (i.relayKeyOrigin == "manual_override") "the manual override stored by this app" else "Cloud Account (credential mesh.relay_key)",
                "present; not checked against the relay here (the fallback ladder's relay_key rung does that)")
            i.relayKeyNote.contains("is not set") -> f(State.FAIL, "absent", "Cloud Account (credential mesh.relay_key) and this app's override slot", "absent: ${i.relayKeyNote}")
            else -> f(State.PROBE_ERROR, null, "none", "no override is stored and the fleet's key could not be read: ${i.relayKeyNote}")
        }
    }

    fun deviceKey(i: Inputs): Fact {
        val source = "derived from the interface key stored by this app; the private half is never read into the report"
        return if (i.publicKey.isBlank()) Fact(DEVICE_KEY, "This device's WireGuard public key", State.FAIL, null, source, "no key pair on this device: there is no public key")
        else Fact(DEVICE_KEY, "This device's WireGuard public key", State.PASS, MeshPosture.publicKeyFp(i.publicKey), source, "fingerprint only",
            mapOf("fingerprint" to MeshPosture.publicKeyFp(i.publicKey), "sha256_16" to MeshPosture.sha256Hex(i.publicKey).take(16),
                "fingerprint_of" to "the fleet's short form of the public key (first 5 and last 4 characters); sha256_16 = first 16 hex digits of SHA-256 of its base64 text"))
    }

    fun handshake(i: Inputs): Fact {
        val up = i.posture.tunnelUp
        val rows = i.meshes.map { m ->
            val ps = i.peers.filter { carries(it.allowedIps, m.cidr) || carries(it.allowedIps, m.cidr6) }
            val newest = ps.filter { (it.handshakeEpochMs ?: 0L) > 0L }.maxByOrNull { it.handshakeEpochMs ?: 0L }
            val age: Long? = if (up == true) newest?.handshakeEpochMs?.let { ((i.atMs - it) / 1000L).coerceAtLeast(0L) } else null
            val st = when {
                up == null -> State.PROBE_ERROR
                !up -> State.NA
                ps.isEmpty() -> State.NA
                age == null -> State.FAIL
                age <= i.freshS -> State.PASS
                age <= i.staleS -> State.WARN
                else -> State.FAIL
            }
            val detail = when {
                up == null -> "the engine did not answer"
                !up -> "no tunnel is up"
                ps.isEmpty() -> "the profile routes this mesh through no peer"
                age == null -> "no handshake yet with ${ps.joinToString(", ") { it.name.ifBlank { it.keyFp } }}"
                else -> "last handshake ${age} s ago (fresh up to ${i.freshS} s, stale after ${i.staleS} s)"
            }
            st to mapOf("mesh" to m.id, "label" to m.label, "state" to ProbeV2.word(st), "age_s" to age, "peer" to newest?.name?.ifBlank { null },
                "peer_key_fp" to newest?.keyFp, "peers" to ps.map { it.name.ifBlank { it.keyFp } }, "detail" to detail)
        }
        val ages = rows.mapNotNull { it.second["age_s"] as? Long }
        val state = ProbeV2.worst(rows.map { it.first }) ?: State.NA
        return Fact(HANDSHAKE, "Last handshake per mesh", state, ages.minOrNull(), if (up == true) "the engine's WireGuard statistics (latest handshake per peer)" else "the engine's tunnel state",
            rows.joinToString(" · ") { "${it.second["mesh"]}: ${it.second["detail"]}" }.ifBlank { "no mesh is declared" }, mapOf("items" to rows.map { it.second }, "fresh_s" to i.freshS, "stale_s" to i.staleS))
    }

    /** The verdict of one mesh's padded queries against the MTU the interface holds: (state, prerequisite, detail). */
    fun mtuVerdict(p: MtuIn, limit: Int?): Triple<State, String, String> {
        if (!p.baseline) return Triple(State.BLOCKED, "l4.dns.resolver.${p.meshId}", "the hub resolver did not answer an unpadded query (${p.baselineDetail}), so the path cannot be sized")
        val largest = p.answered.filterValues { it }.keys.maxOrNull()
        val lost = p.answered.filter { (size, ok) -> !ok && (limit == null || size <= limit) }.keys.sorted()
        val within = if (limit == null) "the probed sizes" else "the interface MTU $limit"
        return when {
            p.answered.isEmpty() -> Triple(State.NA, "", "no probe size is declared (ui.mesh_page.mtu_probe_sizes)")
            largest == null -> Triple(State.FAIL, "", "no padded query was answered although the unpadded one was")
            lost.isNotEmpty() -> Triple(State.WARN, "", "largest answered $largest B; ${lost.joinToString(", ")} B not answered although within $within")
            else -> Triple(State.PASS, "", "largest answered $largest B; every size within $within was answered")
        }
    }

    fun mtu(i: Inputs): Fact {
        val up = i.posture.tunnelUp
        val declared = i.mtuDeclared.trim().toIntOrNull()
        // a VPN network that is not this tunnel (another app's) is not this tunnel's MTU: read only while the engine says UP
        val iface = if (up == true) i.mtuInterface?.takeIf { it > 0 } else null
        val limit = iface ?: declared
        val path = i.mtuPath?.map { p ->
            val (st, dep, detail) = mtuVerdict(p, limit)
            Triple(st, dep, mapOf("mesh" to p.meshId, "state" to ProbeV2.word(st, dep), "largest_answered" to p.answered.filterValues { it }.keys.maxOrNull(),
                "sizes" to p.answered.toSortedMap().mapKeys { it.key.toString() }, "detail" to detail))
        }
        val more = mapOf("declared" to declared, "declared_text" to i.mtuDeclared.ifBlank { "engine default" }, "interface" to iface,
            "path" to path?.map { it.third }, "path_note" to i.mtuNote.ifBlank { null })
        val source = "declared: the stored interface MTU; interface: Android's link properties of the VPN network; path: padded DNS queries to each hub resolver through the tunnel"
        fun f(st: State, dep: String, detail: String) = Fact(MTU, "Tunnel MTU: declared, interface, path", st, iface, source, detail, more, dep)
        val base = "declared ${i.mtuDeclared.ifBlank { "engine default" }} · interface ${iface ?: "not given"}"
        if (up == null) return f(State.PROBE_ERROR, "", "the engine did not answer · $base")
        if (!up) return f(State.NA, "", "no tunnel is up · $base")
        val own = when {
            iface == null -> State.PROBE_ERROR
            declared != null && declared != iface -> State.WARN
            else -> State.PASS
        }
        val worst = ProbeV2.worst(listOf(own) + path.orEmpty().map { it.first }) ?: own
        val dep = path.orEmpty().firstOrNull { it.first == State.BLOCKED && worst == State.BLOCKED }?.second.orEmpty()
        val detail = base + (if (own == State.WARN) " (they differ)" else "") + (if (own == State.PROBE_ERROR) " (Android gave no MTU for the VPN network)" else "") +
            (path?.joinToString("") { " · ${it.third["mesh"]}: ${it.third["detail"]}" } ?: " · path not sized: ${i.mtuNote}")
        return f(worst, dep, detail)
    }

    /** Every field, in [FIELDS] order. */
    fun facts(i: Inputs): List<Pair<String, Fact>> = listOf(
        "always_on" to MeshPosture.alwaysOn(i.posture),
        "lockdown" to MeshPosture.lockdown(i.posture),
        "vpn_slot" to MeshPosture.vpnSlot(i.posture),
        "battery_exempt" to MeshPosture.batteryExempt(i.posture),
        "active_profile" to activeProfile(i),
        "meshes" to meshes(i),
        "carrying_tier" to carryingTier(i),
        "relay_key" to relayKey(i),
        "device_public_key" to deviceKey(i),
        "handshake" to handshake(i),
        "mtu" to mtu(i),
    )

    /** [i] with every free text that came from outside this app scrubbed of the secret and of any `private key = ...` form. */
    fun scrubbed(i: Inputs): Inputs {
        fun s(t: String) = MeshReport.redact(i.relayKey.scrub(t))
        return i.copy(pathDetail = s(i.pathDetail), relayKeyNote = s(i.relayKeyNote), path = s(i.path), transportMode = s(i.transportMode))
    }

    fun build(i: Inputs): JSONObject {
        val x = scrubbed(i)
        val p = x.posture
        val fields = JSONObject()
        for ((k, f) in facts(x)) fields.put(k, f.json().put("row", f.id).put("label", f.label))
        return JSONObject().put("schema", SCHEMA).put("route", ROUTE).put("read_only", true).put("at_ms", x.atMs)
            .put("states", JSONArray(State.values().map { ProbeV2.word(it) }))
            .put("tunnel_app", JSONObject().put("package", p.appPkg))
            .put("engine", JSONObject().put("package", p.enginePkg).put("installed", p.engineInstalled).put("answered", p.engineAnswered))
            .put("tunnel_up", MeshPosture.wrap(p.tunnelUp))
            .put("fields", fields)
    }

    /** What is answered when a secret value reached the text anyway: the payload is withheld, never sent. */
    fun refusal(): String = JSONObject().put("schema", SCHEMA).put("route", ROUTE).put("read_only", true)
        .put("error", "withheld: a secret value reached the report text; nothing was sent").toString()

    /** The payload as text, or [refusal] when it carries the relay key's value. */
    fun payload(i: Inputs): String {
        val text = build(i).toString()
        return if (i.relayKey.leakedIn(text)) refusal() else text
    }

    // ── path MTU (shared with the probes report) ──

    /** Size one mesh's path with padded DNS queries to its hub resolver. [run] runs the queries (the route runs them in parallel). */
    fun sizePath(io: C3MeshProbe.Io, meshId: String, resolver: String, name: String, sizes: List<Int>, timeoutMs: Int,
                 run: (List<() -> Boolean>) -> List<Boolean> = { l -> l.map { it() } }): MtuIn {
        val base = runCatching { io.query(resolver, name, timeoutMs) }
        if (base.isFailure) return MtuIn(meshId, false, base.exceptionOrNull()?.let { it.javaClass.simpleName + (it.message?.let { m -> ": $m" } ?: "") } ?: "no answer", emptyMap())
        val sorted = sizes.sorted()
        val got = run(sorted.map { size -> { runCatching { io.query(resolver, name, timeoutMs, padTo = size - C3MeshProbe.IP_UDP_OVERHEAD) }.isSuccess } })
        return MtuIn(meshId, true, base.getOrNull().orEmpty(), sorted.zip(got).toMap())
    }

    // ── the Android edge ──

    /** `net/mesh/report`. `path_mtu=0` skips the padded queries (the field then says the path was not sized). Blocks: off the main thread. */
    fun collect(ctx: Context, query: Map<String, String> = emptyMap()): String =
        payload(read(ctx.applicationContext, pathMtu = query["path_mtu"] != "0"))

    /** The posture as this app and the engine can read it right now. */
    fun readPosture(app: Context): MeshPosture.Reading {
        val backend = WgState.backend(app)
        val prefs = WgState.prefs(app)
        val installed = runCatching { backend.isEngineInstalled() }.getOrDefault(false)
        val answered = installed && runCatching { backend.bindBlocking() }.getOrDefault(false)
        val up: Boolean? = if (answered) runCatching { backend.getState(WgState.tunnel) == Tunnel.State.UP }.getOrNull() else null
        val ao = runCatching { AlwaysOnVpn.read(app) }.getOrNull()
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val vpnNetwork: Boolean? = runCatching { vpnNetworkOf(cm) != null }.getOrNull()
        val pm = app.getSystemService(PowerManager::class.java)
        fun exempt(pkg: String): Boolean? = runCatching { pm.isIgnoringBatteryOptimizations(pkg) }.getOrNull()
        val dns = runCatching { FleetDns.readAndroid(app) }.getOrNull()
        val allowed = runCatching { prefs.peers().flatMap { MeshFormat.tokens(it.allowedIps) } }.getOrDefault(emptyList())
        return MeshPosture.Reading(
            appPkg = app.packageName,
            enginePkg = AidlBackend.ENGINE_PKG,
            engineInstalled = installed,
            engineAnswered = answered,
            tunnelUp = up,
            settingsSource = ao?.source ?: MeshPosture.SOURCE_NONE,
            settingsAlwaysOnPkg = ao?.pkg,
            settingsLockdown = ao?.lockdown,
            engineAlwaysOn = if (answered) runCatching { backend.isAlwaysOn }.getOrNull() else null,
            engineLockdown = if (answered) runCatching { backend.isLockdownEnabled }.getOrNull() else null,
            engineNeedsConsent = if (answered) runCatching { backend.consentIntent() != null }.getOrNull() else null,
            vpnNetwork = vpnNetwork,
            batteryApp = exempt(app.packageName),
            batteryEngine = if (installed) exempt(AidlBackend.ENGINE_PKG) else null,
            privateDnsMode = dns?.mode,
            privateDnsHost = dns?.privateDnsServer ?: dns?.specifier?.takeIf { dns?.mode == "hostname" && it.isNotBlank() },
            privateDnsActive = dns?.privateDnsActive,
            fullTunnel = MeshPosture.fullTunnel(allowed),
        )
    }

    @Suppress("DEPRECATION")
    private fun vpnNetworkOf(cm: ConnectivityManager): android.net.Network? =
        cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }

    /** The MTU Android holds for the VPN network; null = no VPN network, or Android gave none. */
    fun vpnMtu(app: Context): Int? = runCatching {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val n = vpnNetworkOf(cm) ?: return@runCatching null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) cm.getLinkProperties(n)?.mtu?.takeIf { it > 0 } else null
    }.getOrNull()

    /** The relay key as the report may hold it: (secret, origin, note). The value goes nowhere else. */
    fun readRelayKey(app: Context): Triple<MeshPosture.Secret, String, String> {
        val rk = runCatching { MeshTransport.relayKey(app) }.getOrNull()
            ?: return Triple(MeshPosture.Secret(""), "none", "the relay key store did not answer")
        val origin = when {
            rk.value.isBlank() -> "none"
            rk.source == MeshTransport.SOURCE_OVERRIDE -> "manual_override"
            else -> "fleet"
        }
        return Triple(MeshPosture.Secret(rk.value), origin, rk.source)
    }

    fun read(app: Context, pathMtu: Boolean): Inputs {
        val now = System.currentTimeMillis()
        val decl = MeshDecl.baked
        val prefs = WgState.prefs(app)
        val backend = WgState.backend(app)
        val posture = readPosture(app)
        val up = posture.tunnelUp
        val cfg = runCatching { prefs.peers().toList() }.getOrDefault(emptyList())
        val stats = if (up == true) runCatching { backend.getStatistics(WgState.tunnel) }.getOrNull() else null
        val peers = cfg.map { p ->
            val hs: Long? = runCatching { stats?.peer(Key.fromBase64(p.publicKey))?.latestHandshakeEpochMillis() }.getOrNull()
            PeerIn(p.name, MeshPosture.publicKeyFp(p.publicKey), p.allowedIps, hs)
        }
        val applied = runCatching { prefs.activeProfile }.getOrDefault("")
        val profile = if (up == null) null else ActiveProfile.resolve(up, if (up) WgState.tunnel.name else "", applied, WireGuardProfiles.all)
        val plan = runCatching { MeshTransport.current(app) }.getOrNull()
        val path = plan?.path?.id.orEmpty()
        val legs: Int? = if (path == MeshTransport.Path.RELAY.id && posture.engineAnswered) runCatching { backend.relayStatus().legs.count { it.up } }.getOrNull() else null
        val one = decl.cloudflare.one.profileName
        val (secret, origin, note) = readRelayKey(app)
        val carried = decl.meshes.filter { m -> cfg.any { carries(it.allowedIps, m.cidr) } }
        var mtuNote = ""
        val mtuPath: List<MtuIn>? = when {
            !pathMtu -> { mtuNote = "skipped by the caller (path_mtu=0)"; null }
            up != true -> { mtuNote = "no tunnel is up"; null }
            carried.isEmpty() -> { mtuNote = "the profile routes no declared mesh"; null }
            else -> runCatching {
                TunnelBinder.install(app)
                val pool = Executors.newFixedThreadPool(8)
                try {
                    carried.map { m ->
                        sizePath(C3MeshProbe.SystemIo, m.id, m.resolver, m.name, decl.mtuProbeSizes, decl.latencyTimeoutMs) { tasks ->
                            tasks.map { t -> pool.submit(Callable { t() }) }.map { f -> runCatching { f.get() }.getOrDefault(false) }
                        }
                    }
                } finally { pool.shutdownNow() }
            }.getOrElse { mtuNote = "the probe failed: ${it.javaClass.simpleName}"; null }
        }
        return Inputs(
            atMs = now, posture = posture, profile = profile, meshes = decl.meshes, peers = peers,
            transportMode = runCatching { prefs.transportMode }.getOrDefault(""), path = path, pathDetail = plan?.detail.orEmpty(), relayLegsUp = legs,
            cloudflareOne = one.isNotBlank() && applied == one,
            relayKey = secret, relayKeyOrigin = origin, relayKeyNote = note,
            publicKey = runCatching { prefs.derivedInterfacePublicKey() }.getOrDefault(""),
            mtuDeclared = runCatching { prefs.interfaceMtu }.getOrDefault(""), mtuInterface = vpnMtu(app), mtuPath = mtuPath, mtuNote = mtuNote,
            freshS = decl.handshakeFreshS, staleS = decl.handshakeStaleS,
        )
    }
}
