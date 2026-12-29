package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.C3Fmt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * #2248 Obsv > Health > Infra and Network, the pure half: headroom of each host against its declared floor and limits, the top consumers, the
 * culprit ranking, the mesh paths and the layer stack. Every figure is the one its source gave; a source that did not answer leaves the figure
 * null, which draws as "not read", never as zero and never as healthy.
 *
 *   /v2/health/hosts             per host load, CPU, IO wait, memory, disk, net, conntrack, their series, the declared disk floor
 *   /fleet/resources             per container CPU, memory against its limit, image / writable / volume bytes, run state
 *   /v2/health/services/history  restarts, OOM kills, state changes (and /v2/health/services/uptime their 24 h counts)
 *   /events                      deploys, CI runs, ops actions, alerts
 *   /v2/health/paths             every VM's pings of every other, public edge, mesh DNS, v6 listeners
 *   /security/wireguard, /v2/health/tls
 */
object HealthHeadroom {
    // ── sources ─────────────────────────────────────────────────────────────
    const val RESOURCES = "/fleet/resources"
    const val EVENTS = "/events?limit=300"
    const val PATHS = "/v2/health/paths"
    const val TLS = "/v2/health/tls"
    const val EDGE = "/v2/health/edge"
    fun hosts(hours: Int) = "/v2/health/hosts?hours=$hours"
    fun svcEvents(hours: Int) = "/v2/health/services/history?hours=$hours"

    fun infraSources(hours: Int) = listOf(hosts(hours), RESOURCES, EVENTS, svcEvents(hours), HealthBoard.SVC_UPTIME)
    fun networkSources() = listOf(PATHS, EDGE, HealthBoard.WIREGUARD, TLS, hosts(RANGES[1].first), HealthBoard.SVC_UPTIME, EVENTS)

    /** The time ranges of the filter row, in hours. */
    val RANGES = listOf(1 to "1 h", 24 to "24 h", 168 to "7 d", 720 to "30 d")

    // ── declared limits and remedies (build.json ui.sections[ops] ... ops_health_infra) ──

    data class Limits(val loadPerCore: Double = 1.5, val cpuPct: Double = 85.0, val memPct: Double = 90.0, val iowaitPct: Double = 20.0)

