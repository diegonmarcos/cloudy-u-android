package com.diegonmarcos.cloudsuperintel.specialists

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.diegonmarcos.cloudsuperintel.Specialists
import com.diegonmarcos.superapp.core.BackgroundNet
import java.util.concurrent.TimeUnit

/**
 * #2336 the auto update of the local ML libs Cloud SI owns: every [PERIOD_H] hours, the missing ones are installed (the
 * apps need their engines, which Cloud Store used to take) and the installed ones with a newer fleet release are updated. Off with the Auto update switch; on unmetered networks only while Wi-Fi only is on.
 */
class MlUpdateWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val app = applicationContext
        if (!MlLibs.autoUpdate(app)) return Result.success()
        return BackgroundNet.session(app, JOB, userInitiated = !MlLibs.wifiOnly(app)) { s ->
            if (!s.admit.allowed) return@session Result.success()
            runCatching {
                val catalog = Specialists.catalog(app)
                val rows = listOf(Specialists.LITE, Specialists.TINY).flatMap { Specialists.page(it, catalog, null, installed = Specialists.installed(app)) }
                MlLibs.installEach(app, MlLibs.downloadable(rows, StoreLibInstall.updates(app, rows))) {}
            }
            Result.success()
        }
    }

    companion object {
        /** BackgroundNet job id, declared in build.json::background_network.jobs. */
        const val JOB = "ml-libs-update"
        const val PERIOD_H = 6L

        fun schedule(ctx: Context) {
            val userAllowsMetered = !MlLibs.wifiOnly(ctx)
            val req = PeriodicWorkRequestBuilder<MlUpdateWorker>(PERIOD_H, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.valueOf(BackgroundNet.workNetworkType(JOB, userAllowsMetered))).build())
                .build()
            WorkManager.getInstance(ctx.applicationContext).enqueueUniquePeriodicWork("cloud-superintel-ml-libs", ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}
