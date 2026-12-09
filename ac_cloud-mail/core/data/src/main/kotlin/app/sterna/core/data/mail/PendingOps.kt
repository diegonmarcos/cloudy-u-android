package app.sterna.core.data.mail

import app.sterna.core.jmap.model.EmailSetResult
import app.sterna.core.jmap.JmapException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * #2064 step 3 (design B.8): every user action is a LOCAL TRANSACTION FIRST. The visible change (the `emails` row, its
 * `email_mailboxes` set) and one durable `pending_ops` row are written together ([apply]); the network only replays the
 * log ([replay]). Offline, on a weak link, after a process death: the action stays done on the phone and goes out when a
 * link allows. The projection reads [protectedIds] so a server echo older than the action never overwrites it, also
 * after a restart (the in-memory `recentlyMutated` guard only covers the ack-to-echo gap).
 *
 * Written against [Sql] (plain statements) so the same code runs on Room's connection in the app and on a real SQLite
 * through JDBC in the JVM tests.
 */
class PendingOps(private val sql: Sql, private val now: () -> Long = System::currentTimeMillis) {

    /** The SQL the log needs: one transaction, statements, rows as maps. */
    interface Sql {
        fun <T> tx(block: () -> T): T
        fun exec(sql: String, vararg args: Any?)
        fun rows(sql: String, vararg args: Any?): List<Map<String, Any?>>
    }

    object Kind {
        const val SET_KEYWORD = "SET_KEYWORD"
        const val MAILBOX_PATCH = "MAILBOX_PATCH"
        const val DESTROY = "DESTROY"
        const val MAILBOX_CREATE = "MAILBOX_CREATE"
        const val MAILBOX_RENAME = "MAILBOX_RENAME"
        const val MAILBOX_DELETE = "MAILBOX_DELETE"
        const val SUBSCRIBE = "SUBSCRIBE"
    }

    object State {
        const val QUEUED = "QUEUED"
        const val SENDING = "SENDING"
        const val FAILED = "FAILED"
        const val SUPERSEDED = "SUPERSEDED"
    }

    data class Op(
        val id: Long,
        val accountId: String,
        val kind: String,
        val emailId: String?,
        val mailboxId: String?,
        val args: JsonObject,
        val base: JsonObject?,
        val createdMs: Long,
        val state: String,
        val attempts: Int,
        val notBeforeMs: Long,
        val lastError: String?,
        val undoGroup: String?,
    ) {
        val keyword: String? get() = args["keyword"]?.jsonPrimitive?.contentOrNull
        val value: Boolean? get() = args["value"]?.jsonPrimitive?.booleanOrNull
        val add: Set<String> get() = args["add"]?.jsonArray?.map { it.jsonPrimitive.content }?.toSet().orEmpty()
        val remove: Set<String> get() = args["remove"]?.jsonArray?.map { it.jsonPrimitive.content }?.toSet().orEmpty()
    }

    /** What [apply] did with a new action. */
    enum class Enqueued { QUEUED, MERGED, CANCELLED, REFUSED }

    // ---- the local step --------------------------------------------------------------------------------------------

    /**
     * Set [keyword] to [value] on ([accountId], [emailId]): the `seen` / `flagged` column for `$seen` / `$flagged`, and
     * the op, in ONE transaction. Coalesced with a queued op on the same keyword: the later replaces it, and a change
     * back to the value the server still holds removes both (nothing to send).
     */
    fun setKeyword(accountId: String, emailId: String, keyword: String, value: Boolean, undoGroup: String? = null): Enqueued =
        sql.tx { setKeywordLocal(accountId, emailId, keyword, value, undoGroup) }

    private fun setKeywordLocal(accountId: String, emailId: String, keyword: String, value: Boolean, undoGroup: String?): Enqueued {
            val column = KEYWORD_COLUMNS[keyword]
            val before: Boolean? = column?.let { col ->
                sql.rows("SELECT $col AS v FROM emails WHERE accountId = ? AND id = ?", accountId, emailId)
                    .firstOrNull()?.get("v")?.let { asLong(it) != 0L }
            } ?: localKeyword(accountId, emailId, keyword)
            if (column != null) {
                sql.exec("UPDATE emails SET $column = ? WHERE accountId = ? AND id = ?", if (value) 1 else 0, accountId, emailId)
            } else {
                setLocalKeyword(accountId, emailId, keyword, value)
            }
            val queued = queuedFor(accountId, emailId)
            if (queued.any { it.kind == Kind.DESTROY }) return Enqueued.REFUSED
            val same = queued.filter { it.kind == Kind.SET_KEYWORD && it.keyword == keyword && it.state == State.QUEUED }
            // The value the server holds: the base of the first queued op on this keyword, else what the row showed now.
            val base: Boolean? = same.firstOrNull()?.base?.get("value")?.jsonPrimitive?.booleanOrNull ?: before
            same.forEach { delete(it.id) }
            if (same.isNotEmpty() && base != null && base == value) return Enqueued.CANCELLED
            insert(
                accountId, Kind.SET_KEYWORD, emailId, null,
                buildJsonObject { put("keyword", keyword); put("value", value) },
                base?.let { b -> buildJsonObject { put("value", b) } },
                undoGroup,
            )
            return if (same.isEmpty()) Enqueued.QUEUED else Enqueued.MERGED
    }

