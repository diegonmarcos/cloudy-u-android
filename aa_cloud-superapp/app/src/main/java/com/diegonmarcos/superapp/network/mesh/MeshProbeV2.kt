package com.diegonmarcos.superapp.network.mesh

import com.diegonmarcos.superapp.fleetxray.mesh.C3MeshProbe

/**
 * #2014 The probes report, v2: the same probes ([MeshProber], the per-mesh table of [C3MeshProbe], the fallback rungs), read in
 * the tier x layer model. Add-only: every legacy row maps to exactly one [Item] ([Item.legacy] names it), none is dropped, and the
 * A-F view stays as it was beside this one.
 *
 * Tiers: T0 underlay, T1 direct WireGuard UDP, T2 wstunnel WSS-443, T3 Cloudflare One; "" = tier independent (device DNS).
 * Layers: L0 underlay, L1 transport, L2 session, L3 routing, L4 DNS, L5 service, L6 trust, POSTURE.
 * Six states; ONLY [State.FAIL] is red: a row that could not run because its prerequisite failed is BLOCKED(dep), a row that
 * does not apply on this network is N/A, a prober that itself failed (EPERM) is PROBE-ERROR, a weak posture is WARN.
 * Pure: everything here is a function of the rows it is handed.
 */
object ProbeV2 {
    enum class State { PASS, FAIL, WARN, NA, BLOCKED, PROBE_ERROR }

    val TIERS = listOf("T0", "T1", "T2", "T3")
    val LAYERS = listOf("L0", "L1", "L2", "L3", "L4", "L5", "L6", "POSTURE")
    const val ACTIVE_SET = "l4.dns.active_set"
    const val RELAY_KEY = "t2.l1.relay_key"
    const val ALWAYS_ON = "posture.always_on"
    const val CAUSE_DEVICE_DNS = "DEVICE_DNS"
    const val CAUSE_NO_RELAY_KEY = "NO_RELAY_KEY"
    /** #2014 follow-up: the mesh certificate is not trusted (the L6 row). */
    const val CAUSE_CERT_TRUST = "CERT_TRUST"
    const val TLS = "l6.tls.mesh_wildcard"

    /** One row of the report. [dep] is the id of the failed prerequisite of a BLOCKED row. [legacy] is "group/id" of the A-F row it came from ("" = new in v2). */
    data class Item(
        val id: String, val tier: String, val layer: String, val label: String, val state: State,
        val dep: String = "", val detail: String = "", val legacy: String = "",
    ) {
        val word: String get() = ProbeV2.word(state, dep)
        val red: Boolean get() = state == State.FAIL
    }

    fun word(s: State, dep: String = ""): String = when (s) {
        State.NA -> "N/A"; State.BLOCKED -> if (dep.isBlank()) "BLOCKED" else "BLOCKED($dep)"; State.PROBE_ERROR -> "PROBE-ERROR"; else -> s.name
    }

    /** What the classification needs to know beyond the row itself. Null = not known. */
    data class Facts(
        /** The tier carrying the tunnel now (T1 direct, T2 relay, T3 Cloudflare); "" = none or unknown. */
        val activeTier: String = "",
        val activeSet: State? = null,
        val relayKeyOk: Boolean? = null,
        /** Whether the underlay has IPv6 at all. */
        val underlayV6: Boolean? = null,
    )

    /** The tier a transport path word names (the engine's: direct | pinned | doh | relay | cloudflare | none). */
    fun tierOfPath(path: String): String = when (path.lowercase()) {
        "direct", "udp", "pinned", "doh" -> "T1"
        "relay" -> "T2"
        "cloudflare", "warp", "cf" -> "T3"
        else -> ""
    }

    private val PROBER_FAILED = Regex("EPERM|EACCES|Operation not permitted|Permission denied", RegexOption.IGNORE_CASE)
    private val NO_V6 = Regex("ENETUNREACH|Network is unreachable|No route to host|EHOSTUNREACH|has no IPv6|no IPv6 address", RegexOption.IGNORE_CASE)

    /** True when the detail says the prober was refused, not that the target is down. */
    fun proberFailed(detail: String): Boolean = PROBER_FAILED.containsMatchIn(detail)

    /**
     * True when a name probe stopped at its first step, Android's resolution ("dns host: error", nothing after it). A probe that
     * resolved and failed later reads "dns 10.0.0.5 (3 ms) · tcp ...": that one is its own failure, not the resolver's.
     */
    fun dnsStepFailed(detail: String): Boolean = detail.startsWith("dns ") && " · " !in detail

