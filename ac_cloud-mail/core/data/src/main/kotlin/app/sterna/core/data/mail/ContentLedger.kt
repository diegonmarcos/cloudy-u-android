package app.sterna.core.data.mail

/**
 * #2064 step 5 (design B.6): the 90-day / 3 GB rule, enforced on ONE ledger of real bytes across every store. Before this
 * only Room `email_bodies` was counted (and in characters, not bytes); attachments had a separate cap and the core's
 * mail.db grew without bound.
 *
 * Written against [PendingOps.Sql] so the same SQL runs on Room's connection and on JDBC in the JVM tests.
 */
class ContentLedger(private val sql: PendingOps.Sql, private val now: () -> Long = System::currentTimeMillis) {

    object Kind {
        const val BODY = "BODY"
        const val INLINE = "INLINE"
        const val ATTACHMENT = "ATTACHMENT"
        const val RAW = "RAW"
        const val CORE_BODY = "CORE_BODY"
        const val CORE_RAW = "CORE_RAW"
        const val CORE_DOC = "CORE_DOC"
        val CORE = setOf(CORE_BODY, CORE_RAW, CORE_DOC)
    }

    object Reason {
        const val AGE = "AGE"
        const val CAP = "CAP"
        const val USER = "USER"
        const val SERVER_GONE = "SERVER_GONE"
        const val ACCOUNT_REMOVED = "ACCOUNT_REMOVED"
    }

    data class Row(
        val emailId: String,
        val kind: String,
        val partKey: String,
        val bytes: Long,
        val receivedSortKey: Long,
        val lastOpenedMs: Long,
        val pinned: Boolean,
        val path: String?,
    )

    data class Eviction(val row: Row, val reason: String)

    /** What one [apply] did: files to unlink and core content to delete AFTER the commit (a crash between leaves a
     *  ledger-less file or core row, which the next reconcile counts again). */
    data class Applied(val evictions: List<Eviction>, val files: List<String>, val coreIds: Map<String, Set<String>>)

    // ---- writes ----------------------------------------------------------------------------------------------------

    /** Content stored: the row (STORED) and the account's usage, in one transaction. A rewrite counts its difference. */
    fun record(
        accountId: String, emailId: String, kind: String, partKey: String, bytes: Long, receivedSortKey: Long,
        store: String, path: String? = null,
    ) = sql.tx {
        val old = sql.rows(
            "SELECT bytes, state FROM content_ledger WHERE accountId = ? AND emailId = ? AND kind = ? AND partKey = ?",
            accountId, emailId, kind, partKey,
        ).firstOrNull()
        val before = if (old != null && old["state"] == STORED) num(old["bytes"]) else 0L
        if (old == null) {
            sql.exec(
                "INSERT INTO content_ledger (accountId, emailId, kind, partKey, bytes, haveBytes, state, receivedSortKey, lastOpenedMs, " +
                    "pinned, store, path, updatedMs) VALUES (?, ?, ?, ?, ?, ?, 'STORED', ?, 0, 0, ?, ?, ?)",
                accountId, emailId, kind, partKey, bytes, bytes, receivedSortKey, store, path, now(),
            )
        } else {
            sql.exec(
                "UPDATE content_ledger SET bytes = ?, haveBytes = ?, state = 'STORED', receivedSortKey = ?, store = ?, path = ?, updatedMs = ? " +
                    "WHERE accountId = ? AND emailId = ? AND kind = ? AND partKey = ?",
                bytes, bytes, receivedSortKey, store, path, now(), accountId, emailId, kind, partKey,
            )
        }
        adjustUsage(accountId, kind, bytes - before)
    }

    /** The reader opened [emailId]: it and its content are protected for [OPEN_GRACE_MS] and evicted last on ties. */
    fun touch(accountId: String, emailId: String) = sql.tx {
        sql.exec("UPDATE content_ledger SET lastOpenedMs = ? WHERE accountId = ? AND emailId = ?", now(), accountId, emailId)
    }

