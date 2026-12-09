package app.sterna.core.data.mail

import app.sterna.core.data.db.CONTENT_LEDGER_CREATE_SQL
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * #2064 step 11, T24 (design B.4.7): the weekly check finds and repairs each planted defect: an orphan membership, an
 * orphan part row, a folder whose parent is gone, a folder cycle, usage that drifted from the ledger; a clean database
 * reports clean.
 *
 * Planted defects that turn it red: the orphan sweep skipped; the cycle not cut; the usage not recomputed.
 */
class MailIntegrity2064Test {
    private lateinit var db: Connection

    private inner class Sql : PendingOps.Sql {
        var depth = 0
        override fun <T> tx(block: () -> T): T {
            if (depth == 0) db.autoCommit = false
            depth++
            try { val r = block(); depth--; if (depth == 0) { db.commit(); db.autoCommit = true }; return r }
            catch (t: Throwable) { depth--; if (depth == 0) { db.rollback(); db.autoCommit = true }; throw t }
        }
        override fun exec(sql: String, vararg args: Any?) {
            db.prepareStatement(sql).use { st -> args.forEachIndexed { i, a -> st.setObject(i + 1, if (a is Boolean) (if (a) 1 else 0) else a) }; st.execute() }
        }
        override fun rows(sql: String, vararg args: Any?): List<Map<String, Any?>> = db.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
            st.executeQuery().use { rs -> val md = rs.metaData; buildList { while (rs.next()) add((1..md.columnCount).associate { md.getColumnLabel(it) to rs.getObject(it) }) } }
        }
    }

    private lateinit var sql: Sql

    private fun exec(s: String) = db.createStatement().use { it.execute(s) }

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        exec("CREATE TABLE emails (id TEXT NOT NULL, accountId TEXT NOT NULL, sortKey INTEGER NOT NULL, PRIMARY KEY(accountId, id))")
        exec("CREATE TABLE email_mailboxes (accountId TEXT NOT NULL, emailId TEXT NOT NULL, mailboxId TEXT NOT NULL, PRIMARY KEY(accountId, emailId, mailboxId))")
        exec("CREATE TABLE email_parts (accountId TEXT NOT NULL, emailId TEXT NOT NULL, partKey TEXT NOT NULL, PRIMARY KEY(accountId, emailId, partKey))")
        exec("CREATE TABLE email_bodies (id TEXT NOT NULL, accountId TEXT NOT NULL, bodyJson TEXT NOT NULL, inlineImagesJson TEXT NOT NULL, fetchedAt INTEGER NOT NULL, fragment TEXT, PRIMARY KEY(accountId, id))")
        exec("CREATE TABLE mailboxes (id TEXT NOT NULL, accountId TEXT NOT NULL, parentId TEXT, role TEXT, PRIMARY KEY(accountId, id))")
        exec("CREATE VIRTUAL TABLE email_fts USING fts4(subject, emailId, notindexed=emailId)")
        CONTENT_LEDGER_CREATE_SQL.forEach { exec(it) }
        sql = Sql()
        exec("INSERT INTO mailboxes VALUES ('inbox', 'a', NULL, 'inbox'), ('work', 'a', 'inbox', NULL)")
        exec("INSERT INTO emails VALUES ('e1', 'a', 1)")
        exec("INSERT INTO email_mailboxes VALUES ('a', 'e1', 'inbox')")
        exec("INSERT INTO email_bodies VALUES ('e1', 'a', 'xxxxxxxxxx', '{}', 0, NULL)")
    }

    @After fun tearDown() = db.close()

    @Test fun `a clean database reports clean`() {
        val ledger = ContentLedger(sql)
        ledger.reconcileRoomBodies("a")
        val r = MailIntegrity(sql).run(ledger, listOf("a"), reseedFts = {})
        assertTrue(r.line(), r.clean)
        assertTrue(r.integrityOk)
    }

    @Test fun `T24 every planted defect is found and repaired`() {
        val ledger = ContentLedger(sql)
        ledger.reconcileRoomBodies("a")
        exec("INSERT INTO email_mailboxes VALUES ('a', 'gone', 'work')")
        exec("INSERT INTO email_parts VALUES ('a', 'gone', 'p1')")
        exec("INSERT INTO mailboxes VALUES ('lost', 'a', 'nowhere', NULL), ('x', 'a', 'y', NULL), ('y', 'a', 'x', NULL)")
        exec("UPDATE account_usage SET bytesBody = bytesBody + 999 WHERE accountId = 'a'")
        val r = MailIntegrity(sql).run(ledger, listOf("a"), reseedFts = {})
        assertFalse(r.clean)
        assertEquals(1, r.orphanMemberships)
        assertEquals(1, r.orphanParts)
        assertEquals(1, r.missingParents)
        assertEquals(1, r.cycles)
        assertEquals(mapOf("a" to 999L), r.usageDrift)
        // Repaired: a second run is clean.
        val again = MailIntegrity(sql).run(ledger, listOf("a"), reseedFts = {})
        assertTrue(again.line(), again.clean)
        assertEquals(12L, ledger.usage("a"))
        assertEquals(null, sql.rows("SELECT parentId FROM mailboxes WHERE id = 'lost'").first()["parentId"])
    }

    @Test fun `two inboxes or none are reported, never guessed`() {
        exec("UPDATE mailboxes SET role = NULL WHERE id = 'inbox'")
        val r = MailIntegrity(sql).run(null, listOf("a"), reseedFts = {})
        assertEquals(listOf("0 inbox"), r.inboxProblems)
    }
}
