package com.diegonmarcos.superapp.appstore

import org.json.JSONObject
import java.util.Locale

/**
 * #2141 THE DRIVE PAGE'S MODEL: the Processes table (one row per app: phone apps and the fleet's cloud containers), its sort and its two
 * filter segments, and the Overview tiles. Pure (text and numbers in, rows out), so the JVM suite runs the exact rules the phone runs.
 *
 * REAL VALUES ONLY. Every figure is a [Cell]: a value, or `needs <grant>` (the number exists but this phone has not been given what reads
 * it: usage access, the ADB owner channel), or not applicable. Never a zero standing in for either; a cell without a value sinks to the
 * bottom of every sort, whichever the direction, and the sentence in it says what to grant.
 */
internal object DriveModel {
    enum class Kind(val label: String) { CLOUD("Cloud"), PHONE("Phone") }
    enum class Run(val label: String) { RUNNING("Running"), IDLE("Idle") }

    /** One figure of a row: [v] when read, else [needs] names the missing grant, else (both null) it does not apply to this row. */
    class Cell<T : Comparable<T>>(val v: T? = null, val needs: String? = null) {
        val known get() = v != null
        companion object {
            fun <T : Comparable<T>> of(v: T?): Cell<T> = Cell(v)
            fun <T : Comparable<T>> needs(grant: String): Cell<T> = Cell(null, grant)
            fun <T : Comparable<T>> na(): Cell<T> = Cell()
        }
    }

    class Row(
        val id: String,
        val name: String,
        val kind: Kind,
        /** cloud: the VM it runs on; phone: the package name */
        val where: String,
        /** a fleet app (declared in the constellation, or a cloud container of the fleet) vs any other installed app */
        val fleet: Boolean,
        val run: Cell<Run>,
        /** the precise state word: "running", "exited", "stopped (on-demand)", "idle", ... */
        val stateText: String,
        val total: Cell<Long>,
        /** phone: the APK; cloud: the image layers */
        val apk: Cell<Long>,
        val data: Cell<Long>,
        val cache: Cell<Long>,
        val memory: Cell<Long>,
        /** "PSS" or "RSS" (phone), "docker" (cloud): which measure [memory] is */
        val memBasis: String,
        /** percent of one core's share as the source reports it (docker's CPU %, top's %CPU) */
        val cpu: Cell<Double>,
        /** epoch ms the phone app was last in the foreground (UsageStats) */
        val lastUsed: Cell<Long>,
        val note: String = "",
    )

    enum class Column(val label: String, val numeric: Boolean) {
        NAME("Name", false), TYPE("Type", false), STATE("State", false), TOTAL("Storage", true), APK("APK / image", true), DATA("Data", true),
        CACHE("Cache", true), MEMORY("Memory", true), CPU("CPU %", true), LAST_USED("Last used", true);
    }

    enum class RunFilter(val label: String) { ALL("All"), RUNNING("Running"), IDLE("Idle") }
    enum class KindFilter(val label: String) { ALL("All"), CLOUD("Cloud"), PHONE("Phone") }

    /** The sort key of [r] under [c]; null = no value (needs a grant / not applicable) and it sinks. */
    private fun key(r: Row, c: Column): Comparable<*>? = when (c) {
        Column.NAME -> r.name.lowercase(Locale.ROOT)
        Column.TYPE -> r.kind.ordinal
        Column.STATE -> r.run.v?.ordinal
        Column.TOTAL -> r.total.v
        Column.APK -> r.apk.v
        Column.DATA -> r.data.v
        Column.CACHE -> r.cache.v
        Column.MEMORY -> r.memory.v
        Column.CPU -> r.cpu.v
        Column.LAST_USED -> r.lastUsed.v
    }

    /** [rows] ordered by [column], ascending or descending; rows without a value always sink to the bottom; ties break by name. */
    fun sort(rows: List<Row>, column: Column, descending: Boolean): List<Row> {
        val known = rows.filter { key(it, column) != null }
        val unknown = rows.filter { key(it, column) == null }.sortedBy { it.name.lowercase(Locale.ROOT) }
        @Suppress("UNCHECKED_CAST")
        val cmp = Comparator<Row> { a, b -> (key(a, column) as Comparable<Any>).compareTo(key(b, column)!!) }
            .let { if (descending) it.reversed() else it }.thenBy { it.name.lowercase(Locale.ROOT) }
        return known.sortedWith(cmp) + unknown
    }