    /**
     * Change the mailbox set of ([accountId], [emailId]): add [add], remove [remove] (a move is one patch with both). The
     * local `email_mailboxes` set and the row's filing (`emails.mailboxId`, moved to the first added mailbox when it
     * leaves its own) change in the same transaction as the op. A queued patch is composed with this one (A->B then
     * B->C = A->C; A->B then B->A = nothing left to send).
     */
    fun patchMailboxes(
        accountId: String,
        emailId: String,
        add: Set<String>,
        remove: Set<String>,
        undoGroup: String? = null,
    ): Enqueued = sql.tx { patchMailboxesLocal(accountId, emailId, add, remove, undoGroup) }

    private fun patchMailboxesLocal(accountId: String, emailId: String, add: Set<String>, remove: Set<String>, undoGroup: String?): Enqueued {
        val queued = queuedFor(accountId, emailId)
        if (queued.any { it.kind == Kind.DESTROY }) return Enqueued.REFUSED
        val primary = sql.rows("SELECT mailboxId FROM emails WHERE accountId = ? AND id = ?", accountId, emailId)
            .firstOrNull()?.get("mailboxId") as String?
        val members = sql.rows("SELECT mailboxId FROM email_mailboxes WHERE accountId = ? AND emailId = ?", accountId, emailId)
            .map { it["mailboxId"] as String }.toSet()
        val current = members + listOfNotNull(primary)
        val after = (current - remove) + add
        writeMembership(accountId, emailId, primary, after, add)
        val earlier = queued.filter { it.kind == Kind.MAILBOX_PATCH && it.state == State.QUEUED }
        val baseSet: Set<String> = earlier.firstOrNull()?.base?.get("set")?.jsonArray?.map { it.jsonPrimitive.content }?.toSet() ?: current
        val basePrimary: String? = earlier.firstOrNull()?.base?.get("primary")?.jsonPrimitive?.contentOrNull ?: primary
        earlier.forEach { delete(it.id) }
        // Composed against the server's set: add = what is new, remove = what left. Equal sets: nothing to send.
        val netAdd = after - baseSet
        val netRemove = baseSet - after
        if (netAdd.isEmpty() && netRemove.isEmpty()) return Enqueued.CANCELLED
        insert(
            accountId, Kind.MAILBOX_PATCH, emailId, netAdd.firstOrNull(),
            buildJsonObject {
                put("add", JsonArray(netAdd.sorted().map { JsonPrimitive(it) }))
                put("remove", JsonArray(netRemove.sorted().map { JsonPrimitive(it) }))
            },
            buildJsonObject {
                basePrimary?.let { put("primary", it) }
                put("set", JsonArray(baseSet.sorted().map { JsonPrimitive(it) }))
            },
            undoGroup,
        )
        return if (earlier.isEmpty()) Enqueued.QUEUED else Enqueued.MERGED
    }

    private fun writeMembership(accountId: String, emailId: String, primary: String?, after: Set<String>, added: Set<String>) {
        sql.exec("DELETE FROM email_mailboxes WHERE accountId = ? AND emailId = ?", accountId, emailId)
        after.forEach { sql.exec("INSERT OR IGNORE INTO email_mailboxes (accountId, emailId, mailboxId) VALUES (?, ?, ?)", accountId, emailId, it) }
        if (primary != null && primary !in after) {
            val filed = added.firstOrNull { it in after } ?: after.firstOrNull()
            if (filed != null) sql.exec("UPDATE emails SET mailboxId = ? WHERE accountId = ? AND id = ?", filed, accountId, emailId)
        }
    }

    // ---- reads -----------------------------------------------------------------------------------------------------

    /** Ids with an op not yet acknowledged: the projection must not overwrite them with an older server value. */
    fun protectedIds(accountId: String): Set<String> =
        sql.rows(
            "SELECT DISTINCT emailId FROM pending_ops WHERE accountId = ? AND emailId IS NOT NULL AND state IN ('QUEUED', 'SENDING')",
            accountId,
        ).mapNotNull { it["emailId"] as String? }.toHashSet()

    fun queued(accountId: String): List<Op> =
        sql.rows("SELECT * FROM pending_ops WHERE accountId = ? AND state IN ('QUEUED', 'SENDING') ORDER BY id", accountId).map(::op)

    fun failed(): List<Op> = sql.rows("SELECT * FROM pending_ops WHERE state = 'FAILED' ORDER BY id").map(::op)

    fun all(accountId: String): List<Op> = sql.rows("SELECT * FROM pending_ops WHERE accountId = ? ORDER BY id", accountId).map(::op)

    /** The earliest time a queued op of [accountId] may be sent (null: nothing queued). */
    fun nextDue(accountId: String): Long? =
        sql.rows("SELECT MIN(notBeforeMs) AS t FROM pending_ops WHERE accountId = ? AND state = 'QUEUED'", accountId)
            .firstOrNull()?.get("t")?.let(::asLong)

