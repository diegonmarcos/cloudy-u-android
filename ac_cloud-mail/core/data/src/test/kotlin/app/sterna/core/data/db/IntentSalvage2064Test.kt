package app.sterna.core.data.db

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.sql.Connection
import java.sql.DriverManager

/**
 * #2064 T23: the salvage of `sterna.db`'s intent rows.
 *
 * A real SQLite file gets a damaged page in `emails` (the server mirror). The export still carries every `outbox` and
 * `local_drafts` row; the import into a fresh (newer) schema fills the new columns with their defaults, and a second
 * import adds nothing. The open helper copies and exports BEFORE the platform's delete-on-corruption runs.
 *
 * Planted defects that turn it red: reading a table in one pass instead of row by row (the damaged table then costs the
 * others nothing, but a damaged row would cost its table); dropping `OR IGNORE` (the second import duplicates unsent
 * mail); calling the default corruption handler (which deletes the file) before the salvage; leaving a table out of
 * [IntentSalvage.INTENT_TABLES].
 */
class IntentSalvage2064Test {
    private lateinit var dir: File

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        dir = kotlin.io.path.createTempDirectory("salvage2064").toFile()
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun open(f: File): Connection = DriverManager.getConnection("jdbc:sqlite:${f.path}")
    private fun Connection.exec(sql: String) = createStatement().use { it.executeUpdate(sql) }
    private fun Connection.long(sql: String): Long = createStatement().use { st -> st.executeQuery(sql).use { rs -> rs.next(); rs.getLong(1) } }