    /** "Keep offline": a pinned message's content is never evicted. */
    fun pin(accountId: String, emailId: String, pinned: Boolean) = sql.tx {
        sql.exec("UPDATE content_ledger SET pinned = ? WHERE accountId = ? AND emailId = ?", if (pinned) 1 else 0, accountId, emailId)
    }

    private fun adjustUsage(accountId: String, kind: String, delta: Long) {
        if (delta == 0L) return
        val col = usageColumn(kind)
        sql.exec(
            "INSERT OR IGNORE INTO account_usage (accountId, bytesBody, bytesInline, bytesAttachment, bytesRaw, bytesCore, updatedMs) " +
                "VALUES (?, 0, 0, 0, 0, 0, ?)",
            accountId, now(),
        )
        sql.exec("UPDATE account_usage SET $col = $col + ?, updatedMs = ? WHERE accountId = ?", delta, now(), accountId)
    }

    // ---- reads -----------------------------------------------------------------------------------------------------

    /** The account's total content bytes, one row read. */
    fun usage(accountId: String): Long =
        sql.rows(
            "SELECT bytesBody + bytesInline + bytesAttachment + bytesRaw + bytesCore AS t FROM account_usage WHERE accountId = ?", accountId,
        ).firstOrNull()?.get("t")?.let(::num) ?: 0L

    /** Per kind, for the cache details page (real state, rule 16). */
    fun usageByKind(accountId: String): Map<String, Long> =
        sql.rows("SELECT * FROM account_usage WHERE accountId = ?", accountId).firstOrNull()?.let { r ->
            mapOf(
                Kind.BODY to num(r["bytesBody"]), Kind.INLINE to num(r["bytesInline"]), Kind.ATTACHMENT to num(r["bytesAttachment"]),
                Kind.RAW to num(r["bytesRaw"]), "CORE" to num(r["bytesCore"]),
            )
        }.orEmpty()

    /** The sum of the STORED ledger rows: what [usage] must equal (the weekly job compares them). */
    fun ledgerSum(accountId: String): Long =
        sql.rows("SELECT COALESCE(SUM(bytes), 0) AS t FROM content_ledger WHERE accountId = ? AND state = 'STORED'", accountId)
            .firstOrNull()?.get("t")?.let(::num) ?: 0L

    fun storedRows(accountId: String): List<Row> =
        sql.rows("SELECT * FROM content_ledger WHERE accountId = ? AND state = 'STORED'", accountId).map { r ->
            Row(
                emailId = r["emailId"] as String, kind = r["kind"] as String, partKey = r["partKey"] as String,
                bytes = num(r["bytes"]), receivedSortKey = num(r["receivedSortKey"]), lastOpenedMs = num(r["lastOpenedMs"]),
                pinned = num(r["pinned"]) != 0L, path = r["path"] as String?,
            )
        }

    /**
     * T18 (no churn): the ids whose latest eviction was for the cap. The fill skips them while usage is above the fill
     * ceiling (90 % of the cap), so it never re-downloads what the cap just removed.
     */
    fun capEvicted(accountId: String): Set<String> =
        sql.rows(
            "SELECT emailId FROM eviction_log l WHERE accountId = ? AND reason = 'CAP' AND id = " +
                "(SELECT MAX(id) FROM eviction_log x WHERE x.accountId = l.accountId AND x.emailId = l.emailId)",
            accountId,
        ).map { it["emailId"] as String }.toHashSet()

    /** The fill may fetch [emailId]: not cap-evicted, or usage has dropped below the fill ceiling. */
    fun mayRefill(accountId: String, capBytes: Long): (String) -> Boolean {
        if (usage(accountId) < capBytes * FILL_CEILING_PERCENT / 100) return { true }
        val skip = capEvicted(accountId)
        return { it !in skip }
    }

    // ---- reconcile with what the stores really hold ------------------------------------------------------------------