    /** Accounts with queued ops, for the worker. */
    fun accountsWithWork(): List<String> =
        sql.rows("SELECT DISTINCT accountId FROM pending_ops WHERE state IN ('QUEUED', 'SENDING')").map { it["accountId"] as String }

    private fun queuedFor(accountId: String, emailId: String): List<Op> =
        sql.rows(
            "SELECT * FROM pending_ops WHERE accountId = ? AND emailId = ? AND state IN ('QUEUED', 'SENDING') ORDER BY id",
            accountId, emailId,
        ).map(::op)

    // ---- the replay ------------------------------------------------------------------------------------------------

    /** The server side of a replay, bound to one account's JMAP session by the repository (a fake in tests). */
    interface Server {
        /** The current mailbox set of each id; an id absent from the answer is gone on the server. */
        suspend fun mailboxIdsOf(emailIds: List<String>): Map<String, Set<String>>

        /** ONE `Email/set` whose `update` maps each id to patch paths (`keywords/x`, `mailboxIds/y`) -> true or null. */
        suspend fun update(patches: Map<String, Map<String, Boolean?>>): EmailSetResult

        /** The account's Trash, for the "delete still applies" rule. */
        val trashId: String?

        /** Largest number of updates in one request (the session's maxObjectsInSet). */
        val maxObjectsInSet: Int

        /**
         * #2064 folder ops: ONE `Mailbox/set` creating [create] (creation id -> name, parent id or `#creationId`) and
         * renaming [rename] (id -> name). A server without folder ops answers nothing done (the ops wait).
         */
        suspend fun setMailboxes(create: Map<String, Pair<String, String?>>, rename: Map<String, String>): app.sterna.core.jmap.MailboxSetOutcome =
            app.sterna.core.jmap.MailboxSetOutcome()
    }

    /** What the repository does with an outcome: prune a row the server destroyed, advance the Email state. */
    interface Effects {
        suspend fun serverGone(emailIds: List<String>)
        suspend fun acknowledged(newState: String?, emailIds: List<String>)
    }

    data class ReplayReport(val sent: Int, val superseded: Int, val failed: Int, val retry: Int)

