package com.diegonmarcos.cloudcalc

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.diegonmarcos.cloudcalc.engine.CalcClient
import com.diegonmarcos.superapp.core.BackgroundNet
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * The daily exchange-rate refresh: once a day, only with a network, the calc engine re-downloads its rate
 * files (the engine does the fetching; this app opens no URL) and replaces them only on success, so the
 * date Convert > Currency shows is always the fetched file's own.
 * #2039 the run is BackgroundNet job [JOB] (build.json::background_network.jobs: KB, metered allowed, max 5 attempts): its constraint
 * comes from the declaration, each run is counted in the ledger (Configs > Cache & Data > Data use), and a failed refresh is retried at
 * most [BackgroundNet.maxAttempts] times before it waits for the next day (it used to retry with no cap).
 */
class RatesWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = BackgroundNet.session(applicationContext, JOB, userInitiated = false) { s ->
        if (!s.admit.allowed) return@session Result.success()   // no network or refused: the next daily run tries again
        val answer = Fx.refresh(CalcClient(applicationContext), System.currentTimeMillis())
        val ok = runCatching { JSONObject(answer).optBoolean("ok") }.getOrDefault(false)
        retryOrStop(ok, runAttemptCount, BackgroundNet.maxAttempts(JOB))
    }

    companion object {
        const val NAME = "cloud-calc-rates-daily"
        /** #2039 BackgroundNet job id, declared in build.json::background_network.jobs. */
        const val JOB = "rates-refresh"

        /** Pure: success on success; retry while [attempt] (0-based) + 1 is under [max]; then failure until the next daily run. */
        fun retryOrStop(ok: Boolean, attempt: Int, max: Int): androidx.work.ListenableWorker.Result = when {
            ok -> androidx.work.ListenableWorker.Result.success()
            attempt + 1 < max -> androidx.work.ListenableWorker.Result.retry()
            else -> androidx.work.ListenableWorker.Result.failure()
        }

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<RatesWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.valueOf(BackgroundNet.workNetworkType(JOB))).build())
                .build()
            WorkManager.getInstance(ctx.applicationContext).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