    /** A declared remedy: a link to the place where the fix is proposed or dispatched; {folder} and {name} are the suspect's. Never a host command. */
    data class Remedy(val label: String, val url: String)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun parse(t: String?): JsonElement? = t?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() }
    private fun JsonObject.prim(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }
    private fun JsonObject.s(k: String) = prim(k)?.contentOrNull.orEmpty()
    private fun JsonObject.d(k: String): Double? = prim(k)?.doubleOrNull
    private fun JsonObject.b(k: String): Boolean? = prim(k)?.booleanOrNull
    private fun JsonObject.o(k: String) = this[k] as? JsonObject
    private fun JsonObject.a(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun find(e: JsonElement?, id: String): JsonObject? = when (e) {
        is JsonObject -> if (e.s("id") == id) e else e.values.firstNotNullOfOrNull { find(it, id) }
        is JsonArray -> e.firstNotNullOfOrNull { find(it, id) }
        else -> null
    }

    fun limits(sections: JsonElement?): Limits {
        val l = find(sections, "ops_health_infra")?.o("limits") ?: return Limits()
        val d = Limits()
        return Limits(l.d("load_per_core") ?: d.loadPerCore, l.d("cpu_pct") ?: d.cpuPct, l.d("mem_pct") ?: d.memPct, l.d("iowait_pct") ?: d.iowaitPct)
    }

    fun remedies(sections: JsonElement?): List<Remedy> =
        find(sections, "ops_health_infra")?.a("remedies").orEmpty().map { Remedy(it.s("label"), it.s("url")) }.filter { it.label.isNotBlank() && it.url.startsWith("https://") }

    // ── levels ──────────────────────────────────────────────────────────────

    /** A state, always drawn as [icon] + [word]; the colour is only a second cue. */
    enum class Level(val icon: String, val word: String) { CRIT("\u26D4", "Critical"), SERIOUS("\u25C6", "Serious"), WARN("\u25B2", "Warning"), OK("\u2713", "Healthy"), HELD("\u23F8", "Idle"), UNREAD("?", "Not read") }

    fun worst(levels: List<Level>): Level = levels.filter { it != Level.UNREAD && it != Level.HELD }.minByOrNull { it.ordinal } ?: Level.UNREAD

    /** The level of a value against its limit: over it is critical, within 10 % under it serious, within 25 % a warning. */
    fun levelOf(value: Double?, limit: Double): Level = when {
        value == null || limit <= 0 -> Level.UNREAD
        value >= limit -> Level.CRIT
        value >= limit * 0.9 -> Level.SERIOUS
        value >= limit * 0.75 -> Level.WARN
        else -> Level.OK
    }

    /** Free space against its floor: under it is critical, within a quarter above it serious, within twice it a warning. */
    fun floorLevel(free: Double?, floor: Double): Level = when {
        free == null -> Level.UNREAD
        free < floor -> Level.CRIT
        free < floor * 1.25 -> Level.SERIOUS
        free < floor * 2 -> Level.WARN
        else -> Level.OK
    }

    // ── hosts ───────────────────────────────────────────────────────────────

    data class Point(val t: Long, val v: Double)

    data class Host(
        val vm: String, val alias: String, val reachable: Boolean?, val error: String, val cores: Double?, val load1: Double?, val load5: Double?, val load15: Double?,
        val cpu: Double?, val iowait: Double?, val netMbit: Double?, val conntrack: Double?, val conntrackMax: Double?,
        val memUsedGb: Double?, val memTotalGb: Double?, val diskUsedGb: Double?, val diskTotalGb: Double?, val floorGb: Double?,
        val series: Map<String, List<Point>>,
    ) {
        val diskFreeGb: Double? get() = if (diskUsedGb != null && diskTotalGb != null) diskTotalGb - diskUsedGb else null
        val loadPerCore: Double? get() = if (load1 != null && cores != null && cores > 0) load1 / cores else null
        val memPct: Double? get() = if (memUsedGb != null && memTotalGb != null && memTotalGb > 0) 100 * memUsedGb / memTotalGb else null
    }

    fun parseHosts(body: String?): List<Host>? {
        val o = parse(body) as? JsonObject ?: return null
        if (o["hosts"] !is JsonArray) return null
        return o.a("hosts").map { h ->
            val series = h.o("series")?.mapValues { (_, v) ->
                (v as? JsonArray).orEmpty().mapNotNull { p ->
                    val a = p as? JsonArray ?: return@mapNotNull null
                    val t = (a.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                    val x = (a.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                    Point(t.toLong() * 1000, x)
                }
            }.orEmpty()
            Host(
                h.s("vm"), h.s("alias").ifBlank { h.s("vm") }, h.b("reachable"), h.s("error"), h.d("cores"), h.d("load1"), h.d("load5"), h.d("load15"),
                h.d("cpu_pct"), h.d("iowait_pct"), h.d("net_mbit"), h.d("conntrack"), h.d("conntrack_max"),
                h.d("mem_used_mb")?.let { it / 1024 }, h.d("mem_total_mb")?.let { it / 1024 }, h.d("disk_used_bytes")?.let { it / 1e9 }, h.d("disk_total_bytes")?.let { it / 1e9 }, h.d("disk_floor_gb"),
                series,
            )
        }
    }

    /**
     * One headroom bar: [used] of [cap] with the declared floor or limit at [tick] (same units as [cap]; null = none declared). [text] is the figure,
     * "not read" without one.
     */
    data class Meter(val label: String, val text: String, val used: Double?, val cap: Double?, val tick: Double?, val level: Level) {
        val fraction: Float get() = if (used == null || cap == null || cap <= 0) 0f else (used / cap).toFloat().coerceIn(0f, 1f)
        val tickFraction: Float? get() = if (tick == null || cap == null || cap <= 0) null else (tick / cap).toFloat().coerceIn(0f, 1f)
    }

    private fun f1(v: Double) = C3Fmt.fixed(v, 1)
    const val NOT_READ = "not read"

    fun meters(h: Host, l: Limits): List<Meter> {
        val free = h.diskFreeGb
        val disk = when {
            free == null -> Level.UNREAD
            h.floorGb != null -> floorLevel(free, h.floorGb)
            else -> levelOf(h.diskUsedGb?.let { 100 * it / (h.diskTotalGb ?: it) }, HealthBoard.RESOURCE_WARN)
        }
        val lpc = h.loadPerCore
        return listOf(
            Meter("CPU", h.cpu?.let { "${f1(it)} %" } ?: NOT_READ, h.cpu, 100.0, l.cpuPct, levelOf(h.cpu, l.cpuPct)),
            Meter("Memory", if (h.memUsedGb != null && h.memTotalGb != null) "${f1(h.memUsedGb)} / ${f1(h.memTotalGb)} GB" else NOT_READ, h.memUsedGb, h.memTotalGb,
                h.memTotalGb?.let { it * l.memPct / 100 }, levelOf(h.memPct, l.memPct)),
            Meter("Disk", free?.let { "${f1(it)} GB free" + (h.floorGb?.let { f -> " (floor ${C3Fmt.fixed(f, 0)})" } ?: "") } ?: NOT_READ, h.diskUsedGb, h.diskTotalGb,
                if (h.floorGb != null && h.diskTotalGb != null) h.diskTotalGb - h.floorGb else null, disk),
            Meter("Load/core", lpc?.let { C3Fmt.fixed(it, 2) } ?: NOT_READ, lpc, l.loadPerCore * 2, l.loadPerCore, levelOf(lpc, l.loadPerCore)),
        )
    }

    /** A host's state: unreachable is critical, else the worst of its bars; nothing read is "Not read". */
    fun status(h: Host, l: Limits): Level = if (h.reachable == false) Level.CRIT else worst(meters(h, l).map { it.level })

    /** A value beyond its floor or limit: [metric] is the series it is told by, [floor] true when under the limit is the fault. */
    data class Crossing(val vm: String, val alias: String, val metric: String, val label: String, val value: Double, val limit: Double, val floor: Boolean)

    fun crossings(h: Host, l: Limits): List<Crossing> = buildList {
        val lpc = h.loadPerCore
        if (lpc != null && lpc > l.loadPerCore) add(Crossing(h.vm, h.alias, "load", "Load per core", lpc, l.loadPerCore, false))
        val free = h.diskFreeGb
        if (free != null && h.floorGb != null && free < h.floorGb) add(Crossing(h.vm, h.alias, "disk_free_gb", "Disk free GB", free, h.floorGb, true))
        val mem = h.memPct
        if (mem != null && mem > l.memPct) add(Crossing(h.vm, h.alias, "mem_gb", "Memory %", mem, l.memPct, false))
        val cpu = h.cpu
        if (cpu != null && cpu > l.cpuPct) add(Crossing(h.vm, h.alias, "cpu", "CPU %", cpu, l.cpuPct, false))
        val io = h.iowait
        if (io != null && io > l.iowaitPct) add(Crossing(h.vm, h.alias, "iowait", "IO wait %", io, l.iowaitPct, false))
    }

    /** The incident of the fleet in one line per host past a floor or limit. */
    fun incident(h: Host, l: Limits): String = crossings(h, l).joinToString(", ") { c ->
        when (c.metric) {
            "load" -> "load ${h.load1?.let { f1(it) } ?: "?"} on ${C3Fmt.fixed(h.cores ?: 0.0, 0)} cores"
            "disk_free_gb" -> "disk ${f1(c.value)} GB free (floor ${C3Fmt.fixed(c.limit, 0)} GB)"
            else -> "${c.label} ${f1(c.value)} (limit ${f1(c.limit)})"
        }
    }

    /** Hosts in the warning or serious band that crossed nothing. */
    fun warnings(hosts: List<Host>, l: Limits): List<Host> = hosts.filter { crossings(it, l).isEmpty() && status(it, l).let { s -> s == Level.WARN || s == Level.SERIOUS } }

    /** Every path that is lost or failing, as "from -> to (family)". */
    fun brokenPaths(paths: Paths?, alias: (String) -> String): List<String> = paths?.sources.orEmpty().filter { it.reachable }.flatMap { s ->
        s.hits.filter { (it.lossPct ?: 0.0) > 0 }.map { "${alias(s.vm)} \u2192 ${alias(it.to)} (${if (it.family == "v6") "IPv6" else "IPv4"}, ${C3Fmt.fixed(it.lossPct ?: 0.0, 0)} % lost)" } +
            listOfNotNull(publicCell(s).takeIf { it.level == Level.CRIT }?.let { "${alias(s.vm)} \u2192 public edge (${s.publicHttp})" })
    }

    /** A series in the unit its chart is told in: load per core divides by the cores (unchanged when they are unknown). */
    fun chartSeries(metric: String, h: Host): List<Point> {
        val raw = h.series[metric].orEmpty()
        val cores = h.cores
        return if (metric == "load" && cores != null && cores > 0) raw.map { Point(it.t, it.v / cores) } else raw
    }

    fun chartLimit(metric: String, h: Host, l: Limits): Double? = if (metric == "load" && h.cores != null && h.cores > 0) l.loadPerCore else seriesLimit(metric, h, l)

    /** The current value of a chart with what it is measured against. */
    fun chartNow(metric: String, h: Host): String {
        val now = chartSeries(metric, h).lastOrNull()?.v ?: return "no data"
        return when (metric) {
            "mem_gb" -> "${f1(now)}" + (h.memTotalGb?.let { " / ${f1(it)}" } ?: "") + " GB"
            "disk_free_gb" -> f1(now) + (h.floorGb?.let { " (floor ${C3Fmt.fixed(it, 0)})" } ?: "")
            "load" -> C3Fmt.fixed(now, 2) + (h.load1?.let { " (load ${f1(it)})" } ?: "")
            "cpu", "iowait", "conntrack_pct" -> "${f1(now)} %"
            else -> f1(now)
        }
    }

    /** The declared floor or limit in the units of a series (null = none). */
    fun seriesLimit(metric: String, h: Host, l: Limits): Double? = when (metric) {
        "load" -> h.cores?.let { it * l.loadPerCore }
        "disk_free_gb" -> h.floorGb
        "mem_gb" -> h.memTotalGb?.let { it * l.memPct / 100 }
        "cpu" -> l.cpuPct
        "iowait" -> l.iowaitPct
        else -> null
    }

    /** The charts of Host detail, one axis each: series key to title. */
    val CHARTS = listOf("cpu" to "CPU %", "load" to "Load per core", "mem_gb" to "Memory used GB", "disk_free_gb" to "Disk free GB", "iowait" to "IO wait %", "net_mbit" to "Network Mbit/s", "conntrack_pct" to "Conntrack % of max")

    /** The series of the worst thing about a host: its first crossing, else the fullest bar. */
    fun worstSeries(h: Host, l: Limits): String = crossings(h, l).firstOrNull()?.metric
        ?: meters(h, l).filter { it.level != Level.UNREAD }.minByOrNull { it.level.ordinal }?.let { mapOf("CPU" to "cpu", "Memory" to "mem_gb", "Disk" to "disk_free_gb", "Load/core" to "load")[it.label] }
        ?: "cpu"

    /** The last run of samples beyond the limit as [start, end] ms; null when no sample is beyond it. */
    fun window(series: List<Point>, limit: Double, floor: Boolean): Pair<Long, Long>? {
        fun beyond(p: Point) = if (floor) p.v < limit else p.v > limit
        val end = series.indexOfLast(::beyond)
        if (end < 0) return null
        var start = end
        while (start > 0 && beyond(series[start - 1])) start--
        return series[start].t to series[end].t
    }

    // ── consumers ───────────────────────────────────────────────────────────

    data class Consumer(
        val vm: String, val alias: String, val name: String, val state: String, val running: Boolean, val cpu: Double?, val memMb: Double?, val limitMb: Double?,
        val imageGb: Double?, val writableGb: Double?, val volumeGb: Double?, val image: String, val restarts: Int?, val ooms: Int?, val onDemand: Boolean,
    ) {
        val memOverLimit: Boolean get() = memMb != null && limitMb != null && memMb >= limitMb * 0.95
        val diskGb: Double get() = (imageGb ?: 0.0) + (writableGb ?: 0.0) + (volumeGb ?: 0.0)
        /** A row worth a look: at its memory limit, OOM-killed, restarting, or an on-demand service that is running. */
        val hot: Boolean get() = memOverLimit || (ooms ?: 0) > 0 || (restarts ?: 0) >= HealthBoard.RESTART_WARN || (onDemand && running)
        val onDemandWord: String get() = if (!onDemand) "" else if (running) "on demand, running" else "on demand, stopped"
    }

    /**
     * The containers of every VM with the 24 h restarts and OOM kills of [uptime]; a limit at the VM's own memory is "no limit". [onDemand] names the
     * declared on-demand containers (data/container_lifecycle.json). null when the resources answer is not readable.
     */
    fun consumers(resources: String?, uptime: String?, onDemand: Set<String>): List<Consumer>? {
        val o = parse(resources) as? JsonObject ?: return null
        if (o["vms"] !is JsonArray) return null
        val up = uptime?.let { HealthBoard.parseSvcUptime(it) }.orEmpty()
        return o.a("vms").flatMap { v ->
            val vm = v.s("vm"); val alias = v.s("alias").ifBlank { vm }
            val total = v.d("mem_total_bytes")
            v.a("containers").map { c ->
                val name = c.s("name")
                val u = up.firstOrNull { it.name == name && (it.vm == vm || it.vm == alias) }
                val lim = c.d("mem_limit_bytes")?.takeIf { total == null || it < total * 0.95 }
                Consumer(vm, alias, name, c.s("state"), c.s("run") == "running", c.d("cpu_pct"), c.d("mem_bytes")?.let { it / 1048576 }, lim?.let { it / 1048576 },
                    c.d("image_bytes")?.let { it / 1e9 }, c.d("writable_bytes")?.let { it / 1e9 }, c.d("volume_bytes")?.let { it / 1e9 }, c.s("image"),
                    u?.restarts, u?.ooms, name in onDemand || c.s("state").contains("on-demand"))
            }
        }
    }

    enum class Sort(val label: String) { NAME("Container"), CPU("CPU %"), MEM("Mem / limit"), DISK("Disk GB"), RESTARTS("Restarts"), OOM("OOM") }

    fun sorted(rows: List<Consumer>, by: Sort): List<Consumer> = when (by) {
        Sort.NAME -> rows.sortedBy { it.name }
        Sort.CPU -> rows.sortedByDescending { it.cpu ?: -1.0 }
        Sort.MEM -> rows.sortedByDescending { it.memMb ?: -1.0 }
        Sort.DISK -> rows.sortedByDescending { it.diskGb }
        Sort.RESTARTS -> rows.sortedByDescending { it.restarts ?: -1 }
        Sort.OOM -> rows.sortedByDescending { it.ooms ?: -1 }
    }

    data class Owner(val label: String, val gb: Double, val reclaimable: Boolean = false)

    /**
     * What fills a VM's disk: each image once, the writable layers, each container's named volumes, and the rest of the used space (system, logs, build
     * cache, images nothing runs). Images of containers that are not running are listed as reclaimable.
     */
    fun diskByOwner(host: Host, rows: List<Consumer>): List<Owner> {
        val mine = rows.filter { it.vm == host.vm || it.alias == host.alias }
        val images = mine.filter { it.imageGb != null }.groupBy { it.image }.map { (_, cs) -> (cs.first().imageGb ?: 0.0) to cs.none { it.running } }
        val vols = mine.filter { (it.volumeGb ?: 0.0) > 0 }.map { Owner("Volumes: ${it.name}", it.volumeGb ?: 0.0) }.sortedByDescending { it.gb }
        val writable = mine.sumOf { it.writableGb ?: 0.0 }
        val used = host.diskUsedGb
        val out = mutableListOf(
            Owner("Images in use (${images.count { !it.second }})", images.filter { !it.second }.sumOf { it.first }),
            Owner("Images of stopped containers (${images.count { it.second }})", images.filter { it.second }.sumOf { it.first }, reclaimable = true),
            Owner("Containers' writable layers", writable),
        )
        out += vols
        if (used != null) out += Owner("System, logs, cache and the rest", (used - out.sumOf { it.gb }).coerceAtLeast(0.0))
        return out.filter { it.gb >= 0.05 }
    }

    // ── change events ───────────────────────────────────────────────────────

    /** One change: [kind] deploy | ci | ops | alert | restart | oom | state..., [name] the container it names ("" = none). */
    data class Event(val t: Long, val kind: String, val vm: String, val name: String, val text: String, val source: String)

    fun iso(s: String): Long {
        val t = s.trim().replace(' ', 'T')
        val zoned = if (t.endsWith("Z") || Regex("[+-]\\d\\d:?\\d\\d$").containsMatchIn(t)) t else t + "Z"
        return runCatching { kotlin.time.Instant.parse(zoned).toEpochMilliseconds() }.getOrDefault(0L)
    }

    fun events(timeline: String?, services: String?): List<Event> {
        val a = (parse(timeline) as? JsonObject)?.a("events").orEmpty().map { e ->
            val d = e.o("detail")
            Event(iso(e.s("ts")), e.s("type"), d?.s("vm").orEmpty(), d?.s("service").orEmpty().ifBlank { d?.s("target").orEmpty() }, e.s("summary"), "events")
        }
        val b = (parse(services) as? JsonObject)?.a("events").orEmpty().map { e ->
            val kind = if (e.b("oom_killed") == true) "oom" else e.s("kind")
            Event(iso(e.s("ts")), kind, e.s("vm"), e.s("name"), listOf(e.s("name"), kind, e.s("detail")).filter { it.isNotBlank() }.joinToString(" "), "container history")
        }
        return (a + b).filter { it.t > 0 }.sortedBy { it.t }
    }

    /** Deploy waves: the deploy and CI events, those within 15 minutes of each other as one band. */
    fun waves(events: List<Event>): List<Pair<Long, Long>> {
        val out = mutableListOf<Pair<Long, Long>>()
        events.filter { it.kind == "deploy" || it.kind == "ci" }.sortedBy { it.t }.forEach { e ->
            val last = out.lastOrNull()
            if (last != null && e.t - last.second <= 900_000) out[out.size - 1] = last.first to e.t else out += e.t to e.t
        }
        return out
    }

    // ── the culprit profiler ────────────────────────────────────────────────

    /** A ranked suspect: [score] 0..100 from its [share] of the resource, the change events that name it and how they overlap the anomaly window. */
    data class Suspect(val name: String, val score: Int, val share: Double, val change: Double, val overlap: Double, val evidence: List<String>)

    data class Profile(val crossing: Crossing, val window: Pair<Long, Long>?, val suspects: List<Suspect>, val trail: List<Event>)

    private const val LEAD_MS = 1_800_000L
    private const val SHARE_W = 0.6
    private const val CHANGE_W = 0.25
    private const val OVERLAP_W = 0.15

    fun score(share: Double, change: Double, overlap: Double): Int = (100 * (SHARE_W * share.coerceIn(0.0, 1.0) + CHANGE_W * change + OVERLAP_W * overlap)).toInt()

    /**
     * The suspects of one crossing: every container of the host with its share of the crossed resource, raised by change events naming it in the window
     * (or the half hour before), and the deploy wave itself when one fell in the window. Without a window (no series yet) "now" stands for it.
     */
    fun profile(c: Crossing, host: Host, rows: List<Consumer>, events: List<Event>, limits: Limits, now: Long): Profile {
        val limit = seriesLimit(c.metric, host, limits)
        val win = if (limit == null) null else window(host.series[c.metric].orEmpty(), limit, c.floor)
        val (from, to) = win ?: (now - LEAD_MS to now)
        val trail = events.filter { it.t in (from - LEAD_MS)..(to + 60_000) && (it.vm.isBlank() || it.vm == host.vm || it.vm == host.alias) }
        val mine = rows.filter { it.vm == host.vm || it.alias == host.alias }
        fun weight(r: Consumer): Double? = when (c.metric) {
            "disk_free_gb" -> r.diskGb.takeIf { it > 0 }
            "mem_gb" -> r.memMb
            else -> r.cpu
        }
        val total = when (c.metric) {
            "disk_free_gb" -> host.diskUsedGb
            "mem_gb" -> host.memUsedGb?.let { it * 1024 }
            else -> maxOf(mine.sumOf { it.cpu ?: 0.0 }, 100.0 * (host.cores ?: 1.0) * 0.5)
        }
        val containers = mine.mapNotNull { r ->
            val w = weight(r) ?: return@mapNotNull null
            val share = if (total != null && total > 0) (w / total).coerceIn(0.0, 1.0) else 0.0
            val named = trail.filter { e -> e.name == r.name || (r.name.length > 3 && e.text.contains(r.name)) }
            val change = if (named.isEmpty()) 0.0 else 1.0
            val overlap = when { named.any { it.t in from..to } -> 1.0; named.isNotEmpty() -> 0.5; else -> 0.0 }
            if (share < 0.02 && named.isEmpty()) return@mapNotNull null
            val unit = when (c.metric) { "disk_free_gb" -> "${f1(w)} GB on disk"; "mem_gb" -> "${C3Fmt.fixed(w, 0)} MB memory"; else -> "${f1(w)} % CPU" }
            Suspect(r.name, score(share, change, overlap), share, change, overlap, buildList {
                add("$unit, ${C3Fmt.fixed(share * 100, 0)} % of the host's")
                if (r.onDemand && r.running) add("declared on demand, running now")
                if (r.memOverLimit) add("at its memory limit")
                if ((r.ooms ?: 0) > 0) add("${r.ooms} OOM kills in 24 h")
                if ((r.restarts ?: 0) > 0) add("${r.restarts} restarts in 24 h")
                named.takeLast(3).forEach { add("${HealthBoard.clock(it.t)} ${it.kind}: ${it.text.take(80)}") }
            })
        }
        val inWindow = trail.filter { (it.kind == "deploy" || it.kind == "ci") && it.t >= from - LEAD_MS }
        val wave = if (inWindow.isEmpty()) emptyList() else {
            val share = (inWindow.size / 20.0).coerceAtMost(1.0)
            listOf(Suspect("deploy wave", score(share, 1.0, if (inWindow.any { it.t in from..to }) 1.0 else 0.5), share, 1.0, 1.0,
                listOf("${inWindow.size} deploy and CI events from ${HealthBoard.clock(inWindow.first().t)} to ${HealthBoard.clock(inWindow.last().t)}")))
        }
        return Profile(c, win, (containers + wave).sortedWith(compareByDescending<Suspect> { it.score }.thenBy { it.name }).take(8), trail)
    }

    /** The evidence of a profile as the text a ticket takes. */
    fun report(p: Profile): String = buildString {
        append("${p.crossing.alias}: ${p.crossing.label} ${f1(p.crossing.value)} (${if (p.crossing.floor) "floor" else "limit"} ${f1(p.crossing.limit)})\n")
        p.window?.let { append("Window ${HealthBoard.clock(it.first)} to ${HealthBoard.clock(it.second)}\n") }
        p.suspects.forEachIndexed { i, s -> append("${i + 1}. ${s.name} (${s.score}): ${s.evidence.joinToString("; ")}\n") }
        p.trail.takeLast(20).forEach { append("${HealthBoard.clock(it.t)} ${it.kind} ${it.text} [${it.source}]\n") }
    }

    // ── network: paths ──────────────────────────────────────────────────────

    data class Hit(val to: String, val family: String, val lossPct: Double?, val rttMs: Double?)
    data class Source(val vm: String, val reachable: Boolean, val hits: List<Hit>, val publicMs: Double?, val publicHttp: Int?, val dnsMs: Double?, val shim: Int?)
    data class Paths(val at: String, val reason: String, val sources: List<Source>, val devices: List<Device> = emptyList())
    /** A declared device as the hub probed it: a sleeping phone answers nothing, which is not a broken mesh path. */
    data class Device(val id: String, val from: String, val lossPct: Double?, val rttMs: Double?)

    fun parsePaths(body: String?): Paths? {
        val o = parse(body) as? JsonObject ?: return null
        if (o["sources"] !is JsonArray) return null
        return Paths(o.s("at"), o.s("reason"), o.a("sources").map { s ->
            Source(s.s("vm"), s.b("reachable") != false, s.a("peers").map { Hit(it.s("to"), it.s("family"), it.d("loss_pct"), it.d("rtt_ms")) },
                s.d("public_ms"), s.d("public_http")?.toInt(), s.d("dns_ms"), s.d("shim_listeners")?.toInt())
        }, o.a("devices").map { Device(it.s("id"), it.s("from"), it.d("loss_pct"), it.d("rtt_ms")) })
    }

    /** One cell of the path matrix: its figure and its state (loss is marked, an unread pair is "?"). */
    data class Cell(val text: String, val level: Level, val rttMs: Double?)

    fun cell(s: Source, to: String, family: String): Cell {
        if (!s.reachable) return Cell("?", Level.UNREAD, null)
        val h = s.hits.firstOrNull { it.to == to && it.family == family } ?: return Cell("?", Level.UNREAD, null)
        val loss = h.lossPct
        return when {
            loss == null -> Cell("?", Level.UNREAD, null)
            loss >= 100 -> Cell("\u2715", Level.CRIT, null)
            loss > 0 -> Cell("${C3Fmt.fixed(h.rttMs ?: 0.0, 0)} \u25B2${C3Fmt.fixed(loss, 0)}%", Level.WARN, h.rttMs)
            else -> Cell(h.rttMs?.let { if (it < 10) f1(it) else C3Fmt.fixed(it, 0) } ?: "?", Level.OK, h.rttMs)
        }
    }

    /** The public edge as a source saw it: no HTTP answer is down, 5xx a fault of the edge or what is behind it. */
    fun publicCell(s: Source): Cell = when {
        !s.reachable || s.publicHttp == null -> Cell("?", Level.UNREAD, null)
        s.publicHttp == 0 -> Cell("\u2715", Level.CRIT, null)
        s.publicHttp >= 500 -> Cell("\u25B2 ${s.publicHttp}", Level.CRIT, s.publicMs)
        else -> Cell(s.publicMs?.let { C3Fmt.fixed(it, 0) } ?: "?", Level.OK, s.publicMs)
    }

    fun deviceText(d: Device): String = when {
        d.lossPct == null -> "not read"
        d.lossPct >= 100 -> "no answer"
        else -> d.rttMs?.let { "${f1(it)} ms" + if (d.lossPct > 0) ", ${C3Fmt.fixed(d.lossPct, 0)} % lost" else "" } ?: "not read"
    }

    /** The edge's status codes of the last window (GET /v2/health/edge); [worst] is the host with the most 5xx, "" when none failed. */
    data class Edge(val windowMin: Int, val total: Long, val s4xx: Long, val s5xx: Long, val worst: String, val worst5xx: Long) {
        val pct5xx: Double get() = if (total > 0) 100.0 * s5xx / total else 0.0
        fun line(): String = "$s5xx 5xx and $s4xx 4xx of $total requests in $windowMin min" + if (worst.isBlank()) "" else ", most 5xx $worst ($worst5xx)"
    }

    fun parseEdge(body: String?): Edge? {
        val s = (parse(body) as? JsonObject)?.o("status") ?: return null
        val total = s.d("total")?.toLong() ?: return null
        val top = s.a("hosts").firstOrNull()?.takeIf { (it.d("s5xx") ?: 0.0) > 0 }
        return Edge(((s.d("window_s") ?: 0.0) / 60).toInt(), total, s.d("s4xx")?.toLong() ?: 0, s.d("s5xx")?.toLong() ?: 0, top?.s("host").orEmpty(), top?.d("s5xx")?.toLong() ?: 0)
    }

    // ── network: the layer stack ────────────────────────────────────────────

    data class Layer(val name: String, val detail: String, val value: String, val level: Level)

    /** Bottom-up like the OSI stack. A layer whose source did not answer says "not read". */
    fun layers(wg: List<NetLive.WgVm>?, hosts: List<Host>?, paths: Paths?, tls: String?, uptime: String?, edge: String? = null): List<Layer> {
        fun unread(name: String, why: String) = Layer(name, why, NOT_READ, Level.UNREAD)
        val peers = wg.orEmpty().flatMap { it.peers }
        val fresh = peers.count { p -> NetLive.handshakeAgeS(p.latestHandshake).let { it != null && it <= HealthBoard.HANDSHAKE_FRESH_S } }
        val ct = hosts.orEmpty().mapNotNull { h -> if (h.conntrack != null && h.conntrackMax != null && h.conntrackMax > 0) h to 100 * h.conntrack / h.conntrackMax else null }.maxByOrNull { it.second }
        val sources = paths?.sources.orEmpty().filter { it.reachable }
        val dns = sources.mapNotNull { it.dnsMs }
        val shim = sources.mapNotNull { s -> s.shim?.let { s.vm to it } }
        val pub = sources.filter { it.publicHttp != null }
        val pubBad = pub.filter { it.publicHttp == 0 || (it.publicHttp ?: 0) >= 500 }
        val codes = parseEdge(edge)
        val codeLevel = when { codes == null -> Level.OK; codes.pct5xx >= 20 -> Level.CRIT; codes.pct5xx >= 5 -> Level.WARN; else -> Level.OK }
        val certs = (parse(tls) as? JsonObject)?.a("hosts")
        val soonest = certs.orEmpty().mapNotNull { r -> r.d("days_left")?.let { r.s("host") to it } }.minByOrNull { it.second }
        val auth = uptime?.let { HealthBoard.parseSvcUptime(it) }?.firstOrNull { it.name == "authelia" }
        return listOf(
            if (wg == null || peers.isEmpty()) unread("WireGuard", "the hubs' peers were not read")
            else Layer("WireGuard", "$fresh of ${peers.size} peers with a handshake within ${HealthBoard.HANDSHAKE_FRESH_S / 60} min", "$fresh/${peers.size}", if (fresh == 0) Level.CRIT else Level.OK),
            if (ct == null) unread("NAT64 \u00B7 conntrack", "no host gave its connection table")
            else Layer("NAT64 \u00B7 conntrack", "fullest: ${ct.first.alias}, ${C3Fmt.fixed(ct.first.conntrack ?: 0.0, 0)} of ${C3Fmt.fixed(ct.first.conntrackMax ?: 0.0, 0)}", "${C3Fmt.fixed(ct.second, 0)} %", levelOf(ct.second, 90.0)),
            if (dns.isEmpty()) unread("DNS \u00B7 Hickory", "no source measured a mesh DNS query")
            else Layer("DNS \u00B7 Hickory", "mesh query time over ${dns.size} of ${sources.size} sources, slowest ${C3Fmt.fixed(dns.max(), 0)} ms", "${C3Fmt.fixed(dns.max(), 0)} ms",
                if (dns.size < sources.size) Level.WARN else levelOf(dns.max(), 200.0)),
            if (shim.isEmpty()) unread("Mesh v6 shim", "no source listed its v6 mesh listeners")
            else Layer("Mesh v6 shim", shim.joinToString(", ") { "${it.first} ${it.second}" } + " listeners on the v6 mesh", "${shim.sumOf { it.second }}",
                if (shim.any { it.second == 0 }) Level.WARN else Level.OK),
            if (pub.isEmpty() && codes == null) unread("Edge \u00B7 Caddy / Cloudflare", "no source probed the public edge")
            else if (pub.isEmpty()) Layer("Edge \u00B7 Caddy / Cloudflare", codes!!.line(), "${C3Fmt.fixed(codes.pct5xx, 1)} % 5xx", codeLevel)
            else Layer("Edge \u00B7 Caddy / Cloudflare", (if (pubBad.isEmpty()) "${pub.size} sources answered" else "failing from ${pubBad.joinToString(", ") { "${it.vm} (${it.publicHttp})" }}") + codes?.let { "; ${it.line()}" }.orEmpty(),
                "${pub.size - pubBad.size}/${pub.size}", if (pubBad.isEmpty()) codeLevel else Level.CRIT),
            if (soonest == null) unread("TLS", "certificate expiry was not read")
            else Layer("TLS", "next expiry: ${soonest.first}", "${C3Fmt.fixed(soonest.second, 0)} d",
                if (soonest.second <= HealthBoard.TLS_WARN_DAYS) Level.CRIT else if (soonest.second <= 21) Level.WARN else Level.OK),
            if (auth == null) unread("SSO \u00B7 Authelia", "authelia's container history was not read")
            else Layer("SSO \u00B7 Authelia", "${auth.state}, ${auth.restarts} restarts and ${auth.ooms} OOM kills in 24 h", "${auth.ooms} OOM",
                if (auth.state != "running") Level.CRIT else if (auth.ooms > 0 || auth.restarts >= HealthBoard.RESTART_WARN) Level.WARN else Level.OK),
        )
    }

    // ── network: the path profiler ──────────────────────────────────────────

    /** One hop of a probed path: [ms] null when it was not timed; [ok] null when it was not reached. */
    data class Hop(val name: String, val detail: String, val ms: Long?, val ok: Boolean?)

    val HOPS = listOf("DNS", "TCP 443", "TLS", "Edge \u2192 mesh", "Service")

    /** The hops of one path after the first failure: every later one is "not reached". */
    fun cutAfterFailure(hops: List<Hop>): List<Hop> {
        val first = hops.indexOfFirst { it.ok == false }
        return if (first < 0) hops else hops.mapIndexed { i, h -> if (i <= first) h else Hop(h.name, "not reached", null, null) }
    }

    /** The HTTP status as the two last hops: a gateway error is the edge failing to reach the mesh, another 5xx the service's own. */
    fun httpHops(status: Int?, error: String, ms: Long?): List<Hop> = when {
        status == null -> listOf(Hop(HOPS[3], error.ifBlank { "no HTTP answer" }, ms, false), Hop(HOPS[4], "not reached", null, null))
        status in 502..504 -> listOf(Hop(HOPS[3], "the edge answered $status: it did not reach the service over the mesh", ms, false), Hop(HOPS[4], "not reached", null, null))
        else -> listOf(Hop(HOPS[3], "the edge answered", ms, true), Hop(HOPS[4], "HTTP $status", null, status < 500))
    }

    /** Suspects of a failing path: the change events of the last two hours naming the host's first label or a deploy, newest weighing most. */
    fun pathSuspects(host: String, events: List<Event>, now: Long, window: Long = 7_200_000L): List<Suspect> {
        val label = host.substringBefore('.').removePrefix("c3-")
        return events.filter { it.t in (now - window)..now }.groupBy { it.name.ifBlank { it.kind } }.map { (name, es) ->
            val named = es.any { it.name.isNotBlank() && (it.name.contains(label) || it.text.contains(label)) }
            val recency = 1.0 - (now - es.maxOf { it.t }).toDouble() / window
            val share = if (named) 1.0 else if (es.any { it.kind == "oom" || it.kind == "gone" }) 0.5 else 0.2
            Suspect(name, score(share, 1.0, recency), share, 1.0, recency, es.takeLast(3).map { "${HealthBoard.clock(it.t)} ${it.kind}: ${it.text.take(80)}" })
        }.sortedWith(compareByDescending<Suspect> { it.score }.thenBy { it.name }).take(5)
    }
}