    internal fun slug(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')

    /** One finished legacy row -> its v2 item. A row still queued is not classified (null). */
    fun classify(r: MeshProber.Row, f: Facts): Item? {
        if (!r.done) return null
        val s = r.spec
        val legacy = "${s.group}/${s.id}"
        val tunnelTier = f.activeTier
        fun item(id: String, tier: String, layer: String, state: State, dep: String = "") = Item(id, tier, layer, s.label, state, dep, r.detail, legacy)
        // the prober itself failed: never the target's fault
        if (r.ok == false && proberFailed(r.detail)) {
            val (id, tier, layer) = place(s, tunnelTier)
            return item(id, tier, layer, State.PROBE_ERROR)
        }
        val (id, tier, layer) = place(s, tunnelTier)
        val state: Pair<State, String> = when (s.group) {
            "private" -> when (r.ok) {
                true -> State.PASS to ""
                // the name never resolved through Android: with the device's resolver set wrong this row could not run
                false -> if (dnsStepFailed(r.detail) && f.activeSet == State.FAIL) State.BLOCKED to ACTIVE_SET else State.FAIL to ""
                null -> State.NA to ""
            }
            "fallbacks" -> when {
                s.id == "relay_key" -> (if (r.ok == true) State.PASS else if (r.ok == false) State.FAIL else State.NA) to ""
                s.id.startsWith("relay") && f.relayKeyOk == false -> State.BLOCKED to RELAY_KEY
                r.ok == null -> State.NA to ""
                else -> (if (r.ok) State.PASS else State.FAIL) to ""
            }
            "ipv6" -> when {
                r.ok == true -> State.PASS to ""
                r.ok == null -> State.NA to ""
                f.underlayV6 == false && s.via != C3MeshProbe.VIA_TUNNEL -> State.NA to ""
                NO_V6.containsMatchIn(r.detail) && s.via != C3MeshProbe.VIA_TUNNEL -> State.NA to ""
                else -> State.FAIL to ""
            }
            else -> (when (r.ok) { true -> State.PASS; false -> State.FAIL; null -> State.NA }) to ""
        }
        return item(id, tier, layer, state.first, state.second)
    }

    /** Where a legacy row sits: its dotted id, tier and layer. */
    internal fun place(s: MeshProber.Spec, tunnelTier: String): Triple<String, String, String> = when (s.group) {
        "private" -> Triple("l5.${slug(s.id)}.by_name", tunnelTier, "L5")
        "public" -> Triple("t0.l5.${slug(s.id)}", "T0", "L5")
        "peers" -> Triple("l2.peer.${slug(s.id)}", tunnelTier, "L2")
        "fallbacks" -> when {
            s.id == "relay_key" -> Triple(RELAY_KEY, "T2", "L1")
            s.id.startsWith("relay") -> Triple("t2.l1.${slug(s.id)}", "T2", "L1")
            s.id.startsWith("udp") -> Triple("t1.l1.${slug(s.id)}", "T1", "L1")
            s.id == "cloudflare" -> Triple("t3.l1.cf_edge", "T3", "L1")
            // dns / pinned / doh: how the endpoint's address is found before any tunnel exists
            else -> Triple("t0.bootstrap.${slug(s.id)}", "T0", "L0")
        }
        "ipv4", "ipv6" -> {
            val fam = if (s.group == "ipv6") "v6" else "v4"
            if (s.via == C3MeshProbe.VIA_TUNNEL) Triple("l3.${slug(s.id)}.$fam", tunnelTier, "L3") else Triple("t0.l0.${slug(s.id)}.$fam", "T0", "L0")
        }
        else -> Triple("x.${slug(s.group)}.${slug(s.id)}", "", "L5")
    }

    /**
     * THE new L4 row: the resolvers Android actually holds for the VPN network. PASS only when a fleet resolver is in the set
     * and no other resolver is; a public resolver beside the fleet's is the red row (Android asks it, and its NXDOMAIN for a
     * mesh name is final). [vpnResolvers] null = Android gave no link properties for a VPN network.
     */
    fun activeSet(tunnelUp: Boolean, vpnResolvers: List<String>?, fleet: List<String>): Item {
        fun item(st: State, detail: String) = Item(ACTIVE_SET, "", "L4", "Device DNS: resolvers Android holds for the VPN", st, detail = detail)
        if (!tunnelUp) return item(State.NA, "the tunnel is down: there is no VPN network to read")
        if (vpnResolvers == null) return item(State.PROBE_ERROR, "Android returned no link properties for the VPN network")
        if (fleet.isEmpty()) return item(State.NA, "the profile declares no fleet resolver; Android holds ${vpnResolvers.joinToString(", ").ifBlank { "none" }}")
        val held = vpnResolvers.filter { it in fleet }
        val other = vpnResolvers.filter { it !in fleet }
        return when {
            held.isEmpty() -> item(State.FAIL, "no fleet resolver in the VPN's set: Android holds ${vpnResolvers.joinToString(", ").ifBlank { "none" }}, the fleet's are ${fleet.joinToString(", ")}")
            other.isNotEmpty() -> item(State.FAIL, "a non-fleet resolver is in the VPN's set: ${other.joinToString(", ")} beside ${held.joinToString(", ")}; its NXDOMAIN for a mesh name is final")
            else -> item(State.PASS, "fleet resolvers only: ${held.joinToString(", ")}")
        }
    }

    /** Posture: Always-on VPN. Off works, weakly (the tunnel does not come back by itself): WARN, never red. Null = Android would not say. */
    fun alwaysOn(on: Boolean?): Item = Item(ALWAYS_ON, "", "POSTURE", "Always-on VPN", when (on) { true -> State.PASS; false -> State.WARN; null -> State.NA },
        detail = when (on) { true -> "on"; false -> "off: the mesh works, but Android will not bring it back by itself"; null -> "Android did not report it" })

    /** Every item of a run: the classified legacy rows (in their order), then the v2 rows. */
    fun items(rows: List<MeshProber.Row>, activeSet: Item?, alwaysOn: Item?, activeTier: String, underlayV6: Boolean? = null, extra: List<Item> = emptyList()): List<Item> {
        val relayKey = rows.firstOrNull { it.done && it.spec.group == "fallbacks" && it.spec.id == "relay_key" }?.ok
        val f = Facts(activeTier, activeSet?.state, relayKey, underlayV6)
        // #2014 follow-up: [extra] are the rows measured beyond the A-F probes; they join the end, so every earlier row keeps its place
        return rows.mapNotNull { classify(it, f) } + listOfNotNull(activeSet, alwaysOn) + extra
    }

    // ── verdict ──

    enum class Verdict(val text: String, val up: Boolean) {
        DOWN_TRANSPORT("DOWN (transport)", false),
        DOWN_ROUTING("DOWN (routing)", false),
        DEGRADED_HUB_DNS("DEGRADED (hub DNS)", false),
        UP_DEGRADED_DEVICE_DNS("UP — DEGRADED (device DNS)", true),
        DEGRADED_SERVICE_DOWN("DEGRADED (service down)", true),
        UP_REDUCED_RESILIENCE("UP — REDUCED RESILIENCE (no fallback T2)", true),
        UP("UP", true),
        NOT_PROBED("not probed", false),
        /** #2014 follow-up, added last so no earlier entry moves: the service answers but its certificate is not trusted (L6). */
        DEGRADED_CERT_TRUST("DEGRADED (certificate trust)", true),
    }

    /**
     * One mesh, bottom-up, stopping at the first failing layer. [session] the peer's handshake (and a path), [routing] the
     * allowed-IPs cover, [resolver] the hub resolver asked DIRECTLY, [system] the same name through Android, [serviceByIp] the hub
     * reached by address, [fallback] the T2 rung usable. "Plumbing healthy, Android's DNS wrong" is resolver true + system false.
     * [trust] (#2014 follow-up) is the L6 row: false = the mesh certificate is not trusted; null = not measured, and then the
     * verdict is exactly what it was before L6 existed.
     */
    fun verdict(session: Boolean?, routing: Boolean?, resolver: Boolean?, system: Boolean?, serviceByIp: Boolean?, fallback: Boolean?, trust: Boolean? = null): Verdict = when {
        session == false -> Verdict.DOWN_TRANSPORT
        routing == false -> Verdict.DOWN_ROUTING
        session == null || routing == null -> Verdict.NOT_PROBED
        resolver == false -> Verdict.DEGRADED_HUB_DNS
        system == false -> Verdict.UP_DEGRADED_DEVICE_DNS
        serviceByIp == false -> Verdict.DEGRADED_SERVICE_DOWN
        trust == false -> Verdict.DEGRADED_CERT_TRUST
        resolver == null || system == null -> Verdict.NOT_PROBED
        fallback == false -> Verdict.UP_REDUCED_RESILIENCE
        else -> Verdict.UP
    }

    /** The verdict of one row of the per-mesh table. */
    fun verdict(row: C3MeshProbe.Row, fallback: Boolean?, trust: Boolean? = null): Verdict {
        val inside = row.cell("inside").ok
        val path = row.cell("path").ok
        return verdict(if (inside == false || path == false) false else inside, row.cell("route").ok, row.cell("resolver").ok, row.cell("system").ok, row.cell("hub").ok, fallback, trust)
    }

    /** #2014 follow-up: whether the mesh certificate is trusted, from the L6 row: null until it was measured (a blocked or absent row decides nothing). */
    fun trustOk(items: List<Item>): Boolean? = when (items.firstOrNull { it.id == TLS }?.state) {
        State.PASS, State.WARN -> true
        State.FAIL -> false
        else -> null
    }

    /** Whether the T2 fallback is usable, from the items: null until its rows ran. */
    fun fallbackOk(items: List<Item>): Boolean? {
        val t2 = items.filter { it.tier == "T2" && it.layer == "L1" }
        if (t2.isEmpty()) return null
        return t2.any { it.state == State.PASS } && t2.none { it.id == RELAY_KEY && it.state == State.FAIL }
    }

    // ── root causes ──

    data class Cause(val id: String, val rows: Int, val of: List<String>)

    /** The cause a failing or blocked row belongs to: its prerequisite's when blocked, a named one for the two known roots, else itself. */
    fun causeOf(i: Item): String? = when {
        i.state == State.BLOCKED -> causeId(i.dep)
        i.state == State.FAIL -> causeId(i.id)
        else -> null
    }

    private fun causeId(rowId: String): String = when (rowId) { ACTIVE_SET -> CAUSE_DEVICE_DNS; RELAY_KEY -> CAUSE_NO_RELAY_KEY; TLS -> CAUSE_CERT_TRUST; else -> rowId }

    /** The de-duplicated root causes, most rows first: "2 causes: DEVICE_DNS 16 rows, NO_RELAY_KEY 4 rows". */
    fun causes(items: List<Item>): List<Cause> = items.mapNotNull { i -> causeOf(i)?.let { it to i.id } }.groupBy({ it.first }, { it.second })
        .map { (c, ids) -> Cause(c, ids.size, ids) }.sortedWith(compareByDescending<Cause> { it.rows }.thenBy { it.id })

    fun causesLine(c: List<Cause>): String = if (c.isEmpty()) "no failing row" else
        "${c.size} cause${if (c.size == 1) "" else "s"}: " + c.joinToString(", ") { "${it.id} ${it.rows} row${if (it.rows == 1) "" else "s"}" }

    fun count(items: List<Item>, s: State): Int = items.count { it.state == s }

    /** "2 FAIL · 1 WARN · 3 N/A · 15 BLOCKED · 1 PROBE-ERROR · 9 PASS". */
    fun tally(items: List<Item>): String = listOf(State.FAIL, State.WARN, State.NA, State.BLOCKED, State.PROBE_ERROR, State.PASS)
        .joinToString(" · ") { "${count(items, it)} ${word(it)}" }

    // ── diff against the last all-green run ──

    /** The header facts of a run, as stored with the last all-green one and compared against it. Insertion order is display order. */
    fun headerFacts(profile: String, activeTier: String, dnsPreset: String, dnsInEffect: String, vpnResolvers: List<String>?, alwaysOn: Boolean?, mtu: String): Map<String, String> = linkedMapOf(
        "Profile" to profile.ifBlank { "-" },
        "Active tier" to activeTier.ifBlank { "none" },
        "DNS configured" to dnsPreset.ifBlank { "-" },
        "DNS in effect" to dnsInEffect.ifBlank { "-" },
        "VPN resolvers" to (vpnResolvers?.joinToString(", ")?.ifBlank { "none" } ?: "unreadable"),
        "Always-on" to when (alwaysOn) { true -> "on"; false -> "off"; null -> "unknown" },
        "Tunnel MTU" to mtu.ifBlank { "default" },
    )

    /** True when a run may become the baseline: it finished, and no row is red. */
    fun allGreen(items: List<Item>): Boolean = items.isNotEmpty() && items.none { it.state == State.FAIL }

    /** One line per fact that moved since the last all-green run: "DNS in effect: fleet-only -> Public open". */
    fun diff(last: Map<String, String>, now: Map<String, String>): List<String> =
        now.filter { (k, v) -> last.containsKey(k) && last[k] != v }.map { (k, v) -> "$k: ${last[k]} → $v" }

    fun encode(facts: Map<String, String>, atMs: Long): String = org.json.JSONObject().apply {
        put("at", atMs); put("facts", org.json.JSONObject().apply { for ((k, v) in facts) put(k, v) })
    }.toString()

    /** (when, facts) of a stored baseline; null when there is none or it is unreadable. */
    fun decode(json: String): Pair<Long, Map<String, String>>? {
        if (json.isBlank()) return null
        return runCatching {
            val o = org.json.JSONObject(json); val f = o.getJSONObject("facts")
            o.getLong("at") to f.keys().asSequence().associateWith { f.getString(it) }
        }.getOrNull()
    }

    // ── matrix ──

    private val SEVERITY = listOf(State.FAIL, State.PROBE_ERROR, State.BLOCKED, State.WARN, State.PASS, State.NA)

    /** The state a cell shows for several rows: the most severe. Null = no row. */
    fun worst(states: List<State>): State? = SEVERITY.firstOrNull { it in states }

    data class MatrixRow(val layer: String, val cells: Map<String, State?>)

    /** Layers as rows, tiers as columns; a tier-independent row (tier "") is not in it: device DNS is [deviceDns], posture [posture]. */
    fun matrix(items: List<Item>): List<MatrixRow> = LAYERS.filter { it != "POSTURE" }.map { l ->
        MatrixRow(l, TIERS.associateWith { t -> worst(items.filter { it.layer == l && it.tier == t }.map { it.state }) })
    }

    /** The tier-independent device DNS row of the matrix. */
    fun deviceDns(items: List<Item>): State? = worst(items.filter { it.tier.isBlank() && it.layer == "L4" }.map { it.state })

    fun posture(items: List<Item>): State? = worst(items.filter { it.layer == "POSTURE" }.map { it.state })

    // ── text (Copy all / the dump) ──

    fun text(items: List<Item>, header: Map<String, String>, verdicts: List<Pair<String, Verdict>>, diff: List<String>, baselineAt: String,
             untested: List<ProbeV2x.Declared> = emptyList()): String = buildString {
        if (items.isEmpty()) { append("(not run)"); return@buildString }
        for ((k, v) in header) appendLine("${k.padEnd(15)} $v")
        for ((mesh, v) in verdicts) appendLine("${("verdict $mesh").padEnd(15)} ${v.text}")
        appendLine("${"rows".padEnd(15)} ${tally(items)}")
        appendLine("${"root causes".padEnd(15)} ${causesLine(causes(items))}")
        appendLine("${"since last OK".padEnd(15)} " + when { baselineAt.isBlank() -> "no all-green run recorded yet"; diff.isEmpty() -> "nothing moved since $baselineAt"; else -> diff.joinToString("; ") + " (last all-green $baselineAt)" })
        appendLine("matrix          " + TIERS.joinToString(" ") { it.padEnd(11) })
        for (r in matrix(items)) appendLine("  ${r.layer.padEnd(13)} " + TIERS.joinToString(" ") { t -> (r.cells[t]?.let { word(it) } ?: "-").padEnd(11) })
        appendLine("  ${"device DNS".padEnd(13)} ${deviceDns(items)?.let { word(it) } ?: "-"}")
        appendLine("  ${"posture".padEnd(13)} ${posture(items)?.let { word(it) } ?: "-"}")
        for (i in items) appendLine("  ${i.word.padEnd(26)} ${i.id.padEnd(34)} ${i.tier.ifBlank { "--" }} ${i.layer.padEnd(7)} ${i.detail}" + if (i.legacy.isNotBlank()) "  [${i.legacy}]" else "")
        // #2014 follow-up: the rows that are declared and were NOT measured, each with the reason; they count in no tally and no verdict
        if (untested.isNotEmpty()) appendLine("declared, not tested (${untested.size})")
        for (u in untested) appendLine("  ${ProbeV2x.UNTESTED.padEnd(26)} ${u.id.padEnd(34)} ${u.tier.ifBlank { "--" }} ${u.layer.padEnd(7)} ${u.reason}")
    }.trimEnd()
}
