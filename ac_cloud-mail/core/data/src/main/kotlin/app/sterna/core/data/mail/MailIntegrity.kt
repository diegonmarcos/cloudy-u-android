package app.sterna.core.data.mail

/**
 * #2064 step 11 (design B.4.7, T24): the weekly check of sterna.db, run by the `mail-verify` job (unmetered, charging,
 * idle). Each check finds a defect class and repairs it; the report (counts only, no message data) goes to the health
 * record and the error log.
 *
 * - SQLite `integrity_check` (the page-level check; a failure arms the salvage of step 1 at the next start).
 * - Orphans the hand sweeps should have caught: memberships and part rows of messages that are gone (deleted).
 * - Mailbox tree: a parent that does not exist (re-parented to the top), a cycle (broken at its first member), more or
 *   less than one Inbox per account (reported: the server decides).
 * - Indexes: `email_fts` and the body index pass FTS `integrity-check`; a failure is repaired by a rebuild.
 * - Content ledger: rows reconciled with the stores by [reconcile] (bodies, files, core); usage recomputed from the
 *   ledger and any drift reported.
 */
class MailIntegrity(private val sql: PendingOps.Sql) {

    data class Report(
        val integrityOk: Boolean,
        val orphanMemberships: Int,
        val orphanParts: Int,
        val missingParents: Int,
        val cycles: Int,
        val inboxProblems: List<String>,
        val ftsRepaired: Boolean,
        val bodyIndexRepaired: Boolean,
        val usageDrift: Map<String, Long>,
    ) {
        /** One line for the health record and the error log (no message data). */
        fun line(): String = "integrity=${if (integrityOk) "ok" else "FAILED"} orphanMemberships=$orphanMemberships orphanParts=$orphanParts " +
            "missingParents=$missingParents cycles=$cycles inbox=${inboxProblems.size} ftsRepaired=$ftsRepaired " +
            "bodyIndexRepaired=$bodyIndexRepaired usageDrift=${usageDrift.size}"

        val clean: Boolean get() = integrityOk && orphanMemberships == 0 && orphanParts == 0 && missingParents == 0 &&
            cycles == 0 && inboxProblems.isEmpty() && !ftsRepaired && !bodyIndexRepaired && usageDrift.isEmpty()
    }

    /** [reconcile] brings the ledger to what the stores hold before the usage is compared (the repository's three passes). */
    fun run(ledger: ContentLedger?, accounts: List<String>, reseedFts: () -> Unit, reconcile: (String) -> Unit = {}): Report {
        val integrityOk = runCatching {
            sql.rows("PRAGMA integrity_check").map { it.values.firstOrNull()?.toString() } == listOf("ok")
        }.getOrDefault(false)
        val orphanMemberships = sql.tx {
            val n = count("SELECT COUNT(*) AS n FROM email_mailboxes m WHERE NOT EXISTS (SELECT 1 FROM emails e WHERE e.accountId = m.accountId AND e.id = m.emailId)")
            if (n > 0) sql.exec("DELETE FROM email_mailboxes WHERE NOT EXISTS (SELECT 1 FROM emails e WHERE e.accountId = email_mailboxes.accountId AND e.id = email_mailboxes.emailId)")
            n
        }
        val orphanParts = sql.tx {
            if (!hasTable("email_parts")) return@tx 0
            val q = "NOT EXISTS (SELECT 1 FROM emails e WHERE e.accountId = email_parts.accountId AND e.id = email_parts.emailId) " +
                "AND NOT EXISTS (SELECT 1 FROM email_bodies b WHERE b.accountId = email_parts.accountId AND b.id = email_parts.emailId)"
            val n = count("SELECT COUNT(*) AS n FROM email_parts WHERE $q")
            if (n > 0) sql.exec("DELETE FROM email_parts WHERE $q")
            n
        }
        var missingParents = 0
        var cycles = 0
        val inboxProblems = ArrayList<String>()
        for (account in accounts) {
            sql.tx {
                val parentOf = sql.rows("SELECT id, parentId FROM mailboxes WHERE accountId = ?", account)
                    .associate { (it["id"] as String) to (it["parentId"] as String?) }
                for ((id, parent) in parentOf) {
                    if (parent != null && parent !in parentOf) {
                        sql.exec("UPDATE mailboxes SET parentId = NULL WHERE accountId = ? AND id = ?", account, id)
                        missingParents++
                    }
                }
                val fixed = parentOf.mapValues { (_, p) -> p?.takeIf { it in parentOf } }.toMutableMap()
                for (start in fixed.keys.toList()) {
                    val seen = LinkedHashSet<String>()
                    var at: String? = start
                    while (at != null && seen.add(at)) at = fixed[at]
                    if (at != null) {
                        // `at` is on a cycle: cut it there.
                        sql.exec("UPDATE mailboxes SET parentId = NULL WHERE accountId = ? AND id = ?", account, at)
                        fixed[at] = null
                        cycles++
                    }
                }
                val inboxes = count("SELECT COUNT(*) AS n FROM mailboxes WHERE accountId = ? AND LOWER(COALESCE(role, '')) = 'inbox'", account)
                if (parentOf.isNotEmpty() && inboxes != 1) inboxProblems += "$inboxes inbox"
            }
        }
        val ftsRepaired = !ftsOk("email_fts")
        if (ftsRepaired) runCatching { sql.exec("DELETE FROM email_fts"); reseedFts() }
        val bodyIndexRepaired = hasTable("email_body_fts") && !ftsOk("email_body_fts")
        if (bodyIndexRepaired) runCatching { sql.exec("DELETE FROM email_body_fts") }
        val drift = LinkedHashMap<String, Long>()
        if (ledger != null) {
            for (account in accounts) {
                runCatching { reconcile(account) }
                val before = ledger.usage(account)
                ledger.recomputeUsage(account)
                val after = ledger.usage(account)
                if (before != after) drift[account] = before - after
            }
        }
        return Report(integrityOk, orphanMemberships, orphanParts, missingParents, cycles, inboxProblems, ftsRepaired, bodyIndexRepaired, drift)
    }

    private fun ftsOk(table: String): Boolean = runCatching { sql.exec("INSERT INTO $table($table) VALUES('integrity-check')") }.isSuccess

    private fun hasTable(name: String): Boolean =
        sql.rows("SELECT name FROM sqlite_master WHERE name = ?", name).isNotEmpty()

    private fun count(q: String, vararg args: Any?): Int =
        (sql.rows(q, *args).firstOrNull()?.get("n") as? Number)?.toInt() ?: 0
}
