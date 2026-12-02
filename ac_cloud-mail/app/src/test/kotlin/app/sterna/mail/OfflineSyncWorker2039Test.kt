package app.sterna.mail

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2039 (audit #2029 B5) the worker's half of the metered rule: the IMAP fill gets the device conditions and the day's metered
 * budget, both paths count what they fetched on a metered link into the day, and a metered run that spent the day queues no
 * continuation (before, a metered run's continuation chain fetched 200 bodies after 200 until the store was full).
 */
class OfflineSyncWorker2039Test {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "build.json").isFile && File(it, "app").isDirectory }
    private val w = File(root, "app/src/main/kotlin/app/sterna/mail/OfflineSyncWorker.kt").readText()

    @Test fun aMeteredRunThatSpentTheDayQueuesNoContinuation() {
        assertTrue(OfflineSyncWorker.shouldContinue(pending = true, stopped = false, meteredRun = false, meteredLeft = 0))
        assertTrue(OfflineSyncWorker.shouldContinue(pending = true, stopped = false, meteredRun = true, meteredLeft = 1))
        assertFalse(OfflineSyncWorker.shouldContinue(pending = true, stopped = false, meteredRun = true, meteredLeft = 0))
        assertFalse(OfflineSyncWorker.shouldContinue(pending = false, stopped = false, meteredRun = false, meteredLeft = 100))
        assertFalse(OfflineSyncWorker.shouldContinue(pending = true, stopped = true, meteredRun = false, meteredLeft = 100))
    }

    @Test fun theWorkerIsWired() {
        assertTrue("IMAP gets the conditions and the day", "syncOffline(credentials, window, limit, conditions = conditions, meteredLeft = meteredLeft)" in w)
        assertTrue("JMAP gets the day", "meteredBodiesLeft = meteredLeft," in w)
        assertTrue("IMAP metered fetches count", "if (it.metered) { meteredRun = true; meteredFetched += it.fetched" in w)
        assertTrue("JMAP metered fetches count", "if (metered) { meteredRun = true; meteredFetched += it.bodies" in w)
        assertTrue("the day is saved", "settings.setMeteredBodies(today, MeteredDayBudget.after(storedDay, storedUsed, today, meteredFetched))" in w)
        assertTrue("the continuation obeys the day", "if (shouldContinue(pending, isStopped, meteredRun, meteredLeft)) continueSoon(applicationContext)" in w)
        assertFalse("no unconditional continuation is left", "if (pending && !isStopped) continueSoon" in w)
    }
}