    /**
     * Send [accountId]'s queued ops, oldest first, in `Email/set` requests of at most `min(maxObjectsInSet, 50)` messages,
     * each update built from patch paths, never `ifInState` (patches commute with other clients' changes). Per-object
     * outcome as in design B.8: acknowledged -> deleted; `notFound` -> SUPERSEDED and the row pruned; a move another
     * client already made (none of the removed mailboxes is still listed, target not Trash) -> SUPERSEDED, the server's
     * set is taken locally; refused for good -> FAILED and ONLY the touched properties reverted; transport / rate limit /
     * server unavailable -> QUEUED again with backoff 30 s * 2^n capped at 1 h, no attempt limit. A 401 is rethrown with
     * the ops queued again, for the caller's token refresh.
     */
    suspend fun replay(accountId: String, server: Server, effects: Effects, limit: Int = 500): ReplayReport {
        // A SENDING row left by a process death goes out again (patches are idempotent).
        sql.tx { sql.exec("UPDATE pending_ops SET state = 'QUEUED' WHERE accountId = ? AND state = 'SENDING'", accountId) }
        val t = now()
        val due = sql.rows(
            "SELECT * FROM pending_ops WHERE accountId = ? AND state = 'QUEUED' AND notBeforeMs <= ? AND emailId IS NOT NULL " +
                "AND kind IN ('SET_KEYWORD', 'MAILBOX_PATCH') ORDER BY id LIMIT ?",
            accountId, t, limit,
        ).map(::op)
            // A move into a folder created on the phone waits until that folder exists on the server ([replayMailboxes]).
            .filter { op -> (op.add + op.remove).none { isLocalMailbox(it) } }
        if (due.isEmpty()) return ReplayReport(0, 0, 0, 0)
        sql.tx { due.forEach { sql.exec("UPDATE pending_ops SET state = 'SENDING' WHERE id = ?", it.id) } }
        var sent = 0; var superseded = 0; var failed = 0; var retry = 0
        val byEmail = LinkedHashMap<String, MutableList<Op>>()
        due.forEach { byEmail.getOrPut(it.emailId!!) { mutableListOf() } += it }
        val chunk = server.maxObjectsInSet.coerceIn(1, MAX_SET)
        for (ids in byEmail.keys.toList().chunked(chunk)) {
            try {
                val patchIds = ids.filter { id -> byEmail.getValue(id).any { it.kind == Kind.MAILBOX_PATCH } }
                val serverSets = if (patchIds.isEmpty()) emptyMap() else server.mailboxIdsOf(patchIds)
                val patches = LinkedHashMap<String, Map<String, Boolean?>>()
                val gone = mutableListOf<String>()
                for (id in ids) {
                    val paths = LinkedHashMap<String, Boolean?>()
                    for (op in byEmail.getValue(id)) {
                        when (op.kind) {
                            Kind.SET_KEYWORD -> paths["keywords/${op.keyword}"] = if (op.value == true) true else null
                            Kind.MAILBOX_PATCH -> {
                                val have = serverSets[id]
                                if (have == null) { gone += id; continue }
                                val trash = server.trashId
                                if (trash != null && trash in op.add) {
                                    // Delete intent: still applied, as "in Trash, nowhere else".
                                    paths["mailboxIds/$trash"] = true
                                    (have - trash).forEach { paths["mailboxIds/$it"] = null }
                                } else if (op.remove.isNotEmpty() && op.remove.none { it in have }) {
                                    // Another client moved it first: that move stands.
                                    supersede(op, "moved elsewhere"); superseded++
                                    sql.tx { writeMembership(accountId, id, primaryOf(accountId, id), have, have) }
                                } else {
                                    op.add.forEach { paths["mailboxIds/$it"] = true }
                                    op.remove.forEach { paths["mailboxIds/$it"] = null }
                                }
                            }
                        }
                    }
                    if (paths.isNotEmpty() && id !in gone) patches[id] = paths
                }
                if (gone.isNotEmpty()) {
                    gone.forEach { id -> byEmail.getValue(id).forEach { supersede(it, "notFound"); superseded++ } }
                    effects.serverGone(gone)
                }
                if (patches.isEmpty()) continue
                val result = server.update(patches)
                val acked = mutableListOf<String>()
                for (id in patches.keys) {
                    val ops = byEmail.getValue(id).filter { stillSending(it.id) }
                    val err = result.failed[id]
                    when {
                        id in result.done -> {
                            sql.tx { ops.forEach { delete(it.id) } }; sent += ops.size; acked += id
                        }
                        err == SET_ERROR_NOT_FOUND -> {
                            ops.forEach { supersede(it, SET_ERROR_NOT_FOUND) }; superseded += ops.size; effects.serverGone(listOf(id))
                        }
                        err == null || err in RETRYABLE -> { ops.forEach { requeue(it, err ?: "no answer") }; retry += ops.size }
                        else -> { ops.forEach { fail(it, err ?: "refused") }; failed += ops.size }
                    }
                }
                if (acked.isNotEmpty()) effects.acknowledged(result.newState, acked)
            } catch (c: kotlinx.coroutines.CancellationException) {
                ids.flatMap { byEmail.getValue(it) }.forEach { requeueIfSending(it, "cancelled", countAttempt = false) }
                throw c
            } catch (e: JmapException) {
                if (e.httpCode == 401) {
                    ids.flatMap { byEmail.getValue(it) }.forEach { requeueIfSending(it, "401", countAttempt = false) }
                    byEmail.keys.drop(byEmail.keys.indexOf(ids.last()) + 1).flatMap { byEmail.getValue(it) }
                        .forEach { requeueIfSending(it, "401", countAttempt = false) }
                    throw e
                }
                ids.flatMap { byEmail.getValue(it) }.forEach { requeueIfSending(it, e.errorType ?: e.message ?: "error", countAttempt = true) }
                retry += ids.sumOf { byEmail.getValue(it).size }
            } catch (e: java.io.IOException) {
                // Transport: this chunk (an attempt) and every later one (not tried) wait for the next run.
                ids.flatMap { byEmail.getValue(it) }.forEach { requeueIfSending(it, "transport: ${e.javaClass.simpleName}", countAttempt = true) }
                byEmail.values.flatten().forEach { requeueIfSending(it, "not tried", countAttempt = false) }
                retry += ids.sumOf { byEmail.getValue(it).size }
                break
            }
        }
        // Anything still SENDING (a chunk skipped after a transport break) goes back to the queue untouched.
        sql.tx { sql.exec("UPDATE pending_ops SET state = 'QUEUED' WHERE accountId = ? AND state = 'SENDING'", accountId) }
        return ReplayReport(sent, superseded, failed, retry)
    }

    // ---- folders (#2064, design B.8: "Mailbox ops go first ... with a creation id") ----------------------------------

    /**
     * A folder created on the phone: its row under a local id ([newLocalMailboxId], also its JMAP creation id) and the
     * `MAILBOX_CREATE` op, in ONE transaction. Mail can be moved into it at once (the moves wait for the create).
     */
    fun createMailbox(accountId: String, localId: String, name: String, parentId: String?) = sql.tx {
        sql.exec(
            "INSERT OR REPLACE INTO mailboxes (accountId, id, name, role, parentId, sortOrder, totalEmails, unreadEmails, isSubscribed) " +
                "VALUES (?, ?, ?, NULL, ?, ?, 0, 0, 1)",
            accountId, localId, name, parentId, LOCAL_MAILBOX_SORT_ORDER,
        )
        insert(accountId, Kind.MAILBOX_CREATE, null, localId, buildJsonObject { put("name", name); if (parentId != null) put("parentId", parentId) }, null, null)
    }

