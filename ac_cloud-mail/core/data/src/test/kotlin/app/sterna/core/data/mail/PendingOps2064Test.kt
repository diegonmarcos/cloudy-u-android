package app.sterna.core.data.mail

import app.sterna.core.data.db.PENDING_OPS_CREATE_SQL
import app.sterna.core.jmap.JmapException
import app.sterna.core.jmap.model.EmailSetResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * #2064 step 3, tests T2 to T7 of the design (B.11) on a real SQLite (JDBC), against the same SQL the app runs on Room.
 *
 * Planted defects that turn it red (test/mutations-2064.json): the op written outside the transaction of the visible
 * change; the "change back = nothing to send" check dropped; a superseded move applied anyway; a refusal reverting the
 * whole row from its base; the projection guarded by the in-memory set only; the #1869 file's 500 cap kept; a transport
 * failure counted as a refusal.
 */
class PendingOps2064Test {
    private lateinit var db: Connection
    private var clock = 1_000_000L

    /** [PendingOps.Sql] over JDBC, with nested transactions and an optional injected crash. */
    inner class JdbcSql : PendingOps.Sql {
        var depth = 0
        var crashOn: String? = null
        override fun <T> tx(block: () -> T): T {
            if (depth == 0) db.autoCommit = false
            depth++
            try {
                val r = block()
                depth--
                if (depth == 0) { db.commit(); db.autoCommit = true }
                return r
            } catch (t: Throwable) {
                depth--
                if (depth == 0) { db.rollback(); db.autoCommit = true }
                throw t
            }
        }
        override fun exec(sql: String, vararg args: Any?) {
            crashOn?.let { if (sql.startsWith(it)) throw IllegalStateException("injected crash at: $it") }
            db.prepareStatement(sql).use { st -> args.forEachIndexed { i, a -> st.setObject(i + 1, if (a is Boolean) (if (a) 1 else 0) else a) }; st.executeUpdate() }
        }
        override fun rows(sql: String, vararg args: Any?): List<Map<String, Any?>> =
            db.prepareStatement(sql).use { st ->
                args.forEachIndexed { i, a -> st.setObject(i + 1, if (a is Boolean) (if (a) 1 else 0) else a) }
                st.executeQuery().use { rs ->
                    val md = rs.metaData
                    buildList { while (rs.next()) add((1..md.columnCount).associate { md.getColumnLabel(it) to rs.getObject(it) }) }
                }
            }
    }

