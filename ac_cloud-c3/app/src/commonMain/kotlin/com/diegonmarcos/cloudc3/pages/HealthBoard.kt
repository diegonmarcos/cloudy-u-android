package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * #2155 Obsv > Health, the pure half (no Android; HealthBoardTest runs it as it is). Health is five declared sub-pages, in this order:
 * Summary | Infra | Services | Containers | Engines (build.json ui.sections[ops] pages[ops_health]).
 *
 * ONE row type for every page ([Row]: tone, title, one-line reason, a right-aligned metric, the facts of its detail sheet) and ONE rule for
 * every status: a tone is the REAL state of the row's own source, read from the answer text in [In.reads]. A source that was not read (or
 * could not be parsed) makes its rows [Tone.UNKNOWN] with the reason; it never reads up and it never reads down.
 *
 *   Infra       GET /v2/health/snapshot (the poller: reachable, latency, memory), GET /v2/health/uptime, GET /health/tier3/<vm> (df),
 *               GET /security/wireguard (wg show)
 *   Services    GET /alerts/channels?posts=0 (the prober's state of every declared app and website, the same state the alert report posts;
 *               Obsv > Alerts reads only the channel names from this route, the state belongs here)
 *   Containers  GET /health/deployed/<vm> (docker ps), the poller snapshot (docker stats), GET /v2/health/services/uptime
 *   Engines     GET /reports/status, /reports/runs, /reports/data/<family>, and the GitHub Actions runs of the test workflows
 *   Summary     the four areas above, nothing of its own
 */
object HealthBoard {
    const val SUMMARY = "summary"
    const val INFRA = "infra"
    const val NETWORK = "network"
    const val STORES = "stores"
    const val WEBS = "webs"
    const val APPS = "apps"
    const val SEC = "sec"
    const val CONTAINERS = "containers"
    const val ENGINES = "engines"

    /** The nine sub-pages in the declared order (#2206); the declared page id is [pageId]. */
    val PAGES = listOf(SUMMARY, INFRA, NETWORK, STORES, WEBS, APPS, CONTAINERS, SEC, ENGINES)

    /** The eight areas, most fundamental first: the order a problem is ranked in on Summary (a VM explains its containers, a container its service). */
    val AREAS = listOf(INFRA, NETWORK, CONTAINERS, STORES, WEBS, APPS, SEC, ENGINES)

    /** The declared parent page (build.json ui.sections[ops] pages[ops_health]). */
    const val PARENT = "ops_health"
    fun pageId(page: String) = "${PARENT}_$page"
    fun label(page: String) = when (page) { SUMMARY -> "Summary"; INFRA -> "Infra"; NETWORK -> "Network"; STORES -> "Stores"; WEBS -> "Webs"; APPS -> "Apps"; SEC -> "Sec"; CONTAINERS -> "Containers"; ENGINES -> "Engines"; else -> page }

    /** Worst first (the sort order). [word] is what the header, the filter and the detail sheet print. */
    enum class Tone(val id: String, val word: String) { DOWN("down", "Down"), WARN("warn", "Degraded"), UNKNOWN("unknown", "Not read"), UP("up", "Up") }

    data class Fact(val key: String, val value: String)

    /**
     * One row of any Health page. [page] is the area it belongs to (a Summary row keeps its own area, so a tap opens it there); [since] is when
     * the state began (epoch ms, 0 = the source does not say); [action] is the label of the row's one action in its detail sheet ("" = none).
     */
    data class Row(
        val id: String, val page: String, val tone: Tone, val title: String, val reason: String, val metric: String = "", val group: String = "",
        val facts: List<Fact> = emptyList(), val since: Long = 0L, val url: String = "", val action: String = "",
        /** The state in a word of its own when [tone]'s word would mislead (an idle device is "Idle", a retired peer "Retired"); "" = the tone's word. */
        val word: String = "",
    ) {
        /** What the dot, the detail and the report call this row's state. */
        val stateWord: String get() = word.ifBlank { tone.word }
    }

    /** One read of one source: [body] is the answer (the kept copy when [error] is set), [at] when that body was taken (ms), [error] the real failure of the last refresh. */
    data class Read(val body: String?, val at: Long, val error: String? = null)

    /** The header's stamp: [asOf] the oldest answer shown (0 = none), [errors] every source whose last refresh failed, [pending] a source not read yet. */
    data class Stamp(val asOf: Long, val errors: List<String>, val pending: Boolean)

    /** What a page is built from. [reads] by source path ([sources]); [vms] the mesh VMs; [entries] the declared containers. */
    data class In(
        val vms: List<FleetModel.Vm>, val entries: List<ContainersModel.Entry>, val reads: Map<String, Read>, val now: Long,
        /** The mesh peer SoT (data/mesh_peers.json): who is declared, under which hub. Empty = the mesh rows name peers by address only. */
        val peers: VpnPeers.Decl = VpnPeers.Decl(),
        /** #2206 the alert channels the layout declares (data/alert_layout.json placed by Alerts): the checks that post to them and have no API state route are listed "not read". */
        val channels: List<PostChannel> = emptyList(),
    )

    /** An alert channel by name, with the Obsv > Alerts page section and sub-group the declared layout puts it in. */
    data class PostChannel(val name: String, val section: String, val group: String)

    /** A built page: [rows] in display order (grouped by [Row.group]), [counts] of the fleet behind it, [headline] the verdict or the page name. */
    data class Board(val page: String, val rows: List<Row>, val counts: Map<Tone, Int>, val stamp: Stamp, val headline: String, val tone: Tone, val probe: String = "")

    // ── sources ─────────────────────────────────────────────────────────────

    /** posts=0: the prober's states only; the API does not read ntfy for it, so the answer never waits on ntfy. */
    const val CHANNELS = "/alerts/channels?posts=0"
    const val SNAPSHOT = "/v2/health/snapshot"
    const val VM_UPTIME = "/v2/health/uptime?hours=24"
    const val SVC_UPTIME = "/v2/health/services/uptime?hours=24"
    const val WIREGUARD = "/security/wireguard"
    const val SHIP = "/ship/progress?limit=30"
    const val OPEN = "/alerts/open?since=168h"
    const val REPORTS = "/reports/status"
    const val RUNS = "/reports/runs"
    const val GITHUB = "github:"
    fun disk(vmId: String) = "/health/tier3/$vmId"
    fun deployed(vmId: String) = "/health/deployed/$vmId"
    fun report(family: String) = "/reports/data/$family"
    fun github(file: String) = "${GITHUB}actions/workflows/$file/runs"

    /** The test workflows whose runs the Engines page reads (cloudy-t-infra, public). */
    val WORKFLOWS: List<String> get() = EnginesModel.ENGINES.mapNotNull { it.workflow }.distinct()