    /**
     * Rename a folder on the phone: the row's name and the op in ONE transaction. A folder still waiting for its create
     * takes the new name into the create; a later rename replaces a queued one; renaming back to the name the server
     * holds leaves nothing to send.
     */
    fun renameMailbox(accountId: String, mailboxId: String, name: String): Enqueued = sql.tx {
        val before = sql.rows("SELECT name FROM mailboxes WHERE accountId = ? AND id = ?", accountId, mailboxId).firstOrNull()?.get("name") as String?
        sql.exec("UPDATE mailboxes SET name = ? WHERE accountId = ? AND id = ?", name, accountId, mailboxId)
        val queued = mailboxOps(accountId, mailboxId)
        val create = queued.firstOrNull { it.kind == Kind.MAILBOX_CREATE && it.state == State.QUEUED }
        if (create != null) {
            val args = buildJsonObject {
                put("name", name)
                create.args["parentId"]?.jsonPrimitive?.contentOrNull?.let { put("parentId", it) }
            }
            sql.exec("UPDATE pending_ops SET argsJson = ? WHERE id = ?", args.toString(), create.id)
            return@tx Enqueued.MERGED
        }
        val same = queued.filter { it.kind == Kind.MAILBOX_RENAME && it.state == State.QUEUED }
        val base = same.firstOrNull()?.base?.get("name")?.jsonPrimitive?.contentOrNull ?: before
        same.forEach { delete(it.id) }
        if (same.isNotEmpty() && base == name) return@tx Enqueued.CANCELLED
        insert(accountId, Kind.MAILBOX_RENAME, null, mailboxId, buildJsonObject { put("name", name) }, base?.let { b -> buildJsonObject { put("name", b) } }, null)
        if (same.isEmpty()) Enqueued.QUEUED else Enqueued.MERGED
    }

    /**
     * A folder deleted on the phone before its create reached the server: nothing is sent. Its ops go, the moves into it
     * go back to where the messages were, its row goes. False when the folder is on the server: the caller deletes it
     * there (FolderDeleteWorker, after the undo window and with its confirmation rules).
     */
    fun dropLocalMailbox(accountId: String, mailboxId: String): Boolean = sql.tx {
        if (!isLocalMailbox(mailboxId)) return@tx false
        mailboxOps(accountId, mailboxId).forEach { delete(it.id) }
        sql.rows("SELECT * FROM pending_ops WHERE accountId = ? AND kind = 'MAILBOX_PATCH' AND state IN ('QUEUED', 'SENDING', 'FAILED')", accountId)
            .map(::op).filter { mailboxId in it.add || mailboxId in it.remove }
            .forEach { revert(it); delete(it.id) }
        sql.exec("DELETE FROM email_mailboxes WHERE accountId = ? AND mailboxId = ?", accountId, mailboxId)
        sql.exec("DELETE FROM mailboxes WHERE accountId = ? AND id = ?", accountId, mailboxId)
        true
    }

    /**
     * Send [accountId]'s queued folder ops in ONE `Mailbox/set` BEFORE the message ops ([replay]): each create under its
     * creation id (a parent created in the same request by `#reference`), each rename. A created folder takes its server
     * id everywhere it is named on the phone (its row, the messages filed in it, their memberships, the queued moves), in
     * one transaction with the op's removal, so the moves into it go out next. Refused: FAILED and surfaced (a rename
     * takes its old name back); not found: superseded; transport or a retryable answer: queued again with backoff.
     */
    suspend fun replayMailboxes(accountId: String, server: Server): ReplayReport {
        val due = sql.rows(
            "SELECT * FROM pending_ops WHERE accountId = ? AND state = 'QUEUED' AND notBeforeMs <= ? AND kind IN ('MAILBOX_CREATE', 'MAILBOX_RENAME') ORDER BY id",
            accountId, now(),
        ).map(::op)
        if (due.isEmpty()) return ReplayReport(0, 0, 0, 0)
        val creates = due.filter { it.kind == Kind.MAILBOX_CREATE && it.mailboxId != null }
        val createIds = creates.mapNotNull { it.mailboxId }.toSet()
        val create = LinkedHashMap<String, Pair<String, String?>>()
        val sending = mutableListOf<Op>()
        for (op in creates) {
            val parent = op.args["parentId"]?.jsonPrimitive?.contentOrNull
            val parentRef = when {
                parent == null -> null
                !isLocalMailbox(parent) -> parent
                parent in createIds -> "#$parent"
                else -> continue // its parent is not created yet (refused earlier): it waits
            }
            create[op.mailboxId!!] = (op.args["name"]?.jsonPrimitive?.contentOrNull ?: continue) to parentRef
            sending += op
        }
        val rename = LinkedHashMap<String, String>()
        for (op in due.filter { it.kind == Kind.MAILBOX_RENAME && it.mailboxId != null && !isLocalMailbox(it.mailboxId) }) {
            rename[op.mailboxId!!] = op.args["name"]?.jsonPrimitive?.contentOrNull ?: continue
            sending += op
        }
        if (sending.isEmpty()) return ReplayReport(0, 0, 0, 0)
        sql.tx { sending.forEach { sql.exec("UPDATE pending_ops SET state = 'SENDING' WHERE id = ?", it.id) } }
        val result = try {
            server.setMailboxes(create, rename)
        } catch (c: kotlinx.coroutines.CancellationException) {
            sending.forEach { requeueIfSending(it, "cancelled", countAttempt = false) }
            throw c
        } catch (e: JmapException) {
            sending.forEach { requeueIfSending(it, e.errorType ?: e.message ?: "error", countAttempt = e.httpCode != 401) }
            if (e.httpCode == 401) throw e
            return ReplayReport(0, 0, 0, sending.size)
        } catch (e: java.io.IOException) {
            sending.forEach { requeueIfSending(it, "transport: ${e.javaClass.simpleName}", countAttempt = true) }
            return ReplayReport(0, 0, 0, sending.size)
        }
        var sent = 0; var superseded = 0; var failed = 0; var retry = 0
        for (op in sending) {
            val id = op.mailboxId!!
            if (op.kind == Kind.MAILBOX_CREATE) {
                val serverId = result.created[id]
                val err = result.notCreated[id]
                when {
                    serverId != null -> { sql.tx { rewriteMailboxId(accountId, id, serverId); delete(op.id) }; sent++ }
                    err == null || RETRYABLE.contains(err) -> { requeue(op, err ?: "no answer"); retry++ }
                    else -> { sql.tx { sql.exec("UPDATE pending_ops SET state = 'FAILED', lastError = ? WHERE id = ?", err, op.id) }; failed++ }
                }
            } else {
                val err = result.notUpdated[id]
                when {
                    id in result.updated -> { sql.tx { delete(op.id) }; sent++ }
                    err == SET_ERROR_NOT_FOUND -> { supersede(op, SET_ERROR_NOT_FOUND); superseded++ }
                    err == null || RETRYABLE.contains(err) -> { requeue(op, err ?: "no answer"); retry++ }
                    else -> { fail(op, err ?: "refused"); failed++ }
                }
            }
        }
        sql.tx { sql.exec("UPDATE pending_ops SET state = 'QUEUED' WHERE accountId = ? AND state = 'SENDING' AND kind IN ('MAILBOX_CREATE', 'MAILBOX_RENAME')", accountId) }
        return ReplayReport(sent, superseded, failed, retry)
    }

