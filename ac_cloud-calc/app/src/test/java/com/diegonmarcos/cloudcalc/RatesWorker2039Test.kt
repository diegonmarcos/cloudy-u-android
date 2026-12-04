package com.diegonmarcos.cloudcalc

import androidx.work.ListenableWorker.Result
import com.diegonmarcos.superapp.core.BackgroundNet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2039 (#2029 B9) the daily rate refresh is a declared BackgroundNet job and retries at most its declared attempts. */
class RatesWorker2039Test {
    @Test fun theJobIsDeclaredAndRunsOnAnyNetwork() {
        val job = BackgroundNet.job(RatesWorker.JOB)
        assertTrue("rates-refresh missing from BG_NET_JOBS", job != null)
        assertEquals(BackgroundNet.Metered.ALLOWED, job!!.metered)
        assertEquals("CONNECTED", BackgroundNet.workNetworkType(RatesWorker.JOB))
        assertEquals(5, BackgroundNet.maxAttempts(RatesWorker.JOB))
    }

    @Test fun aFailedRefreshRetriesFiveTimesThenWaitsForTheNextDay() {
        assertEquals(Result.success(), RatesWorker.retryOrStop(true, 9, 5))
        for (a in 0..3) assertEquals("attempt $a", Result.retry(), RatesWorker.retryOrStop(false, a, 5))
        assertEquals(Result.failure(), RatesWorker.retryOrStop(false, 4, 5))
        assertEquals(Result.failure(), RatesWorker.retryOrStop(false, 40, 5))
    }
}
