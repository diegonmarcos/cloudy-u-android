package app.sterna.core.data.mail

import androidx.sqlite.db.SupportSQLiteProgram
import app.sterna.core.data.settings.SortOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * #2488 the empty Sender > All list. All is every tag folder of the family (~220), and the list wrote one OR term per folder, each with
 * its own membership subquery, three times per statement: over a real store it ran for minutes and the page showed nothing. The
 * shipped query must answer the same rows as that reference, quickly, and never be empty when a folder holds mail.
 */
class SenderAllScope2488Test {
    private lateinit var db: Connection
    private val folders = 220
    private val messages = 20_000
    private val scopes = (0 until folders).map { "acc" to "t$it" }

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        db.createStatement().use { st ->
            st.executeUpdate(
                "CREATE TABLE emails(id TEXT, accountId TEXT, mailboxId TEXT, threadId TEXT, subject TEXT, fromName TEXT, fromEmail TEXT, " +
                    "fromDomain TEXT, seen INTEGER, flagged INTEGER, hasAttachment INTEGER, sortKey INTEGER, authClass INTEGER, PRIMARY KEY(accountId, id))",
            )
            st.executeUpdate("CREATE TABLE email_mailboxes(accountId TEXT, emailId TEXT, mailboxId TEXT, PRIMARY KEY(accountId, emailId, mailboxId))")
            st.executeUpdate("CREATE TABLE snoozed(emailId TEXT, accountId TEXT, until INTEGER)")
            st.executeUpdate("CREATE INDEX i1 ON email_mailboxes(accountId, mailboxId)")
            st.executeUpdate("CREATE INDEX i2 ON emails(accountId, mailboxId, sortKey)")
            st.executeUpdate("CREATE INDEX i3 ON emails(accountId, id, mailboxId)")
        }
        db.autoCommit = false
        val mail = db.prepareStatement("INSERT INTO emails VALUES(?, 'acc', ?, ?, 's', 'n', ?, 'x.org', ?, 0, 0, ?, 0)")
        val member = db.prepareStatement("INSERT INTO email_mailboxes VALUES('acc', ?, ?)")
        for (i in 0 until messages) {
            // as on the server: most mail is filed elsewhere and only LABELLED with its sender folder; every tenth is filed in it
            val tag = "t${i % folders}"
            mail.setString(1, "m$i"); mail.setString(2, if (i % 10 == 0) tag else "inbox"); mail.setString(3, "th${i / 2}")
            mail.setString(4, "s${i % folders}@x.org"); mail.setInt(5, i % 2); mail.setLong(6, i.toLong()); mail.addBatch()
            member.setString(1, "m$i"); member.setString(2, tag); member.addBatch()
        }
        mail.executeBatch(); member.executeBatch()
        db.commit()
    }

    @After fun tearDown() = db.close()

    private fun ids(sql: String, args: List<String>): List<String> = db.prepareStatement(sql).use { ps ->
        args.forEachIndexed { i, a -> ps.setString(i + 1, a) }
        ps.queryTimeout = 60
        ps.executeQuery().use { rs -> generateSequence { if (rs.next()) rs.getString("id") else null }.toList() }
    }

    private fun androidx.sqlite.db.SupportSQLiteQuery.args(): List<String> {
        val bound = sortedMapOf<Int, String>()
        bindTo(object : SupportSQLiteProgram {
            override fun bindNull(index: Int) = error("no null binds")
            override fun bindLong(index: Int, value: Long) = error("no long binds")
            override fun bindDouble(index: Int, value: Double) = error("no double binds")
            override fun bindString(index: Int, value: String) { bound[index] = value }
            override fun bindBlob(index: Int, value: ByteArray) = error("no blob binds")
            override fun clearBindings() = bound.clear()
            override fun close() = Unit
        })
        return bound.values.toList()
    }

    @Test fun `the All list of every sender folder is not empty and answers in the time a reader waits`() {
        val started = System.nanoTime()
        val q = conversationQuery(scopes, SortOrder.DATE_DESC, false, null, emptyList(), ListShape(bySender = true), scopes.toSet())
        val rows = ids(q.sql, q.args())
        val seconds = (System.nanoTime() - started) / 1e9
        assertEquals("one row per sender of a non-empty family", folders, rows.size)
        assertTrue("the grouped list took $seconds s", seconds < 30)
        assertEquals("every placeholder is bound", q.sql.count { it == '?' }, q.args().size)
        assertFalse("one OR per folder again (the statement that never answered)", q.sql.contains("OR (emails.accountId = ? AND (emails.mailboxId = ?"))
    }

    @Test fun `the compact scope selects exactly what the per-folder pairs select`() {
        val members = scopes.indices.filter { it % 2 == 0 }.toSet()
        val reference = scopes.indices.joinToString(" OR ") { folderScopeSql(1, "emails", if (it in members) setOf(0) else emptySet()) }
        val refArgs = scopes.indices.flatMap { scopeArgs(listOf(scopes[it]), if (it in members) setOf(0) else emptySet()) }
        val compact = ids(selectionIdsSql(folders, false, ListShape.NONE, members, oneAccount = true), scopeArgs(scopes, members))
        assertEquals(ids("SELECT id FROM emails WHERE $reference", refArgs).toSet(), compact.toSet())
        assertTrue(compact.isNotEmpty())
    }

    @Test fun `a few folders, or folders of several accounts, keep the pair text`() {
        assertFalse(compactScope(scopes.take(COMPACT_SCOPE_FOLDERS)))
        assertFalse(compactScope(scopes + ("other" to "t0")))
        assertTrue(compactScope(scopes))
    }
}
