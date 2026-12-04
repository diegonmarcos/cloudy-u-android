package com.diegonmarcos.superapp.core

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * #2029 C / #2039 the bytes ledger of [BackgroundNet]: one row per job, day and network (down, up, runs, refusals, last reason), kept
 * [KEEP_DAYS] days, and the last refresh result of each declared store. Two tab-separated files in files/bgnet, written whole
 * (temp file + rename). libs:ui-nav-bars FleetDataUse reads the same two files for Configs > Cache & Data (format v1: [HEADER],
 * [STORES_HEADER]; a change here is a change there, held by test-bgnet-ledger-format.sh).
 */
class BackgroundNetLedger(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {
    data class Row(
        val day: String, val job: String, val network: String,
        val down: Long, val up: Long, val runs: Int, val refused: Int, val lastAt: Long, val lastReason: String,
    )

    data class StoreResult(val store: String, val at: Long, val result: String, val bytes: Long, val job: String, val detail: String)

    data class Totals(val unmeteredBytes: Long, val meteredBytes: Long, val runs: Int, val refused: Int)

    fun day(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(ms))
    fun today(): String = day(clock())

    fun rows(): List<Row> = synchronized(LOCK) { readRows() }

    /** Adds to today's row of ([job], [network]). */
    fun add(job: String, network: String, down: Long, up: Long, runs: Int, refused: Int, reason: String) = synchronized(LOCK) {
        val now = clock()
        val today = day(now)
        val oldest = day(now - KEEP_DAYS * DAY_MS)
        val rows = readRows().filter { it.day >= oldest }.toMutableList()
        val i = rows.indexOfFirst { it.day == today && it.job == job && it.network == network }
        val r0 = if (i >= 0) rows[i] else Row(today, job, network, 0, 0, 0, 0, 0, "")
        val r = r0.copy(
            down = r0.down + maxOf(0L, down), up = r0.up + maxOf(0L, up), runs = r0.runs + runs, refused = r0.refused + refused,
            lastAt = now, lastReason = if (reason.isNotEmpty()) clean(reason) else r0.lastReason,
        )
        if (i >= 0) rows[i] = r else rows += r
        write(File(dir, FILE), HEADER, rows.map { listOf(it.day, it.job, it.network, it.down, it.up, it.runs, it.refused, it.lastAt, it.lastReason).joinToString("\t") })
    }

    /** What [job] moved on metered networks today. */
    fun meteredToday(job: String): Long {
        val today = today()
        return rows().filter { it.day == today && it.job == job && it.network == BackgroundNet.Net.METERED.key }.sumOf { it.down + it.up }
    }

    /** [job]'s totals from [fromDay] (inclusive) on; every job when [job] is null. */
    fun totals(job: String?, fromDay: String): Totals {
        val rs = rows().filter { (job == null || it.job == job) && it.day >= fromDay }
        return Totals(
            rs.filter { it.network == BackgroundNet.Net.UNMETERED.key }.sumOf { it.down + it.up },
            rs.filter { it.network != BackgroundNet.Net.UNMETERED.key }.sumOf { it.down + it.up },
            rs.sumOf { it.runs }, rs.sumOf { it.refused },
        )
    }

    fun storeResults(): Map<String, StoreResult> = synchronized(LOCK) { readStores() }

    fun storeResult(store: String, result: String, bytes: Long, job: String, detail: String) = synchronized(LOCK) {
        val all = readStores().toMutableMap()
        all[store] = StoreResult(store, clock(), result, maxOf(0L, bytes), job, clean(detail))
        write(File(dir, STORES), STORES_HEADER, all.values.map { listOf(it.store, it.at, it.result, it.bytes, it.job, it.detail).joinToString("\t") })
    }

    private fun lines(f: File): List<List<String>> =
        if (!f.isFile) emptyList() else runCatching { f.readLines(Charsets.UTF_8) }.getOrDefault(emptyList()).filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }

    private fun readRows(): List<Row> = lines(File(dir, FILE)).mapNotNull { f ->
        if (f.size < 9) null else runCatching {
            Row(f[0], f[1], f[2], f[3].toLong(), f[4].toLong(), f[5].toInt(), f[6].toInt(), f[7].toLong(), f[8])
        }.getOrNull()
    }

    private fun readStores(): Map<String, StoreResult> = lines(File(dir, STORES)).mapNotNull { f ->
        if (f.size < 6) null else runCatching { StoreResult(f[0], f[1].toLong(), f[2], f[3].toLong(), f[4], f[5]) }.getOrNull()
    }.associateBy { it.store }

    private fun write(f: File, header: String, body: List<String>) {
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, f.name + ".tmp")
            tmp.writeText((listOf(header) + body).joinToString("\n", postfix = "\n"), Charsets.UTF_8)
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }
    }

    private fun clean(s: String): String = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').take(200)

    companion object {
        const val FILE: String = "ledger.tsv"
        const val STORES: String = "stores.tsv"
        const val HEADER: String = "#bgnet-ledger v1\tday\tjob\tnetwork\tdown\tup\truns\trefused\tlast_at\tlast_reason"
        const val STORES_HEADER: String = "#bgnet-stores v1\tstore\tat\tresult\tbytes\tjob\tdetail"
        const val KEEP_DAYS: Long = 35
        const val DAY_MS: Long = 24L * 60 * 60 * 1000
        private val LOCK = Any()
    }
}
