package com.diegonmarcos.cloudme

import androidx.work.NetworkType
import com.diegonmarcos.superapp.core.BackgroundNet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2039 (with #2028) Cloud Me's page-cache fill and its periodic re-check are declared BackgroundNet jobs, never on metered: the
 * WorkManager constraint is UNMETERED whatever the page-cache declaration says, and a run on a metered network is refused.
 */
class CloudMeBackgroundNet2039Test {
    private val jobs = listOf(LnktreePrefetchScheduler.JOB_PREFETCH, LnktreePrefetchScheduler.JOB_REFRESH)

    @Test fun bothJobsAreDeclaredNeverOnMetered() {
        for (id in jobs) {
            val job = BackgroundNet.job(id)
            assertNotNull("$id missing from BG_NET_JOBS (build.json::background_network.jobs)", job)
            assertEquals(id, BackgroundNet.Metered.NEVER, job!!.metered)
        }
    }

    @Test fun theConstraintIsUnmeteredEvenIfThePageDeclarationSaidAnyNetwork() {
        for (id in jobs) {
            assertEquals(id, NetworkType.UNMETERED, LnktreePrefetchScheduler.withBackgroundNet(NetworkType.CONNECTED, id))
            assertEquals(id, NetworkType.UNMETERED, LnktreePrefetchScheduler.withBackgroundNet(NetworkType.UNMETERED, id))
        }
        // an undeclared job is never-on-metered too (fail closed)
        assertEquals(NetworkType.UNMETERED, LnktreePrefetchScheduler.withBackgroundNet(NetworkType.CONNECTED, "not-declared"))
    }

    @Test fun aRunOnAMeteredNetworkIsRefusedEvenByTheUser() {
        for (id in jobs) {
            val job = BackgroundNet.job(id)
            assertFalse(id, BackgroundNet.decide(job, id, BackgroundNet.Net.METERED, false, 0, 0).allowed)
            assertFalse(id, BackgroundNet.decide(job, id, BackgroundNet.Net.METERED, true, 0, 0).allowed)
            assertTrue(BackgroundNet.decide(job, id, BackgroundNet.Net.UNMETERED, false, 0, 0).allowed)
        }
    }
}
