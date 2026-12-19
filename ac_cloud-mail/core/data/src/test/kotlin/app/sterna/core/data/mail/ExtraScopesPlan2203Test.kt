package app.sterna.core.data.mail

import app.sterna.core.data.db.EMAILS_CREATE_SQL
import app.sterna.core.data.db.EMAILS_EXTRA_SCOPES_INDEX_SQL
import app.sterna.core.data.db.EMAILS_MAILBOX_INDEX_SQL
import app.sterna.core.data.db.SternaDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * #2203 the extra-scopes query (which folders hold messages filed under another mailbox) joins every membership row to its message just
 * to compare two mailbox ids. Through the table that reads the wide message row each time (over 4 s on a 1.9 GB store); with the v44
 * (accountId, id, mailboxId) index it reads the index alone. This proves the plan on 40 000 messages and that the answer is unchanged.
 */
class ExtraScopesPlan2203Test {
    private lateinit var db: Connection
    private val sql = DaoQuerySource.emailDaoQuery("observeExtraScopes")

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        db.createStatement().use { st ->
            st.executeUpdate(EMAILS_CREATE_SQL); st.executeUpdate(EMAILS_MAILBOX_INDEX_SQL)
            st.executeUpdate("CREATE TABLE email_mailboxes (accountId TEXT NOT NULL, emailId TEXT NOT NULL, mailboxId TEXT NOT NULL, PRIMARY KEY(accountId, emailId, mailboxId))")
            st.executeUpdate("CREATE INDEX index_email_mailboxes_accountId_mailboxId ON email_mailboxes (accountId, mailboxId)")
        }
        db.autoCommit = false
        val e = db.prepareStatement("INSERT INTO `emails` (`id`, `accountId`, `mailboxId`, `threadId`, `subject`, `preview`, `receivedAt`, `fromName`, `fromEmail`, `seen`, `flagged`, `hasAttachment`, `sortKey`) VALUES (?, 'acc', 'inbox', NULL, 's', 'p', '', 'N', 'e@x.org', 0, 0, 0, ?)")
        val m = db.prepareStatement("INSERT INTO email_mailboxes VALUES ('acc', ?, ?)")
        for (i in 0 until 40_000) {
            e.setString(1, "m$i"); e.setLong(2, i.toLong()); e.addBatch()
            m.setString(1, "m$i"); m.setString(2, "inbox"); m.addBatch()
            if (i % 1000 == 0) { m.setString(1, "m$i"); m.setString(2, "tag-${i / 1000}"); m.addBatch() }
        }
        e.executeBatch(); m.executeBatch(); db.commit(); db.autoCommit = true
    }

    @After fun tearDown() = db.close()

    private fun scopes(query: String = sql): Set<String> = db.createStatement().use { st ->
        st.executeQuery(query).use { rs -> buildSet { while (rs.next()) add(rs.getString("mailboxId")) } }
    }

    @Test fun `the migration is registered and creates the index the entity declares`() {
        val step = SternaDatabase.ALL_MIGRATIONS.firstOrNull { it.startVersion == 43 && it.endVersion == 44 }
        assertTrue("no 43 to 44 step registered", step != null)
        assertTrue(EMAILS_EXTRA_SCOPES_INDEX_SQL.single().contains("index_emails_accountId_id_mailboxId"))
    }

    @Test fun `with the covering index the join reads the index only and the answer is unchanged`() {
        // the answer through the plain join (no index named), before the index exists
        val before = scopes(sql.replace(" INDEXED BY index_emails_accountId_id_mailboxId", ""))
        assertEquals((0 until 40).map { "tag-$it" }.toSet(), before)
        EMAILS_EXTRA_SCOPES_INDEX_SQL.forEach { db.createStatement().use { st -> st.executeUpdate(it) } }
        val plan = db.createStatement().use { st ->
            st.executeQuery("EXPLAIN QUERY PLAN $sql").use { rs -> buildList { while (rs.next()) add(rs.getString("detail")) } }
        }.joinToString(" | ")
        assertTrue("the emails side is read through the covering index: $plan", plan.contains("COVERING INDEX index_emails_accountId_id_mailboxId"))
        val t0 = System.nanoTime(); val after = scopes(); val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals(before, after)
        assertTrue("took $ms ms", ms < 3_000)
    }
}