    /**
     * Room bodies: every `email_bodies` row has a STORED BODY row with its real UTF-8 bytes; a ledger row whose body is
     * gone (deleted by another path) is EVICTED. Only rows that differ are touched (the byte length is computed for the
     * missing ones only). Then the usage row is recomputed from the ledger.
     */
    fun reconcileRoomBodies(accountId: String) = sql.tx {
        sql.exec(
            "INSERT INTO content_ledger (accountId, emailId, kind, partKey, bytes, haveBytes, state, receivedSortKey, lastOpenedMs, pinned, " +
                "store, path, updatedMs) SELECT b.accountId, b.id, 'BODY', '', $BODY_BYTES_SQL, $BODY_BYTES_SQL, 'STORED', " +
                "COALESCE((SELECT e.sortKey FROM emails e WHERE e.accountId = b.accountId AND e.id = b.id), b.fetchedAt), 0, 0, 'ROOM', NULL, ? " +
                "FROM email_bodies b WHERE b.accountId = ? AND NOT EXISTS (SELECT 1 FROM content_ledger l WHERE l.accountId = b.accountId " +
                "AND l.emailId = b.id AND l.kind = 'BODY' AND l.partKey = '')",
            now(), accountId,
        )
        sql.exec(
            "UPDATE content_ledger SET state = 'STORED', updatedMs = ? WHERE accountId = ? AND kind = 'BODY' AND state = 'EVICTED' " +
                "AND EXISTS (SELECT 1 FROM email_bodies b WHERE b.accountId = content_ledger.accountId AND b.id = content_ledger.emailId)",
            now(), accountId,
        )
        sql.exec(
            "UPDATE content_ledger SET state = 'EVICTED', updatedMs = ? WHERE accountId = ? AND kind = 'BODY' AND state = 'STORED' " +
                "AND NOT EXISTS (SELECT 1 FROM email_bodies b WHERE b.accountId = content_ledger.accountId AND b.id = content_ledger.emailId)",
            now(), accountId,
        )
        recomputeUsage(accountId)
    }

    /** Files (attachments, inline images): [present] is what is on disk now (path -> bytes, email id, kind); rows of
     *  vanished files are EVICTED, new files are recorded. */
    fun reconcileFiles(accountId: String, present: List<FileContent>, sortKeyOf: (String) -> Long?) = sql.tx {
        val known = sql.rows(
            "SELECT emailId, kind, partKey, bytes, state FROM content_ledger WHERE accountId = ? AND store = 'FILE'", accountId,
        ).associateBy { (it["emailId"] as String) + "\u0000" + (it["partKey"] as String) }
        val seen = HashSet<String>()
        for (f in present) {
            val k = f.emailId + "\u0000" + f.partKey
            seen += k
            val r = known[k]
            if (r == null || r["state"] != STORED || num(r["bytes"]) != f.bytes) {
                record(accountId, f.emailId, f.kind, f.partKey, f.bytes, sortKeyOf(f.emailId) ?: 0L, STORE_FILE, f.path)
            }
        }
        for ((k, r) in known) {
            if (k !in seen && r["state"] == STORED) {
                sql.exec(
                    "UPDATE content_ledger SET state = 'EVICTED', updatedMs = ? WHERE accountId = ? AND emailId = ? AND kind = ? AND partKey = ?",
                    now(), accountId, r["emailId"], r["kind"], r["partKey"],
                )
            }
        }
        recomputeUsage(accountId)
    }

    data class FileContent(val emailId: String, val kind: String, val partKey: String, val bytes: Long, val path: String)

