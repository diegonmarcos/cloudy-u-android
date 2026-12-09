package app.sterna.core.data.mail

/**
 * #2064 step 8 (design B.3 FTS, B.7.5): the plain text of every stored body, searchable on the phone. `email_fts` keeps
 * subject and sender (its `body` column was never filled, and filling it in place would scan the whole FTS table per
 * message, since `emailId` is not indexed there); bodies get their own FTS4 table whose docid is the `emails` row's
 * rowid, so a write or a delete is one keyed statement. `emailId` and `accountId` ride along unindexed and every hit is
 * joined back on BOTH the rowid and the ids, so a docid left behind by a row that was replaced can never name another
 * message. Written when a body is stored, cleared when it is evicted (header columns stay searchable in `email_fts`).
 */
class BodyIndex(private val sql: PendingOps.Sql) {

    /** The table is not a Room entity (Room generates FTS3/4 for entities only from its own annotations, and this one is
     *  keyed by docid): it is created here, idempotently, at open and before every use. */
    fun ensure() {
        sql.exec(CREATE_SQL)
    }

    /** Index [text] (cut to [MAX_CHARS]) for ([accountId], [emailId]); nothing when the message has no list row. */
    fun put(accountId: String, emailId: String, text: String) = sql.tx {
        ensure()
        val rowid = sql.rows("SELECT rowid AS r FROM emails WHERE accountId = ? AND id = ?", accountId, emailId)
            .firstOrNull()?.get("r") as? Number ?: return@tx
        sql.exec("DELETE FROM email_body_fts WHERE docid = ?", rowid.toLong())
        sql.exec(
            "INSERT INTO email_body_fts (docid, body, emailId, accountId) VALUES (?, ?, ?, ?)",
            rowid.toLong(), text.take(MAX_CHARS), emailId, accountId,
        )
    }

    /** The body left the phone (eviction): its text leaves the index. */
    fun remove(accountId: String, emailId: String) = sql.tx {
        ensure()
        val rowid = sql.rows("SELECT rowid AS r FROM emails WHERE accountId = ? AND id = ?", accountId, emailId)
            .firstOrNull()?.get("r") as? Number
        if (rowid != null) sql.exec("DELETE FROM email_body_fts WHERE docid = ?", rowid.toLong())
    }

    /** Ids ([accountId] to [emailId]) whose stored body matches [match] (an FTS MATCH expression), newest first. */
    fun search(match: String, accountIds: Collection<String>, limit: Int): List<Pair<String, String>> {
        ensure()
        if (accountIds.isEmpty()) return emptyList()
        val marks = accountIds.joinToString(",") { "?" }
        return sql.rows(
            "SELECT e.accountId AS a, e.id AS i FROM email_body_fts f JOIN emails e ON e.rowid = f.docid " +
                "AND e.id = f.emailId AND e.accountId = f.accountId " +
                "WHERE email_body_fts MATCH ? AND e.accountId IN ($marks) ORDER BY e.sortKey DESC LIMIT ?",
            match, *accountIds.toTypedArray(), limit,
        ).map { (it["a"] as String) to (it["i"] as String) }
    }

    companion object {
        /** 32 KB of text per message (design B.3). */
        const val MAX_CHARS = 32 * 1024
        const val CREATE_SQL = "CREATE VIRTUAL TABLE IF NOT EXISTS email_body_fts USING fts4(body, emailId, accountId, " +
            "notindexed=emailId, notindexed=accountId, tokenize=unicode61 \"remove_diacritics=1\")"

        /** The searchable text of a body: the text part, else the HTML with its tags dropped. */
        fun plainText(textBody: String?, htmlBody: String?): String {
            if (!textBody.isNullOrBlank()) return textBody
            val html = htmlBody ?: return ""
            return html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
                .replace(Regex("<[^>]+>"), " ")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace(Regex("\\s+"), " ").trim()
        }
    }
}