    /** A created folder's server id replaces its local id everywhere the phone names it (caller's transaction). */
    private fun rewriteMailboxId(accountId: String, localId: String, serverId: String) {
        sql.exec("UPDATE OR REPLACE mailboxes SET id = ? WHERE accountId = ? AND id = ?", serverId, accountId, localId)
        sql.exec("UPDATE mailboxes SET parentId = ? WHERE accountId = ? AND parentId = ?", serverId, accountId, localId)
        sql.exec("UPDATE emails SET mailboxId = ? WHERE accountId = ? AND mailboxId = ?", serverId, accountId, localId)
        sql.exec("UPDATE OR REPLACE email_mailboxes SET mailboxId = ? WHERE accountId = ? AND mailboxId = ?", serverId, accountId, localId)
        val quoted = JsonPrimitive(localId).toString()
        val replacement = JsonPrimitive(serverId).toString()
        sql.exec(
            "UPDATE pending_ops SET mailboxId = CASE WHEN mailboxId = ? THEN ? ELSE mailboxId END, " +
                "argsJson = REPLACE(argsJson, ?, ?), baseJson = REPLACE(baseJson, ?, ?) WHERE accountId = ?",
            localId, serverId, quoted, replacement, quoted, replacement, accountId,
        )
    }

    private fun mailboxOps(accountId: String, mailboxId: String): List<Op> =
        sql.rows(
            "SELECT * FROM pending_ops WHERE accountId = ? AND mailboxId = ? AND kind IN ('MAILBOX_CREATE', 'MAILBOX_RENAME') " +
                "AND state IN ('QUEUED', 'SENDING', 'FAILED') ORDER BY id",
            accountId, mailboxId,
        ).map(::op)

    private fun stillSending(id: Long): Boolean =
        sql.rows("SELECT state FROM pending_ops WHERE id = ?", id).firstOrNull()?.get("state") == State.SENDING

    private fun primaryOf(accountId: String, emailId: String): String? =
        sql.rows("SELECT mailboxId FROM emails WHERE accountId = ? AND id = ?", accountId, emailId).firstOrNull()?.get("mailboxId") as String?

    private fun supersede(op: Op, why: String) = sql.tx {
        sql.exec("UPDATE pending_ops SET state = 'SUPERSEDED', lastError = ? WHERE id = ?", why, op.id)
    }

    private fun requeue(op: Op, why: String) = requeueIfSending(op, why, countAttempt = true)

    private fun requeueIfSending(op: Op, why: String, countAttempt: Boolean) = sql.tx {
        val row = sql.rows("SELECT attempts, state FROM pending_ops WHERE id = ?", op.id).firstOrNull() ?: return@tx
        if (row["state"] != State.SENDING) return@tx
        val attempts = asLong(row["attempts"]!!).toInt() + if (countAttempt) 1 else 0
        val wait = if (countAttempt) backoffMs(attempts) else 0L
        sql.exec(
            "UPDATE pending_ops SET state = 'QUEUED', attempts = ?, notBeforeMs = ?, lastError = ? WHERE id = ?",
            attempts, now() + wait, why, op.id,
        )
    }