    /** The two segments and the phone scope. A row whose state is unknown (needs a grant) is in All only. */
    fun filter(rows: List<Row>, run: RunFilter, kind: KindFilter, phoneFleetOnly: Boolean = false, query: String = ""): List<Row> {
        val q = query.trim().lowercase(Locale.ROOT)
        return rows.filter { r ->
            (run == RunFilter.ALL || r.run.v == (if (run == RunFilter.RUNNING) Run.RUNNING else Run.IDLE)) &&
                (kind == KindFilter.ALL || r.kind == (if (kind == KindFilter.CLOUD) Kind.CLOUD else Kind.PHONE)) &&
                !(phoneFleetOnly && r.kind == Kind.PHONE && !r.fleet) &&
                (q.isEmpty() || r.name.lowercase(Locale.ROOT).contains(q) || r.where.lowercase(Locale.ROOT).contains(q))
        }
    }

    /** What the table shows for [rows] under the controls: filtered, then sorted. */
    fun view(rows: List<Row>, run: RunFilter, kind: KindFilter, column: Column, descending: Boolean, phoneFleetOnly: Boolean = false, query: String = ""): List<Row> =
        sort(filter(rows, run, kind, phoneFleetOnly, query), column, descending)

    // ── how a cell prints ───────────────────────────────────────────────────

    const val DASH = "—"

    fun bytes(b: Long): String = when {
        b < 1024 -> "$b B"
        b < 1024L * 1024 -> "${b / 1024} KB"
        b < 1024L * 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", b / 1048576.0)
        else -> String.format(Locale.ROOT, "%.2f GB", b / 1073741824.0)
    }

    fun percent(p: Double): String = String.format(Locale.ROOT, "%.1f %%", p)

    fun <T : Comparable<T>> text(c: Cell<T>, fmt: (T) -> String): String = c.v?.let(fmt) ?: c.needs?.let { "needs $it" } ?: DASH

    fun cellText(r: Row, c: Column, now: Long, tz: java.util.TimeZone = java.util.TimeZone.getDefault()): String = when (c) {
        Column.NAME -> r.name
        Column.TYPE -> r.kind.label
        Column.STATE -> r.run.v?.let { if (r.stateText.isBlank() || r.stateText.equals(it.label, true)) it.label else "${it.label} · ${r.stateText}" }
            ?: r.run.needs?.let { "needs $it" } ?: r.stateText.ifBlank { DASH }
        Column.TOTAL -> text(r.total, ::bytes)
        Column.APK -> text(r.apk, ::bytes)
        Column.DATA -> text(r.data, ::bytes)
        Column.CACHE -> text(r.cache, ::bytes)
        Column.MEMORY -> text(r.memory) { bytes(it) + if (r.memBasis.isBlank()) "" else " ${r.memBasis}" }
        Column.CPU -> text(r.cpu, ::percent)
        Column.LAST_USED -> text(r.lastUsed) { GhActions.ago(now / 1000, it / 1000) }
    }

    // ── overview tiles ──────────────────────────────────────────────────────

    /** One tile: used of total with a percentage, or the grant it needs, or the reason the source gave nothing. */
    class Tile(val id: String, val title: String, val scope: Kind, val used: Long?, val total: Long?, val percent: Double?, val needs: String? = null,
               val detail: String = "") {
        /** the big number: "62 %" , or "needs ADB owner channel" */
        fun headline(): String = percent?.let { String.format(Locale.ROOT, "%.0f %%", it) } ?: needs?.let { "needs $it" } ?: DASH
        fun figures(): String = if (used != null && total != null) "${bytes(used)} of ${bytes(total)}" else detail.ifBlank { "" }
    }

    fun tile(id: String, title: String, scope: Kind, used: Long?, total: Long?, detail: String = ""): Tile =
        Tile(id, title, scope, used, total, if (used != null && total != null && total > 0) 100.0 * used / total else null, null, detail)

    // ── phone: shell text -> numbers ────────────────────────────────────────