    private lateinit var sql: JdbcSql
    private lateinit var ops: PendingOps

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        exec("CREATE TABLE emails (id TEXT NOT NULL, accountId TEXT NOT NULL, mailboxId TEXT NOT NULL, seen INTEGER NOT NULL, flagged INTEGER NOT NULL, keywords TEXT, PRIMARY KEY(accountId, id))")
        exec("CREATE TABLE email_keywords (accountId TEXT NOT NULL, emailId TEXT NOT NULL, keyword TEXT NOT NULL, PRIMARY KEY(accountId, emailId, keyword))")
        exec("CREATE TABLE email_mailboxes (accountId TEXT NOT NULL, emailId TEXT NOT NULL, mailboxId TEXT NOT NULL, PRIMARY KEY(accountId, emailId, mailboxId))")
        PENDING_OPS_CREATE_SQL.forEach { exec(it) }
        sql = JdbcSql()
        ops = PendingOps(sql) { clock }
        email("e1", "inbox")
        email("e2", "inbox")
    }

    @After fun tearDown() = db.close()

    private fun exec(s: String) = db.createStatement().use { it.executeUpdate(s) }
    private fun email(id: String, box: String, seen: Boolean = false, flagged: Boolean = false) {
        exec("INSERT INTO emails (id, accountId, mailboxId, seen, flagged) VALUES ('$id', 'a', '$box', ${if (seen) 1 else 0}, ${if (flagged) 1 else 0})")
        exec("INSERT INTO email_mailboxes VALUES ('a', '$id', '$box')")
    }
    private fun col(id: String, c: String): Any? = sql.rows("SELECT $c AS v FROM emails WHERE accountId = 'a' AND id = ?", id).first()["v"]
    private fun boxes(id: String): Set<String> = sql.rows("SELECT mailboxId FROM email_mailboxes WHERE accountId = 'a' AND emailId = ?", id).map { it["mailboxId"] as String }.toSet()
    private fun opCount(state: String? = null): Int =
        if (state == null) ops.all("a").size else ops.all("a").count { it.state == state }

    // ---- T2: local first, one transaction ----------------------------------------------------------------------------

    @Test fun `T2 a star, a move and a label change the row at once and queue one op each, no network`() {
        ops.setKeyword("a", "e1", PendingOps.FLAGGED, true)
        assertEquals(1, (col("e1", "flagged") as Number).toInt())
        ops.patchMailboxes("a", "e2", add = setOf("archive"), remove = setOf("inbox"))
        assertEquals("the moved row is filed under its target at once", "archive", col("e2", "mailboxId"))
        assertEquals(setOf("archive"), boxes("e2"))
        ops.patchMailboxes("a", "e1", add = setOf("label"), remove = emptySet())
        assertEquals(setOf("inbox", "label"), boxes("e1"))
        assertEquals("inbox", col("e1", "mailboxId"))
        assertEquals(3, opCount(PendingOps.State.QUEUED))
        val star = ops.all("a").first { it.kind == PendingOps.Kind.SET_KEYWORD }
        assertEquals(false, star.base!!["value"].toString().toBoolean())
    }

    @Test fun `T2 the op and the visible change commit together or not at all`() {
        sql.crashOn = "INSERT INTO pending_ops"
        runCatching { ops.setKeyword("a", "e1", PendingOps.FLAGGED, true) }
        assertEquals("a star without its op would never reach the server", 0, (col("e1", "flagged") as Number).toInt())
        runCatching { ops.patchMailboxes("a", "e2", add = setOf("archive"), remove = setOf("inbox")) }
        assertEquals("inbox", col("e2", "mailboxId"))
        assertEquals(setOf("inbox"), boxes("e2"))
        sql.crashOn = null
        assertEquals(0, opCount())
    }

    // ---- T3: coalescing ----------------------------------------------------------------------------------------------

    @Test fun `T3 star then unstar leaves nothing to send and the row as it was`() {
        ops.setKeyword("a", "e1", PendingOps.FLAGGED, true)
        assertEquals(PendingOps.Enqueued.CANCELLED, ops.setKeyword("a", "e1", PendingOps.FLAGGED, false))
        assertEquals(0, opCount())
        assertEquals(0, (col("e1", "flagged") as Number).toInt())
    }

    @Test fun `T3 the later keyword change replaces the earlier one`() {
        ops.setKeyword("a", "e1", PendingOps.SEEN, true)
        ops.setKeyword("a", "e1", PendingOps.FLAGGED, true)
        assertEquals(2, opCount())
        ops.setKeyword("a", "e1", "work", true)
        ops.setKeyword("a", "e1", "work", false)
        // No base known for a user keyword (no column yet): the later value is kept, never two ops.
        assertEquals(1, ops.all("a").count { it.keyword == "work" })
    }

    @Test fun `T2 a user tag changes the row's keyword text and its index at once (v41), and a refusal takes only it back`() {
        exec("UPDATE emails SET keywords = ' \$answered ' WHERE accountId = 'a' AND id = 'e1'")
        ops.setKeyword("a", "e1", "work", true)
        assertEquals(" \$answered work ", col("e1", "keywords"))
        assertEquals(listOf("work"), sql.rows("SELECT keyword FROM email_keywords WHERE accountId = 'a' AND emailId = 'e1'").map { it["keyword"] })
        assertEquals(1, ops.all("a").count { it.keyword == "work" })
        ops.setKeyword("a", "e1", "work", false)
        assertEquals("unsetting it before the replay leaves nothing to send", 0, ops.all("a").count { it.keyword == "work" })
        assertEquals(" \$answered ", col("e1", "keywords"))
        assertEquals(0, sql.rows("SELECT keyword FROM email_keywords WHERE accountId = 'a' AND emailId = 'e1'").size)
    }

    @Test fun `T3 A to B to C is one patch, A to B to A is none`() {
        ops.patchMailboxes("a", "e1", add = setOf("B"), remove = setOf("inbox"))
        assertEquals(PendingOps.Enqueued.MERGED, ops.patchMailboxes("a", "e1", add = setOf("C"), remove = setOf("B")))
        val p = ops.all("a").single()
        assertEquals(setOf("C"), p.add)
        assertEquals(setOf("inbox"), p.remove)
        assertEquals("C", col("e1", "mailboxId"))
        assertEquals(PendingOps.Enqueued.CANCELLED, ops.patchMailboxes("a", "e1", add = setOf("inbox"), remove = setOf("C")))
        assertEquals(0, opCount())
        assertEquals("inbox", col("e1", "mailboxId"))
    }

    @Test fun `T3 an action after a queued destroy is refused`() {
        exec("INSERT INTO pending_ops (accountId, kind, emailId, argsJson, createdMs, state, attempts, notBeforeMs) VALUES ('a', 'DESTROY', 'e1', '{}', 1, 'QUEUED', 0, 0)")
        assertEquals(PendingOps.Enqueued.REFUSED, ops.setKeyword("a", "e1", PendingOps.FLAGGED, true))
        assertEquals(PendingOps.Enqueued.REFUSED, ops.patchMailboxes("a", "e1", add = setOf("B"), remove = setOf("inbox")))
    }

    // ---- T4 / T5: replay and outcomes --------------------------------------------------------------------------------

    private class FakeServer(
        val sets: Map<String, Set<String>>,
        val answer: (Map<String, Map<String, Boolean?>>) -> EmailSetResult,
        override val trashId: String? = "trash",
    ) : PendingOps.Server {
        val updates = mutableListOf<Map<String, Map<String, Boolean?>>>()
        override val maxObjectsInSet: Int = 500
        override suspend fun mailboxIdsOf(emailIds: List<String>) = sets.filterKeys { it in emailIds }
        override suspend fun update(patches: Map<String, Map<String, Boolean?>>): EmailSetResult { updates += patches; return answer(patches) }
    }

    private class Effects : PendingOps.Effects {
        val gone = mutableListOf<String>()
        val acked = mutableListOf<String>()
        override suspend fun serverGone(emailIds: List<String>) { gone += emailIds }
        override suspend fun acknowledged(newState: String?, emailIds: List<String>) { acked += emailIds }
    }

    private val allDone: (Map<String, Map<String, Boolean?>>) -> EmailSetResult = { EmailSetResult("s2", it.keys, emptyMap()) }

    @Test fun `T4 one Email set with patch paths, then the ops are gone`() = runBlocking {
        ops.setKeyword("a", "e1", PendingOps.FLAGGED, true)
        ops.setKeyword("a", "e1", PendingOps.SEEN, true)
        ops.patchMailboxes("a", "e2", add = setOf("archive"), remove = setOf("inbox"))
        val server = FakeServer(mapOf("e2" to setOf("inbox")), allDone)
        val fx = Effects()
        val r = ops.replay("a", server, fx)
        assertEquals("one request for every queued action", 1, server.updates.size)
        val u = server.updates.single()
        assertEquals(mapOf("keywords/\$flagged" to true, "keywords/\$seen" to true), u["e1"])
        assertEquals("a move is a patch of two paths, never the whole mailboxIds map", mapOf("mailboxIds/archive" to true, "mailboxIds/inbox" to null), u["e2"])
        assertEquals(3, r.sent)
        assertEquals(0, opCount())
        assertEquals(setOf("e1", "e2"), fx.acked.toSet())
    }

    @Test fun `T5 notFound supersedes the op and prunes the row`() = runBlocking {
        ops.setKeyword("a", "e1", PendingOps.FLAGGED, true)
        val fx = Effects()
        ops.replay("a", FakeServer(emptyMap(), { EmailSetResult(null, emptySet(), mapOf("e1" to "notFound")) }), fx)
        assertEquals(1, opCount(PendingOps.State.SUPERSEDED))
        assertEquals(listOf("e1"), fx.gone)
    }

    @Test fun `T5 a move another client made first stands, the local move is superseded`() = runBlocking {
        ops.patchMailboxes("a", "e2", add = setOf("archive"), remove = setOf("inbox"))
        // On the server the message already left the Inbox for "projects".
        val server = FakeServer(mapOf("e2" to setOf("projects")), allDone)
        val r = ops.replay("a", server, Effects())
        assertEquals(1, r.superseded)
        assertEquals("nothing is sent for a superseded move", 0, server.updates.size)
        assertEquals("the other move stands locally", setOf("projects"), boxes("e2"))
        assertEquals("projects", col("e2", "mailboxId"))
    }

    @Test fun `T5 a delete still applies after a move elsewhere, as in Trash and nowhere else`() = runBlocking {
        ops.patchMailboxes("a", "e2", add = setOf("trash"), remove = setOf("inbox"))
        val server = FakeServer(mapOf("e2" to setOf("projects", "label")), allDone)
        ops.replay("a", server, Effects())
        assertEquals(mapOf("mailboxIds/trash" to true, "mailboxIds/projects" to null, "mailboxIds/label" to null), server.updates.single()["e2"])
        assertEquals(0, opCount())
    }

    @Test fun `T5 a refusal fails the op and reverts only what it touched`() = runBlocking {
        exec("INSERT INTO email_mailboxes VALUES ('a', 'e2', 'L')")
        ops.patchMailboxes("a", "e2", add = setOf("B"), remove = setOf("inbox"))
        // Changes the op did not make, after it was queued: a label added by a sync, a star.
        exec("INSERT INTO email_mailboxes VALUES ('a', 'e2', 'M')")
        exec("UPDATE emails SET flagged = 1 WHERE id = 'e2'")
        ops.replay("a", FakeServer(mapOf("e2" to setOf("inbox", "L")), { EmailSetResult(null, emptySet(), mapOf("e2" to "invalidProperties")) }), Effects())
        assertEquals(1, opCount(PendingOps.State.FAILED))
        assertEquals("the op's own change is undone, the others stand", setOf("inbox", "L", "M"), boxes("e2"))
        assertEquals("inbox", col("e2", "mailboxId"))
        assertEquals(1, (col("e2", "flagged") as Number).toInt())
    }

    @Test fun `T5 a refused star goes back to its base value`() = runBlocking {
        ops.setKeyword("a", "e1", PendingOps.FLAGGED, true)
        ops.replay("a", FakeServer(emptyMap(), { EmailSetResult(null, emptySet(), mapOf("e1" to "forbidden")) }), Effects())
        assertEquals(0, (col("e1", "flagged") as Number).toInt())
        assertEquals(1, ops.failed().size)
        ops.retryFailed(ops.failed().single().id)
        assertEquals(1, opCount(PendingOps.State.QUEUED))
    }

    @Test fun `T5 a transport failure keeps the op queued with backoff and no attempt limit`() = runBlocking {
        ops.setKeyword("a", "e1", PendingOps.FLAGGED, true)
        val down = FakeServer(emptyMap(), { throw java.io.IOException("unreachable") })
        repeat(12) {
            clock += 10 * 3_600_000L
            ops.replay("a", down, Effects())
        }
        val op = ops.all("a").single()
        assertEquals(PendingOps.State.QUEUED, op.state)
        assertEquals(12, op.attempts)
        assertEquals("backoff capped at one hour", clock + 3_600_000L, op.notBeforeMs)
        assertEquals(1, (col("e1", "flagged") as Number).toInt())
        // Not due yet: nothing is sent.
        val up = FakeServer(emptyMap(), allDone)
        ops.replay("a", up, Effects())
        assertEquals(0, up.updates.size)
        clock += 3_600_000L
        ops.replay("a", up, Effects())
        assertEquals(0, opCount())
    }

    @Test fun `T5 rateLimit is a later, not a never`() = runBlocking {
        ops.setKeyword("a", "e1", PendingOps.FLAGGED, true)
        ops.replay("a", FakeServer(emptyMap(), { EmailSetResult(null, emptySet(), mapOf("e1" to "rateLimit")) }), Effects())
        assertEquals(1, opCount(PendingOps.State.QUEUED))
        assertEquals(1, (col("e1", "flagged") as Number).toInt())
    }

    @Test fun `T5 a 401 is handed to the caller with every op still queued`() = runBlocking {
        ops.setKeyword("a", "e1", PendingOps.FLAGGED, true)
        val r = runCatching { ops.replay("a", FakeServer(emptyMap(), { throw JmapException("unauthorized", httpCode = 401) }), Effects()) }
        assertTrue(r.exceptionOrNull() is JmapException)
        val op = ops.all("a").single()
        assertEquals(PendingOps.State.QUEUED, op.state)
        assertEquals(0, op.attempts)
    }

    @Test fun `T5 undo before replay deletes the gesture's ops and restores the row`() {
        ops.patchMailboxes("a", "e2", add = setOf("archive"), remove = setOf("inbox"), undoGroup = "g1")
        ops.setKeyword("a", "e1", PendingOps.FLAGGED, true, undoGroup = "g2")
        assertEquals(setOf("e2"), ops.undoQueued("a", "g1"))
        assertEquals("inbox", col("e2", "mailboxId"))
        assertEquals(setOf("inbox"), boxes("e2"))
        assertEquals(1, opCount())
    }

    // ---- T6: echo protection -----------------------------------------------------------------------------------------

    @Test fun `T6 a stale echo does not overwrite a queued change, also after a process restart`() {
        ops.setKeyword("a", "e1", PendingOps.FLAGGED, true)
        // A new process: a fresh PendingOps on the same file, an empty in-memory guard.
        val restarted = PendingOps(sql) { clock }
        val rule = PendingProtection.rule(restarted.protectedIds("a")) { false }
        assertTrue(rule("e1"))
        assertFalse(rule("e2"))
        val stale = app.sterna.core.jmap.model.Email(id = "e1", mailboxId = "inbox")
        val plan = FolderFiling.plan("inbox", listOf(stale), emptyList(), emptyList(), emptyMap(), setOf("e1"), rule)
        assertTrue("the server's old value would have replaced the star", plan.rows.isEmpty())
    }

    @Test fun `T6 the repository's projections read the durable log`() {
        val repo = File("src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt").readText()
        assertEquals("every projection guard goes through protectionOf", 0, Regex("isProtected = \\{ isRecentlyMutated").findAll(repo).count())
        assertTrue(Regex("isProtected = protectionOf\\(").findAll(repo).count() >= 2)
        assertTrue(repo.contains("return PendingProtection.rule(pending) { isRecentlyMutated(accountId, it) }"))
    }

    // ---- T7: the #1869 file ------------------------------------------------------------------------------------------

    @Test fun `T7 600 queued read states become 600 ops and the file goes`() {
        val dir = java.nio.file.Files.createTempDirectory("readq").toFile()
        try {
            val f = File(dir, "pending-read-state.tsv")
            f.writeText((1..600).joinToString("") { "a\tm$it\t${it % 2}\n" })
            assertEquals(600, ops.importReadQueue(f))
            assertFalse(f.exists())
            val all = ops.all("a")
            assertEquals("none dropped", 600, all.size)
            assertEquals(true, all.first { it.emailId == "m1" }.value)
            assertEquals(false, all.first { it.emailId == "m2" }.value)
            assertNull(ops.importReadQueue(f).takeIf { it != 0 })
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- wiring: the repository's actions are local first ------------------------------------------------------------

    @Test fun `T2 the repository's actions write locally before any request`() {
        val repo = File("src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt").readText()
        fun body(name: String) = repo.substringAfter("suspend fun $name(").let { it.substring(0, it.indexOf("\n    suspend fun ").takeIf { i -> i > 0 } ?: it.length) }
        for ((fn, local) in listOf(
            "setFlagged" to "ops.setKeyword(credentials.id, emailId, \"\\\$flagged\", flagged)",
            "setUserKeyword" to "ops.setKeyword(credentials.id, emailId, keyword, value)",
            "addToMailbox" to "ops.patchMailboxes(credentials.id, emailId, add = setOf(mailboxId), remove = emptySet())",
            "removeFromMailbox" to "ops.patchMailboxes(credentials.id, emailId, add = emptySet(), remove = setOf(mailboxId))",
            "moveToMailbox" to "ops.patchMailboxes(credentials.id, emailId, add = setOf(targetMailboxId), remove = setOfNotNull(source))",
            "markReadQueued" to "ops.setKeyword(credentials.id, emailId, PendingOps.SEEN, seen)",
        )) {
            val b = body(fn)
            val at = b.indexOf(local)
            assertTrue("$fn: the local step is gone", at > 0)
            val branch = b.substring(b.lastIndexOf("pendingOps", at).coerceAtLeast(0), b.indexOf("return", at))
            assertFalse("$fn: the local branch reaches the network", branch.contains("connect(") || branch.contains("client."))
            val net = b.indexOf("connect(credentials)")
            assertTrue("$fn: the local step must come before any request", net < 0 || at < net)
        }
    }

    // ---- bulk and undo -------------------------------------------------------------------------------------------------

    @Test fun `T3 a bulk move and its undo leave nothing to send and every row where it was`() {
        email("e3", "work")
        for ((id, src) in listOf("e1" to "inbox", "e3" to "work")) ops.patchMailboxes("a", id, add = setOf("archive"), remove = setOf(src), undoGroup = "g")
        assertEquals(2, opCount())
        // The undo is the inverse patch per message (restoreAll): queued forward moves cancel.
        for ((id, src) in listOf("e1" to "inbox", "e3" to "work")) ops.patchMailboxes("a", id, add = setOf(src), remove = setOf("archive"))
        assertEquals(0, opCount())
        assertEquals("inbox", col("e1", "mailboxId"))
        assertEquals("work", col("e3", "mailboxId"))
    }

    @Test fun `T2 bulk moves and their undo are local first when the phone holds the rows`() {
        val repo = File("src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt").readText()
        val bulk = repo.substringAfter("private suspend fun jmapMoveAll(").substringBefore("private suspend fun jmapDestroyAll(")
        val local = bulk.indexOf("if (ops != null && rows.map { it.id }.toSet().containsAll(emailIds)) {")
        assertTrue("the bulk move's local branch is gone", local > 0)
        assertTrue(bulk.indexOf("ops.patchMailboxes(localAccountId, it.id, add = setOf(target), remove = setOf(it.mailboxId), undoGroup = group)") > local)
        assertTrue("the local branch comes before the request", local < bulk.indexOf("client.move("))
        val undo = repo.substringAfter("suspend fun restoreAll(").substringBefore("val ctx = connect(credentials)")
        assertTrue("the undo's local branch is gone",
            undo.contains("ops.patchMailboxes(credentials.id, it.emailId, add = setOf(it.sourceMailboxId), remove = setOf(it.destMailboxId!!))"))
    }
}