    /** FAILED, kept for the user; ONLY the properties this op touched go back to [Op.base]. */
    private fun fail(op: Op, why: String) = sql.tx {
        sql.exec("UPDATE pending_ops SET state = 'FAILED', lastError = ? WHERE id = ?", why, op.id)
        revert(op)
    }

    /** #2064 step 8: a keyword other than $seen / $flagged as the phone holds it (`emails.keywords`, v41); null = not known. */
    private fun localKeyword(accountId: String, emailId: String, keyword: String): Boolean? =
        (sql.rows("SELECT keywords AS k FROM emails WHERE accountId = ? AND id = ?", accountId, emailId).firstOrNull()?.get("k") as String?)
            ?.let { app.sterna.core.data.db.EmailKeywords.decode(it).contains(keyword) }

    /** #2064 step 8: the row's keyword text and the `email_keywords` index changed together, in the caller's transaction. */
    private fun setLocalKeyword(accountId: String, emailId: String, keyword: String, value: Boolean) {
        val current = sql.rows("SELECT keywords AS k FROM emails WHERE accountId = ? AND id = ?", accountId, emailId).firstOrNull() ?: return
        val next = app.sterna.core.data.db.EmailKeywords.with(current["k"] as String?, keyword, value)
        sql.exec("UPDATE emails SET keywords = ? WHERE accountId = ? AND id = ?", next, accountId, emailId)
        if (value) {
            sql.exec("INSERT OR IGNORE INTO email_keywords (accountId, emailId, keyword) VALUES (?, ?, ?)", accountId, emailId, keyword)
        } else {
            sql.exec("DELETE FROM email_keywords WHERE accountId = ? AND emailId = ? AND keyword = ?", accountId, emailId, keyword)
        }
    }

    private fun revert(op: Op) {
        if (op.kind == Kind.MAILBOX_RENAME) {
            val name = op.base?.get("name")?.jsonPrimitive?.contentOrNull ?: return
            sql.exec("UPDATE mailboxes SET name = ? WHERE accountId = ? AND id = ?", name, op.accountId, op.mailboxId)
            return
        }
        val email = op.emailId ?: return
        val base = op.base ?: return
        when (op.kind) {
            Kind.SET_KEYWORD -> {
                val v = base["value"]?.jsonPrimitive?.booleanOrNull ?: return
                val col = KEYWORD_COLUMNS[op.keyword]
                if (col == null) {
                    op.keyword?.let { setLocalKeyword(op.accountId, email, it, v) }
                    return
                }
                sql.exec("UPDATE emails SET $col = ? WHERE accountId = ? AND id = ?", if (v) 1 else 0, op.accountId, email)
            }
            Kind.MAILBOX_PATCH -> {
                // Only the mailboxes this op changed are put back; any other membership change stands.
                val now = sql.rows("SELECT mailboxId FROM email_mailboxes WHERE accountId = ? AND emailId = ?", op.accountId, email)
                    .map { it["mailboxId"] as String }.toSet()
                val restored = (now - op.add) + op.remove
                sql.exec("DELETE FROM email_mailboxes WHERE accountId = ? AND emailId = ?", op.accountId, email)
                restored.forEach {
                    sql.exec("INSERT OR IGNORE INTO email_mailboxes (accountId, emailId, mailboxId) VALUES (?, ?, ?)", op.accountId, email, it)
                }
                val primary = base["primary"]?.jsonPrimitive?.contentOrNull
                if (primary != null && primary in restored) {
                    sql.exec("UPDATE emails SET mailboxId = ? WHERE accountId = ? AND id = ?", primary, op.accountId, email)
                }
            }
        }
    }

    /**
     * Undo of one gesture ([undoGroup]) before its replay: its QUEUED ops are deleted and the touched properties go back
     * to their base, locally, with no request. Returns the ids put back; ops already sent are not here (the caller
     * enqueues the inverse change for those, as a new op).
     */
    fun undoQueued(accountId: String, undoGroup: String): Set<String> = sql.tx {
        val ops = sql.rows(
            "SELECT * FROM pending_ops WHERE accountId = ? AND undoGroup = ? AND state = 'QUEUED' ORDER BY id DESC", accountId, undoGroup,
        ).map(::op)
        ops.forEach { revert(it); delete(it.id) }
        ops.mapNotNull { it.emailId }.toSet()
    }

    // ---- user decisions on a failed op (Outbox screen) ---------------------------------------------------------------

    fun retryFailed(id: Long) = sql.tx {
        sql.exec("UPDATE pending_ops SET state = 'QUEUED', attempts = 0, notBeforeMs = 0, lastError = NULL WHERE id = ? AND state = 'FAILED'", id)
    }

    fun discardFailed(id: Long) = sql.tx { sql.exec("DELETE FROM pending_ops WHERE id = ? AND state = 'FAILED'", id) }

