package app.sterna.core.data.mail

import app.sterna.core.data.db.PENDING_OPS_CREATE_SQL
import app.sterna.core.jmap.MailboxSetOutcome
import app.sterna.core.jmap.model.EmailSetResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * #2064 folder operations as queued ops (design B.8 "Mailbox ops go first ... with a creation id"), T2 / T4 / T5 for
 * folders, on a real SQLite (JDBC) with the SQL the app runs: create, rename and a move into the new folder work with no
 * link; the replay sends ONE Mailbox/set (the create under its creation id, a child by `#reference`, the rename), the
 * folder takes its server id everywhere on the phone, and only then the move goes out, naming the server id.
 *
 * Planted defects that turn it red (test/mutations-2064.json): the move into a folder not yet created sent with the local
 * id (`move-before-create`); the server id not taking the local one's place (`created-id-not-rewritten`); a rename back
 * to the server's name still sent (`rename-back-sent`).
 */
class FolderOps2064Test {
    private lateinit var db: Connection
    private var clock = 5_000_000L

    private inner class JdbcSql : PendingOps.Sql {
        var depth = 0
        override fun <T> tx(block: () -> T): T {
            if (depth == 0) db.autoCommit = false
            depth++
            try {
                val r = block(); depth--
                if (depth == 0) { db.commit(); db.autoCommit = true }
                return r
            } catch (t: Throwable) {
                depth--
                if (depth == 0) { db.rollback(); db.autoCommit = true }
                throw t
            }
        }
        override fun exec(sql: String, vararg args: Any?) {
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

    /** A JMAP server: folders by id, each message's mailbox set; records every request. */
    private inner class FakeServer : PendingOps.Server {
        val folders = linkedMapOf("inbox" to "Inbox", "work" to "Work")
        val parents = mutableMapOf<String, String?>()
        val boxes = mutableMapOf("e1" to mutableSetOf("inbox"), "e2" to mutableSetOf("inbox"))
        val requests = mutableListOf<String>()
        var next = 1
        override val trashId: String? = null
        override val maxObjectsInSet: Int = 50
        override suspend fun mailboxIdsOf(emailIds: List<String>) = emailIds.mapNotNull { id -> boxes[id]?.let { id to it.toSet() } }.toMap()
        override suspend fun update(patches: Map<String, Map<String, Boolean?>>): EmailSetResult {
            requests += "Email/set ${patches}"
            val done = mutableSetOf<String>(); val failed = mutableMapOf<String, String>()
            for ((id, paths) in patches) {
                val bad = paths.keys.map { it.removePrefix("mailboxIds/") }.filter { it !in folders && !it.startsWith("keywords/") }
                if (bad.isNotEmpty()) { failed[id] = "invalidProperties"; continue }
                paths.forEach { (p, v) -> val m = p.removePrefix("mailboxIds/"); if (v == true) boxes.getValue(id) += m else boxes.getValue(id) -= m }
                done += id
            }
            return EmailSetResult("s2", done, failed)
        }
        override suspend fun setMailboxes(create: Map<String, Pair<String, String?>>, rename: Map<String, String>): MailboxSetOutcome {
            requests += "Mailbox/set create=${create} rename=${rename}"
            val created = linkedMapOf<String, String>()
            for ((cid, spec) in create) {
                val parent = spec.second?.let { p -> if (p.startsWith("#")) created[p.drop(1)] ?: return@let "?" else p }
                val id = "srv${next++}"
                folders[id] = spec.first; parents[id] = parent; created[cid] = id
            }
            val updated = rename.keys.filter { it in folders }.toSet()
            updated.forEach { folders[it] = rename.getValue(it) }
            return MailboxSetOutcome(created = created, updated = updated, notUpdated = (rename.keys - updated).associateWith { "notFound" })
        }
    }

    private val effects = object : PendingOps.Effects {
        override suspend fun serverGone(emailIds: List<String>) {}
        override suspend fun acknowledged(newState: String?, emailIds: List<String>) {}
    }

    private lateinit var sql: JdbcSql
    private lateinit var ops: PendingOps

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        exec("CREATE TABLE emails (id TEXT NOT NULL, accountId TEXT NOT NULL, mailboxId TEXT NOT NULL, seen INTEGER NOT NULL, flagged INTEGER NOT NULL, keywords TEXT, PRIMARY KEY(accountId, id))")
        exec("CREATE TABLE email_keywords (accountId TEXT NOT NULL, emailId TEXT NOT NULL, keyword TEXT NOT NULL, PRIMARY KEY(accountId, emailId, keyword))")
        exec("CREATE TABLE email_mailboxes (accountId TEXT NOT NULL, emailId TEXT NOT NULL, mailboxId TEXT NOT NULL, PRIMARY KEY(accountId, emailId, mailboxId))")
        exec(
            "CREATE TABLE mailboxes (accountId TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL, role TEXT, parentId TEXT, sortOrder INTEGER NOT NULL, " +
                "totalEmails INTEGER NOT NULL, unreadEmails INTEGER NOT NULL, isSubscribed INTEGER NOT NULL, PRIMARY KEY(accountId, id))",
        )
        PENDING_OPS_CREATE_SQL.forEach { exec(it) }
        sql = JdbcSql()
        ops = PendingOps(sql) { clock }
        exec("INSERT INTO mailboxes VALUES ('a', 'inbox', 'Inbox', 'inbox', NULL, 0, 2, 2, 1), ('a', 'work', 'Work', NULL, NULL, 5, 0, 0, 1)")
        for (id in listOf("e1", "e2")) {
            exec("INSERT INTO emails (id, accountId, mailboxId, seen, flagged) VALUES ('$id', 'a', 'inbox', 0, 0)")
            exec("INSERT INTO email_mailboxes VALUES ('a', '$id', 'inbox')")
        }
    }

    @After fun tearDown() = db.close()

    private fun exec(s: String) = db.createStatement().use { it.executeUpdate(s) }
    private fun one(q: String, vararg a: Any?): Any? = sql.rows(q, *a).firstOrNull()?.values?.firstOrNull()

    @Test fun `create a folder and move mail into it with no link, then one Mailbox-set and the move under the server id`() = runBlocking {
        val local = PendingOps.newLocalMailboxId()
        ops.createMailbox("a", local, "Trips", parentId = null)
        val child = PendingOps.newLocalMailboxId()
        ops.createMailbox("a", child, "2026", parentId = local)
        assertEquals("the folder is on the phone at once", "Trips", one("SELECT name FROM mailboxes WHERE accountId = 'a' AND id = ?", local))
        ops.patchMailboxes("a", "e1", add = setOf(child), remove = setOf("inbox"))
        assertEquals("the message is filed under the new folder at once", child, one("SELECT mailboxId FROM emails WHERE id = 'e1'"))

        val server = FakeServer()
        // The message replay alone never sends a move naming a folder the server does not have yet.
        ops.replay("a", server, effects)
        assertTrue("no move went out before its folder existed: ${server.requests}", server.requests.none { it.startsWith("Email/set") })

        val folders = ops.replayMailboxes("a", server)
        assertEquals(2, folders.sent)
        assertEquals("ONE Mailbox/set, the child by reference to its parent's creation id", 1, server.requests.count { it.startsWith("Mailbox/set") })
        assertTrue(server.requests.single().contains("$child=(2026, #$local)"))
        val srvParent = server.folders.entries.first { it.value == "Trips" }.key
        val srvChild = server.folders.entries.first { it.value == "2026" }.key
        assertEquals(srvParent, server.parents[srvChild])
        // The server id took the local one's place everywhere on the phone.
        assertEquals(0L, (one("SELECT COUNT(*) FROM mailboxes WHERE id LIKE 'local-%'") as Number).toLong())
        assertEquals(srvParent, one("SELECT parentId FROM mailboxes WHERE accountId = 'a' AND id = ?", srvChild))
        assertEquals(srvChild, one("SELECT mailboxId FROM emails WHERE id = 'e1'"))
        assertEquals(srvChild, one("SELECT mailboxId FROM email_mailboxes WHERE emailId = 'e1'"))

        val moves = ops.replay("a", server, effects)
        assertEquals(1, moves.sent)
        assertEquals(setOf(srvChild), server.boxes.getValue("e1"))
        assertTrue(server.requests.last().contains("mailboxIds/$srvChild"))
        assertTrue("nothing left to send", ops.queued("a").isEmpty())
    }

    @Test fun `a rename shows at once, coalesces, and renaming back to the server's name sends nothing`() = runBlocking {
        assertEquals(PendingOps.Enqueued.QUEUED, ops.renameMailbox("a", "work", "Office"))
        assertEquals("Office", one("SELECT name FROM mailboxes WHERE id = 'work'"))
        assertEquals(PendingOps.Enqueued.MERGED, ops.renameMailbox("a", "work", "Desk"))
        assertEquals(1, ops.queued("a").size)
        assertEquals(PendingOps.Enqueued.CANCELLED, ops.renameMailbox("a", "work", "Work"))
        assertTrue(ops.queued("a").isEmpty())
        ops.renameMailbox("a", "work", "Office")
        val server = FakeServer()
        assertEquals(1, ops.replayMailboxes("a", server).sent)
        assertEquals("Office", server.folders["work"])
    }

    @Test fun `renaming a folder still waiting for its create renames the create, deleting it sends nothing`() = runBlocking {
        val local = PendingOps.newLocalMailboxId()
        ops.createMailbox("a", local, "Tmp", parentId = null)
        assertEquals(PendingOps.Enqueued.MERGED, ops.renameMailbox("a", local, "Temp"))
        assertEquals(1, ops.queued("a").size)
        ops.patchMailboxes("a", "e2", add = setOf(local), remove = setOf("inbox"))
        assertTrue(ops.dropLocalMailbox("a", local))
        assertTrue("the create and the move into it are gone", ops.queued("a").isEmpty())
        assertEquals("the message is back where it was", "inbox", one("SELECT mailboxId FROM emails WHERE id = 'e2'"))
        assertEquals(0L, (one("SELECT COUNT(*) FROM mailboxes WHERE id = ?", local) as Number).toLong())
        assertFalse("a server folder is not dropped on the phone only", ops.dropLocalMailbox("a", "work"))
        val server = FakeServer()
        assertEquals(0, ops.replayMailboxes("a", server).sent)
        assertTrue(server.requests.isEmpty())
    }

    @Test fun `a refused rename takes the old name back and stays for the user, a transport failure waits`() = runBlocking {
        ops.renameMailbox("a", "work", "Bad/Name")
        val refusing = object : PendingOps.Server by FakeServer() {
            override suspend fun setMailboxes(create: Map<String, Pair<String, String?>>, rename: Map<String, String>) =
                MailboxSetOutcome(notUpdated = rename.keys.associateWith { "invalidProperties" })
        }
        assertEquals(1, ops.replayMailboxes("a", refusing).failed)
        assertEquals("Work", one("SELECT name FROM mailboxes WHERE id = 'work'"))
        assertEquals(1, ops.failed().size)
        ops.discardFailed(ops.failed().single().id)
        ops.renameMailbox("a", "work", "Office")
        val down = object : PendingOps.Server by FakeServer() {
            override suspend fun setMailboxes(create: Map<String, Pair<String, String?>>, rename: Map<String, String>): MailboxSetOutcome =
                throw java.io.IOException("no route")
        }
        assertEquals(1, ops.replayMailboxes("a", down).retry)
        assertEquals("Office", one("SELECT name FROM mailboxes WHERE id = 'work'"))
        assertEquals(1, ops.queued("a").size)
    }
}