    /** [IntentSalvage.Port] over JDBC, the same SQL the platform port runs. */
    private class JdbcPort(private val c: Connection) : IntentSalvage.Port {
        override fun tables(): Set<String> = c.createStatement().use { st ->
            st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs -> buildSet { while (rs.next()) add(rs.getString(1)) } }
        }
        override fun columns(table: String): List<String> = c.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(`$table`)").use { rs -> buildList { while (rs.next()) add(rs.getString("name")) } }
        }
        override fun rowIds(table: String): List<Long> = c.createStatement().use { st ->
            st.executeQuery("SELECT rowid FROM `$table`").use { rs -> buildList { while (rs.next()) add(rs.getLong(1)) } }
        }
        override fun row(table: String, rowId: Long): Map<String, Any?>? = c.prepareStatement("SELECT * FROM `$table` WHERE rowid = ?").use { ps ->
            ps.setLong(1, rowId)
            ps.executeQuery().use { rs ->
                if (!rs.next()) return null
                val md = rs.metaData
                buildMap { for (i in 1..md.columnCount) put(md.getColumnName(i), rs.getObject(i)) }
            }
        }
        override fun insertOrIgnore(table: String, row: Map<String, Any?>): Boolean {
            val cols = row.keys.toList()
            val sql = IntentSalvage.insertSql(table, cols)
            return c.prepareStatement(sql).use { ps ->
                cols.forEachIndexed { i, k -> ps.setObject(i + 1, row[k]) }
                ps.executeUpdate() > 0
            }
        }
    }

    private fun seedDamaged(): File {
        val f = File(dir, "sterna.db")
        open(f).use { c ->
            c.exec(OUTBOX_CREATE_SQL)
            c.exec(LOCAL_DRAFTS_CREATE_SQL)
            c.exec(EMAILS_CREATE_SQL)
            for (i in 1..3) c.exec("INSERT INTO outbox (accountId, recipients, subject, textBody, attachmentsJson, createdAtMillis, notBeforeMillis, state, attemptCount) " +
                "VALUES ('a', 'x$i@example.org', 'Unsent $i', 'Ünïcödé body $i', '[]', $i, $i, 'QUEUED', 0)")
            for (i in 1..2) c.exec("INSERT INTO local_drafts (accountId, id, messageId, toAddresses, subject, textBody, attachmentsJson, bodyIsLossy, requestReceipt, " +
                "createdAtMillis, updatedAtMillis, notBeforeMillis, attemptCount, state) VALUES ('a', 'd$i', '<m$i@x>', 'z@example.org', 'Draft $i', 't', '[]', 0, 0, 1, 1, 1, 0, 'LOCAL')")
            val pad = "x".repeat(300)
            c.autoCommit = false
            for (i in 1..2000) c.exec("INSERT INTO emails (id, accountId, mailboxId, subject, seen, flagged, hasAttachment, sortKey) VALUES ('e$i', 'a', 'inbox', '$pad$i', 0, 0, 0, $i)")
            c.commit()
            c.autoCommit = true
            val root = c.long("SELECT rootpage FROM sqlite_master WHERE name = 'emails'")
            val pageSize = c.long("PRAGMA page_size")
            c.close()
            RandomAccessFile(f, "rw").use { raf ->
                raf.seek((root - 1) * pageSize)
                raf.write(ByteArray(pageSize.toInt()) { 0x7F })
            }
        }
        return f
    }

    @Test fun `a damaged page in the mirror costs no unsent mail`() {
        val f = seedDamaged()
        open(f).use { c ->
            val broken = runCatching { c.long("SELECT SUM(LENGTH(subject)) FROM emails") }
            assertTrue("the planted damage must be real", broken.isFailure)
            val out = IntentSalvage.export(JdbcPort(c), 35, "test", 1L)
            assertEquals(5, out.rows)
            assertEquals(0, out.unreadRows)
            val text = IntentSalvage.encode(out.json)
            assertTrue(text.contains("Ünïcödé body 2"))

            val fresh = File(dir, "fresh.db")
            open(fresh).use { n ->
                // the fresh file is a newer schema: one more outbox column, with a default
                n.exec(OUTBOX_CREATE_SQL)
                n.exec("ALTER TABLE outbox ADD COLUMN requestReceipt INTEGER NOT NULL DEFAULT 0")
                n.exec(LOCAL_DRAFTS_CREATE_SQL)
                val first = IntentSalvage.import(JdbcPort(n), IntentSalvage.decode(text))
                assertEquals(IntentSalvage.Imported(5, 0, 0), first)
                assertEquals(3, n.long("SELECT COUNT(*) FROM outbox WHERE subject LIKE 'Unsent %' AND requestReceipt = 0"))
                assertEquals(1, n.long("SELECT COUNT(*) FROM outbox WHERE textBody = 'Ünïcödé body 2'"))
                assertEquals(2, n.long("SELECT COUNT(*) FROM local_drafts"))
                val again = IntentSalvage.import(JdbcPort(n), IntentSalvage.decode(text))
                assertEquals("a second import must not duplicate unsent mail", IntentSalvage.Imported(0, 5, 0), again)
                assertEquals(3, n.long("SELECT COUNT(*) FROM outbox"))
            }
        }
    }

    @Test fun `a table that cannot be listed costs that table only, a row that cannot be read costs that row only`() {
        val f = File(dir, "x.db")
        open(f).use { c ->
            c.exec(OUTBOX_CREATE_SQL)
            c.exec(LOCAL_DRAFTS_CREATE_SQL)
            c.exec("INSERT INTO outbox (accountId, recipients, subject, textBody, attachmentsJson, createdAtMillis, notBeforeMillis, state, attemptCount) VALUES ('a','r','s1','t','[]',1,1,'QUEUED',0)")
            c.exec("INSERT INTO outbox (accountId, recipients, subject, textBody, attachmentsJson, createdAtMillis, notBeforeMillis, state, attemptCount) VALUES ('a','r','s2','t','[]',1,1,'QUEUED',0)")
            c.exec("INSERT INTO local_drafts (accountId, id, messageId, toAddresses, subject, textBody, attachmentsJson, bodyIsLossy, requestReceipt, " +
                "createdAtMillis, updatedAtMillis, notBeforeMillis, attemptCount, state) VALUES ('a', 'd1', '<m@x>', 'z', 'D', 't', '[]', 0, 0, 1, 1, 1, 0, 'LOCAL')")
            val real = JdbcPort(c)
            val flaky = object : IntentSalvage.Port by real {
                override fun rowIds(table: String): List<Long> = if (table == "local_drafts") error("page damaged") else real.rowIds(table)
                override fun row(table: String, rowId: Long): Map<String, Any?>? = if (table == "outbox" && rowId == 1L) error("row damaged") else real.row(table, rowId)
            }
            val out = IntentSalvage.export(flaky, 35, "test", 1L)
            assertEquals(1, out.rows)
            assertEquals(1, out.unreadRows)
            assertEquals(listOf("local_drafts"), out.unreadTables)
        }
    }

    @Test fun `every intent table is salvaged and the corruption handler salvages before it deletes`() {
        for (t in listOf("outbox", "local_drafts", "scheduled_sends", "snoozed", "purge_snapshot")) {
            assertTrue("$t holds rows no server can give back", t in IntentSalvage.INTENT_TABLES)
        }
        val src = File("src/main/kotlin/app/sterna/core/data/db/SalvagingOpenHelper.kt").readText()
        val body = src.substringAfter("override fun onCorruption(db: SupportSQLiteDatabase) {").substringBefore("\n        }\n")
        val salvageAt = body.indexOf("DbHealth.salvage(")
        val deleteAt = body.indexOf("inner.onCorruption(db)")
        assertTrue("the salvage must run", salvageAt >= 0)
        assertTrue("the platform's delete-on-corruption must run AFTER the salvage", deleteAt > salvageAt)
        val health = File("src/main/kotlin/app/sterna/core/data/db/DbHealth.kt").readText()
        val salvageFn = health.substringAfter("fun salvage(").substringBefore("fun importPending(")
        assertTrue("the copy to quarantine precedes the delete", salvageFn.indexOf("copyTo(") in 0 until salvageFn.indexOf("deleteDatabase(file)"))
        assertTrue("an aborted copy leaves the file alone", salvageFn.contains("if (!copied)"))
    }
}
