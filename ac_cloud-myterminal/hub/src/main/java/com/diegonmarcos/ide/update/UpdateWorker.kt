package com.diegonmarcos.ide.update

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.diegonmarcos.superapp.core.BackgroundNet

/**
 * WorkManager job: check → download → install. Scheduled by Updater.start() at
 * build.json::release.auto_update.interval_hours. Mirrors aa_cloud-superapp's
 * UpdateWorker.
 */
class UpdateWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    /**
     * #2039 (audit #2029 B10) each run is one counted BackgroundNet session of its job (Updater.JOB_SELF_UPDATE for the periodic
     * pass, Updater.JOB_UPDATE_NOW for the Configs button): the token, manifest and APK bytes go through the session's counted
     * stream into the ledger (Configs > Cache & Data > Data use); a run its declaration refuses (no network; the periodic pass on a
     * metered network) downloads nothing and waits for the next one.
     */
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!com.diegonmarcos.ide.BuildConfig.AUTO_UPDATE_ENABLED) return@withContext Result.success()
        val job = inputData.getString(Updater.KEY_JOB) ?: Updater.JOB_SELF_UPDATE
        // #2237 no unattended update on a CI emulator (libs:updater EmulatorHold's rule; this fork has its own updater)
        if (job == Updater.JOB_SELF_UPDATE && (android.os.Build.HARDWARE == "ranchu" || android.os.Build.HARDWARE == "goldfish") &&
            !java.io.File("/data/local/tmp/cloud-updater-on-emulator").exists()) { Log.i("Ide/Update/Worker", "held: emulator without the adb marker"); return@withContext Result.success() }
        val s = BackgroundNet.open(applicationContext, job, userInitiated = job == Updater.JOB_UPDATE_NOW)
        if (!s.admit.allowed) { s.close(); Log.i("Ide/Update/Worker", "skipped: ${s.admit.reason}"); return@withContext Result.success() }
        try {
            val update = UpdateChecker(applicationContext, meter = { s.input(it) }).check()
                ?: return@withContext Result.success()
            Log.i("Ide/Update/Worker", "downloaded ${update.assetTitle} (${update.remoteSize} bytes)")
            UpdateInstaller(applicationContext).install(update.downloadedTo)
            Result.success()
        } catch (t: Throwable) {
            Log.w("Ide/Update/Worker", "check failed: ${t.message}", t)
            Result.retry()
        } finally {
            s.close()
        }
    }
}
