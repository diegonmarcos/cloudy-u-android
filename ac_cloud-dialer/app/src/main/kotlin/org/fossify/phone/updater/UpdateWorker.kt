package org.fossify.phone.updater

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import org.fossify.phone.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.diegonmarcos.superapp.core.BackgroundNet

/**
 * WorkManager job: check → download → install. Scheduled by [Updater.start]
 * (periodic) or [Updater.checkNow] (one-shot from the Update tab button).
 */
class UpdateWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    /**
     * #2039 (audit #2029 B11) each run is one counted BackgroundNet session of its job (Updater.JOB_SELF_UPDATE for the periodic
     * pass, Updater.JOB_UPDATE_NOW for the Update tab's button): the token, manifest and APK bytes go through the session's counted
     * stream into the ledger (Configs > Cache & Data > Data use); a run its declaration refuses (no network; the periodic pass on a
     * metered network) downloads nothing and waits for the next one.
     */
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!BuildConfig.AUTO_UPDATE_ENABLED) return@withContext Result.success()
        val job = inputData.getString(Updater.KEY_JOB) ?: Updater.JOB_SELF_UPDATE
        // #2237 no unattended update on a CI emulator (libs:updater EmulatorHold's rule; this fork has its own updater)
        if (job == Updater.JOB_SELF_UPDATE && (android.os.Build.HARDWARE == "ranchu" || android.os.Build.HARDWARE == "goldfish") &&
            !java.io.File("/data/local/tmp/cloud-updater-on-emulator").exists()) { Log.i("Updater/Worker", "held: emulator without the adb marker"); return@withContext Result.success() }
        val s = BackgroundNet.open(applicationContext, job, userInitiated = job == Updater.JOB_UPDATE_NOW)
        if (!s.admit.allowed) { s.close(); Log.i("Updater/Worker", "skipped: ${s.admit.reason}"); return@withContext Result.success() }
        try {
            val update = UpdateChecker(applicationContext, meter = { s.input(it) }).check()
                ?: return@withContext Result.success()
            Log.i("Updater/Worker", "downloaded ${update.assetTitle} (${update.remoteSize} bytes)")
            UpdateInstaller(applicationContext).install(update.downloadedTo)
            Result.success()
        } catch (t: Throwable) {
            Log.w("Updater/Worker", "check failed: ${t.message}", t)
            Result.retry()
        } finally {
            s.close()
        }
    }
}