    /** Every source of a page as (label, path); Summary reads the four areas' sources and none of its own. */
    fun sources(page: String, vmIds: List<String>): List<Pair<String, String>> = when (page) {
        INFRA -> listOf("VM poller" to SNAPSHOT, "VM uptime" to VM_UPTIME) + vmIds.map { "disk of $it" to disk(it) } + listOf("WireGuard" to WIREGUARD)
        NETWORK -> listOf("WireGuard" to WIREGUARD, "open alerts" to OPEN)
        STORES -> listOf("Ship progress" to SHIP, "open alerts" to OPEN)
        WEBS, APPS -> listOf("prober" to CHANNELS)
        SEC -> listOf("open alerts" to OPEN)
        CONTAINERS -> vmIds.map { "docker ps of $it" to deployed(it) } + listOf("VM poller" to SNAPSHOT, "container uptime" to SVC_UPTIME)
        ENGINES -> listOf("report status" to REPORTS, "report runs" to RUNS, "open alerts" to OPEN) +
            EnginesModel.ENGINES.mapNotNull { it.family }.distinct().map { "report $it" to report(it) } + WORKFLOWS.map { "workflow $it" to github(it) }
        SUMMARY -> AREAS.flatMap { sources(it, vmIds) }.distinctBy { it.second }
        else -> emptyList()
    }

    /** A page's sources in the form build.json declares them (`sources`): one entry per route, {vm} / {family} / {file} for the per-item ones. */
    fun declaredSources(page: String): List<String> = sources(page, listOf("{vm}")).map { it.second.substringBefore('?') }.map { p ->
        when {
            p.startsWith("/reports/data/") -> "/reports/data/{family}"
            p.startsWith(GITHUB) -> "${GITHUB}actions/workflows/{file}/runs"
            else -> p
        }
    }.distinct()

    fun stamp(page: String, i: In): Stamp {
        val src = sources(page, i.vms.map { it.id })
        val reads = src.map { it.first to i.reads[it.second] }
        return Stamp(
            reads.mapNotNull { it.second?.takeIf { r -> r.body != null }?.at }.minOrNull() ?: 0L,
            reads.mapNotNull { (label, r) -> r?.error?.let { "$label: $it" } },
            reads.any { it.second == null },
        )
    }

    /** "as of 14:03 (5m ago)", "reading...", or "not read" when no source answered and none is pending. */
    fun stampText(s: Stamp, now: Long): String = when {
        s.asOf > 0 -> "as of ${clock(s.asOf)} (${ago(now, s.asOf)})" + if (s.pending) ", reading..." else ""
        s.pending -> "reading..."
        else -> "not read"
    }

    // ── text ────────────────────────────────────────────────────────────────

    fun clock(ms: Long): String = if (ms <= 0) "-" else com.diegonmarcos.cloudc3.cloud.C3Clock.hm(ms, com.diegonmarcos.cloudc3.cloud.C3Clock.offsetMs)

    /** "just now", "5m ago", "3h ago", "2d ago" between [ms] and [now]. */
    fun ago(now: Long, ms: Long): String {
        if (ms <= 0) return "never"
        val d = ((now - ms) / 1000).coerceAtLeast(0)
        return when { d < 60 -> "just now"; d < 3600 -> "${d / 60}m ago"; d < 86_400 -> "${d / 3600}h ago"; else -> "${d / 86_400}d ago" }
    }

    /** A span as "45s", "5m", "3h", "2d". */
    fun span(seconds: Long): String = when { seconds < 60 -> "${seconds}s"; seconds < 3600 -> "${seconds / 60}m"; seconds < 86_400 -> "${seconds / 3600}h"; else -> "${seconds / 86_400}d" }

    fun pct(v: Double): String = (if (v % 1.0 == 0.0) v.toLong().toString() else com.diegonmarcos.cloudc3.cloud.C3Fmt.fixed(v, 1)) + "%"

    private fun iso(t: String): Long = runCatching { kotlin.time.Instant.parse(t).toEpochMilliseconds() }.getOrDefault(0L)
    private fun why(r: Read?): String = when { r == null -> "reading..."; r.error != null -> r.error; else -> "the answer is not readable" }

    // ── counts, filter, grouping ────────────────────────────────────────────

    fun counts(rows: List<Row>): Map<Tone, Int> = Tone.values().associateWith { t -> rows.count { it.tone == t } }

    /** "2 down · 1 degraded · 14 up · 3 not read", the zero parts left out; "nothing listed" for no rows. */
    fun countsText(c: Map<Tone, Int>): String =
        Tone.values().filter { (c[it] ?: 0) > 0 }.joinToString(" · ") { "${c[it]} ${it.word.lowercase()}" }.ifBlank { "nothing listed" }

    /** The tone of a set of rows: down if any is down, degraded if any is, up if any was measured up, else not read. */
    fun toneOf(rows: List<Row>): Tone = when {
        rows.any { it.tone == Tone.DOWN } -> Tone.DOWN
        rows.any { it.tone == Tone.WARN } -> Tone.WARN
        rows.any { it.tone == Tone.UP } -> Tone.UP
        else -> Tone.UNKNOWN
    }

    fun filter(rows: List<Row>, tone: Tone?): List<Row> = if (tone == null) rows else rows.filter { it.tone == tone }

    /** The rows by group in the order the groups first appear; within a group worst first, then by title. */
    fun grouped(rows: List<Row>): List<Pair<String, List<Row>>> =
        rows.groupBy { it.group }.map { (g, rs) -> g to rs.sortedWith(compareBy<Row>({ it.tone.ordinal }, { it.title.lowercase() })) }