    /** SUPERSEDED rows are a sync log kept 7 days. */
    fun pruneSuperseded() = sql.tx {
        sql.exec("DELETE FROM pending_ops WHERE state = 'SUPERSEDED' AND createdMs < ?", now() - SUPERSEDED_KEEP_MS)
    }

    fun dropAccount(accountId: String) = sql.tx { sql.exec("DELETE FROM pending_ops WHERE accountId = ?", accountId) }

    // ---- the #1869 read-state file -----------------------------------------------------------------------------------

    /**
     * One-time move of `pending-read-state.tsv` into the log: every line becomes a `SET_KEYWORD $seen` op (none dropped,
     * the file's 500 cap is gone with it), then the file is deleted. Lines of an already-imported file are not doubled:
     * the import and the delete are idempotent per (account, message) through the coalescing.
     */
    fun importReadQueue(file: java.io.File?): Int {
        if (file == null || !file.isFile) return 0
        val entries = ReadStateQueue(file).all()
        sql.tx {
            entries.forEach { e ->
                sql.rows(
                    "SELECT id FROM pending_ops WHERE accountId = ? AND emailId = ? AND kind = 'SET_KEYWORD' AND state = 'QUEUED' " +
                        "AND argsJson LIKE '%\"\$seen\"%'",
                    e.accountId, e.emailId,
                ).forEach { delete(asLong(it["id"]!!)) }
                insert(
                    e.accountId, Kind.SET_KEYWORD, e.emailId, null,
                    buildJsonObject { put("keyword", SEEN); put("value", e.seen) }, null, null,
                )
            }
        }
        file.delete()
        return entries.size
    }

    // ---- rows ------------------------------------------------------------------------------------------------------

    private fun insert(
        accountId: String, kind: String, emailId: String?, mailboxId: String?, args: JsonObject, base: JsonObject?, undoGroup: String?,
    ) {
        sql.exec(
            "INSERT INTO pending_ops (accountId, kind, emailId, mailboxId, argsJson, baseJson, createdMs, state, attempts, notBeforeMs, lastError, undoGroup) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, 'QUEUED', 0, 0, NULL, ?)",
            accountId, kind, emailId, mailboxId, args.toString(), base?.toString(), now(), undoGroup,
        )
    }

    private fun delete(id: Long) = sql.exec("DELETE FROM pending_ops WHERE id = ?", id)

    private fun op(r: Map<String, Any?>) = Op(
        id = asLong(r["id"]!!),
        accountId = r["accountId"] as String,
        kind = r["kind"] as String,
        emailId = r["emailId"] as String?,
        mailboxId = r["mailboxId"] as String?,
        args = JSON.parseToJsonElement(r["argsJson"] as String).jsonObject,
        base = (r["baseJson"] as String?)?.let { JSON.parseToJsonElement(it) as? JsonObject },
        createdMs = asLong(r["createdMs"]!!),
        state = r["state"] as String,
        attempts = asLong(r["attempts"]!!).toInt(),
        notBeforeMs = asLong(r["notBeforeMs"]!!),
        lastError = r["lastError"] as String?,
        undoGroup = r["undoGroup"] as String?,
    )

    companion object {
        const val SEEN = "\$seen"
        const val FLAGGED = "\$flagged"
        /** The keywords that are columns of `emails` (the list's covering index needs them there). */
        val KEYWORD_COLUMNS = mapOf(SEEN to "seen", FLAGGED to "flagged")
        const val MAX_SET = 50

        /** #2064 folder ops: the id of a folder created on the phone and not yet on the server (also its creation id). */
        const val LOCAL_MAILBOX_PREFIX = "local-"
        /** Where a folder created on the phone sorts until the server lists it (after the server's own folders). */
        const val LOCAL_MAILBOX_SORT_ORDER = 1_000_000
        fun newLocalMailboxId(): String = LOCAL_MAILBOX_PREFIX + java.util.UUID.randomUUID().toString().replace("-", "")
        fun isLocalMailbox(id: String?): Boolean = id != null && id.startsWith(LOCAL_MAILBOX_PREFIX) && id.length == LOCAL_MAILBOX_PREFIX.length + 32
        const val SET_ERROR_NOT_FOUND = "notFound"
        /** Per-object or method answers that mean "later", not "never". */
        val RETRYABLE = setOf("rateLimit", "serverUnavailable", "serverFail", app.sterna.core.jmap.Jmap.SET_ERROR_TRANSPORT)
        const val SUPERSEDED_KEEP_MS = 7L * 24 * 60 * 60 * 1000
        private val JSON = Json { ignoreUnknownKeys = true }

        /** 30 s * 2^(n-1), capped at 1 h. */
        fun backoffMs(attempts: Int): Long {
            val n = (attempts - 1).coerceIn(0, 20)
            return (30_000L shl n).coerceAtMost(3_600_000L)
        }

        private fun asLong(v: Any): Long = when (v) {
            is Long -> v
            is Int -> v.toLong()
            is Number -> v.toLong()
            is String -> v.toLong()
            else -> error("not a number: $v")
        }
    }
}
