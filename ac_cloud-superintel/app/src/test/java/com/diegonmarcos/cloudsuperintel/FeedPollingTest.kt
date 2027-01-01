package com.diegonmarcos.cloudsuperintel

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2490 The browser's live loop: no thread of its own, no held request, and it stops when closed or when the step says so. */
class FeedPollingTest {
    private val scope = CoroutineScope(Dispatchers.Default)

    @Test fun everyReadWaitsForNothingAndRepeats() {
        val waits = mutableListOf<Int>()
        val three = CountDownLatch(3)
        val live = pollingFeedLive(scope, everyMs = 1) { waitS, _ -> synchronized(waits) { waits += waitS }; three.countDown(); 0L }
        assertTrue(three.await(5, TimeUnit.SECONDS))
        live.close()
        assertEquals(setOf(0), synchronized(waits) { waits.toSet() })
        scope.cancel()
    }

    @Test fun aNullStepEndsTheLoop() {
        var reads = 0
        val first = CountDownLatch(1)
        pollingFeedLive(scope, everyMs = 1) { _, _ -> reads++; first.countDown(); null }
        assertTrue(first.await(5, TimeUnit.SECONDS))
        Thread.sleep(50)
        assertEquals(1, reads)
        scope.cancel()
    }
}
