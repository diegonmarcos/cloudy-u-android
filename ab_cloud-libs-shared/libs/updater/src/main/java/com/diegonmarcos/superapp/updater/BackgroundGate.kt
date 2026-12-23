package com.diegonmarcos.superapp.updater

import android.content.Context
import android.util.Log
import androidx.work.NetworkType
import com.diegonmarcos.superapp.core.BackgroundNet
import com.diegonmarcos.superapp.core.BackgroundPolicy

/**
 * #1502 The WorkManager side of [BackgroundPolicy]: which network constraint a background job of this app carries,
 * and whether a job that is already queued may still run. Account never runs one; Store runs one only with
 * auto-update ON on an unmetered network (the constraint keeps the job, and so the process, asleep otherwise).
 */
object BackgroundGate {
    private fun pkg(ctx: Context) = ctx.packageName

    /** Account: no background job of any kind. */
    fun never(ctx: Context): Boolean = BackgroundPolicy.modeOf(pkg(ctx)) == BackgroundPolicy.Mode.NEVER

    /** #2039 the libs' job ids (declared in libs/core/bgnet-jobs.json; an app may override one in its build.json). */
    const val JOB_SELF_UPDATE = "self-update"
    const val JOB_UPDATE_NOW = "update-now"
    const val JOB_COMPANION_INSTALL = "companion-install"
    const val JOB_STORE_HANDOFF = "store-handoff"
    const val JOB_CONSTELLATION = "constellation"

    /**
     * UNMETERED for Store's periodic and delayed work (a job must not wake the process on mobile data), CONNECTED elsewhere.
     * #2039 the constraint comes from the job's BackgroundNet declaration ([jobId]); Cloud Store stays UNMETERED by its package
     * as well, so the rule holds even if its declaration did not override the lib default.
     */
    fun network(ctx: Context, jobId: String = JOB_SELF_UPDATE): NetworkType = NetworkType.valueOf(
        if (BackgroundPolicy.modeOf(pkg(ctx)) == BackgroundPolicy.Mode.AUTO_UPDATE_UNMETERED) "UNMETERED" else BackgroundNet.workNetworkType(jobId))

    /** #2039 the constraint of a job the user started (a tap): user_only jobs run on any network then. */
    fun userNetwork(jobId: String): NetworkType = NetworkType.valueOf(BackgroundNet.workNetworkType(jobId, userInitiated = true))

    /** May this app do background work this instant (auto-update switch and the ACTIVE network). */
    fun mayRun(ctx: Context): Boolean {
        if (EmulatorHold.held()) { Log.i("Updater/Worker", "unattended update held: emulator without ${EmulatorHold.MARKER} (#2237)"); return false }
        return BackgroundPolicy.mayBackground(pkg(ctx), AutoUpdatePrefs.enabled(ctx), AutoUpdatePrefs.onUnmetered(ctx))
    }
}
