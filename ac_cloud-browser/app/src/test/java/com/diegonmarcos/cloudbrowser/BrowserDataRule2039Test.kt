package com.diegonmarcos.cloudbrowser

import com.diegonmarcos.cloudbrowser.offline.PinNetRule
import com.diegonmarcos.superapp.browser.download.DlJob
import com.diegonmarcos.superapp.browser.download.DlLive
import com.diegonmarcos.superapp.browser.download.DlPolicy
import com.diegonmarcos.superapp.browser.download.DlResumeJob
import com.diegonmarcos.superapp.browser.download.DlRowText
import com.diegonmarcos.superapp.browser.download.DlState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2039 (audit #2029 B3) Cloud Browser's background bytes on a metered network:
 *  - a pinned site is not fetched twice on mobile data: the copy answers only what it holds, nothing is recorded;
 *  - an unattended resume (after process death, a reboot, an app update) finishes on mobile data only what is small
 *    (<= 50 MB left, known size, not a torrent); a bigger row waits for unmetered Wi-Fi and says so; the user's own Resume
 *    still starts it on any network the policy allows.
 */
class BrowserDataRule2039Test {
    private val mb = 1024L * 1024

    private fun job(total: Long, done: Long = 0, state: DlState = DlState.QUEUED, kind: String = DlJob.KIND_HTTP) =
        DlJob(id = "j", url = "https://example.org/f.bin", fileName = "f.bin", state = state, total = total, downloaded = done, kind = kind)

    // ── the pinned copy ──

    @Test fun pinnedCopyRecordsOnlyOnUnmetered() {
        assertTrue("unmetered, not stored: the copy is asked (serve or record)", PinNetRule.handToCopy(metered = false, stored = false))
        assertTrue("unmetered, stored: served from the copy", PinNetRule.handToCopy(metered = false, stored = true))
        assertTrue("metered, stored: still served from the copy (0 bytes)", PinNetRule.handToCopy(metered = true, stored = true))
        assertFalse("metered, not stored: the WebView loads it once, no second fetch", PinNetRule.handToCopy(metered = true, stored = false))
    }

    @Test fun onlyAnUnmeteredNetworkCountsAsUnmetered() {
        assertFalse(PinNetRule.metered(hasNetwork = true, notMetered = true, activeMetered = false))
        assertTrue("mobile data", PinNetRule.metered(hasNetwork = true, notMetered = false, activeMetered = true))
        assertTrue("the two readings disagree: a doubt is metered", PinNetRule.metered(hasNetwork = true, notMetered = true, activeMetered = true))
        assertTrue("no network", PinNetRule.metered(hasNetwork = false, notMetered = true, activeMetered = false))
    }

    // ── the unattended resume ──

    @Test fun smallUnfinishedDownloadMayResumeOnMeteredUnattended() {
        assertFalse(DlResumeJob.bigForMetered(job(total = 40 * mb)))
        assertFalse("exactly the limit left", DlResumeJob.bigForMetered(job(total = 50 * mb)))
        assertFalse("a big file with 10 MB left", DlResumeJob.bigForMetered(job(total = 4000 * mb, done = 3990 * mb)))
        assertFalse(DlResumeJob.needsUnmetered(DlPolicy(), listOf(job(total = 10 * mb))))
    }

    @Test fun bigUnknownOrTorrentWaitsForUnmetered() {
        assertTrue("over 50 MB left", DlResumeJob.bigForMetered(job(total = 51 * mb)))
        assertTrue("unknown size", DlResumeJob.bigForMetered(job(total = -1)))
        assertTrue("a torrent", DlResumeJob.bigForMetered(job(total = 1 * mb, kind = DlJob.KIND_TORRENT)))
        assertTrue(DlResumeJob.needsUnmetered(DlPolicy(), listOf(job(total = 10 * mb), job(total = 700 * mb))))
        assertEquals(50L * mb, DlResumeJob.UNATTENDED_METERED_MAX_BYTES)
    }

    @Test fun finishedOrPausedRowsDoNotHoldTheJob() {
        assertFalse(DlResumeJob.bigForMetered(job(total = 900 * mb, state = DlState.PAUSED)))
        assertFalse(DlResumeJob.bigForMetered(job(total = 900 * mb, done = 900 * mb, state = DlState.COMPLETED)))
        assertFalse(DlResumeJob.needsUnmetered(DlPolicy(), listOf(job(total = 900 * mb, state = DlState.PAUSED))))
    }

    @Test fun policyStillDecidesWhenItIsStricter() {
        assertTrue(DlResumeJob.needsUnmetered(DlPolicy(wifiOnly = true), emptyList()))
        assertTrue(DlResumeJob.needsUnmetered(DlPolicy(allowMetered = false), emptyList()))
        assertFalse(DlResumeJob.needsUnmetered(DlPolicy(), emptyList()))
    }

    @Test fun pumpStartsABigRowFromDiskOnMeteredOnlyWhenTheUserResumedIt() {
        val big = job(total = 2000 * mb)
        assertFalse("read back from disk, metered: waits", DlResumeJob.mayStartUnattended(big, userStarted = false, metered = true))
        assertTrue("the user's own Resume", DlResumeJob.mayStartUnattended(big, userStarted = true, metered = true))
        assertTrue("unmetered", DlResumeJob.mayStartUnattended(big, userStarted = false, metered = false))
        assertTrue("small", DlResumeJob.mayStartUnattended(job(total = 5 * mb), userStarted = false, metered = true))
    }

    @Test fun theRowSaysItWaitsForWifi() {
        val s = DlRowText.secondary(job(total = 700 * mb), DlLive())
        assertTrue(s, s.contains("waits for unmetered Wi-Fi"))
        val small = DlRowText.secondary(job(total = 7 * mb), DlLive())
        assertFalse(small, small.contains("unmetered Wi-Fi"))
    }
}
