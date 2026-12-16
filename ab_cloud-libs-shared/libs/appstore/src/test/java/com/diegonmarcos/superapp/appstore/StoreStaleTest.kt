package com.diegonmarcos.superapp.appstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.TimeZone

/**
 * #2141 STALE-WHILE-REVALIDATE. The owner's failure: the Actions view showed ONLY "Rate limit reached ... refills at 09:27" and nothing else.
 * The rule pinned here: a failed refresh never removes data; it adds the real error, and the as-of time is shown.
 */
class StoreStaleTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private fun stamped(v: String, at: Long) = GhActions.Stamped(v, at)
    private val t0 = 1_765_876_380L   // 09:13:00 UTC

    private fun quota(reset: Long) = SourceResolver.HttpStatus(403, "https://api.github.com/x",
        "HTTP 403 from https://api.github.com/x — API rate limit exceeded for 1.2.3.4", quota = true, resetEpoch = reset)

    @Test fun theSavedCopyIsDrawnAtOnceAndLiveReplacesIt() {
        val first = StoreStale.cached(StoreStale.Shown<String>(busy = true), stamped("saved", t0))
        assertEquals("saved", first.value); assertTrue(first.fromCache); assertEquals(t0, first.at)
        val live = StoreStale.live(first, Result.success(stamped("fresh", t0 + 600)), FeedViewer::explain)
        assertEquals("fresh", live.value); assertFalse(live.fromCache); assertNull(live.error); assertEquals(t0 + 600, live.at)
    }

    @Test fun aSavedCopyNeverReplacesDataAlreadyOnScreen() {
        val on = StoreStale.Shown("live", t0)
        assertEquals("live", StoreStale.cached(on, stamped("older", t0 - 99)).value)
    }

    @Test fun aRateLimitKeepsTheLastDataAndAddsTheRealErrorWithTheRefillTime() {
        val have = StoreStale.Shown("queue data", t0)
        val reset = t0 + 840
        val after = StoreStale.live(have, Result.failure(quota(reset)), FeedViewer::explain)
        assertEquals("the data is still there", "queue data", after.value)
        assertEquals("and still stamped with the time it was read", t0, after.at)
        val err = after.error!!
        assertTrue(err, err.contains("Rate limit reached"))
        assertTrue("the real server words are kept", err.contains("API rate limit exceeded"))
        assertTrue("and when it refills", err.contains(" at "))
        val banner = StoreStale.banner(after, t0 + 120, utc)!!
        assertTrue(banner, banner.startsWith("Showing the last good read, as of 09:13 (2 min ago)."))
        assertTrue(banner.contains("API rate limit exceeded"))
    }

    @Test fun offlineKeepsTheDataToo() {
        val after = StoreStale.live(StoreStale.Shown(listOf(1, 2), t0), Result.failure(IOException("Unable to resolve host")), FeedViewer::explain)
        assertEquals(listOf(1, 2), after.value)
        assertTrue(after.error!!.startsWith("Unreachable"))
    }

    @Test fun anErrorOnlyViewExistsOnlyWhenThereWasNeverAnyData() {
        val after = StoreStale.live(StoreStale.Shown<String>(), Result.failure(quota(t0 + 60)), FeedViewer::explain)
        assertNull(after.value); assertNotNull(after.error)
        assertEquals(after.error, StoreStale.banner(after, t0, utc))
    }

    @Test fun theAsOfTextShowsTheClockAndTheAge() {
        assertEquals("as of 09:13 (5 min ago)", StoreStale.asOf(t0 + 300, t0, utc))
        assertEquals("as of 09:13 (3 h ago)", StoreStale.asOf(t0 + 3 * 3600, t0, utc))
        assertEquals("not read yet", StoreStale.asOf(t0, null, utc))
    }

    @Test fun theLineSaysWhatIsGoingOn() {
        val s = StoreStale.Shown("x", t0, fromCache = true, busy = true)
        assertEquals("as of 09:13 (1 min ago) · saved copy, refreshing…", StoreStale.line(s, t0 + 60, utc))
        assertEquals("as of 09:13 (1 min ago) · refresh failed", StoreStale.line(StoreStale.Shown("x", t0, error = "e"), t0 + 60, utc))
        assertNull(StoreStale.banner(StoreStale.Shown("x", t0), t0, utc))
    }
}
