package app.sterna.bgnet

import kotlinx.coroutines.asContextElement

import android.content.Context
import androidx.work.NetworkType
import com.diegonmarcos.superapp.core.BackgroundNet

/**
 * #2039 (audit #2029 B5) Cloud Mail's background network jobs, declared in build.json::background_network.jobs[] and baked into
 * libs:core BackgroundNet (BuildConfig.BG_NET_JOBS). Every WorkManager network constraint of the app comes from [network], so the
 * declaration is the one rule. Mail on mobile data is expected: every job is declared `allowed` (the constraint stays CONNECTED,
 * the behaviour of before); the offline fill keeps its own metered limits on top (text only, per-run count, the day's metered
 * body budget build.json::mail_cache.bodies.metered_per_day, OfflineSyncWorker / MeteredDayBudget).
 * [counted] records each run of a worker in the BackgroundNet ledger (Configs > Cache & Data > Data use: runs and refusals per
 * job and network); the bytes themselves move inside the mail core and are not counted here.
 * Tests: MailBackgroundNet2039Test, test/test-mail-bgnet-2039.sh (with planted defects).
 */
object MailBackgroundNet {
    const val JOB_MAIL_CORE_SYNC = "mail-core-sync"
    const val JOB_OFFLINE_FILL = "offline-fill"
    const val JOB_MAIL_FETCH = "mail-fetch"
    const val JOB_PUSH_FETCH = "push-fetch"
    const val JOB_OUTBOX = "outbox"
    const val JOB_SCHEDULED_SEND = "scheduled-send"
    const val JOB_DRAFT_UPLOAD = "draft-upload"
    const val JOB_FOLDER_DELETE = "folder-delete"
    const val JOB_MESSAGE_DESTROY = "message-destroy"
    /** #2064 step 3: replays the user's queued actions (pending_ops). */
    const val JOB_PENDING_OPS = "pending-ops"
    /** #2064 step 11: the weekly integrity check (and, later, the VERIFY passes): never on metered. */
    const val JOB_MAIL_VERIFY = "mail-verify"

    /** Every job id of the app, in declaration order (the test holds it equal to build.json). */
    val JOBS: List<String> = listOf(
        JOB_MAIL_CORE_SYNC, JOB_OFFLINE_FILL, JOB_MAIL_FETCH, JOB_PUSH_FETCH, JOB_OUTBOX, JOB_SCHEDULED_SEND, JOB_DRAFT_UPLOAD,
        JOB_FOLDER_DELETE, JOB_MESSAGE_DESTROY, JOB_PENDING_OPS, JOB_MAIL_VERIFY,
    )

    /** The WorkManager network constraint of [jobId], from its BackgroundNet declaration. */
    fun network(jobId: String, userInitiated: Boolean = false): NetworkType =
        NetworkType.valueOf(BackgroundNet.workNetworkType(jobId, userInitiated))

    /** Runs [block] as one counted run of [jobId] (a ledger row on close, with the failure if it threw). */
    suspend fun <T> counted(ctx: Context, jobId: String, block: suspend () -> T): T {
        val s = BackgroundNet.open(ctx, jobId, userInitiated = false)
        var err: Throwable? = null
        try {
            // #2064 step 7: every JMAP byte of this run (the Rust core's too, it uses the same client) counts toward its
            // ledger row and the metered day budget; the element follows the run across threads.
            return kotlinx.coroutines.withContext(
                app.sterna.core.jmap.ByteCount.current.asContextElement(object : app.sterna.core.jmap.ByteCount.Sink {
                    override fun count(downBytes: Long, upBytes: Long) = s.count(downBytes, upBytes)
                    // A `budget` job (offline-fill) stops at its metered day budget, request by request.
                    override fun admit(): Boolean = s.mayRead(0)
                }),
            ) { block() }
        } catch (t: Throwable) {
            err = t
            throw t
        } finally {
            runCatching { s.close(err) }
        }
    }
}
