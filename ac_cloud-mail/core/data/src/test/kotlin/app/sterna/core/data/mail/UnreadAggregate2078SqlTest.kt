package app.sterna.core.data.mail

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager
import java.util.Random

/**
 * #2078 the drawer's unread aggregates (the reader's tag chips wait on them) read the unread rows only, through the `seen`-first index,
 * and answer exactly what the statements they replaced answered: the old text is kept here as the oracle, the new text is read out of the
 * shipped DAO ([DaoQuerySource]), a fixture of multi-mailbox threads, snoozes (past and future), standalone messages and two accounts
 * is run through both, in both modes, over many random histories.
 *
 * Planted defect that turns it red (test/mutations-2078.json): the snooze clause of the message aggregate no longer excludes snoozed rows
 * (`unread-aggregate-snooze-dropped`).
 */
class UnreadAggregate2078SqlTest {
    private lateinit var db: Connection

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        exec("CREATE TABLE emails(id TEXT, accountId TEXT, mailboxId TEXT, threadId TEXT, seen INTEGER, PRIMARY KEY(accountId, id))")
        exec("CREATE TABLE snoozed(emailId TEXT, accountId TEXT, until INTEGER, PRIMARY KEY(accountId, emailId))")
        exec("CREATE TABLE email_mailboxes(accountId TEXT, emailId TEXT, mailboxId TEXT, PRIMARY KEY(accountId, emailId, mailboxId))")
        exec("CREATE INDEX `index_emails_seen_accountId_mailboxId_threadId_id` ON `emails` (`seen`, `accountId`, `mailboxId`, `threadId`, `id`)")
    }

    @After fun tearDown() = db.close()

    private fun exec(s: String) = db.createStatement().use { it.executeUpdate(s) }

    private fun counts(sql: String): Map<Pair<String, String>, Int> = db.createStatement().use { st ->
        st.executeQuery(sql).use { rs -> buildMap { while (rs.next()) put(rs.getString("accountId") to rs.getString("mailboxId"), rs.getInt("count")) } }
    }

    private fun shipped(fn: String): String {
        val (sql, order) = DaoQuerySource.bindOrder(DaoQuerySource.emailDaoQuery(fn))
        check(order.isEmpty()) { "EmailDao.$fn takes $order now" }
        return sql
    }

    private fun history(seed: Long) {
        exec("DELETE FROM emails"); exec("DELETE FROM snoozed"); exec("DELETE FROM email_mailboxes")
        val r = Random(seed)
        val boxes = listOf("inbox", "a", "b")
        val threads = listOf(null, "t1", "t2", "t3", "t4")
        for (i in 0 until 40) {
            val acc = if (r.nextBoolean()) "x" else "y"
            val mb = boxes[r.nextInt(3)]
            val th = threads[r.nextInt(threads.size)]
            exec("INSERT INTO emails VALUES('m$i', '$acc', '$mb', ${th?.let { "'$it'" } ?: "NULL"}, ${r.nextInt(2)})")
            for (extra in boxes.shuffled(r).take(r.nextInt(3))) exec("INSERT OR IGNORE INTO email_mailboxes VALUES('$acc', 'm$i', '$extra')")
            if (r.nextInt(5) == 0) exec("INSERT INTO snoozed VALUES('m$i', '$acc', ${if (r.nextBoolean()) 1L else 9_999_999_999_999L})")
        }
    }

    @Test fun `the new thread and message aggregates equal the old ones over random histories`() {
        val newThreads = shipped("observeThreadUnreadCounts")
        val newMessages = shipped("observeMessageUnreadCounts")
        var nonEmpty = 0
        for (seed in 1L..120L) {
            history(seed)
            val oldT = counts(OLD_THREADS)
            assertEquals("threads, history $seed", oldT, counts(newThreads))
            assertEquals("messages, history $seed", counts(OLD_MESSAGES), counts(newMessages))
            if (oldT.isNotEmpty()) nonEmpty++
        }
        assertTrue("the fixture is not trivial", nonEmpty > 100)
    }

    @Test fun `a thread with an unread member is one unread thread, a snoozed unread member does not count`() {
        exec("INSERT INTO emails VALUES('a1', 'x', 'inbox', 't', 0), ('a2', 'x', 'inbox', 't', 0), ('a3', 'x', 'inbox', 't', 1), ('s1', 'x', 'inbox', NULL, 0)")
        exec("INSERT INTO snoozed VALUES('s1', 'x', 9999999999999)")
        assertEquals(mapOf(("x" to "inbox") to 1), counts(shipped("observeThreadUnreadCounts")))
        assertEquals(mapOf(("x" to "inbox") to 2), counts(shipped("observeMessageUnreadCounts")))
    }

    @Test fun `the aggregates scan the unread rows through the covering seen index`() {
        for (fn in listOf("observeThreadUnreadCounts", "observeMessageUnreadCounts")) {
            val plan = db.createStatement().use { st ->
                st.executeQuery("EXPLAIN QUERY PLAN ${shipped(fn)}").use { rs -> buildList { while (rs.next()) add(rs.getString("detail")) } }
            }
            assertTrue("$fn does not search the seen index: $plan", plan.any { "COVERING INDEX index_emails_seen_accountId_mailboxId_threadId_id (seen=?)" in it })
            assertTrue("$fn still scans every row of emails: $plan", plan.none { it == "SCAN emails" })
        }
    }

    private companion object {
        /** The statements of f336e5600d (EmailDao.observeThreadUnreadCounts / observeMessageUnreadCounts), the oracle. */
        const val OLD_THREADS =
            "SELECT accountId, mailboxId, COUNT(*) AS count FROM (" +
                "SELECT accountId, mailboxId, COALESCE(threadId, id) AS tk FROM (SELECT accountId, id, mailboxId, threadId, seen FROM emails UNION ALL " +
                "SELECT e.accountId, e.id, m.mailboxId, e.threadId, e.seen FROM email_mailboxes m " +
                "JOIN emails e ON e.accountId = m.accountId AND e.id = m.emailId WHERE m.mailboxId <> e.mailboxId) emails " +
                "WHERE NOT EXISTS (SELECT 1 FROM snoozed WHERE snoozed.emailId = emails.id " +
                "AND snoozed.accountId = emails.accountId AND snoozed.until > " +
                "(CAST(strftime('%s','now') AS INTEGER) * 1000)) " +
                "GROUP BY accountId, mailboxId, tk HAVING MIN(seen) = 0" +
                ") GROUP BY accountId, mailboxId"
        const val OLD_MESSAGES =
            "SELECT accountId, mailboxId, COUNT(*) AS count FROM (SELECT accountId, id, mailboxId, threadId, seen FROM emails UNION ALL " +
                "SELECT e.accountId, e.id, m.mailboxId, e.threadId, e.seen FROM email_mailboxes m " +
                "JOIN emails e ON e.accountId = m.accountId AND e.id = m.emailId WHERE m.mailboxId <> e.mailboxId) emails " +
                "WHERE seen = 0 AND NOT EXISTS (SELECT 1 FROM snoozed WHERE snoozed.emailId = emails.id " +
                "AND snoozed.accountId = emails.accountId AND snoozed.until > " +
                "(CAST(strftime('%s','now') AS INTEGER) * 1000)) " +
                "GROUP BY accountId, mailboxId"
    }
}
