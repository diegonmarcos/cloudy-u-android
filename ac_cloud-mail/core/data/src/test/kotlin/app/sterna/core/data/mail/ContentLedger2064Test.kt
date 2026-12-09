package app.sterna.core.data.mail

import app.sterna.core.data.db.CONTENT_LEDGER_CREATE_SQL
import app.sterna.core.data.db.storedBodyBytes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * #2064 step 5, T17 to T20 (design B.6, B.11) on a real SQLite (JDBC), with the SQL the app runs on Room.
 *
 * Planted defects that turn it red: only bodies counted (the core and files left out of the total); newest evicted
 * first; a pinned row evicted; the usage not decremented; the cap evicting past 95 %; no eviction-log check in the fill
 * (churn); characters counted instead of bytes.
 */
class ContentLedger2064Test {
    private lateinit var db: Connection
    private var clock = 400L * DAY

    private inner class Sql : PendingOps.Sql {
        var depth = 0
        override fun <T> tx(block: () -> T): T {
            if (depth == 0) db.autoCommit = false
            depth++
            try { val r = block(); depth--; if (depth == 0) { db.commit(); db.autoCommit = true }; return r }
            catch (t: Throwable) { depth--; if (depth == 0) { db.rollback(); db.autoCommit = true }; throw t }
        }
        override fun exec(sql: String, vararg args: Any?) {
            db.prepareStatement(sql).use { st -> args.forEachIndexed { i, a -> st.setObject(i + 1, if (a is Boolean) (if (a) 1 else 0) else a) }; st.executeUpdate() }
        }
        override fun rows(sql: String, vararg args: Any?): List<Map<String, Any?>> = db.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setObject(i + 1, if (a is Boolean) (if (a) 1 else 0) else a) }
            st.executeQuery().use { rs -> val md = rs.metaData; buildList { while (rs.next()) add((1..md.columnCount).associate { md.getColumnLabel(it) to rs.getObject(it) }) } }
        }
    }

    private lateinit var sql: Sql
    private lateinit var ledger: ContentLedger

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        db.createStatement().use {
            it.executeUpdate("CREATE TABLE emails (id TEXT NOT NULL, accountId TEXT NOT NULL, sortKey INTEGER NOT NULL, PRIMARY KEY(accountId, id))")
            it.executeUpdate("CREATE TABLE email_bodies (id TEXT NOT NULL, accountId TEXT NOT NULL, bodyJson TEXT NOT NULL, inlineImagesJson TEXT NOT NULL, " +
                "fetchedAt INTEGER NOT NULL, fragment TEXT, PRIMARY KEY(accountId, id))")
        }
        CONTENT_LEDGER_CREATE_SQL.forEach { s -> db.createStatement().use { it.executeUpdate(s) } }
        sql = Sql()
        ledger = ContentLedger(sql) { clock }
    }

    @After fun tearDown() = db.close()

    private fun body(id: String, day: Long, text: String) {
        sql.exec("INSERT INTO emails VALUES (?, 'a', ?)", id, day * DAY)
        sql.exec("INSERT INTO email_bodies VALUES (?, 'a', ?, '{}', 0, NULL)", id, text)
        ledger.record("a", id, ContentLedger.Kind.BODY, "", storedBodyBytes(text, "{}", null), day * DAY, ContentLedger.STORE_ROOM)
    }

    private fun item(id: String, kind: String, day: Long, bytes: Long, part: String = "") =
        ledger.record("a", id, kind, part, bytes, day * DAY, if (kind in ContentLedger.Kind.CORE) ContentLedger.STORE_CORE else ContentLedger.STORE_FILE, if (kind in ContentLedger.Kind.CORE) null else "/f/$id/$part")

    // ---- T20 ----------------------------------------------------------------------------------------------------------

    @Test fun `T20 a body of 1000 three-byte characters counts 3000`() {
        assertEquals(3000L, storedBodyBytes("€".repeat(1000), "", null))
        assertEquals("a surrogate pair is one 4-byte code point", 4L, storedBodyBytes("😀", "", null))
        body("e1", 390, "€".repeat(1000))
        // The ledger's SQL measure of a stored row agrees with the Kotlin one.
        sql.exec("DELETE FROM content_ledger")
        ledger.reconcileRoomBodies("a")
        assertEquals(3000L + 2, ledger.usage("a"))
    }

    // ---- T17 ----------------------------------------------------------------------------------------------------------

    @Test fun `T17 the age pass removes only what is older than the window`() {
        body("old", 280, "x".repeat(100))
        body("new", 395, "y".repeat(100))
        item("old", ContentLedger.Kind.ATTACHMENT, 280, 500, "a.pdf")
        item("old", ContentLedger.Kind.CORE_RAW, 280, 700)
        val plan = ContentEvictor.plan(ledger.storedRows("a"), clock - 90 * DAY, 3L shl 30, emptySet(), clock)
        assertEquals(setOf("old"), plan.map { it.row.emailId }.toSet())
        assertTrue(plan.all { it.reason == ContentLedger.Reason.AGE })
        assertEquals("every store's content of the old message goes", 3, plan.size)
    }

    @Test fun `T17 the cap pass goes raw, attachments, inline, bodies, oldest first, and stops at 95 percent`() {
        for (d in 1L..10L) {
            body("m$d", 300 + d, "b".repeat(98))
            item("m$d", ContentLedger.Kind.CORE_RAW, 300 + d, 100)
            item("m$d", ContentLedger.Kind.ATTACHMENT, 300 + d, 100, "p")
            item("m$d", ContentLedger.Kind.INLINE, 300 + d, 100, "i")
        }
        assertEquals("usage equals the ledger sum", ledger.ledgerSum("a"), ledger.usage("a"))
        assertEquals(4000L, ledger.usage("a"))
        // Cap 2000: down to 1900 = 2100 bytes to go: every raw (1000), every attachment (1000), one inline (100).
        val plan = ContentEvictor.plan(ledger.storedRows("a"), null, 2000, emptySet(), clock)
        assertEquals(List(10) { ContentLedger.Kind.CORE_RAW } + List(10) { ContentLedger.Kind.ATTACHMENT } + ContentLedger.Kind.INLINE, plan.map { it.row.kind })
        assertEquals("oldest first", (1..10).map { "m$it" }, plan.take(10).map { it.row.emailId })
        assertEquals("m1", plan.last().row.emailId)
        assertTrue(plan.all { it.reason == ContentLedger.Reason.CAP })
        val applied = ledger.apply("a", plan)
        assertEquals(1900L, ledger.usage("a"))
        assertEquals(ledger.ledgerSum("a"), ledger.usage("a"))
        assertEquals(11, applied.files.size)
        assertEquals((1..10).map { "m$it" }.toSet(), applied.coreIds.keys)
        assertEquals("an eviction_log row per eviction", 21L, (sql.rows("SELECT COUNT(*) AS n FROM eviction_log").first()["n"] as Number).toLong())
        assertEquals("bodies untouched before the other kinds are spent", 10L, (sql.rows("SELECT COUNT(*) AS n FROM email_bodies").first()["n"] as Number).toLong())
    }

    @Test fun `T17 pinned, protected and just-opened content is never evicted, and a body eviction deletes its row`() {
        body("pin", 301, "p".repeat(998))
        body("act", 302, "q".repeat(998))
        body("open", 303, "r".repeat(998))
        body("free", 304, "s".repeat(998))
        ledger.pin("a", "pin", true)
        ledger.touch("a", "open")
        val plan = ContentEvictor.plan(ledger.storedRows("a"), clock - 1, 100, setOf("act"), clock)
        assertEquals(listOf("free"), plan.map { it.row.emailId })
        ledger.apply("a", plan)
        assertEquals(0L, (sql.rows("SELECT COUNT(*) AS n FROM email_bodies WHERE id = 'free'").first()["n"] as Number).toLong())
        assertEquals(3000L, ledger.usage("a"))
        // Opened long ago: no longer protected.
        clock += ContentLedger.OPEN_GRACE_MS + 1
        assertTrue(ContentEvictor.plan(ledger.storedRows("a"), clock - 1, 100, setOf("act"), clock).any { it.row.emailId == "open" })
    }

    // ---- T18 ----------------------------------------------------------------------------------------------------------

    @Test fun `T18 what the cap evicted is not fetched again while usage is above 90 percent`() {
        // 100 bodies of 10 bytes: the cap pass stops at 95 % of the cap (855), above the 90 % fill ceiling (810).
        for (d in 1L..100L) body("m$d", 300 + d, "z".repeat(8))
        val plan = ContentEvictor.plan(ledger.storedRows("a"), null, 900, emptySet(), clock)
        assertEquals(850L, ledger.usage("a") - plan.sumOf { it.row.bytes })
        ledger.apply("a", plan)
        val evicted = plan.map { it.row.emailId }
        assertTrue(evicted.isNotEmpty())
        val may = ledger.mayRefill("a", 900)
        assertTrue("the fill would fetch what the cap just removed: $evicted", evicted.none(may))
        assertTrue(may("never-seen"))
        // A larger cap: usage below its fill ceiling, the evicted ones may come back (newest first, by the fill's order).
        assertTrue(evicted.all(ledger.mayRefill("a", 10_000)))
    }

    // ---- T19 (the app's side) -----------------------------------------------------------------------------------------

    @Test fun `T19 the core's content is in the total, and a row the core no longer holds leaves it`() {
        body("m1", 390, "x".repeat(98))
        ledger.reconcileCore("a", listOf(ContentLedger.CoreContent("m1", 390 * DAY, 500, 2000, 300), ContentLedger.CoreContent("m2", 391 * DAY, 0, 400, 0)))
        assertEquals(100L + 500 + 2000 + 300 + 400, ledger.usage("a"))
        assertEquals(2800L + 400, ledger.usageByKind("a")["CORE"])
        ledger.reconcileCore("a", listOf(ContentLedger.CoreContent("m1", 390 * DAY, 500, 0, 300)))
        assertEquals(100L + 800, ledger.usage("a"))
        assertEquals(ledger.ledgerSum("a"), ledger.usage("a"))
    }

    @Test fun `reconcile follows the stores - a body deleted elsewhere leaves the total, a file found enters it`() {
        body("m1", 390, "x".repeat(98))
        body("m2", 391, "y".repeat(98))
        sql.exec("DELETE FROM email_bodies WHERE id = 'm1'")
        ledger.reconcileRoomBodies("a")
        assertEquals(100L, ledger.usage("a"))
        ledger.reconcileFiles("a", listOf(ContentLedger.FileContent("m2", ContentLedger.Kind.ATTACHMENT, "a.pdf", 5000, "/f/m2/a.pdf"))) { 391 * DAY }
        assertEquals(5100L, ledger.usage("a"))
        ledger.reconcileFiles("a", emptyList()) { null }
        assertEquals(100L, ledger.usage("a"))
        assertFalse(ledger.storedRows("a").any { it.kind == ContentLedger.Kind.ATTACHMENT })
    }

    companion object {
        const val DAY = 24L * 60 * 60 * 1000
    }
}
