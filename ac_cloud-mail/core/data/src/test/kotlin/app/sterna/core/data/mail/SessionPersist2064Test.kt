package app.sterna.core.data.mail

import app.sterna.core.data.mail.SessionReuse.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2064 T32: the persisted JMAP session and the per-account context.
 *
 * Planted defects that turn it red: back to one context slot (two accounts alternating refetch every time); the network
 * path tried before the stored session; a stored session reused after a 401 (the token refresh would never run); a
 * session from another route (mesh vs public) reused; no age limit (identities and linked accounts never refresh).
 */
class SessionPersist2064Test {
    private val url = "https://mail.example.org/.well-known/jmap"
    private val now = 10L * SessionReuse.MAX_AGE_MS

    @Test fun `a fresh stored session of the same route with a folder tree stands in`() {
        assertEquals(Verdict.REUSE, SessionReuse.verdict(url, now - 1000, url, now, 12, blocked = false))
    }

    @Test fun `everything else goes to the network`() {
        assertEquals(Verdict.NO_ROW, SessionReuse.verdict(null, 0, url, now, 12, false))
        assertEquals(Verdict.OTHER_ROUTE, SessionReuse.verdict("https://mail.mesh.internal/.well-known/jmap", now - 1000, url, now, 12, false))
        assertEquals(Verdict.TOO_OLD, SessionReuse.verdict(url, now - SessionReuse.MAX_AGE_MS, url, now, 12, false))
        assertEquals("a clock that went backwards", Verdict.TOO_OLD, SessionReuse.verdict(url, now + 60_000, url, now, 12, false))
        assertEquals(Verdict.NO_FOLDERS, SessionReuse.verdict(url, now - 1000, url, now, 0, false))
        assertEquals(Verdict.BLOCKED, SessionReuse.verdict(url, now - 1000, url, now, 12, true))
        assertEquals(24L * 3600 * 1000, SessionReuse.MAX_AGE_MS)
    }

    private val repo = File("src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt").readText()
    private fun body(start: String): String = repo.substringAfter(start).substringBefore("\n    }\n")

    @Test fun `connect keeps one context per account and tries the stored session before the network`() {
        assertTrue(repo.contains("private val contexts = java.util.concurrent.ConcurrentHashMap<String, Context>()"))
        assertFalse("the single slot is back", Regex("private var context: Context\\?").containsMatchIn(repo))
        val c = body("private suspend fun connect(credentials: AccountCredentials): Context {")
        assertTrue(c.contains("contexts[credentials.id]?.let"))
        assertTrue(c.contains(".also { contexts[credentials.id] = it }"))
        val stored = c.indexOf("storedContext(credentials, auth)")
        val fetch = c.indexOf("client.fetchSession(")
        assertTrue("the stored session is tried first", stored in 0 until fetch)
        assertTrue("a fetched session is stored", c.indexOf("storeSession(") > fetch)
        val refresh = c.substringAfter("refresh = {").substringBefore("},")
        assertTrue("a 401 never reuses a stored session", refresh.contains("mayReuse = false") && refresh.contains("storedSessionsBlocked = true"))
        assertTrue(repo.contains("private fun invalidateSession() { contexts.clear(); storedSessionsBlocked = true }"))
    }

    @Test fun `the stored row carries no credential`() {
        val e = File("src/main/kotlin/app/sterna/core/data/db/JmapSessionEntity.kt").readText()
        val cols = Regex("val (\\w+):").findAll(e.substringAfter("data class JmapSessionEntity(").substringBefore(")\n")).map { it.groupValues[1] }.toList()
        assertEquals(listOf("accountId", "sessionUrl", "jmapAccountId", "apiUrl", "sessionState", "sessionJson", "fetchedAt"), cols)
        for (c in cols) assertFalse(c, c.contains("token", true) || c.contains("password", true) || c.contains("auth", true))
    }
}
