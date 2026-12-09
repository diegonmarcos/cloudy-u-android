package app.sterna.mail

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.sterna.bgnet.MailBackgroundNet
import app.sterna.container
import java.util.concurrent.TimeUnit

/**
 * #2064 step 3: replays one account's user actions (`pending_ops`: star, read, labels, move, archive, delete) when a
 * link allows. KB of JSON, the user's own intent: any network, under battery saver too (job `pending-ops`). Unique per
 * account; the replay itself sets each op's backoff, and re-arms this job for the next due op.
 */
class PendingOpsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val accountId = inputData.getString(KEY_ACCOUNT) ?: return Result.success()
        val container = (applicationContext as android.app.Application).container
        // No credentials: the account is gone or its store unreadable now. The ops are LEFT ALONE (they are the user's).
        val credentials = container.accountStore.credentials(accountId) ?: return Result.success()
        return MailBackgroundNet.counted(applicationContext, MailBackgroundNet.JOB_PENDING_OPS) {
            val report = runCatching { container.mailRepository.replayPendingOps(credentials) }
            if (report.isFailure && report.exceptionOrNull() is kotlinx.coroutines.CancellationException) throw report.exceptionOrNull()!!
            // #2064 step 8: then what the user asked for with no link (a message body, an attachment), the same intent.
            val fetched = runCatching { container.mailRepository.drainFetchQueue(credentials) }
            if (fetched.exceptionOrNull() is kotlinx.coroutines.CancellationException) throw fetched.exceptionOrNull()!!
            // A failure here (401, no session) is retried by WorkManager's backoff; per-op backoff lives in the rows.
            if (report.isFailure) Result.retry() else Result.success()
        }
    }

    companion object {
        const val KEY_ACCOUNT = "pending_ops_account"

        fun enqueue(context: Context, accountId: String, delayMillis: Long = 0) {
            val builder = OneTimeWorkRequestBuilder<PendingOpsWorker>()
                .setInputData(workDataOf(KEY_ACCOUNT to accountId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(MailBackgroundNet.network(MailBackgroundNet.JOB_PENDING_OPS)).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            // Expedited only when due now (a user action); a delayed run cannot be expedited. Below Android 12 expedited
            // work runs as a foreground service, which needs getForegroundInfo() (the PushFetchWorker rule): not there.
            if (delayMillis > 0) builder.setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
            WorkManager.getInstance(context).enqueueUniqueWork("pending-ops-$accountId", ExistingWorkPolicy.REPLACE, builder.build())
        }
    }
}
