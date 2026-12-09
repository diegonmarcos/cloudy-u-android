package app.sterna.core.data.mail

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * #2064 step 8 (design B.3 FTS, B.7.5, part of T1): a stored body's text is searchable with no network; an evicted body
 * leaves the index; a docid left behind by a replaced row never names another message; with no link the JMAP search
 * answers from the phone.
 *
 * Planted defects that turn it red: the hit joined on the rowid only; the eviction leaving the text indexed; the
 * search not falling back to the phone when the server cannot be reached.
 */
class BodyIndex2064Test {
    private lateinit var db: Connection

    private inner class Sql : PendingOps.Sql {
        override fun <T> tx(block: () -> T): T = block()
        override fun exec(sql: String, vararg args: Any?) {
            db.prepareStatement(sql).use { st -> args.forEachIndexed { i, a -> st.setObject(i + 1, a) }; st.executeUpdate() }
        }
        override fun rows(sql: String, vararg args: Any?): List<Map<String, Any?>> = db.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
            st.executeQuery().use { rs -> val md = rs.metaData; buildList { while (rs.next()) add((1..md.columnCount).associate { md.getColumnLabel(it) to rs.getObject(it) }) } }
        }
    }

    private lateinit var index: BodyIndex

    @Before fun setUp() {
        Class.forName("org.sqlite.JDBC")
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        db.createStatement().use { it.executeUpdate("CREATE TABLE emails (id TEXT NOT NULL, accountId TEXT NOT NULL, sortKey INTEGER NOT NULL, PRIMARY KEY(accountId, id))") }
        index = BodyIndex(Sql())
    }

    @After fun tearDown() = db.close()

    private fun row(id: String, sortKey: Long, rowid: Long? = null) = db.createStatement().use {
        it.executeUpdate(if (rowid == null) "INSERT INTO emails VALUES ('$id', 'a', $sortKey)" else "INSERT INTO emails (rowid, id, accountId, sortKey) VALUES ($rowid, '$id', 'a', $sortKey)")
    }

    @Test fun `a body word finds its message, newest first, diacritics folded`() {
        row("e1", 1); row("e2", 2); row("e3", 3)
        index.put("a", "e1", "La reunión del presupuesto es el martes")
        index.put("a", "e2", "Presupuesto aprobado")
        index.put("a", "e3", "Nothing here")
        assertEquals(listOf("e2", "e1"), index.search("presupuesto*", listOf("a"), 10).map { it.second })
        assertEquals(listOf("e1"), index.search("reunion*", listOf("a"), 10).map { it.second })
        assertEquals(emptyList<Pair<String, String>>(), index.search("presupuesto*", listOf("other"), 10))
    }

    @Test fun `an evicted body leaves the index`() {
        row("e1", 1)
        index.put("a", "e1", "warranty card attached")
        index.remove("a", "e1")
        assertEquals(0, index.search("warranty*", listOf("a"), 10).size)
    }

    @Test fun `a docid left by a replaced row never names another message`() {
        row("e1", 1, rowid = 7)
        index.put("a", "e1", "secret invoice number")
        db.createStatement().use { it.executeUpdate("DELETE FROM emails WHERE id = 'e1'") }
        row("e9", 9, rowid = 7)
        assertEquals(0, index.search("invoice*", listOf("a"), 10).size)
    }

    @Test fun `the html of a body without a text part is indexed as text`() {
        assertEquals("Hello world & co", BodyIndex.plainText(null, "<style>p{}</style><p>Hello <b>world</b> &amp; co</p>"))
        assertEquals("plain", BodyIndex.plainText("plain", "<p>html</p>"))
    }

    @Test fun `with no link the JMAP search answers from the phone`() {
        val repo = File("src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt").readText()
        val body = repo.substringAfter("suspend fun search(credentials: AccountCredentials, query: SearchQuery").substringBefore("suspend fun search(accounts")
        assertEquals("both the session and the search request fall back to the phone", 2,
            Regex("return MailSearchResult\\(localSearch\\(credentials.id, query, limit\\), complete = false\\)").findAll(body).count())
        assertTrue(repo.contains("bodyIndex?.let { index ->\n            plan.filter { it.row.kind == ContentLedger.Kind.BODY }.forEach { runCatching { index.remove(accountId, it.row.emailId) } }"))
    }
}