    // ── answers ─────────────────────────────────────────────────────────────

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun parse(t: String): JsonElement? = runCatching { json.parseToJsonElement(t) }.getOrNull()
    private fun JsonObject.prim(k: String): JsonPrimitive? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }
    private fun JsonObject.s(k: String): String = prim(k)?.contentOrNull.orEmpty()
    private fun JsonObject.d(k: String): Double? = prim(k)?.doubleOrNull
    private fun JsonObject.l(k: String): Long? = prim(k)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
    private fun JsonObject.o(k: String): JsonObject? = this[k] as? JsonObject
    private fun JsonObject.a(k: String): List<JsonObject> = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    data class SnapContainer(val name: String, val state: String, val cpu: Double?, val mem: Double?)
    data class SnapVm(val vm: String, val reachable: Boolean, val latencyMs: Long?, val memPercent: Double?, val memUsedMb: Long?, val memTotalMb: Long?, val error: String, val containers: List<SnapContainer>)

    /** GET /v2/health/snapshot. [reason] is set (and [vms] empty) when the poller has no snapshot yet. */
    data class Snapshot(val at: String, val ageS: Long?, val reason: String, val vms: List<SnapVm>)

    /** null when [body] is not the snapshot answer. */
    fun parseSnapshot(body: String): Snapshot? {
        val o = parse(body) as? JsonObject ?: return null
        if (!o.containsKey("snapshot")) return null
        val s = o.o("snapshot") ?: return Snapshot("", null, o.s("reason").ifBlank { "the poller has no snapshot yet" }, emptyList())
        return Snapshot(s.s("timestamp"), o.l("age_s"), "", s.a("vms").map { v ->
            val m = v.o("mem")
            SnapVm(v.s("vm"), v.prim("reachable")?.booleanOrNull == true, v.l("latency_ms"), m?.d("percent"), m?.l("usedMb"), m?.l("totalMb"), v.s("error"),
                v.a("containers").map { c -> SnapContainer(c.s("name"), c.s("state"), c.d("cpu"), c.d("mem")) })
        })
    }

    data class VmUp(val vm: String, val percent: Double, val checks: Int, val up: Int, val down: Int)
    data class SvcUp(val vm: String, val name: String, val percent: Double?, val state: String, val restarts: Int, val ooms: Int, val observedS: Long, val lastEvent: String)

    /** GET /v2/health/uptime: `{windowHours, vms:[{vm, uptimePercent, checks, up, down}]}`. */
    fun parseVmUptime(body: String): List<VmUp>? {
        val o = parse(body) as? JsonObject ?: return null
        if (o["vms"] !is JsonArray) return null
        return o.a("vms").map { VmUp(it.s("vm"), it.d("uptimePercent") ?: 0.0, (it.l("checks") ?: 0).toInt(), (it.l("up") ?: 0).toInt(), (it.l("down") ?: 0).toInt()) }
    }

    /** GET /v2/health/services/uptime: `{services:[{vm, name, uptime_pct, state, restarts, ooms, observed_s, last_event}]}`. */
    fun parseSvcUptime(body: String): List<SvcUp>? {
        val o = parse(body) as? JsonObject ?: return null
        if (o["services"] !is JsonArray) return null
        return o.a("services").map { SvcUp(it.s("vm"), it.s("name"), it.d("uptime_pct"), it.s("state"), (it.l("restarts") ?: 0).toInt(), (it.l("ooms") ?: 0).toInt(), it.l("observed_s") ?: 0, it.s("last_event")) }
    }

    /** One row of GET /alerts/channels: the prober's state of one declared app, website or web service ([since], [lastCheck] in epoch ms). */
    data class Service(
        val id: String, val section: String, val kind: String, val label: String, val group: String, val desc: String, val source: String,
        val status: String, val reason: String?, val since: Long?, val lastCheck: Long?, val latencyMs: Long?, val http: Long?, val tlsDays: Long?,
        val releaseAt: String?, val crashes: Long?, val probes: List<String>,
    )
    data class Services(val lastProbeRun: Long?, val rows: List<Service>)
    const val STATE_UP = "up"
    const val STATE_DOWN = "down"

    /** null when [body] is not the channels answer. A row with no `status` reads "unknown": it was not probed. */
    fun parseServices(body: String): Services? {
        val o = parse(body) as? JsonObject ?: return null
        if (o["rows"] !is JsonArray) return null
        return Services(o.l("last_probe_run"), o.a("rows").map { r ->
            Service(r.s("id"), r.s("section"), r.s("kind"), r.s("label").ifBlank { r.s("name") }, r.s("group"), r.s("desc"), r.s("source"),
                r.s("status").ifBlank { "unknown" }, r.s("status_reason").ifBlank { null }, r.l("status_since"), r.l("last_check"), r.l("latency_ms"), r.l("http"), r.l("tls_days"),
                r.s("release_at").ifBlank { null }, r.l("crashes"), (r["probes"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
        })
    }

    private fun snapshot(i: In): Snapshot? = i.reads[SNAPSHOT]?.body?.let { parseSnapshot(it) }
    private fun services(i: In): Services? = i.reads[CHANNELS]?.body?.let { parseServices(it) }
    private fun isVm(name: String, vm: FleetModel.Vm) = name == vm.id || name == vm.alias

    // ── Infra ───────────────────────────────────────────────────────────────

    /** A VM is degraded from this share of memory or disk in use. */
    const val RESOURCE_WARN = 90.0
    /** A WireGuard handshake is fresh up to this age: wg renews a live session every two minutes, a keepalive holds it; three minutes of silence is a stale link. */
    const val HANDSHAKE_FRESH_S = 180L
    const val VMS = "VMs"
    const val MESH = "WireGuard mesh"

    fun infraRows(i: In): List<Row> {
        val snapRead = i.reads[SNAPSHOT]
        val snap = snapshot(i)
        val uptime = i.reads[VM_UPTIME]?.body?.let { parseVmUptime(it) }
        val vmRows = i.vms.map { vm ->
            val s = snap?.vms?.firstOrNull { isVm(it.vm, vm) }
            val up = uptime?.firstOrNull { isVm(it.vm, vm) }
            val diskRead = i.reads[disk(vm.id)]
            val du = diskRead?.body?.let { FleetModel.parseDisks(it) }?.let { m -> m[vm.id] ?: m[vm.alias] ?: m.values.firstOrNull() }
            val diskPct = du?.percent?.trim()?.removeSuffix("%")?.toDoubleOrNull()
            val mem = s?.memPercent
            val tone = when {
                s == null -> Tone.UNKNOWN
                !s.reachable -> Tone.DOWN
                (mem ?: 0.0) >= RESOURCE_WARN || (diskPct ?: 0.0) >= RESOURCE_WARN -> Tone.WARN
                else -> Tone.UP
            }
            val reason = when {
                snap == null -> "not read: ${why(snapRead)}"
                snap.reason.isNotBlank() -> "not read: ${snap.reason}"
                s == null -> "not in the poller snapshot"
                !s.reachable -> "unreachable: ${s.error.ifBlank { "the probe got no answer" }}"
                else -> listOfNotNull(
                    s.latencyMs?.let { "$it ms" }, mem?.let { "memory ${pct(it)}" }, diskPct?.let { "disk ${pct(it)}" }, "${s.containers.size} containers running",
                ).joinToString(" · ")
            }
            Row("vm:${vm.id}", INFRA, tone, vm.alias, reason, up?.let { "${pct(it.percent)} 24h" }.orEmpty(), VMS, buildList<Fact> {
                add(Fact("VM", vm.id))
                add(Fact("Mesh address", vm.wgIp.orEmpty()))
                vm.wgRole?.let { add(Fact("Mesh role", it)) }
                add(Fact("Provider", listOfNotNull(vm.provider, vm.region, vm.size).joinToString(" · ")))
                if (s != null) {
                    add(Fact("Reachable", if (s.reachable) "yes" else "no"))
                    s.latencyMs?.let { add(Fact("Probe round trip", "$it ms")) }
                    if (s.memUsedMb != null && s.memTotalMb != null) add(Fact("Memory", "${s.memUsedMb} MB of ${s.memTotalMb} MB" + (mem?.let { " (${pct(it)})" } ?: "")))
                    add(Fact("Containers running", s.containers.size.toString()))
                    if (s.error.isNotBlank()) add(Fact("Probe error", s.error))
                }
                add(Fact("Disk", du?.line() ?: "not read: ${why(diskRead)}"))
                add(Fact("Uptime 24 h", up?.let { "${pct(it.percent)} (${it.up} up, ${it.down} down of ${it.checks} checks)" } ?: "not read: ${why(i.reads[VM_UPTIME])}"))
                snap?.at?.takeIf { it.isNotBlank() }?.let { add(Fact("Poller tick", it + (snap?.ageS?.let { a -> " (${span(a)} old)" } ?: ""))) }
            })
        }
        val wgRead = i.reads[WIREGUARD]
        return vmRows + peerRows(i, wgRead?.body?.let { NetLive.parseWireguard(it) }, wgRead)
    }

    /** Network: one row per VM that reported its WireGuard peers (the declared peers BY NAME under their hub are Infra, [peerRows]). A stale link to another VM degrades the row; a sleeping phone or laptop does not. */
    fun meshRows(i: In): List<Row> {
        val read = i.reads[WIREGUARD]
        val wg = read?.body?.let { NetLive.parseWireguard(it) }
        val head = if (wg == null) listOf(Row("mesh", NETWORK, Tone.UNKNOWN, "WireGuard peers", "not read: ${why(read)}", group = MESH)) else wg.map { v ->
            val peers = v.peers.map { p ->
                val ip = p.allowedIps.firstOrNull().orEmpty()
                Triple(p, ip, NetLive.handshakeAgeS(p.latestHandshake))
            }
            fun fresh(age: Long?) = age != null && age <= HANDSHAKE_FRESH_S
            val vmIps = i.vms.mapNotNull { it.wgIp }.toSet()
            val freshN = peers.count { fresh(it.third) }
            val staleVms = peers.filter { !fresh(it.third) && it.second.substringBefore('/') in vmIps }
            val tone = when {
                peers.isEmpty() -> Tone.UNKNOWN
                freshN == 0 -> Tone.DOWN
                staleVms.isNotEmpty() -> Tone.WARN
                else -> Tone.UP
            }
            val reason = when {
                peers.isEmpty() -> "no peers read (no WireGuard on this VM, or the read failed)"
                freshN == 0 -> "no peer has a fresh handshake"
                staleVms.isNotEmpty() -> "stale link to ${staleVms.joinToString(", ") { it.second.substringBefore('/') }}"
                else -> "$freshN of ${peers.size} peers with a fresh handshake"
            }
            val newest = peers.mapNotNull { it.third }.minOrNull()
            Row("mesh:${v.vm}", NETWORK, tone, v.vm, reason, newest?.let { span(it) }.orEmpty(), MESH,
                listOf(Fact("Peers", "${peers.size} ($freshN fresh, handshake within ${HANDSHAKE_FRESH_S / 60} min)")) + peers.map { (p, ip, age) ->
                    Fact(peerLabel(i.peers, ip, p), listOf(age?.let { "handshake ${span(it)} ago" } ?: "no handshake", p.endpoint.ifBlank { "no endpoint" }, p.transfer).filter { it.isNotBlank() }.joinToString(" · "))
                })
        }
        return head
    }

    // ── the mesh peers by name, under their hub ─────────────────────────────

    /** The name a live peer goes by: the SoT's id for its address, else "undeclared <key prefix>" (SoT present) or the address (no SoT). */
    fun peerLabel(d: VpnPeers.Decl, allowedIp: String, p: NetLive.WgPeer): String {
        val ip = allowedIp.substringBefore('/')
        val named = d.peers.firstOrNull { x -> ip.isNotBlank() && x.meshes.values.any { it.ip4 == ip } }
        return when {
            named != null -> named.id
            d.declared -> "undeclared " + keyPrefix(p.publicKeyFp).ifBlank { ip.ifBlank { "peer" } }
            else -> allowedIp.ifBlank { "peer" }
        }
    }

    /** The first characters of a key fingerprint ("QGsfr" of "QGsfr…Tuz8="): all an undeclared peer is named by. */
    fun keyPrefix(fp: String): String = fp.substringBefore('\u2026').take(5)

    private fun inSubnet(p: NetLive.WgPeer, m: VpnPeers.MeshDecl): Boolean =
        p.allowedIps.any { a -> a.contains('/') && a.substringAfter('/') != "0" && (VpnFramework.inCidr(a.substringBefore('/'), m.subnet) || (m.subnetV6.isNotBlank() && VpnFramework.inCidr(a.substringBefore('/'), m.subnetV6))) }

    /** The live peer that is [f] of a declared peer on [m]: by its address in the mesh, else by its key fingerprint among the peers of that mesh. */
    fun liveOf(live: NetLive.WgVm, m: VpnPeers.MeshDecl, f: VpnPeers.MeshFacts): NetLive.WgPeer? =
        live.peers.firstOrNull { pr -> f.ip4.isNotBlank() && pr.allowedIps.any { it.substringBefore('/') == f.ip4 } }
            ?: live.peers.firstOrNull { pr -> fpSame(f.fingerprint, pr.publicKeyFp) && inSubnet(pr, m) }

    /** Two fingerprints name the same key: the same first five characters and the same last four (the SoT mirror keeps one more trailing character than the hub's short form). */
    fun fpSame(a: String, b: String): Boolean = a.isNotBlank() && b.isNotBlank() && a.substringBefore('\u2026') == b.substringBefore('\u2026') && a.takeLast(4) == b.takeLast(4)

    /** The word of a handshake: fresh (within [HANDSHAKE_FRESH_S]), stale (older), never (none). */
    fun handshakeState(age: Long?): String = when { age == null -> "never"; age <= HANDSHAKE_FRESH_S -> "fresh"; else -> "stale" }

    /**
     * Every peer the mesh SoT declares, BY NAME, under the hub of its mesh ("<hub> · <mesh>"; retired ones under "<hub> · retired"): the state fresh | stale |
     * never, the handshake age, the endpoint and rx/tx the hub reads. A peer the hub holds that nobody declared is named by its key prefix. A VM that is
     * stale is degraded, one that never shook hands is down; a sleeping device is "Idle", never a fault; a retired peer is never shown as live (it says
     * "Retired", and is a fault only if the hub still holds it); a hub that was not read leaves every peer "Not read". No list of peers is kept here.
     */
    fun peerRows(i: In, wg: List<NetLive.WgVm>?, read: Read?): List<Row> {
        val d = i.peers
        if (!d.declared || d.meshes.isEmpty()) return emptyList()
        return d.meshes.flatMap { m ->
            val vm = i.vms.firstOrNull { it.id == m.hubVm || it.alias == m.hub }
            val live = wg?.firstOrNull { v -> v.vm == m.hub || v.vm == m.hubVm || (vm != null && isVm(v.vm, vm)) }
            val group = "${m.hub} \u00B7 ${m.id}"
            val retiredGroup = "${m.hub} \u00B7 retired"
            val hubWhy = when { wg == null -> why(read); live == null -> "the hub ${m.hub} is not in the answer"; else -> "" }
            val declared = d.peers.filter { it.meshes.containsKey(m.id) && it.id != m.hub }
            val seen = HashSet<NetLive.WgPeer>()
            val rows = declared.map { p ->
                val f = p.meshes.getValue(m.id)
                val retired = p.status == "retired"
                val pr = if (live != null) liveOf(live, m, f) else null
                if (pr != null) seen += pr
                val age = pr?.let { NetLive.handshakeAgeS(it.latestHandshake) }
                val state = handshakeState(age)
                val vmClass = p.cls == "vm" || p.cls == "hub"
                val aka = p.aliases.joinToString(", ")
                val base = buildList {
                    add(Fact("Peer", p.id))
                    if (aka.isNotBlank()) add(Fact("Also known as", aka))
                    add(Fact("Class", p.cls)); add(Fact("Status", p.status)); add(Fact("Mesh", m.id)); add(Fact("Hub", m.hub))
                    add(Fact("Declared address", f.ip4.ifBlank { "none" })); add(Fact("Declared key", f.fingerprint.ifBlank { "none" }))
                    if (f.endpoint.isNotBlank()) add(Fact("Declared endpoint", f.endpoint))
                    if (p.legacyCi) add(Fact("CI identity", "pending retirement" + (p.retireStep?.let { " (step $it)" } ?: "")))
                    if (p.note.isNotBlank()) add(Fact("Note", p.note))
                }
                val liveFacts = if (pr == null) emptyList<Fact>() else listOf(
                    Fact("Handshake state", state), Fact("Handshake age", age?.let { "${span(it)} ago" } ?: "never"), Fact("Endpoint", pr.endpoint.ifBlank { "none" }),
                    Fact("Received / sent", pr.transfer.ifBlank { "none" }), Fact("Allowed IPs", pr.allowedIps.joinToString(", ").ifBlank { "none" }), Fact("Live key", pr.publicKeyFp.ifBlank { "not shown" }),
                )
                val rid = "peer:${m.id}:${p.id}"
                val title = p.id
                val akaText = if (aka.isBlank()) "" else "aka $aka"
                fun reasonOf(vararg parts: String) = (listOf(akaText) + parts.toList()).filter { it.isNotBlank() }.joinToString(" · ")
                when {
                    retired && pr != null -> Row(rid, INFRA, Tone.WARN, title, reasonOf("retired but the hub still holds it", "handshake ${age?.let { span(it) + " ago" } ?: "never"}"), age?.let { span(it) }.orEmpty(), retiredGroup, base + liveFacts, word = "Retired, still live")
                    retired -> Row(rid, INFRA, Tone.UNKNOWN, title, reasonOf("retired: not a live peer, kept in the SoT"), "", retiredGroup, base, word = "Retired")
                    p.status == "standby" -> Row(rid, INFRA, Tone.UNKNOWN, title, reasonOf("standby: no tunnel is expected"), "", group, base, word = "Standby")
                    live == null -> Row(rid, INFRA, Tone.UNKNOWN, title, reasonOf("not read: $hubWhy"), "", group, base)
                    pr == null -> Row(rid, INFRA, if (vmClass) Tone.DOWN else Tone.WARN, title, reasonOf("declared, not on the hub"), "", group, base, word = "Absent")
                    else -> {
                        val tone = when {
                            state == "fresh" -> Tone.UP
                            vmClass -> if (state == "stale") Tone.WARN else Tone.DOWN
                            else -> Tone.UNKNOWN
                        }
                        Row(rid, INFRA, tone, title, reasonOf(state, age?.let { "handshake ${span(it)} ago" } ?: "no handshake", pr.endpoint.ifBlank { "no endpoint" }, pr.transfer), age?.let { span(it) } ?: "never", group, base + liveFacts,
                            word = if (tone == Tone.UNKNOWN) "Idle" else "")
                    }
                }
            }
            // what the hub holds in this mesh that no declared peer is: a retired one still live was named above; the rest is undeclared, named by its key prefix
            val extra = live?.peers.orEmpty().filter { it !in seen && inSubnet(it, m) }.map { pr ->
                val age = NetLive.handshakeAgeS(pr.latestHandshake)
                val ip = pr.allowedIps.firstOrNull { it.contains('.') || it.contains(':') }.orEmpty().substringBefore('/')
                val prefix = keyPrefix(pr.publicKeyFp)
                Row("peer:${m.id}:undeclared:${prefix.ifBlank { ip }}", INFRA, Tone.WARN, "undeclared " + prefix.ifBlank { ip.ifBlank { "peer" } },
                    listOf("undeclared: the hub holds a peer the SoT does not declare", "key ${prefix.ifBlank { "not shown" }}", handshakeState(age), pr.endpoint.ifBlank { "no endpoint" }, pr.transfer).filter { it.isNotBlank() }.joinToString(" · "),
                    age?.let { span(it) } ?: "never", group,
                    listOf(
                        Fact("Peer", "undeclared"), Fact("Key prefix", prefix.ifBlank { "not shown" }), Fact("Live key", pr.publicKeyFp.ifBlank { "not shown" }), Fact("Mesh", m.id), Fact("Hub", m.hub),
                        Fact("Handshake state", handshakeState(age)), Fact("Handshake age", age?.let { "${span(it)} ago" } ?: "never"), Fact("Endpoint", pr.endpoint.ifBlank { "none" }),
                        Fact("Received / sent", pr.transfer.ifBlank { "none" }), Fact("Allowed IPs", pr.allowedIps.joinToString(", ").ifBlank { "none" }),
                    ), word = "Undeclared")
            }
            rows + extra
        }
    }

    // ── Services ────────────────────────────────────────────────────────────

    /** A certificate with this many days left (or fewer) degrades a service that is otherwise up. */
    const val TLS_WARN_DAYS = 7L
    /** The channel sections that are services with health checks (the Infra channels are message topics, not services). */
    val SERVICE_SECTIONS = listOf("apps" to "Apps", "websites" to "Websites")

    /**
     * The per-app (and per-website) status fields of the prober, each with the fact that shows it in the row's detail. Every one is a fact of EVERY
     * service row ("not reported" when the prober gave none): these are the fields the Alerts pages listed before #2157 made them a channel reader.
     */
    val SERVICE_FIELDS = listOf(
        "status" to "State", "status_reason" to "Reason", "status_since" to "In this state since", "last_check" to "Last check", "latency_ms" to "Latency",
        "http" to "HTTP", "tls_days" to "Certificate", "release_at" to "Release", "crashes" to "Crashes 24 h", "probes" to "Checks",
    )
    const val NOT_REPORTED = "not reported"

    /** One probe of the catalogue, "kind (via) target", as a fact: a backend check is named by its backend, the others by their kind. */
    fun probeFact(probe: String): Fact {
        val via = Regex("\\(([^)]*)\\)").find(probe)?.groupValues?.get(1).orEmpty()
        val target = probe.substringAfterLast(' ', "")
        val kind = probe.substringBefore(' ')
        return if (via.startsWith("backend:")) Fact("Backend ${via.removePrefix("backend:")}", "$kind $target") else Fact("Check $kind", listOf(via, target).filter { it.isNotBlank() }.joinToString(" "))
    }

    /** "release 3d ago" from the prober's release time, the raw value when it is not a time. */
    private fun releaseText(at: String, now: Long): String = iso(at).let { t -> if (t > 0) "${at.take(10)} (${ago(now, t)})" else at }

    fun serviceRows(i: In, page: String): List<Row> {
        val read = i.reads[CHANNELS]
        val snap = services(i) ?: return listOf(Row("services:$page", page, Tone.UNKNOWN, if (page == APPS) "Apps" else "Websites", "not read: ${why(read)}"))
        return SERVICE_SECTIONS.filter { it.first == (if (page == APPS) "apps" else "websites") }.flatMap { (section, group) ->
            snap.rows.filter { it.section == section }.map { c ->
                val tls = c.tlsDays
                val tone = when {
                    c.status == STATE_DOWN -> Tone.DOWN
                    c.status != STATE_UP -> Tone.UNKNOWN
                    tls != null && tls <= TLS_WARN_DAYS -> Tone.WARN
                    else -> Tone.UP
                }
                val backends = c.probes.count { it.contains("(backend:") }
                val state = when (tone) {
                    Tone.DOWN -> c.reason ?: "down, the prober recorded no reason"
                    Tone.UNKNOWN -> c.reason ?: "not probed yet"
                    Tone.WARN -> "certificate expires in $tls days"
                    Tone.UP -> if (backends > 0) "all backends up" else listOfNotNull(c.http?.let { "HTTP $it" }, c.latencyMs?.let { "$it ms" }, tls?.let { "TLS $it d" }).joinToString(" · ").ifBlank { "up" }
                }
                // the one line: the state (the failing backend when down), then release freshness and the crash count when the prober reports them
                val release = c.releaseAt?.let { at -> iso(at).let { t -> if (t > 0) "release ${ago(i.now, t)}" else "release $at" } }
                val reason = listOfNotNull(state, release, c.crashes?.let { "$it crashes" }).joinToString(" · ")
                val since = c.since ?: 0L
                val checked = c.lastCheck ?: 0L
                val metric = when {
                    tone == Tone.DOWN && since > 0 -> span((i.now - since).coerceAtLeast(0) / 1000)
                    checked > 0 -> clock(checked)
                    else -> ""
                }
                Row("svc:${c.id}", page, tone, c.label, reason, metric, group, buildList<Fact> {
                    add(Fact("State", "${tone.word} (prober: ${c.status})"))
                    add(Fact("Reason", c.reason ?: if (tone == Tone.UP || tone == Tone.WARN) "none: every check passed" else NOT_REPORTED))
                    add(Fact("In this state since", if (since > 0) "${clock(since)} (${ago(i.now, since)})" else NOT_REPORTED))
                    add(Fact("Last check", if (checked > 0) "${clock(checked)} (${ago(i.now, checked)})" else NOT_REPORTED))
                    add(Fact("Latency", c.latencyMs?.let { "$it ms" } ?: NOT_REPORTED))
                    add(Fact("HTTP", c.http?.toString() ?: NOT_REPORTED))
                    add(Fact("Certificate", tls?.let { "$it days left" } ?: NOT_REPORTED))
                    add(Fact("Release", c.releaseAt?.let { releaseText(it, i.now) } ?: NOT_REPORTED))
                    add(Fact("Crashes 24 h", c.crashes?.toString() ?: NOT_REPORTED))
                    add(Fact("Checks", if (c.probes.isEmpty()) "none declared" else "${c.probes.size} declared" + if (backends > 0) ", $backends backend" + (if (backends > 1) "s" else "") else ""))
                    c.probes.forEach { add(probeFact(it)) }
                    add(Fact("Kind", listOf(c.kind, c.group).filter { it.isNotBlank() }.joinToString(" · ")))
                    if (c.desc.isNotBlank()) add(Fact("About", c.desc))
                    if (c.source.isNotBlank()) add(Fact("Declared in", c.source))
                }, since, c.probes.firstNotNullOfOrNull { p -> p.split(' ').firstOrNull { it.startsWith("https://") && ".mesh." !in it && "github.com" !in it } }.orEmpty())
            }
        }
    }

    // ── Containers ──────────────────────────────────────────────────────────

    /** This many restarts in 24 h (or one OOM kill) degrade a container that is running now. */
    const val RESTART_WARN = 3

    /** "healthy", "unhealthy", "health: starting" out of a docker ps status, "no healthcheck" when it carries none. */
    fun dockerHealth(status: String): String = Regex("\\(([^)]*)\\)").find(status)?.groupValues?.get(1) ?: "no healthcheck"

    fun containerRows(i: In): List<Row> {
        val snap = snapshot(i)
        val svcRead = i.reads[SVC_UPTIME]
        val svc = svcRead?.body?.let { parseSvcUptime(it) }
        return i.vms.flatMap { vm ->
            val read = i.reads[deployed(vm.id)]
            val body = read?.body
            val dep: TopologyModel.Deployed? = when {
                read == null -> null
                body != null -> TopologyModel.parseDeployed(vm.id, body)
                else -> TopologyModel.Deployed.Blind(read.error ?: "not read")
            }
            val boxes = (dep as? TopologyModel.Deployed.Seen)?.boxes.orEmpty()
            val stats = snap?.vms?.firstOrNull { isVm(it.vm, vm) }?.containers.orEmpty()
            val declared = i.entries.filter { it.host == vm.alias && it.role != "repo" }
            fun facts(name: String, status: String?, image: String, e: ContainersModel.Entry?): Pair<List<Fact>, String> {
                val st = stats.firstOrNull { it.name == name }
                val up = svc?.firstOrNull { it.name == name && isVm(it.vm, vm) }
                val f = buildList<Fact> {
                    add(Fact("VM", vm.alias))
                    if (e != null && e.service.isNotBlank()) add(Fact("Service", e.service))
                    add(Fact("State", status ?: "not in docker ps"))
                    if (status != null) add(Fact("Health", dockerHealth(status)))
                    if (image.isNotBlank()) add(Fact("Image running", image))
                    if (e != null && e.image.isNotBlank()) add(Fact("Image declared", e.image))
                    st?.cpu?.let { add(Fact("CPU", pct(it))) }
                    st?.mem?.let { add(Fact("Memory", pct(it))) }
                    if (up != null) {
                        add(Fact("Uptime 24 h", up.percent?.let { pct(it) } ?: "not observed"))
                        add(Fact("Restarts 24 h", up.restarts.toString()))
                        add(Fact("OOM kills 24 h", up.ooms.toString()))
                        if (up.lastEvent.isNotBlank()) add(Fact("Last event", up.lastEvent))
                    } else add(Fact("Uptime 24 h", if (svc == null) "not read: ${why(svcRead)}" else "not observed in the window"))
                    if (e != null && e.dns.isNotBlank()) add(Fact("Mesh name", e.dns + (e.port?.let { ":$it" } ?: "")))
                }
                return f to (st?.mem?.let { "mem ${pct(it)}" } ?: up?.percent?.let { pct(it) }.orEmpty())
            }
            val rows = declared.map { e ->
                val box = boxes.firstOrNull { it.name == e.name }
                val up = svc?.firstOrNull { it.name == e.name && isVm(it.vm, vm) }
                val flapping = up != null && (up.restarts >= RESTART_WARN || up.ooms > 0)
                val (tone, reason) = when {
                    dep == null -> Tone.UNKNOWN to "not read: ${why(read)}"
                    dep is TopologyModel.Deployed.Blind -> Tone.UNKNOWN to "VM not read: ${dep.why}"
                    box == null -> Tone.DOWN to "declared, not running"
                    !box.status.startsWith("Up") -> Tone.DOWN to box.status
                    box.status.contains("unhealthy") -> Tone.DOWN to box.status
                    box.status.contains("starting") -> Tone.WARN to box.status
                    flapping -> Tone.WARN to "${box.status} · ${up?.restarts ?: 0} restarts, ${up?.ooms ?: 0} OOM kills in 24 h"
                    else -> Tone.UP to box.status
                }
                val (f, metric) = facts(e.name, box?.status, box?.image.orEmpty(), e)
                Row("ctr:${vm.id}/${e.name}", CONTAINERS, tone, e.name, reason, metric, vm.alias, f)
            }
            val undeclared = boxes.filter { b -> declared.none { it.name == b.name } }.map { b ->
                val up = b.status.startsWith("Up") && !b.status.contains("unhealthy")
                val (f, metric) = facts(b.name, b.status, b.image, null)
                Row("ctr:${vm.id}/${b.name}", CONTAINERS, if (up) Tone.UP else Tone.DOWN, b.name, "${b.status} · not declared", metric, vm.alias, f)
            }
            rows + undeclared
        }
    }

    // ── Engines ─────────────────────────────────────────────────────────────

    private fun result(r: Read?): FleetLive.Result? {
        val body = r?.body
        return when {
            r == null -> null
            body != null -> FleetLive.Result.Body(body)
            else -> FleetLive.Result.Failed(r.error ?: "not read")
        }
    }

    /** The engine's body as the Engines model classifies it: the last run of its workflow, its published report, or the reason there is neither. */
    fun engineBody(e: EnginesModel.Engine, i: In): EnginesModel.Body {
        val wf = e.workflow
        val family = e.family
        return when {
            wf != null -> i.reads[github(wf)]?.let { r -> EnginesModel.classifyWorkflow(wf, if (r.body != null) "OK" else r.error.orEmpty().substringBefore(':'), r.body) } ?: EnginesModel.Body.Idle
            family != null -> result(i.reads[report(family)])?.let { EnginesModel.classify(e, it) } ?: EnginesModel.Body.Idle
            else -> EnginesModel.Body.Why(e.note.ifBlank { "no report" })
        }
    }

    fun engineGroup(e: EnginesModel.Engine): String = when (e.tag) { "rust" -> "Report engines"; "gha" -> "Test workflows"; else -> "Scripts and containers" }

    fun engineRows(i: In): List<Row> {
        val fresh = i.reads[REPORTS]?.body?.let { EnginesModel.parseStatus(it) }.orEmpty()
        val runsRead = i.reads[RUNS]
        val apiRuns = runsRead?.body?.let { EnginesModel.parseRuns(it) }
        return EnginesModel.ENGINES.map { e ->
            val body = engineBody(e, i)
            val fr = e.family?.let { fresh[it] }
            val stale = fr?.stale == true
            val got = (body as? EnginesModel.Body.Got)?.report
            val last = (body as? EnginesModel.Body.Last)?.run
            val tone = when (EnginesModel.verdictWord(body)) {
                "PASS" -> if (stale) Tone.WARN else Tone.UP
                "WARN" -> Tone.WARN
                "FAIL" -> Tone.DOWN
                null, "RUNNING", "UNKNOWN" -> Tone.UNKNOWN
                else -> Tone.WARN
            }
            val reason = if (got != null) "${got.verdict} · pass ${got.pass} · warn ${got.warn} · fail ${got.fail}" + (if (stale) " · stale" else "") else EnginesModel.verdictText(body)
            val at = last?.let { iso(it.createdAt) } ?: 0L
            val metric = if (at > 0) ago(i.now, at) else fr?.ageHours?.let { "${it}h ago" }.orEmpty()
            val wf = e.workflow
            val history = if (wf != null) i.reads[github(wf)]?.body?.let { EnginesModel.parseWorkflowRuns(it) } else if (e.origin == "reports") apiRuns else null
            Row("engine:${e.id}", ENGINES, tone, e.title, reason, metric, engineGroup(e), buildList<Fact> {
                add(Fact("About", e.blurb))
                add(Fact("Source", "${e.dir} [${e.tag}]"))
                if (e.note.isNotBlank()) add(Fact("Note", e.note))
                if (e.needsRewrite) add(Fact("Rewrite", EnginesModel.REWRITE))
                EnginesModel.replacedLines(e.id).forEach { add(Fact("Replaces", it.removePrefix("replaces "))) }
                add(Fact("Verdict", EnginesModel.verdictText(body)))
                if (last != null) add(Fact("Last run", "${last.createdAt} · ${EnginesModel.runSeconds(last)} · ${last.event} · #${last.id} · ${last.status}/${last.conclusion.ifBlank { "-" }}"))
                if (got != null) add(Fact("Last run", "${got.generated.ifBlank { "n/a" }} · ${EnginesModel.durationText(got.durationMs)}"))
                if (e.family != null) add(Fact("Published", EnginesModel.freshText(fr)))
                got?.extra?.forEach { (k, v) -> add(Fact(k, v)) }
                got?.phases?.forEach { ph ->
                    add(Fact("Phase ${ph.id}", "pass ${ph.pass} · warn ${ph.warn} · fail ${ph.fail} · ${ph.checks.size} checks"))
                    ph.checks.filter { it.status == "fail" || it.status == "warn" }.take(MAX_CHECKS).forEach { c ->
                        add(Fact("${c.status.uppercase()} ${ph.id}", c.name + c.fields.filter { it.first != "name" }.take(6).joinToString("") { "\n${it.first}: ${it.second}" }))
                    }
                }
                when {
                    history == null && e.origin == "reports" -> add(Fact("History", "not read: ${why(runsRead)}"))
                    history == null && wf != null -> add(Fact("History", "not read: ${why(i.reads[github(wf)])}"))
                    history == null -> add(Fact("History", "no workflow runs this"))
                    history.isEmpty() -> add(Fact("History", "no runs listed"))
                    else -> history.take(MAX_HISTORY).forEach { add(Fact("Run", "${it.createdAt} · ${it.status}/${it.conclusion.ifBlank { "-" }} · ${EnginesModel.runSeconds(it)} · ${it.event} · #${it.id}")) }
                }
            }, at, action = if (EnginesModel.canRun(e)) "Run" else "")
        }
    }

    const val MAX_CHECKS = 20
    const val MAX_HISTORY = 8

    // ── pages ───────────────────────────────────────────────────────────────

    fun areaRows(page: String, i: In): List<Row> = when (page) {
        INFRA -> infraRows(i)
        NETWORK -> meshRows(i) + notReadRows(i, page, "network", null)
        STORES -> storesRows(i) + notReadRows(i, page, "stores", null)
        WEBS, APPS -> serviceRows(i, page)
        CONTAINERS -> containerRows(i)
        SEC -> notReadRows(i, page, "obsv", "Sec").ifEmpty { listOf(Row("sec", SEC, Tone.UNKNOWN, "Security checks", "not read: the alert layout declares no c3_obsv_sec_* channel")) }
        ENGINES -> engineRows(i) + notReadRows(i, page, "obsv", "Engines")
        else -> emptyList()
    }

    const val CHANNELS_GROUP = "Alert channels"

    /** One alert channel of GET /alerts/open: [status] open / clean / unread (ntfy could not be read), the open [items] with their severity. Times are unix seconds. */
    data class OpenItem(val key: String, val title: String, val host: String, val severity: String, val since: Long, val count: Int)
    data class OpenChannel(val channel: String, val status: String, val reason: String, val severity: String, val since: Long, val items: List<OpenItem>)
    data class OpenAlerts(val readError: String, val channels: Map<String, OpenChannel>)

    /** GET /alerts/open (c3-api): the state the alert layout would post on, per channel. null when [body] is not that answer. */
    fun parseOpen(body: String): OpenAlerts? {
        val o = parse(body) as? JsonObject ?: return null
        if (!o.containsKey("channels")) return null
        val chans = o.a("channels").map { c ->
            OpenChannel(c.s("channel"), c.s("status"), c.s("reason"), c.s("severity"), c.l("since") ?: 0L,
                c.a("items").map { OpenItem(it.s("key"), it.s("title"), it.s("host"), it.s("severity"), it.l("since") ?: 0L, (it.l("count") ?: 1L).toInt()) })
        }
        return OpenAlerts(o.s("read_error"), chans.associateBy { it.channel })
    }

    /**
     * #2206 One row per alert channel the layout declares for [section] (and Obsv sub-[group]), with the state GET /alerts/open serves for it: open = red (critical and error
     * are Down, a warning Degraded), clean = Up, unread (ntfy could not be read) and a channel the answer does not name are "not read", never up and never down. Red here is exactly
     * what is open on the channel, i.e. what posted and was not resolved. Without the answer every row says why it is not read.
     */
    fun notReadRows(i: In, page: String, section: String, group: String?): List<Row> {
        val read = i.reads[OPEN]
        val open = read?.body?.let { parseOpen(it) }
        return i.channels.filter { it.section == section && (group == null || it.group == group) }.sortedBy { it.name }.map { c ->
            val ch = open?.channels?.get(c.name)
            val (tone, reason) = when {
                open == null -> Tone.UNKNOWN to "not read: ${why(read)}"
                ch == null -> Tone.UNKNOWN to "not read: the open-alert answer does not name ${c.name}"
                ch.status == "open" -> (if (ch.severity == "warning") Tone.WARN else Tone.DOWN) to listOf("${ch.items.size} open", ch.items.firstOrNull()?.title.orEmpty(), ch.reason).filter { it.isNotBlank() }.joinToString(" - ")
                ch.status == "clean" -> Tone.UP to "no open error"
                else -> Tone.UNKNOWN to "not read: ntfy could not be read" + open.readError.takeIf { it.isNotBlank() }.let { if (it == null) "" else " ($it)" }
            }
            Row("chan:${c.name}", page, tone, c.name, reason, ch?.since?.takeIf { it > 0 }?.let { span((i.now / 1000 - it).coerceAtLeast(0)) }.orEmpty(), CHANNELS_GROUP,
                listOf(Fact("Alert channel", c.name), Fact("State", ch?.status ?: "not read"), Fact("Posts", "only on an error; a recovery resolves the original post in place")) +
                    (ch?.items.orEmpty().map { Fact("Open ${it.severity}", "${it.title}" + (if (it.host.isNotBlank()) " (${it.host})" else "") + (if (it.count > 1) " x${it.count}" else "")) }),
                ch?.since?.let { it * 1000 } ?: 0L)
        }
    }

    const val BUILDS = "Builds"
    const val INSTALLS = "Installs"

    /** #2206 Stores: every service build and every VM install of GET /ship/progress; a failed build, a failed or refused install is red (what posts to c3_stores_ship / c3_stores_gha). */
    fun storesRows(i: In): List<Row> {
        val read = i.reads[SHIP]
        val feed = read?.body?.let { ShipProgress.parse(it) }
            ?: return listOf(Row("ship", STORES, Tone.UNKNOWN, "Ship pipeline", "not read: ${why(read)}", group = BUILDS))
        val builds = ShipProgress.buildRows(feed).map { b ->
            val tone = when (b.state) {
                ShipProgress.BuildState.FAILED -> Tone.DOWN
                ShipProgress.BuildState.NOT_SEEN -> Tone.UNKNOWN
                else -> Tone.UP
            }
            val reason = listOf(b.state.label, b.failedStep, b.reason).filter { it.isNotBlank() }.joinToString(" · ")
            Row("build:${b.service}", STORES, tone, b.service, reason, if (b.runNumber > 0) "#${b.runNumber}" else "", BUILDS, buildList<Fact> {
                add(Fact("State", b.state.label))
                add(Fact("VM", b.vm))
                add(Fact("Times", ShipProgress.timesLine(b)))
                add(Fact("Last success", ShipProgress.lastSuccessLine(b.lastSuccess)))
                if (b.failedStep.isNotBlank()) add(Fact("Failed at", b.failedStep))
                b.errorLines.take(MAX_CHECKS).forEach { add(Fact("Error", it)) }
            }, 0L, b.runUrl)
        }
        val installs = ShipProgress.vmRows(feed, i.vms.map { it.id }).map { v ->
            val tone = when (v.state) {
                ShipProgress.VmState.FAILED, ShipProgress.VmState.REFUSED -> Tone.DOWN
                ShipProgress.VmState.IDLE -> Tone.UNKNOWN
                else -> Tone.UP
            }
            val reason = listOf(v.state.label) + v.refusals.map { it.reason }
            Row("install:${v.vm}", STORES, tone, v.vm, reason.filter { it.isNotBlank() }.joinToString(" · "), v.deployedSha.take(7), INSTALLS, buildList<Fact> {
                add(Fact("State", v.state.label))
                add(Fact("Deployed", v.deployedSha.ifBlank { NOT_REPORTED }))
                add(Fact("Main", v.mainSha.ifBlank { NOT_REPORTED }))
                v.refusals.forEach { add(Fact("Refused", "${it.kind}: ${it.reason}")) }
            })
        }
        return builds + installs
    }

    const val AREAS_GROUP = "Areas"
    const val PROBLEMS_GROUP = "Problems now"
    /** Summary lists this many problems; the rest are on their own pages (the header counts all of them). */
    const val MAX_PROBLEMS = 12
    fun areaRowId(page: String) = "area:$page"

    /** "Last probe run 14:02 (3m ago) by the c3 API prober · apps 51 up, 10 down · websites 36 up, 60 down"; "" when the prober was not read. */
    fun probeLine(i: In): String {
        val snap = services(i) ?: return ""
        val run = snap.lastProbeRun ?: 0L
        fun part(section: String): String {
            val rows = snap.rows.filter { it.section == section }
            val up = rows.count { it.status == STATE_UP }
            val down = rows.count { it.status == STATE_DOWN }
            return "$section $up up, $down down" + if (rows.size > up + down) ", ${rows.size - up - down} unknown" else ""
        }
        return "Last probe run " + (if (run > 0) "${clock(run)} (${ago(i.now, run)})" else "not recorded") + " by the c3 API prober · " + SERVICE_SECTIONS.joinToString(" · ") { part(it.first) }
    }

    /** The Summary headline: "All up" only when nothing was left unread ([unread] rows), else plainly "Up". */
    fun verdictWord(t: Tone, unread: Int): String = when (t) { Tone.DOWN -> "Down"; Tone.WARN -> "Degraded"; Tone.UP -> if (unread == 0) "All up" else "Up"; Tone.UNKNOWN -> "Not read" }

    fun build(page: String, i: In): Board {
        if (page != SUMMARY) {
            val rows = areaRows(page, i)
            return Board(page, rows, counts(rows), stamp(page, i), label(page), toneOf(rows), if (page == WEBS || page == APPS) probeLine(i) else "")
        }
        val per = AREAS.associateWith { areaRows(it, i) }
        val all = per.values.flatten()
        val areas = AREAS.map { a ->
            val rows = per.getValue(a)
            val st = stamp(a, i)
            Row(areaRowId(a), a, toneOf(rows), label(a), countsText(counts(rows)), if (st.asOf > 0) clock(st.asOf) else "", AREAS_GROUP)
        }
        val problems = all.filter { it.tone == Tone.DOWN || it.tone == Tone.WARN }
            .sortedWith(compareBy<Row>({ it.tone.ordinal }, { AREAS.indexOf(it.page) }, { if (it.since > 0) it.since else Long.MAX_VALUE }, { it.title.lowercase() }))
        val shown = problems.take(MAX_PROBLEMS).map { it.copy(group = PROBLEMS_GROUP + if (problems.size > MAX_PROBLEMS) " ($MAX_PROBLEMS of ${problems.size})" else "", title = "${label(it.page)} · ${it.title}") }
        val tone = toneOf(all)
        return Board(SUMMARY, areas + shown, counts(all), stamp(SUMMARY, i), verdictWord(tone, all.count { it.tone == Tone.UNKNOWN }), tone, probeLine(i))
    }
}
