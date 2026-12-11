package app.sterna.core.data.db

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * #2078 (v42) on a real SQLite (JDBC) with the SQL the app runs: a message the user opens is first in the fetch queue behind any
 * number of bulk rows; asking again neither demotes a row nor resets its age or attempts; an existing v41 queue gets the column
 * with every row at bulk priority.
 *
 * Planted defect that turns it red (test/mutations-2078.json): the drain's order reduced to `createdMs ASC` (`queue-order-fifo`).
 */
class FetchQueuePriority2078SqlTest {
    private lateinit var db: Connection

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        // The v41 table as the migration created it, then the v42 step: the same two statements the app runs.
        exec(LOCAL_READS_CREATE_SQL.first { "fetch_queue" in it })
    }

    @After fun tearDown() = db.close()

    private fun exec(s: String) = db.createStatement().use { it.executeUpdate(s) }
    private fun all(sql: String): List<List<Any?>> = db.createStatement().use { st ->
        st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add((1..rs.metaData.columnCount).map { rs.getObject(it) }) } }
    }

    private fun v42() = FETCH_QUEUE_V42_SQL.forEach { exec(it) }

    /** What [enqueueFetch] does: insert keeping the queued row, then raise its priority (the DAO's two statements). */
    private fun enqueue(emailId: String, createdMs: Long, priority: Int) {
        val inserted = exec(
            "INSERT OR IGNORE INTO fetch_queue (accountId, emailId, partKey, kind, size, createdMs, attempts, priority) " +
                "VALUES ('a', '$emailId', '', 'BODY', 0, $createdMs, 0, $priority)",
        )
        if (inserted == 0) {
            exec(
                FETCH_QUEUE_RAISE_SQL.replace(":priority", "$priority").replace(":accountId", "'a'").replace(":emailId", "'$emailId'").replace(":partKey", "''"),
            )
        }
    }

    private fun order() = all("SELECT emailId FROM fetch_queue ORDER BY $FETCH_QUEUE_ORDER").map { it[0] as String }

    @Test fun `a message the user opens is first, behind 200 bulk rows`() {
        v42()
        for (i in 0 until 200) enqueue("bulk$i", 1_000L + i, FetchQueueEntity.PRIORITY_BULK)
        enqueue("opened", 9_999L, FetchQueueEntity.PRIORITY_OPEN)
        assertEquals("opened", order().first())
        assertEquals("bulk0", order()[1])
        assertEquals(201, order().size)
    }

    @Test fun `an attachment tap sits between an open and the bulk rows`() {
        v42()
        enqueue("bulk", 1L, FetchQueueEntity.PRIORITY_BULK)
        enqueue("att", 2L, FetchQueueEntity.PRIORITY_ATTACHMENT)
        enqueue("open", 3L, FetchQueueEntity.PRIORITY_OPEN)
        assertEquals(listOf("open", "att", "bulk"), order())
    }

    @Test fun `asking again never demotes a row and never resets its age or attempts`() {
        v42()
        enqueue("m", 100L, FetchQueueEntity.PRIORITY_OPEN)
        exec("UPDATE fetch_queue SET attempts = 2, lastError = 'x' WHERE emailId = 'm'")
        enqueue("m", 5_000L, FetchQueueEntity.PRIORITY_BULK) // the bulk prefetch asks again
        val kept = all("SELECT createdMs, attempts, priority FROM fetch_queue").single().map { (it as Number).toLong() }
        assertEquals(listOf(100L, 2L, FetchQueueEntity.PRIORITY_OPEN.toLong()), kept)
        enqueue("b", 200L, FetchQueueEntity.PRIORITY_BULK)
        enqueue("b", 300L, FetchQueueEntity.PRIORITY_OPEN) // a bulk row the user then opens is raised, in place
        val raised = all("SELECT createdMs, priority FROM fetch_queue WHERE emailId = 'b'").single().map { (it as Number).toLong() }
        assertEquals(listOf(200L, FetchQueueEntity.PRIORITY_OPEN.toLong()), raised)
    }

    @Test fun `a v41 queue gets the column at bulk priority and the index`() {
        exec("INSERT INTO fetch_queue (accountId, emailId, partKey, kind, size, createdMs, attempts) VALUES ('a', 'old', '', 'BODY', 0, 7, 1)")
        v42()
        assertEquals(listOf(listOf(0)), all("SELECT priority FROM fetch_queue").map { listOf((it[0] as Number).toInt()) })
        assertTrue(all("SELECT name FROM sqlite_master WHERE type = 'index' AND name = 'index_fetch_queue_priority_createdMs'").isNotEmpty())
    }

    @Test fun `the DAO reads and writes through these statements`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "core/data/src/main/kotlin/app/sterna/core/data/db/LocalReads.kt").isFile }
        val dao = File(root, "core/data/src/main/kotlin/app/sterna/core/data/db/LocalReads.kt").readText()
        assertEquals(2, Regex("""ORDER BY \$FETCH_QUEUE_ORDER""").findAll(dao).count())
        assertTrue("@Query(FETCH_QUEUE_RAISE_SQL)" in dao && "const val FETCH_QUEUE_ORDER = \"priority DESC, createdMs ASC\"" in dao)
        assertTrue("MIGRATION_41_42" in File(root, "core/data/src/main/kotlin/app/sterna/core/data/db/SternaDatabase.kt").readText())
    }
}
