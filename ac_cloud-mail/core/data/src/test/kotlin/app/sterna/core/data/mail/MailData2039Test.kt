package app.sterna.core.data.mail

import app.sterna.core.data.filter.SourceText
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/**
 * #2039 (audit #2029 B5) Cloud Mail's background offline fill on a metered link:
 *  - gap 1: the IMAP fill follows the JMAP device conditions (no network or battery saver: nothing; metered: text only, no
 *    attachment, at most the per-run metered count; unmetered: the whole window, attachments by the limit);
 *  - gap 2: a day's metered budget on top of the per-run counts, every account and both paths together, declared in
 *    build.json::mail_cache.bodies.metered_per_day.
 */
class MailData2039Test {
    private val wifi = PrefetchConditions(connected = true, unmetered = true, batterySaver = false)
    private val mobile = PrefetchConditions(connected = true, unmetered = false, batterySaver = false)
    private val offline = PrefetchConditions(connected = false, unmetered = false, batterySaver = false)
    private val saver = PrefetchConditions(connected = true, unmetered = true, batterySaver = true)

    private class Port(n: Int) : OfflineSyncPort {
        val ids = (1..n).map { "m$it" }
        val fetched = mutableListOf<String>()
        val attachmentLimits = mutableListOf<Long>()
        override suspend fun idsInWindow(cutoffMillis: Long?) = ids
        override suspend fun cachedIds(ids: List<String>) = fetched.toSet()
        override suspend fun fetchAndStore(ids: List<String>, attachmentMaxBytes: Long) { fetched += ids; attachmentLimits += attachmentMaxBytes }
        override suspend fun evictOlderThan(cutoffMillis: Long) = 0
    }

    @Test fun imapBudgetFollowsTheDeviceConditions() {
        val lim = OfflineAttachmentLimit.MB_25
        assertEquals(ImapOfflineBudget(0, 0L), imapOfflineBudget(offline, lim, 1000))
        assertEquals(ImapOfflineBudget(0, 0L), imapOfflineBudget(saver, lim, 1000))
        assertEquals("metered: text only, the per-run cap", ImapOfflineBudget(FULL_SYNC_METERED_TEXT_PER_RUN, 0L), imapOfflineBudget(mobile, lim, 1000))
        assertEquals("metered: never more than the day has left", ImapOfflineBudget(7, 0L), imapOfflineBudget(mobile, lim, 7))
        assertEquals(ImapOfflineBudget(0, 0L), imapOfflineBudget(mobile, lim, 0))
        assertEquals("unmetered: the whole window", ImapOfflineBudget(Int.MAX_VALUE, lim.bytes), imapOfflineBudget(wifi, lim, 0))
    }

    @Test fun imapPassOnMobileDataFetchesTextOnlyAndLeavesTheRestPending() = runTest {
        val p = Port(500)
        val r = OfflineSync(p, batch = 50).run(OfflineWindow.ALL, OfflineAttachmentLimit.MB_25, 0L, conditions = { mobile }, meteredLeft = 1000)
        assertEquals(FULL_SYNC_METERED_TEXT_PER_RUN, r.fetched)
        assertEquals(500 - FULL_SYNC_METERED_TEXT_PER_RUN, r.pending)
        assertTrue(r.metered)
        assertTrue("no attachment on a metered link", p.attachmentLimits.all { it == 0L })
    }

    @Test fun imapPassFetchesNothingOfflineOrOnBatterySaverOrWithTheDaySpent() = runTest {
        for ((c, left) in listOf(offline to 1000, saver to 1000, mobile to 0)) {
            val p = Port(30)
            val r = OfflineSync(p).run(OfflineWindow.ALL, OfflineAttachmentLimit.MB_25, 0L, conditions = { c }, meteredLeft = left)
            assertEquals("$c left=$left", 0, r.fetched)
            assertTrue(p.fetched.isEmpty())
        }
    }

    @Test fun imapPassOnWifiFetchesTheWholeWindowWithAttachments() = runTest {
        val p = Port(500)
        val r = OfflineSync(p, batch = 50).run(OfflineWindow.ALL, OfflineAttachmentLimit.MB_25, 0L, conditions = { wifi }, meteredLeft = 0)
        assertEquals(500, r.fetched); assertEquals(0, r.pending); assertFalse(r.metered)
        assertTrue(p.attachmentLimits.all { it == OfflineAttachmentLimit.MB_25.bytes })
    }

    @Test fun aPassThatTurnsMeteredStops() = runTest {
        val p = Port(500)
        var calls = 0
        val r = OfflineSync(p, batch = 50).run(OfflineWindow.ALL, OfflineAttachmentLimit.MB_25, 0L, conditions = { if (calls++ < 2) wifi else mobile })
        assertTrue("stopped after the batch fetched on Wi-Fi: ${r.fetched}", r.fetched in 1 until 500)
    }

    @Test fun dayBudgetCountsPerLocalDay() {
        val utc = TimeZone.getTimeZone("UTC")
        val d = MeteredDayBudget.dayKey(86_400_000L * 10 + 5, utc)
        assertEquals(10L, d)
        assertEquals(MeteredDayBudget.BODIES_PER_DAY, MeteredDayBudget.left(-1L, 0, d))
        assertEquals(MeteredDayBudget.BODIES_PER_DAY - 300, MeteredDayBudget.left(d, 300, d))
        assertEquals("yesterday's usage does not count", MeteredDayBudget.BODIES_PER_DAY, MeteredDayBudget.left(d - 1, 999, d))
        assertEquals(0, MeteredDayBudget.left(d, 5000, d))
        assertEquals(500, MeteredDayBudget.after(d, 300, d, 200))
        assertEquals(200, MeteredDayBudget.after(d - 1, 300, d, 200))
    }

    @Test fun jmapMeteredRunIsCappedByTheDay() {
        val b = fullSyncBodyBudget(mobile)
        assertEquals(FULL_SYNC_METERED_TEXT_PER_RUN, b.maxIds)
        assertEquals(40, meteredDayCapped(b, mobile, 40).maxIds)
        assertEquals(0, meteredDayCapped(b, mobile, 0).maxIds)
        assertEquals("unmetered is not capped", fullSyncBodyBudget(wifi).maxIds, meteredDayCapped(fullSyncBodyBudget(wifi), wifi, 0).maxIds)
    }

    @Test fun theDayBudgetIsDeclaredAndWired() {
        val declared = Regex("\"metered_per_day\": (\\d+)").findAll(SourceText.read("build.json")).map { it.groupValues[1].toInt() }.toList()
        assertEquals("declared once, in mail_cache.bodies", listOf(MeteredDayBudget.BODIES_PER_DAY), declared)
        val repo = SourceText.read("core/data/src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt")
        assertTrue(repo.contains("OfflineSync(offlinePort(credentials)).run(window, limit, nowMillis, conditions, meteredLeft)"))
        assertTrue(repo.contains("meteredBodiesLeft = meteredBodiesLeft).run(window, nowMillis)"))
        val fs = SourceText.read("core/data/src/main/kotlin/app/sterna/core/data/mail/FullSync.kt")
        assertTrue(fs.contains("val budget = meteredDayCapped(fullSyncBodyBudget(c0), c0, meteredBodiesLeft)"))
    }
}