    /** `dumpsys meminfo` -> PSS in KB per package ("Total PSS by process"; a package's processes are summed). */
    fun parseMeminfo(text: String): Map<String, Long> {
        val out = HashMap<String, Long>()
        var inSection = false
        val line = Regex("""^\s*([\d,]+)K:\s+(\S+)\s+\(pid\s+\d+""")
        for (l in text.lineSequence()) {
            if (l.trim().startsWith("Total PSS by process")) { inSection = true; continue }
            if (!inSection) continue
            if (l.isBlank()) { if (out.isNotEmpty()) break else continue }
            val m = line.find(l) ?: if (l.trimStart().startsWith("Total")) break else continue
            val kb = m.groupValues[1].replace(",", "").toLongOrNull() ?: continue
            val pkg = m.groupValues[2].substringBefore(':')
            out[pkg] = (out[pkg] ?: 0L) + kb
        }
        return out
    }

    /** `ps -A -o NAME` -> the packages with a live process (`com.foo:service` counts for com.foo). */
    fun parsePs(text: String): Set<String> =
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && it != "NAME" }.map { it.substringBefore(':') }.toSet()

    /** One `top -b -n 1` snapshot: the whole phone's CPU, and each package's CPU % and resident set (RSS, bytes). */
    class Top(val cpuBusyPct: Double?, val cpuByPkg: Map<String, Double>, val rssByPkg: Map<String, Long>)

    fun parseTop(text: String): Top {
        var busy: Double? = null
        val cpu = HashMap<String, Double>(); val rss = HashMap<String, Long>()
        var cols: List<String>? = null
        for (raw in text.lineSequence()) {
            val l = raw.trim()
            if (l.isEmpty()) continue
            // "800%cpu  35%user   1%nice  20%sys 740%idle   0%iow ..."
            if (busy == null && l.contains("%cpu")) {
                val total = Regex("""(\d+)%cpu""").find(l)?.groupValues?.get(1)?.toDoubleOrNull()
                val idle = Regex("""(\d+)%idle""").find(l)?.groupValues?.get(1)?.toDoubleOrNull()
                if (total != null && idle != null && total > 0) busy = (100.0 * (total - idle) / total).coerceIn(0.0, 100.0)
                continue
            }
            if (cols == null) {
                if (l.startsWith("PID ") || l.startsWith("PID\t")) {
                    // "S[%CPU]" is two columns (state, %CPU) under one heading
                    cols = l.split(Regex("\\s+")).flatMap { if (it.contains("[%CPU]")) listOf("S", "%CPU") else listOf(it) }
                }
                continue
            }
            val parts = l.split(Regex("\\s+"), limit = cols.size)
            if (parts.size < cols.size) continue
            val iCpu = cols.indexOf("%CPU"); val iRes = cols.indexOf("RES")
            val iName = cols.indexOfFirst { it == "ARGS" || it == "NAME" || it == "COMMAND" }
            if (iCpu < 0 || iName < 0) continue
            val pkg = parts[iName].trim().substringBefore(' ').substringBefore(':')
            if (pkg.isEmpty() || !pkg.contains('.')) continue
            parts[iCpu].toDoubleOrNull()?.let { cpu[pkg] = (cpu[pkg] ?: 0.0) + it }
            if (iRes >= 0) resBytes(parts[iRes])?.let { rss[pkg] = (rss[pkg] ?: 0L) + it }
        }
        return Top(busy, cpu, rss)
    }

    /** top's RES column: "123M", "4.5G", "812K" or plain KB. */
    fun resBytes(s: String): Long? {
        val m = Regex("""^([\d.]+)([KMGT]?)$""").find(s.trim()) ?: return null
        val v = m.groupValues[1].toDoubleOrNull() ?: return null
        val mult = when (m.groupValues[2]) { "" , "K" -> 1024.0; "M" -> 1048576.0; "G" -> 1073741824.0; else -> 1099511627776.0 }
        return (v * mult).toLong()
    }

    // ── cloud: /fleet/resources -> rows and tiles ───────────────────────────

    class Vm(val vm: String, val reachable: Boolean, val error: String?, val cpuPct: Double?, val cores: Int?, val memUsed: Long?, val memTotal: Long?,
             val diskUsed: Long?, val diskTotal: Long?)

    class Cloud(val generatedAt: String, val vms: List<Vm>, val rows: List<Row>)

    private fun JSONObject.l(k: String): Long? = if (isNull(k) || !has(k)) null else optLong(k)
    private fun JSONObject.d(k: String): Double? = if (isNull(k) || !has(k)) null else optDouble(k).takeIf { !it.isNaN() }

    /** The answer of cloudy-c3-api GET /fleet/resources. A figure the server left null stays unknown (never 0). */
    fun parseCloud(body: String): Cloud {
        val o = JSONObject(body)
        val vms = ArrayList<Vm>(); val rows = ArrayList<Row>()
        val arr = o.optJSONArray("vms") ?: org.json.JSONArray()
        for (i in 0 until arr.length()) {
            val v = arr.getJSONObject(i)
            val vm = v.getString("vm")
            vms.add(Vm(vm, v.optBoolean("reachable"), v.optString("error").takeIf { it.isNotEmpty() }, v.d("cpu_pct"), v.l("cpu_cores")?.toInt(), v.l("mem_used_bytes"),
                v.l("mem_total_bytes"), v.l("disk_used_bytes"), v.l("disk_total_bytes")))
            val cs = v.optJSONArray("containers") ?: continue
            for (j in 0 until cs.length()) {
                val c = cs.getJSONObject(j)
                val running = c.optString("run") == "running"
                val image = c.l("image_bytes"); val writable = c.l("writable_bytes"); val vol = c.l("volume_bytes")
                val dataParts = listOf(writable, vol)
                val data = if (dataParts.all { it != null }) dataParts.sumOf { it!! } else null
                val total = if (image != null && data != null) image + data else null
                // a figure the server could not read stays "—" (the row's note says why); it is a server-side gap, not a grant this phone lacks
                fun cell(x: Long?): Cell<Long> = if (x != null) Cell.of(x) else Cell.na()
                rows.add(Row(
                    id = "cloud:$vm:${c.getString("name")}", name = c.getString("name"), kind = Kind.CLOUD, where = vm, fleet = true,
                    run = Cell.of(if (running) Run.RUNNING else Run.IDLE), stateText = c.optString("state"),
                    total = cell(total), apk = cell(image), data = cell(data), cache = Cell.na(),
                    // an idle container holds no memory and burns no CPU: the server reports null for it, and that is a real "none", not a missing grant
                    memory = if (running) cell(c.l("mem_bytes")) else Cell.na(), memBasis = "docker",
                    cpu = if (running) (c.d("cpu_pct")?.let { Cell.of(it) } ?: Cell.na()) else Cell.na(), lastUsed = Cell.na(),
                    note = c.optString("note")))
            }
        }
        return Cloud(o.optString("generated_at"), vms, rows)
    }

    /** The three cloud tiles from the reachable VMs: disk and memory summed, CPU the mean weighted by core count. */
    fun cloudTiles(c: Cloud): List<Tile> {
        val up = c.vms.filter { it.reachable }
        val down = c.vms.count { !it.reachable }
        val note = " · ${up.size} of ${c.vms.size} VMs answered" + if (down > 0) " ($down unreachable)" else ""
        fun sum(f: (Vm) -> Long?): Long? = up.map(f).takeIf { l -> l.isNotEmpty() && l.all { it != null } }?.sumOf { it!! }
        val cpuVms = up.filter { it.cpuPct != null }
        val cores = cpuVms.sumOf { it.cores ?: 1 }
        val cpu = if (cpuVms.isEmpty()) null else cpuVms.sumOf { (it.cpuPct!!) * (it.cores ?: 1) } / cores
        return listOf(
            tile("cloud-storage", "Storage", Kind.CLOUD, sum { it.diskUsed }, sum { it.diskTotal }, "root disks" + note),
            tile("cloud-memory", "Memory", Kind.CLOUD, sum { it.memUsed }, sum { it.memTotal }, "VM RAM" + note),
            Tile("cloud-cpu", "CPU", Kind.CLOUD, null, null, cpu, if (cpu == null) "a VM probe answer" else null, "$cores cores" + note),
        )
    }
}