    /** The core's content ([CoreContent] rows from its `contentRows` op): same rule, store CORE. */
    fun reconcileCore(accountId: String, rows: List<CoreContent>) = sql.tx {
        val present = HashSet<String>()
        for (c in rows) {
            for ((kind, bytes) in listOf(Kind.CORE_BODY to c.bodyBytes, Kind.CORE_RAW to c.rawBytes, Kind.CORE_DOC to c.docBytes)) {
                if (bytes <= 0) continue
                present += c.emailId + "\u0000" + kind
                val old = sql.rows(
                    "SELECT bytes, state FROM content_ledger WHERE accountId = ? AND emailId = ? AND kind = ? AND partKey = ''",
                    accountId, c.emailId, kind,
                ).firstOrNull()
                if (old == null || old["state"] != STORED || num(old["bytes"]) != bytes) {
                    record(accountId, c.emailId, kind, "", bytes, c.receivedMs, STORE_CORE)
                }
            }
        }
        sql.rows("SELECT emailId, kind FROM content_ledger WHERE accountId = ? AND store = 'CORE' AND state = 'STORED'", accountId)
            .filter { (it["emailId"] as String) + "\u0000" + (it["kind"] as String) !in present }
            .forEach {
                sql.exec(
                    "UPDATE content_ledger SET state = 'EVICTED', updatedMs = ? WHERE accountId = ? AND emailId = ? AND kind = ? AND partKey = ''",
                    now(), accountId, it["emailId"], it["kind"],
                )
            }
        recomputeUsage(accountId)
    }

    data class CoreContent(val emailId: String, val receivedMs: Long, val bodyBytes: Long, val rawBytes: Long, val docBytes: Long)

    /** account_usage from the ledger (drift would be a defect; the weekly job logs it). */
    fun recomputeUsage(accountId: String) = sql.tx {
        val by = sql.rows(
            "SELECT kind, COALESCE(SUM(bytes), 0) AS t FROM content_ledger WHERE accountId = ? AND state = 'STORED' GROUP BY kind", accountId,
        ).associate { (it["kind"] as String) to num(it["t"]) }
        sql.exec(
            "INSERT OR REPLACE INTO account_usage (accountId, bytesBody, bytesInline, bytesAttachment, bytesRaw, bytesCore, updatedMs) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)",
            accountId, by[Kind.BODY] ?: 0L, by[Kind.INLINE] ?: 0L, by[Kind.ATTACHMENT] ?: 0L, by[Kind.RAW] ?: 0L,
            Kind.CORE.sumOf { by[it] ?: 0L }, now(),
        )
    }

    // ---- eviction ----------------------------------------------------------------------------------------------------

    /**
     * Apply [plan] in ONE transaction: a Room body row is deleted with its ledger row set EVICTED, the usage decremented
     * and an `eviction_log` row written per eviction. Files and core content are returned for the caller to remove AFTER
     * the commit.
     */
    fun apply(accountId: String, plan: List<Eviction>): Applied = sql.tx {
        val files = ArrayList<String>()
        val core = HashMap<String, MutableSet<String>>()
        for (e in plan) {
            val r = e.row
            when {
                r.kind == Kind.BODY -> sql.exec("DELETE FROM email_bodies WHERE accountId = ? AND id = ?", accountId, r.emailId)
                r.kind in Kind.CORE -> core.getOrPut(r.emailId) { HashSet() } += r.kind
                else -> r.path?.let { files += it }
            }
            sql.exec(
                "UPDATE content_ledger SET state = 'EVICTED', updatedMs = ? WHERE accountId = ? AND emailId = ? AND kind = ? AND partKey = ?",
                now(), accountId, r.emailId, r.kind, r.partKey,
            )
            adjustUsage(accountId, r.kind, -r.bytes)
            sql.exec(
                "INSERT INTO eviction_log (accountId, emailId, kind, partKey, bytes, reason, receivedSortKey, evictedMs) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                accountId, r.emailId, r.kind, r.partKey, r.bytes, e.reason, r.receivedSortKey, now(),
            )
        }
        sql.exec("DELETE FROM eviction_log WHERE accountId = ? AND evictedMs < ?", accountId, now() - LOG_KEEP_MS)
        Applied(plan, files, core)
    }

    fun dropAccount(accountId: String) = sql.tx {
        sql.exec("DELETE FROM content_ledger WHERE accountId = ?", accountId)
        sql.exec("DELETE FROM account_usage WHERE accountId = ?", accountId)
        sql.exec("DELETE FROM eviction_log WHERE accountId = ?", accountId)
    }

