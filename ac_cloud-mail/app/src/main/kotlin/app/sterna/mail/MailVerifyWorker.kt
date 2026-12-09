package app.sterna.mail

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.sterna.bgnet.MailBackgroundNet
import app.sterna.container
import java.util.concurrent.TimeUnit

/**
 * #2064 step 11 (design B.4.7, B.9): the weekly integrity check of sterna.db, job `mail-verify`: integrity_check,
 * orphans, the folder tree, the FTS indexes and the content ledger, each repaired when found wrong. Charging and idle,
 * and on an unmetered network only (the job is declared `never` on metered: its later VERIFY passes will talk to the
 * server). The report line (counts, no message data) goes to the health record next to the open-time checks.
 */
class MailVerifyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = MailBackgroundNet.counted(applicationContext, MailBackgroundNet.JOB_MAIL_VERIFY) { work() }

    private suspend fun work(): Result {
        val container = (applicationContext as android.app.Application).container
        val report = runCatching { container.mailRepository.runIntegrityCheck() }.getOrNull() ?: return Result.success()
        applicationContext.getSharedPreferences(app.sterna.core.data.db.DbHealth.PREFS, Context.MODE_PRIVATE).edit()
            .putString("weekly_check", report.line())
            .putLong("weekly_check_at", System.currentTimeMillis())
            .apply()
        return Result.success()
    }

    companion object {
        private const val NAME = "mail-verify-weekly"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(MailBackgroundNet.network(MailBackgroundNet.JOB_MAIL_VERIFY))
                .setRequiresCharging(true)
                .setRequiresDeviceIdle(true)
                .build()
            val request = PeriodicWorkRequestBuilder<MailVerifyWorker>(7, TimeUnit.DAYS).setConstraints(constraints).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
