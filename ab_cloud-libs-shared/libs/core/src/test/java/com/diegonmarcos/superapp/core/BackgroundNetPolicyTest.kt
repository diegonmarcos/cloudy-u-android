package com.diegonmarcos.superapp.core

import com.diegonmarcos.superapp.core.BackgroundNet.Metered
import com.diegonmarcos.superapp.core.BackgroundNet.Net
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.nio.file.Files

/**
 * #2029 C / #2039 the generated per-app policy test: it runs in every app whose unit task runs this module's tests, over THAT app's
 * declaration (BuildConfig.BG_NET_JOBS, baked from libs/core/bgnet-jobs.json and the app's build.json::background_network.jobs[]).
 * With a fake metered network, every job declared never (and user_only, unattended) is refused and moves 0 bytes through the counting
 * transport; a budget job stops at its budget; every job runs on unmetered Wi-Fi within its run budget.
 */
class BackgroundNetPolicyTest {
    private val jobs = BackgroundNet.parse(BuildConfig.BG_NET_JOBS)
    private val dir: File = Files.createTempDirectory("bgnet-policy").toFile()
    private val ledger = BackgroundNetLedger(dir)

    @After fun clean() { dir.deleteRecursively() }

    private fun moved(job: BackgroundNet.Job, net: Net, user: Boolean, size: Long): Long {
        val s = Session(job.id, job, user, { net }, ledger)
        val src = object : InputStream() {
            var left = size
            override fun read(): Int = if (left-- > 0) 0 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = minOf(len.toLong(), left).toInt(); left -= n; return n
            }
        }
        val input = s.input(src)
        val buf = ByteArray(64 * 1024)
        try { while (input.read(buf) >= 0) Unit } catch (e: BackgroundNetRefused) { }
        s.close()
        return s.bytes()
    }

    @Test fun theDeclarationIsBakedWithTheSharedLibsJobs() {
        val ids = jobs.map { it.id }
        for (lib in listOf("self-update", "update-now", "companion-install", "store-handoff", "constellation", "fleet-data-sync", "fleet-data-sync-now"))
            assertTrue("lib job $lib missing from BG_NET_JOBS: $ids", lib in ids)
        assertEquals("a job id is declared once", ids.size, ids.toSet().size)
    }

    @Test fun neverAndUnattendedUserOnlyJobsMoveNothingOnMetered() {
        for (j in jobs.filter { it.metered == Metered.NEVER || it.metered == Metered.USER_ONLY })
            assertEquals("${j.id} (${j.metered.key}) moved bytes on a metered network", 0L, moved(j, Net.METERED, false, 4 * BackgroundNet.MB))
        for (j in jobs.filter { it.metered == Metered.NEVER })
            assertEquals("${j.id} (never) moved bytes on metered when started by the user", 0L, moved(j, Net.METERED, true, BackgroundNet.MB))
    }

    @Test fun userOnlyJobsRunWhenTheUserStartsThem() {
        for (j in jobs.filter { it.metered == Metered.USER_ONLY })
            assertEquals(j.id, BackgroundNet.MB, moved(j, Net.METERED, true, BackgroundNet.MB))
    }

    @Test fun budgetJobsStopAtTheirDayBudget() {
        for (j in jobs.filter { it.metered == Metered.BUDGET }) {
            val cap = j.meteredMbPerDay * BackgroundNet.MB
            val got = moved(j, Net.METERED, false, cap + 4 * BackgroundNet.MB)
            assertTrue("${j.id} moved $got over its budget $cap", got <= cap)
        }
    }

    @Test fun everyJobRunsOnUnmeteredWithinItsRunBudget() {
        for (j in jobs) {
            val cap = j.unmeteredMbPerRun * BackgroundNet.MB
            val size = if (cap > 0) cap + 2 * BackgroundNet.MB else 2 * BackgroundNet.MB
            val got = moved(j, Net.UNMETERED, false, size)
            if (cap > 0) assertTrue("${j.id} moved $got over its run budget $cap", got <= cap)
            else assertEquals(j.id, size, got)
        }
    }

    @Test fun nothingMovesWithoutANetworkOrADeclaration() {
        for (j in jobs) assertEquals(j.id, 0L, moved(j, Net.NONE, true, BackgroundNet.MB))
        val undeclared = Session("not-declared-anywhere", BackgroundNet.job("not-declared-anywhere"), true, { Net.UNMETERED }, ledger)
        assertTrue("an undeclared job is refused", !undeclared.admit.allowed)
    }
}
