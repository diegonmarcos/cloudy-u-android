package com.diegonmarcos.ide.update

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
import java.util.concurrent.TimeUnit

/**
 * Public API for the hub updater. Call [start] once from App.onCreate.
 * Everything is data-driven by build.json::release.auto_update — no caller-side
 * config. Mirrors aa_cloud-superapp's Updater facade.
 */
object Updater {
    // Pre-#561 names kept on purpose: WorkManager keys unique work by these
    // strings, so a rename would leave the installed periodic job running beside a new one.
    private const val WORK_NAME = "cloud-ide-auto-update"
    private const val ONE_SHOT_NAME = "cloud-ide-update-now"

    /** Enqueue (or refresh) the periodic update worker. Idempotent. */
    fun start(context: Context) {
        if (!com.diegonmarcos.ide.BuildConfig.AUTO_UPDATE_ENABLED || storeInstalled(context)) { cancel(context); return }
        val constraints = Constraints.Builder().apply {
            setRequiredNetworkType(if (com.diegonmarcos.ide.BuildConfig.AU_REQUIRE_UNMETERED) NetworkType.UNMETERED else NetworkType.valueOf(BackgroundNet.workNetworkType(JOB_SELF_UPDATE)))
            if (com.diegonmarcos.ide.BuildConfig.AU_REQUIRE_CHARGING) setRequiresCharging(true)
        }.build()
        val request = PeriodicWorkRequestBuilder<UpdateWorker>(
            com.diegonmarcos.ide.BuildConfig.AUTO_UPDATE_INTERVAL_HOURS, TimeUnit.HOURS,
        ).setConstraints(constraints).setInputData(workDataOf(KEY_JOB to JOB_SELF_UPDATE)).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request,
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    /** One-shot manual check — the Configs "Check for updates" button calls this
     *  so the user can install immediately instead of waiting for the next tick. */
    fun checkNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<UpdateWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.valueOf(BackgroundNet.workNetworkType(JOB_UPDATE_NOW, userInitiated = true))).build())
            .setInputData(workDataOf(KEY_JOB to JOB_UPDATE_NOW))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONE_SHOT_NAME, ExistingWorkPolicy.REPLACE, request)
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
    const val JOB_SELF_UPDATE = "hub-self-update"
    const val JOB_UPDATE_NOW = "hub-update-now"
    const val KEY_JOB = "bgnet_job"
}