    companion object {
        const val STORED = "STORED"
        const val STORE_ROOM = "ROOM"
        const val STORE_FILE = "FILE"
        const val STORE_CORE = "CORE"
        /** The fill stops at 90 % of the cap (the existing FILL_CEILING_PERCENT); the cap pass evicts down to 95 %. */
        const val FILL_CEILING_PERCENT = 90L
        const val EVICT_TO_PERCENT = 95L
        /** The message open in the reader (and its pager neighbours, touched as they are shown) is not evicted meanwhile. */
        const val OPEN_GRACE_MS = 10L * 60 * 1000
        const val LOG_KEEP_MS = 90L * 24 * 60 * 60 * 1000
        /** The real UTF-8 size of a Room body row, as SQLite stores it (text cast to a blob is its UTF-8 bytes). */
        const val BODY_BYTES_SQL = "(length(CAST(b.bodyJson AS BLOB)) + length(CAST(b.inlineImagesJson AS BLOB)) + " +
            "COALESCE(length(CAST(b.fragment AS BLOB)), 0))"

        fun usageColumn(kind: String): String = when (kind) {
            Kind.BODY -> "bytesBody"
            Kind.INLINE -> "bytesInline"
            Kind.ATTACHMENT -> "bytesAttachment"
            Kind.RAW -> "bytesRaw"
            else -> "bytesCore"
        }

        private fun num(v: Any?): Long = when (v) {
            null -> 0L
            is Number -> v.toLong()
            is String -> v.toLong()
            else -> 0L
        }
    }
}

/**
 * #2064 step 5 (design B.6, T17): which content to evict. Pure. Never: pinned content, ids in [protectedIds] (an intent
 * row refers to them: outbox, drafts, pending ops), content opened within [ContentLedger.OPEN_GRACE_MS].
 *
 * 1. Age pass: everything received before [cutoffMillis] (null = "all": no age limit).
 * 2. Cap pass, only while the total is over [capBytes]: down to 95 % of it, in this order: raw copies, attachments
 *    (oldest message first, largest first within a day), inline images, bodies (with the core's copies of the same
 *    message). Within a kind: oldest received first, then least recently opened, then id: deterministic.
 */
object ContentEvictor {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    fun plan(
        rows: List<ContentLedger.Row>,
        cutoffMillis: Long?,
        capBytes: Long,
        protectedIds: Set<String>,
        nowMs: Long,
    ): List<ContentLedger.Eviction> {
        val free = rows.filter { !it.pinned && it.emailId !in protectedIds && nowMs - it.lastOpenedMs > ContentLedger.OPEN_GRACE_MS }
        val aged = if (cutoffMillis == null) emptyList() else free.filter { it.receivedSortKey < cutoffMillis }
        val out = aged.map { ContentLedger.Eviction(it, ContentLedger.Reason.AGE) }.toMutableList()
        var total = rows.sumOf { it.bytes } - aged.sumOf { it.bytes }
        if (total <= capBytes) return out
        val target = capBytes * ContentLedger.EVICT_TO_PERCENT / 100
        val agedSet = aged.toHashSet()
        val ordered = free.filter { it !in agedSet }.sortedWith(
            compareBy<ContentLedger.Row> { tier(it.kind) }
                .thenBy { if (it.kind == ContentLedger.Kind.ATTACHMENT) it.receivedSortKey / DAY_MS else it.receivedSortKey }
                .thenByDescending { if (it.kind == ContentLedger.Kind.ATTACHMENT) it.bytes else 0L }
                .thenBy { it.receivedSortKey }
                .thenBy { it.lastOpenedMs }
                .thenBy { it.emailId }
                .thenBy { it.partKey },
        )
        for (r in ordered) {
            if (total <= target) break
            out += ContentLedger.Eviction(r, ContentLedger.Reason.CAP)
            total -= r.bytes
        }
        return out
    }

    /** Raw copies first, then attachments, inline images, bodies (with the core's body and reader document). */
    fun tier(kind: String): Int = when (kind) {
        ContentLedger.Kind.CORE_RAW, ContentLedger.Kind.RAW -> 0
        ContentLedger.Kind.ATTACHMENT -> 1
        ContentLedger.Kind.INLINE -> 2
        else -> 3
    }
}
