package app.sterna.core.data.mail

import app.sterna.core.jmap.JmapException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** #2203 an account whose login stopped working recovers by itself: refresh, then re-authenticate, then back off and say so once. */
class AuthRecovery2203Test {
    private fun unauthorized() = JmapException("HTTP 401", httpCode = 401)

    private class Calls { val log = mutableListOf<String>() }

    private fun run(
        calls: Calls,
        refreshFails: Boolean = false,
        reauthFails: Boolean = false,
        refusals: Int,
    ): String = runBlocking {
        var sent = 0
        AuthRetry.withRecovery(
            refresh = { calls.log += "refresh"; if (refreshFails) throw IllegalStateException("refresh refused") },
            reauthenticate = { calls.log += "reauth"; if (reauthFails) throw IllegalStateException("no stored login") },
        ) {
            sent++; calls.log += "send"
            if (sent <= refusals) throw unauthorized()
            "ok"
        }
    }

    @Test fun `a 401 refreshes the token and retries once`() {
        val c = Calls()
        assertEquals("ok", run(c, refusals = 1))
        assertEquals(listOf("send", "refresh", "send"), c.log)
    }

    @Test fun `when the refresh fails the account signs in again from what is stored and retries`() {
        val c = Calls()
        assertEquals("ok", run(c, refreshFails = true, refusals = 1))
        assertEquals(listOf("send", "refresh", "reauth", "send"), c.log)
    }

    @Test fun `a retry that is refused again signs in again, then retries a last time`() {
        val c = Calls()
        assertEquals("ok", run(c, refusals = 2))
        assertEquals(listOf("send", "refresh", "send", "reauth", "send"), c.log)
    }

    @Test fun `a last refusal, or no stored login, is one sign-in-required answer after at most three sends`() {
        val c = Calls()
        try { run(c, refusals = 99); fail() } catch (e: SignInRequiredException) { }
        assertEquals(3, c.log.count { it == "send" })
        val d = Calls()
        try { run(d, refreshFails = true, reauthFails = true, refusals = 99); fail() } catch (e: SignInRequiredException) { }
        assertEquals(listOf("send", "refresh", "reauth"), d.log)
    }

    @Test fun `an error that is not an auth failure is not retried`() {
        val c = Calls()
        try {
            runBlocking { AuthRetry.withRecovery({ c.log += "refresh" }, { c.log += "reauth" }) { c.log += "send"; throw java.io.IOException("offline") } }
            fail()
        } catch (e: java.io.IOException) { }
        assertEquals(listOf("send"), c.log)
    }

    // -- back-off + the one state line --------------------------------------------------------------------------------

    @Test fun `after a failed recovery no request is allowed until the back-off ends, and it doubles to a cap`() {
        var now = 1_000_000L
        val b = AuthBackoff { now }
        b.check("a")
        b.recordFailure("a")
        try { b.check("a"); fail("a request would have been sent") } catch (e: AuthBackoffException) { assertEquals(now + 30_000, e.retryAtMillis) }
        now += 29_999
        try { b.check("a"); fail() } catch (e: AuthBackoffException) { }
        now += 2
        b.check("a")
        assertEquals(listOf(0L, 30_000L, 60_000L, 120_000L), (0..3).map { b.delayAfter(it) })
        assertEquals(AuthBackoff.MAX_MS, b.delayAfter(30))
        b.check("other") // one account's back-off never blocks another
    }

    @Test fun `a request storm cannot happen, a thousand attempts in the wait are a thousand refusals and zero sends`() {
        var now = 0L
        val b = AuthBackoff { now }
        b.recordFailure("a")
        var sent = 0
        repeat(1000) { try { b.check("a"); sent++ } catch (e: AuthBackoffException) { } ; now += 20 }
        assertEquals(0, sent)
    }

    @Test fun `success clears the state, and the state line is one sentence however many requests failed`() {
        val b = AuthBackoff { 0L }
        repeat(50) { b.recordFailure("a") }
        val s = b.status("a")
        assertEquals(AccountAuthState.NEEDS_SIGN_IN, s.state)
        assertEquals(1, b.states.value.size)
        assertEquals("Sign-in needed. Retrying at T.", accountAuthLine(s, now = 0, formatTime = { "T" }))
        b.recordSuccess("a")
        assertEquals(AccountAuthState.OK, b.status("a").state)
        assertNull(accountAuthLine(b.status("a"), 0) { "T" })
        assertTrue(b.states.value.isEmpty())
    }
}
