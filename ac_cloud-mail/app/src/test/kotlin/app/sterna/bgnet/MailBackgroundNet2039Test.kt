package app.sterna.bgnet

import androidx.work.NetworkType
import com.diegonmarcos.superapp.core.BackgroundNet
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2039 (audit #2029 B5) Cloud Mail's background jobs are declared BackgroundNet jobs: the baked declaration holds every job the
 * code names, each is `allowed` (mail on mobile data, the behaviour of before: CONNECTED), and every WorkManager network
 * constraint of the app comes from [MailBackgroundNet.network] with its own job.
 */
class MailBackgroundNet2039Test {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "build.json").isFile && File(it, "app").isDirectory }
    private fun src(relative: String) = File(root, "app/src/main/kotlin/app/sterna/$relative").readText()

    private val sites = mapOf(
        "mail/MailCoreSyncWorker.kt" to "JOB_MAIL_CORE_SYNC",
        "mail/OfflineSyncWorker.kt" to "JOB_OFFLINE_FILL",
        "push/MailFetchWorker.kt" to "JOB_MAIL_FETCH",
        "push/PushFetchWorker.kt" to "JOB_PUSH_FETCH",
        "send/Outbox.kt" to "JOB_OUTBOX",
        "send/ScheduledSends.kt" to "JOB_SCHEDULED_SEND",
        "drafts/LocalDraftUploads.kt" to "JOB_DRAFT_UPLOAD",
        "folders/FolderDeleteWorker.kt" to "JOB_FOLDER_DELETE",
        "mail/MessageDestroyWorker.kt" to "JOB_MESSAGE_DESTROY",
        "mail/PendingOpsWorker.kt" to "JOB_PENDING_OPS",
        "mail/MailVerifyWorker.kt" to "JOB_MAIL_VERIFY",
    )

    @Test fun everyJobIsDeclaredAllowedAndKeepsTheConnectedConstraint() {
        assertEquals(11, MailBackgroundNet.JOBS.toSet().size) // #2064 added pending-ops (step 3) and mail-verify (step 11)
        for (id in MailBackgroundNet.JOBS) {
            val job = BackgroundNet.job(id)
            assertNotNull("$id missing from BG_NET_JOBS (build.json::background_network.jobs)", job)
            // #2064 step 7 (design B.9): offline-fill moves bodies and attachments, so it is `budget` on metered links.
            assertEquals(id, when (id) { MailBackgroundNet.JOB_OFFLINE_FILL -> BackgroundNet.Metered.BUDGET; MailBackgroundNet.JOB_MAIL_VERIFY -> BackgroundNet.Metered.NEVER; else -> BackgroundNet.Metered.ALLOWED }, job!!.metered)
            // mail-verify (#2064 step 11) is the one job that waits for unmetered Wi-Fi.
            val verify = id == MailBackgroundNet.JOB_MAIL_VERIFY
            assertEquals(id, if (verify) NetworkType.UNMETERED else NetworkType.CONNECTED, MailBackgroundNet.network(id))
            assertEquals(id, verify, BackgroundNet.unmeteredOnly(id))
        }
    }

    @Test fun theBuildJsonDeclaresExactlyTheJobsTheCodeNames() {
        val jobs = JSONObject(File(root, "build.json").readText()).getJSONObject("background_network").getJSONArray("jobs")
        val ids = (0 until jobs.length()).map { jobs.getJSONObject(it).getString("id") }
        assertEquals(MailBackgroundNet.JOBS, ids)
        for (i in 0 until jobs.length()) assertTrue("a why for ${ids[i]}", jobs.getJSONObject(i).optString("why").isNotBlank())
    }

    @Test fun everyConstraintComesFromItsOwnJob() {
        for ((file, job) in sites) {
            val s = src(file)
            assertFalse("$file keeps a constraint outside BackgroundNet", "NetworkType.CONNECTED" in s || "NetworkType.UNMETERED" in s)
            assertTrue("$file: the constraint of $job", "setRequiredNetworkType(MailBackgroundNet.network(MailBackgroundNet.$job))" in s)
        }
    }

    @Test fun theUnpinnedWorkersCountEachRun() {
        for (file in listOf("mail/MailCoreSyncWorker.kt", "mail/OfflineSyncWorker.kt", "push/PushFetchWorker.kt", "folders/FolderDeleteWorker.kt")) {   // MessageDestroyWorker.doWork is pinned by HeldBackDestroyCarriesItsFolderTest
            val s = src(file)
            assertTrue("$file: doWork is one counted run of its job",
                Regex("""override suspend fun doWork\(\): Result = MailBackgroundNet\.counted\(applicationContext, MailBackgroundNet\.(${sites[file]})\) \{ work\(\) \}""").containsMatchIn(s))
        }
    }

    @Test fun anUndeclaredJobWouldWaitForWiFi() {
        // the reason the declaration matters: a job the build.json forgets is UNMETERED, i.e. mail stops on mobile data
        assertEquals(NetworkType.UNMETERED, MailBackgroundNet.network("not-a-mail-job"))
    }

    /** #2064 T27: a metered offline fill stops at its day budget in bytes; a user-started fetch is always admitted; the
     *  user's own actions (pending-ops) are never budgeted. */
    @Test fun theOfflineFillStopsAtItsMeteredDayBudget2064() {
        val fill = BackgroundNet.job(MailBackgroundNet.JOB_OFFLINE_FILL)!!
        assertEquals(50L, fill.meteredMbPerDay)
        val mb = 1024L * 1024
        val net = BackgroundNet.Net.METERED
        assertTrue(BackgroundNet.decide(fill, fill.id, net, false, meteredToday = 49 * mb, runBytes = 0, next = mb).allowed)
        assertFalse(BackgroundNet.decide(fill, fill.id, net, false, meteredToday = 50 * mb, runBytes = 0, next = 1).allowed)
        assertTrue("user-initiated passes", BackgroundNet.decide(fill, fill.id, net, true, meteredToday = 500 * mb, runBytes = 0, next = 1).allowed)
        val ops = BackgroundNet.job(MailBackgroundNet.JOB_PENDING_OPS)!!
        assertTrue(BackgroundNet.decide(ops, ops.id, net, false, meteredToday = 5000 * mb, runBytes = 0, next = 1).allowed)
        // Every JMAP byte of a counted run is reported, and the budget can refuse a request before it leaves.
        val h = src("bgnet/MailBackgroundNet.kt")
        assertTrue(h.contains("override fun count(downBytes: Long, upBytes: Long) = s.count(downBytes, upBytes)"))
        assertTrue(h.contains("override fun admit(): Boolean = s.mayRead(0)"))
    }
}
