package app.sterna.core.data.db

import app.sterna.core.data.mail.SyncScheduler
import app.sterna.core.data.mail.LinkClass
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * #2064 step 8 (design B.3, v41) on a real SQLite (JDBC), with the SQL the app runs: the conversation summary
 * (`threads`) follows EVERY write of `emails` through the triggers, one-column updates (mark read, star) included, and
 * equals a rebuild from the rows; a deleted message takes its keywords with it; `$seen` / `$flagged` stay columns.
 *
 * Planted defects that turn it red (test/mutations-2064.json): the update trigger narrowed so a mark-read leaves the
 * unread count stale (`threads-stale-on-read`); the delete trigger keeping the keywords (`keywords-outlive-message`);
 * `$seen` / `$flagged` written into the keyword text (`keyword-columns-duplicated`); no body cap on a trickle
 * (`weak-link-body-uncapped`).
 */
class LocalReads2064Test {
    private lateinit var db: Connection

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        exec(
            "CREATE TABLE emails (id TEXT NOT NULL, accountId TEXT NOT NULL, mailboxId TEXT NOT NULL, threadId TEXT, seen INTEGER NOT NULL, " +
                "flagged INTEGER NOT NULL, hasAttachment INTEGER NOT NULL, sortKey INTEGER NOT NULL, fromEmail TEXT, keywords TEXT, PRIMARY KEY(accountId, id))",
        )
        EMAILS_V41_SQL.drop(1).forEach { exec(it) }
        LOCAL_READS_CREATE_SQL.forEach { exec(it) }
        LOCAL_READS_TRIGGERS_SQL.forEach { exec(it) }
    }

    @After fun tearDown() = db.close()

    private fun exec(s: String) = db.createStatement().use { it.executeUpdate(s) }
    private fun email(id: String, thread: String, sortKey: Long, seen: Boolean = false, from: String = "ann@example.org", attach: Boolean = false) =
        exec(
            "INSERT INTO emails (id, accountId, mailboxId, threadId, seen, flagged, hasAttachment, sortKey, fromEmail) VALUES " +
                "('$id', 'a', 'inbox', '$thread', ${if (seen) 1 else 0}, 0, ${if (attach) 1 else 0}, $sortKey, '$from')",
        )

    private fun thread(t: String): Map<String, Any?>? = db.createStatement().use { st ->
        st.executeQuery("SELECT * FROM threads WHERE accountId = 'a' AND threadId = '$t'").use { rs ->
            if (!rs.next()) null else (1..rs.metaData.columnCount).associate { rs.metaData.getColumnLabel(it) to rs.getObject(it) }
        }
    }

    private fun all(sql: String): List<List<Any?>> = db.createStatement().use { st ->
        st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add((1..rs.metaData.columnCount).map { rs.getObject(it) }) } }
    }

    private fun n(v: Any?) = (v as Number).toInt()

    @Test fun `the conversation summary follows inserts, mark read, star, moves between threads and deletes`() {
        email("m1", "t1", 100, seen = true)
        email("m2", "t1", 300, from = "bob@example.org", attach = true)
        email("m3", "t1", 200)
        var t = thread("t1")!!
        assertEquals(3, n(t["messageCount"]))
        assertEquals(2, n(t["unreadCount"]))
        assertEquals("m2", t["latestEmailId"])
        assertEquals(300L, (t["latestSortKey"] as Number).toLong())
        assertEquals(1, n(t["hasAttachment"]))
        assertEquals(setOf("ann@example.org", "bob@example.org"), (t["participants"] as String).split(',').toSet())
        // A one-column update (the mark-read path) moves the counters in the same statement.
        exec("UPDATE emails SET seen = 1 WHERE accountId = 'a' AND id IN ('m2', 'm3')")
        assertEquals(0, n(thread("t1")!!["unreadCount"]))
        exec("UPDATE emails SET flagged = 1 WHERE accountId = 'a' AND id = 'm1'")
        assertEquals(1, n(thread("t1")!!["flaggedCount"]))
        exec("UPDATE emails SET threadId = 't2' WHERE accountId = 'a' AND id = 'm2'")
        t = thread("t1")!!
        assertEquals(2, n(t["messageCount"]))
        assertEquals("m3", t["latestEmailId"])
        assertEquals(1, n(thread("t2")!!["messageCount"]))
        exec("DELETE FROM emails WHERE accountId = 'a' AND id = 'm2'")
        assertNull("an emptied conversation has no summary", thread("t2"))
    }

    @Test fun `the rebuild from the rows equals what the triggers kept`() {
        for (i in 0 until 40) email("m$i", "t${i % 7}", 1000L + i, seen = i % 3 == 0, from = "u${i % 5}@example.org", attach = i % 11 == 0)
        exec("UPDATE emails SET seen = 1 WHERE accountId = 'a' AND id IN ('m1', 'm2', 'm4')")
        exec("UPDATE emails SET flagged = 1 WHERE accountId = 'a' AND id IN ('m5', 'm12')")
        exec("DELETE FROM emails WHERE accountId = 'a' AND id IN ('m7', 'm8')")
        val cols = "accountId, threadId, messageCount, unreadCount, flaggedCount, latestSortKey, latestEmailId, hasAttachment"
        val kept = all("SELECT $cols FROM threads ORDER BY threadId")
        THREADS_REBUILD_SQL.forEach { exec(it) }
        assertEquals(kept, all("SELECT $cols FROM threads ORDER BY threadId"))
        assertEquals(7, kept.size)
    }

    @Test fun `a deleted message takes its keywords with it`() {
        email("m1", "t1", 1)
        email("m2", "t1", 2)
        exec("INSERT INTO email_keywords VALUES ('a', 'm1', '\$answered'), ('a', 'm1', 'work'), ('a', 'm2', 'work')")
        exec("DELETE FROM emails WHERE accountId = 'a' AND id = 'm1'")
        assertEquals(listOf(listOf<Any?>("m2", "work")), all("SELECT emailId, keyword FROM email_keywords ORDER BY emailId"))
    }

    @Test fun `seen and flagged stay columns, every other keyword is in the keyword text`() {
        val text = EmailKeywords.encode(mapOf("\$seen" to true, "\$flagged" to true, "\$answered" to true, "work" to true, "off" to false))
        assertEquals(" \$answered work ", text)
        assertEquals(listOf("\$answered", "work"), EmailKeywords.decode(text))
        assertNull("a path that does not know the set leaves it alone", EmailKeywords.encode(null))
        assertEquals("", EmailKeywords.encode(mapOf("\$seen" to true)))
        assertEquals(" \$forwarded work ", EmailKeywords.with(text, "\$forwarded", true).let { EmailKeywords.with(it, "\$answered", false) })
    }

    @Test fun `a weak link caps the bodies it fetches, a good one does not`() {
        assertEquals(32 * 1024, SyncScheduler.bodyValueCap(LinkClass.TRICKLE))
        assertEquals(128 * 1024, SyncScheduler.bodyValueCap(LinkClass.SLOW))
        assertNull(SyncScheduler.bodyValueCap(LinkClass.NORMAL))
        assertNull(SyncScheduler.bodyValueCap(LinkClass.FAST))
    }
}
