package com.diegonmarcos.superapp.fleetconfigs

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * #2039 Configs > Cache & Data > Data use: the bytes each declared background job moved (libs:core BackgroundNet's ledger), today and
 * this month, on unmetered and metered networks, with its runs, refusals and last refusal reason; and each store's last refresh result.
 * Reads the two ledger files libs:core BackgroundNetLedger writes in files/bgnet (format v1, the headers below; this module does not
 * link libs:core, so the format is held equal on both sides by 1_cicd/src/scripts/test/test-bgnet-ledger-format.sh).
 */
public object FleetDataUse {
    public const val DIR: String = "bgnet"
    public const val FILE: String = "ledger.tsv"
    public const val STORES: String = "stores.tsv"
    public const val HEADER: String = "#bgnet-ledger v1\tday\tjob\tnetwork\tdown\tup\truns\trefused\tlast_at\tlast_reason"
    public const val STORES_HEADER: String = "#bgnet-stores v1\tstore\tat\tresult\tbytes\tjob\tdetail"
    public const val UNMETERED: String = "unmetered"

    public data class Row(
        val day: String, val job: String, val network: String,
        val down: Long, val up: Long, val runs: Int, val refused: Int, val lastAt: Long, val lastReason: String,
    )

    public data class StoreResult(val store: String, val at: Long, val result: String, val bytes: Long, val job: String, val detail: String)

    /** Bytes on [unmetered] and [metered] networks (down + up), runs and refusals over a span of days. */
    public data class Use(val unmetered: Long, val metered: Long, val runs: Int, val refused: Int) {
        public val total: Long get() = unmetered + metered
    }

    /** One job's line: its declaration ([job], null when the ledger names an id the build no longer declares), today, this month. */
    public data class JobUse(val id: String, val job: BgNetJobDecl?, val today: Use, val month: Use, val lastAt: Long, val lastRefusal: String)

    public fun day(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(ms))

    private fun lines(f: File): List<List<String>> =
        if (!f.isFile) emptyList()
        else runCatching { f.readLines(Charsets.UTF_8) }.getOrDefault(emptyList()).filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }

    public fun rows(dir: File): List<Row> = lines(File(dir, FILE)).mapNotNull { f ->
        if (f.size < 9) null
        else runCatching { Row(f[0], f[1], f[2], f[3].toLong(), f[4].toLong(), f[5].toInt(), f[6].toInt(), f[7].toLong(), f[8]) }.getOrNull()
    }

    public fun stores(dir: File): Map<String, StoreResult> = lines(File(dir, STORES)).mapNotNull { f ->
        if (f.size < 6) null else runCatching { StoreResult(f[0], f[1].toLong(), f[2], f[3].toLong(), f[4], f[5]) }.getOrNull()
    }.associateBy { it.store }

    private fun use(rs: List<Row>): Use = Use(
        rs.filter { it.network == UNMETERED }.sumOf { it.down + it.up },
        rs.filter { it.network != UNMETERED }.sumOf { it.down + it.up },
        rs.sumOf { it.runs }, rs.sumOf { it.refused },
    )

    /**
     * Every declared job in declaration order (a job that never ran shows zeros: the declaration is the list), then any id the ledger
     * holds that the build no longer declares. [today] is yyyy-MM-dd; the month is its calendar month.
     */
    public fun summary(jobs: List<BgNetJobDecl>, rows: List<Row>, today: String): List<JobUse> {
        val month = today.take(7)
        val ids = jobs.map { it.id } + rows.map { it.job }.distinct().filter { id -> jobs.none { it.id == id } }.sorted()
        return ids.map { id ->
            val mine = rows.filter { it.job == id }
            val refusal = mine.filter { it.refused > 0 && it.lastReason.isNotEmpty() }.maxByOrNull { it.lastAt }
            JobUse(
                id, jobs.firstOrNull { it.id == id },
                use(mine.filter { it.day == today }), use(mine.filter { it.day.startsWith(month) }),
                mine.maxOfOrNull { it.lastAt } ?: 0L, refusal?.lastReason.orEmpty(),
            )
        }
    }

    /** All jobs together. */
    public fun total(lines: List<JobUse>, month: Boolean): Use {
        val u = lines.map { if (month) it.month else it.today }
        return Use(u.sumOf { it.unmetered }, u.sumOf { it.metered }, u.sumOf { it.runs }, u.sumOf { it.refused })
    }

    /** The jobs that fill [storeId] (their declared store). */
    public fun jobsOf(storeId: String, jobs: List<BgNetJobDecl>): List<BgNetJobDecl> = jobs.filter { it.store == storeId }
}

/**
 * #2039 per-store Clear on Configs > Cache & Data (#2030 gap). A store is cleared by deleting what its declared path holds (a folder's
 * entries, the file, or every match of a `*` segment); symbolic links are removed, never followed. Not offered where deleting under a
 * running app would break it: databases and shared_prefs are open in the process, app_webview belongs to WebView (Site storage clears
 * one origin), and a store that IS the data directory's top folder (files, no_backup, cache as a whole) is cleared by Android's own
 * screens, not here.
 */
public object FleetStoreClear {
    public const val NOT_OFFERED_OPEN: String = "open"
    public const val NOT_OFFERED_WEBVIEW: String = "webview"
    public const val NOT_OFFERED_TOP: String = "top"

    /** Why Clear is not offered for [st] (one of the NOT_OFFERED_* codes), or null when it is. */
    public fun notOffered(st: CacheStoreDecl): String? {
        val segs = st.path.trim('/').split('/').filter { it.isNotEmpty() }
        val first = segs.firstOrNull() ?: return NOT_OFFERED_TOP
        return when {
            first == "databases" || first == "shared_prefs" -> NOT_OFFERED_OPEN
            first == "app_webview" -> NOT_OFFERED_WEBVIEW
            segs.size == 1 && first in setOf("files", "no_backup", "cache", "code_cache", "external_files", "external_cache") -> NOT_OFFERED_TOP
            else -> null
        }
    }

    /** True when the store holds the user's own work by its declaration (its refetch cost says it cannot be fetched again). */
    public fun irreplaceable(st: CacheStoreDecl): Boolean = st.refetchCost.trim().lowercase(Locale.ROOT).let {
        it.startsWith("not refetchable") || it.contains("user's own") || it.contains("cannot be fetched") || it.contains("lost")
    }

    /** Deletes what [target] names (see the object doc); returns the number of entries removed. */
    public fun clear(target: File?): Int {
        if (target == null) return 0
        if (target.name.contains('*')) {
            val rx = Regex(target.name.split('*').joinToString("[^/]*") { Regex.escape(it) })
            return target.parentFile?.listFiles().orEmpty().filter { rx.matches(it.name) }.count { delete(it) }
        }
        return when {
            isLink(target) -> if (target.delete()) 1 else 0
            target.isDirectory -> target.listFiles().orEmpty().count { delete(it) }
            target.isFile -> if (target.delete()) 1 else 0
            else -> 0
        }
    }

    private fun isLink(f: File): Boolean = runCatching { java.nio.file.Files.isSymbolicLink(f.toPath()) }.getOrDefault(false)

    private fun delete(f: File): Boolean {
        if (!isLink(f) && f.isDirectory) f.listFiles().orEmpty().forEach { delete(it) }
        return f.delete()
    }
}
