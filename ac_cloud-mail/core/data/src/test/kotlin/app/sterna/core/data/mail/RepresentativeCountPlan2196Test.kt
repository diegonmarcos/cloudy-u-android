package app.sterna.core.data.mail

import app.sterna.core.data.db.EMAILS_CREATE_SQL
import app.sterna.core.data.db.EMAILS_MAILBOX_INDEX_SQL
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * #2196 the thread counts of a mailbox (the collapsed list's length and its oldest anchor) read the mailbox's rows ONCE, grouped, through
 * its index range. The correlated MAX-per-row form they replace is quadratic: it ran for 750 s over a 1.9 GB store and starved Room's pool.
 */
class RepresentativeCountPlan2196Test {
    private lateinit var db: Connection
    private val anchorSql = DaoQuerySource.bindOrder(DaoQuerySource.emailDaoQuery("oldestRepresentativeEmailId"))
    private val countSql = DaoQuerySource.bindOrder(DaoQuerySource.emailDaoQuery("representativeCountForMailbox"))

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        db.createStatement().use { st -> st.executeUpdate(EMAILS_CREATE_SQL); st.executeUpdate(EMAILS_MAILBOX_INDEX_SQL) }
        db.autoCommit = false
        db.prepareStatement(
            "INSERT INTO `emails` (`id`, `accountId`, `mailboxId`, `threadId`, `subject`, `preview`, `receivedAt`, `fromName`, `fromEmail`, `seen`, `flagged`, `hasAttachment`, `sortKey`) " +
                "VALUES (?, 'acc', 'inbox', ?, 's', 'p', '', 'N', 'e@x.org', 0, 0, 0, ?)",
        ).use { ps ->
            for (i in 0 until 60_000) {
                ps.setString(1, "m$i"); ps.setString(2, if (i % 4 == 0) null else "T${i / 4}"); ps.setLong(3, i.toLong())
                ps.addBatch()
            }
            ps.executeBatch()
        }
        db.commit(); db.autoCommit = true
    }

    @After fun tearDown() = db.close()

    private fun run(sql: Pair<String, List<String>>): Pair<Long, Any?> {
        val t0 = System.nanoTime()
        val v = db.prepareStatement(sql.first).use { ps ->
            sql.second.forEachIndexed { i, n -> ps.setString(i + 1, if (n == "accountId") "acc" else "inbox") }
            ps.executeQuery().use { rs -> if (rs.next()) rs.getObject(1) else null }
        }
        return (System.nanoTime() - t0) / 1_000_000 to v
    }

    @Test fun `the count and the anchor over 60000 rows finish at once and agree with the grouping`() {
        val (countMs, count) = run(countSql)
        // 15 000 rows have no thread id (one group each), 45 000 share 15 000 threads of 3
        assertEquals(15_000L + 15_000L, (count as Number).toLong())
        val (anchorMs, anchor) = run(anchorSql)
        assertTrue("an anchor is found", anchor != null)
        assertTrue("count took $countMs ms: it must be one grouped pass, not a correlated query per row", countMs < 3_000)
        assertTrue("anchor took $anchorMs ms", anchorMs < 3_000)
    }

    @Test fun `the plan searches the mailbox's index and has no correlated subquery`() {
        for (q in listOf(countSql, anchorSql)) {
            val plan = db.createStatement().use { st ->
                st.executeQuery("EXPLAIN QUERY PLAN " + q.first.replace(Regex(":\\w+"), "'x'").replace("?", "'x'")).use { rs ->
                    buildList { while (rs.next()) add(rs.getString("detail")) }
                }
            }.joinToString(" | ")
            assertTrue("the mailbox is read through an index: $plan", plan.contains("USING INDEX") || plan.contains("USING COVERING INDEX"))
            assertFalse("no per-row subquery: $plan", plan.contains("CORRELATED"))
        }
    }
}
