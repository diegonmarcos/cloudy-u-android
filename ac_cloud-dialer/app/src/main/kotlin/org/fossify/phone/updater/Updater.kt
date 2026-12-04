package org.fossify.phone.updater

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.diegonmarcos.superapp.core.BackgroundNet
import org.fossify.phone.BuildConfig
import java.util.concurrent.TimeUnit

/**
 * Public API for the updater module. Call [start] once from the launcher
 * Activity (MainActivity.onCreate) to schedule the periodic check; the Update
 * tab's button calls [checkNow] for an immediate check. Everything is
 * data-driven by build.json::release.auto_update — no caller-side config.
 */
object Updater {
    private const val WORK_NAME = "clouddialer-auto-update"
    private const val ONE_SHOT_NAME = "clouddialer-update-now"

    /** Enqueue (or refresh) the periodic update worker. Idempotent. */
    fun start(context: Context) {
        if (!BuildConfig.AUTO_UPDATE_ENABLED || storeInstalled(context)) {
            cancel(context)
            return
        }
        val constraints = Constraints.Builder().apply {
            // #2039 the stricter of build.json::release.auto_update.require_unmetered_network and the job's BackgroundNet rule
            setRequiredNetworkType(if (BuildConfig.AU_REQUIRE_UNMETERED) NetworkType.UNMETERED else NetworkType.valueOf(BackgroundNet.workNetworkType(JOB_SELF_UPDATE)))
            if (BuildConfig.AU_REQUIRE_CHARGING) setRequiresCharging(true)
        }.build()

        val request = PeriodicWorkRequestBuilder<UpdateWorker>(
            BuildConfig.AUTO_UPDATE_INTERVAL_HOURS, TimeUnit.HOURS,
        ).setConstraints(constraints).setInputData(workDataOf(KEY_JOB to JOB_SELF_UPDATE)).build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request,
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    /**
     * One-shot manual check. The "Check for updates" button calls this so the
     * user can install a new APK immediately instead of waiting for the next
     * periodic tick. REPLACE means rapid taps cancel the previous run.
     */
    fun checkNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<UpdateWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.valueOf(BackgroundNet.workNetworkType(JOB_UPDATE_NOW, userInitiated = true)))
                    .build()
            ).setInputData(workDataOf(KEY_JOB to JOB_UPDATE_NOW)).build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            ONE_SHOT_NAME, ExistingWorkPolicy.REPLACE, request,
        )
    }


    /**
     * #1675 Cloud Store is the ONE installer of record of every fleet app: when it is installed it updates this app silently
     * (PackageInstaller USER_ACTION_NOT_REQUIRED), so this app schedules no self-update of its own and never claims update
     * ownership, which would make every later Store update prompt.
     */
    fun storeInstalled(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(STORE_PKG, 0); true }.getOrDefault(false)

    const val STORE_PKG = "com.diegonmarcos.cloudstore"

    /** #2039 the BackgroundNet jobs of this updater (build.json::background_network.jobs) and the worker's input key. */
    const val JOB_SELF_UPDATE = "dialer-self-update"
    const val JOB_UPDATE_NOW = "dialer-update-now"
    const val KEY_JOB = "bgnet_job"
}
