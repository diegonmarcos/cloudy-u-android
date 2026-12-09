package app.sterna.core.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager

/**
 * #2064 T21: the migration ladder of `sterna.db`.
 *
 * Walks the REGISTERED steps ([SternaDatabase.ALL_MIGRATIONS]) from the oldest version they reach (v11) to
 * [SCHEMA_VERSION] on a real SQLite, with an unsent `outbox` row and (from v24) a `local_drafts` row on board, and
 * compares the result with the schema Room exported for the head version (`core/data/schemas/`, `exportSchema = true`).
 *
 * Planted defects that turn it red: re-adding `fallbackToDestructiveMigration()`; unregistering any step (the walk
 * stops short of the head); a step that drops or rebuilds a table without its rows; a new entity column without its
 * migration (the exported schema has a column the ladder does not); `exportSchema = false` (no schema file).
 */
class MigrationLadder2064Test {
    private lateinit var db: Connection

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
    }

    @After fun tearDown() = db.close()

    private fun supportDb(): SupportSQLiteDatabase = Proxy.newProxyInstance(
        SupportSQLiteDatabase::class.java.classLoader,
        arrayOf(SupportSQLiteDatabase::class.java),
    ) { _, method, args ->
        when {
            method.name == "execSQL" && args?.size == 1 -> { db.createStatement().use { it.executeUpdate(args[0] as String) }; null }
            method.name == "toString" -> "SupportSQLiteDatabase(jdbc)"
            method.name == "hashCode" -> 0
            method.name == "equals" -> false
            else -> error("Unexpected SupportSQLiteDatabase.${method.name} in a migration")
        }
    } as SupportSQLiteDatabase

    private fun exec(sql: String) = db.createStatement().use { it.executeUpdate(sql) }
    private fun long(sql: String): Long = db.createStatement().use { st -> st.executeQuery(sql).use { rs -> rs.next(); rs.getLong(1) } }

    /** The v11 file: the oldest version from which the registered steps reach the head. */
    private fun seedV11() {
        exec(OUTBOX_CREATE_SQL)
        exec("CREATE TABLE `emails` (`id` TEXT NOT NULL PRIMARY KEY, `accountId` TEXT NOT NULL, `mailboxId` TEXT NOT NULL, " +
            "`threadId` TEXT, `subject` TEXT, `preview` TEXT, `receivedAt` TEXT, `fromName` TEXT, `fromEmail` TEXT, " +
            "`seen` INTEGER NOT NULL, `flagged` INTEGER NOT NULL, `hasAttachment` INTEGER NOT NULL, `sortKey` INTEGER NOT NULL)")
        exec(EMAILS_MAILBOX_INDEX_SQL)
        exec("CREATE TABLE `email_bodies` (`id` TEXT NOT NULL PRIMARY KEY, `accountId` TEXT NOT NULL, `bodyJson` TEXT NOT NULL, " +
            "`inlineImagesJson` TEXT NOT NULL, `fetchedAt` INTEGER NOT NULL)")
        exec("CREATE INDEX `index_email_bodies_accountId` ON `email_bodies` (`accountId`)")
        exec("CREATE TABLE `mailboxes` (`id` TEXT NOT NULL PRIMARY KEY, `name` TEXT NOT NULL)")
        exec("CREATE TABLE `snoozed` (`emailId` TEXT NOT NULL PRIMARY KEY, `accountId` TEXT NOT NULL, `until` INTEGER NOT NULL)")
        exec("CREATE TABLE `scheduled_sends` (`id` INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, `accountId` TEXT NOT NULL, " +
            "`recipients` TEXT NOT NULL, `cc` TEXT, `bcc` TEXT, `subject` TEXT NOT NULL, `textBody` TEXT NOT NULL, `htmlBody` TEXT, " +
            "`fromName` TEXT, `fromEmail` TEXT, `inReplyTo` TEXT, `references` TEXT, `sendAtMillis` INTEGER NOT NULL)")
        exec("CREATE TABLE `recent_contacts` (`email` TEXT NOT NULL, `name` TEXT, `lastSeen` INTEGER NOT NULL, PRIMARY KEY(`email`))")
        exec("CREATE VIRTUAL TABLE `email_fts` USING FTS4(`emailId`, `subject`)")
        exec("INSERT INTO outbox (accountId, recipients, subject, textBody, attachmentsJson, createdAtMillis, notBeforeMillis, state, attemptCount) " +
            "VALUES ('a', 'x@example.org', 'Never sent', 'body', '[]', 1, 1, 'QUEUED', 0)")
        exec("INSERT INTO emails VALUES ('e1', 'a', 'inbox', 't1', 's', 'p', '2026-01-01T00:00:00Z', 'n', 'f@example.org', 0, 0, 0, 1)")
        exec("INSERT INTO scheduled_sends (accountId, recipients, subject, textBody, sendAtMillis) VALUES ('a', 'y@example.org', 'Later', 'b', 99)")
    }

    private fun schemaFile(version: Int) = File("schemas/app.sterna.core.data.db.SternaDatabase/$version.json")

    @Test fun `the registered steps chain every version from 11 to the head`() {
        val steps = SternaDatabase.migrationSteps()
        for (v in 11 until SCHEMA_VERSION) {
            assertTrue("v$v has no chain to v$SCHEMA_VERSION: that install would be salvaged instead of migrated", DbOpenPlanner.reachable(v, SCHEMA_VERSION, steps))
            assertEquals(DbOpenPlan.MIGRATE, DbOpenPlanner.plan(v, SCHEMA_VERSION, steps))
        }
    }

    @Test fun `files no chain reaches are salvaged, never wiped or opened blind`() {
        val steps = SternaDatabase.migrationSteps()
        // v10 had the outbox, but the 10 -> 11 step was never part of this app: the outbox is carried by the salvage.
        assertEquals(DbOpenPlan.SALVAGE, DbOpenPlanner.plan(10, SCHEMA_VERSION, steps))
        assertEquals(DbOpenPlan.SALVAGE, DbOpenPlanner.plan(9, SCHEMA_VERSION, steps))
        assertEquals(DbOpenPlan.SALVAGE, DbOpenPlanner.plan(3, SCHEMA_VERSION, steps))
        assertEquals("a downgrade (an older build over a newer file)", DbOpenPlan.SALVAGE, DbOpenPlanner.plan(SCHEMA_VERSION + 1, SCHEMA_VERSION, steps))
        assertEquals(DbOpenPlan.SALVAGE, DbOpenPlanner.plan(SCHEMA_VERSION, SCHEMA_VERSION, steps, corrupt = true))
        assertEquals(DbOpenPlan.CREATE, DbOpenPlanner.plan(null, SCHEMA_VERSION, steps))
        assertEquals(DbOpenPlan.CREATE, DbOpenPlanner.plan(0, SCHEMA_VERSION, steps))
        assertEquals(DbOpenPlan.OPEN, DbOpenPlanner.plan(SCHEMA_VERSION, SCHEMA_VERSION, steps))
        assertFalse("a step past the head is not a chain", DbOpenPlanner.reachable(1, 3, listOf(1 to 4, 4 to 3)))
    }

    @Test fun `no destructive fallback is configured and the salvaging helper is`() {
        val src = File("src/main/kotlin/app/sterna/core/data/db/SternaDatabase.kt").readText()
        val code = src.lines().filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") || it.trimStart().startsWith("/*") }.joinToString("\n")
        assertFalse("fallbackToDestructiveMigration wipes outbox and local_drafts", code.contains("fallbackToDestructiveMigration"))
        assertTrue(code.contains(".openHelperFactory(SalvagingOpenHelperFactory(SCHEMA_VERSION, migrationSteps()))"))
        assertTrue(code.contains("exportSchema = true"))
        assertTrue(code.contains("JournalMode.WRITE_AHEAD_LOGGING"))
    }

    @Test fun `the ladder from v11 keeps every unsent row and ends at the exported head schema`() {
        seedV11()
        var v = 11
        while (v < SCHEMA_VERSION) {
            // Room takes the longest registered jump from the current version; the ladder only has single steps.
            val step = SternaDatabase.ALL_MIGRATIONS.filter { it.startVersion == v && it.endVersion <= SCHEMA_VERSION }.maxByOrNull { it.endVersion }
                ?: error("no registered step from v$v")
            step.migrate(supportDb())
            v = step.endVersion
            assertEquals("outbox row lost at v$v", 1, long("SELECT COUNT(*) FROM outbox WHERE subject = 'Never sent'"))
            assertEquals("scheduled send lost at v$v", 1, long("SELECT COUNT(*) FROM scheduled_sends WHERE subject = 'Later'"))
            if (v == 24) {
                exec("INSERT INTO local_drafts (accountId, id, messageId, toAddresses, subject, textBody, attachmentsJson, bodyIsLossy, requestReceipt, " +
                    "createdAtMillis, updatedAtMillis, notBeforeMillis, attemptCount, state) VALUES ('a', 'd1', '<m@x>', 'z@example.org', 'Half written', 't', '[]', 0, 0, 1, 1, 1, 0, 'LOCAL')")
            }
            if (v >= 24) assertEquals("local draft lost at v$v", 1, long("SELECT COUNT(*) FROM local_drafts WHERE subject = 'Half written'"))
        }
        assertEquals(SCHEMA_VERSION, v)

        val file = schemaFile(SCHEMA_VERSION)
        assertTrue("Room's exported schema ${file.path} is missing: exportSchema must stay on and the file committed", file.isFile)
        val entities = Json.parseToJsonElement(file.readText()).jsonObject["database"]!!.jsonObject["entities"]!!.jsonArray
        assertTrue(entities.size >= 14)
        for (e in entities) {
            val o = e.jsonObject
            val table = o["tableName"]!!.jsonPrimitive.content
            val actual = columns(table)
            assertTrue("table $table of the exported schema does not exist after the ladder", actual.isNotEmpty())
            val isFts = o.containsKey("ftsVersion")
            for (f in o["fields"]!!.jsonArray) {
                val col = f.jsonObject["columnName"]!!.jsonPrimitive.content
                val have = actual[col]
                assertTrue("$table.$col is in the exported v$SCHEMA_VERSION schema but no migration adds it", have != null)
                if (!isFts) {
                    val affinity = f.jsonObject["affinity"]!!.jsonPrimitive.content
                    val notNull = f.jsonObject["notNull"]!!.jsonPrimitive.boolean
                    assertEquals("$table.$col type", affinity, have!!.first.uppercase())
                    assertEquals("$table.$col NOT NULL", notNull, have.second)
                }
            }
            if (!isFts) {
                val pk = o["primaryKey"]!!.jsonObject["columnNames"]!!.jsonArray.map { it.jsonPrimitive.content }
                assertEquals("$table primary key", pk, primaryKey(table))
                o["indices"]?.jsonArray?.forEach { idx ->
                    val name = idx.jsonObject["name"]!!.jsonPrimitive.content
                    assertEquals("index $name after the ladder", 1L, long("SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND name = '$name'"))
                }
            }
        }
    }

    /** name -> (declared type, notNull). */
    private fun columns(table: String): Map<String, Pair<String, Boolean>> = db.createStatement().use { st ->
        st.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
            buildMap { while (rs.next()) put(rs.getString("name"), rs.getString("type") to (rs.getInt("notnull") == 1)) }
        }
    }

    private fun primaryKey(table: String): List<String> = db.createStatement().use { st ->
        st.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
            buildList { while (rs.next()) { val p = rs.getInt("pk"); if (p > 0) add(p to rs.getString("name")) } }
        }
    }.sortedBy { it.first }.map { it.second }
}
