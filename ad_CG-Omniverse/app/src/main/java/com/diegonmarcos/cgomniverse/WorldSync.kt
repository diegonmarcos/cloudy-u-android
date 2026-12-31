package com.diegonmarcos.cgomniverse

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.diegonmarcos.cgomniverse.ui.OfflineCopy
import com.diegonmarcos.cgomniverse.ui.Pinned
import com.diegonmarcos.superapp.core.BackgroundNet
import java.util.concurrent.atomic.AtomicBoolean

/**
 * #2510 our own worlds on the device without a tap: on unmetered Wi-Fi (the Cloud Store's Wi-Fi-only setting is private to that
 * app, so the stricter rule holds) each release bundle is downloaded and replaced on a new release (its published sha256), and a
 * world with no bundle (Gaia) is downloaded from its site once. Runs at app start and leave, and every 12 h.
 */
class WorldSync : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        kick(applicationContext) { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false

    companion object {
        const val JOB_SYNC = "world-sync"
        const val JOB_REFRESH = "world-refresh"
        private const val PERIOD_MS = 12 * 3_600_000L
        private val running = AtomicBoolean()

        fun schedule(ctx: Context) {
            val s = ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val info = JobInfo.Builder(2510, ComponentName(ctx, WorldSync::class.java))
                .setRequiredNetworkType(BackgroundNet.jobInfoNetwork(JOB_SYNC))
                .setPeriodic(PERIOD_MS).build()
            runCatching { s.schedule(info) }
        }

        fun kick(ctx: Context, done: () -> Unit = {}) {
            val app = ctx.applicationContext
            if (!running.compareAndSet(false, true)) { done(); return }
            Thread({
                try { runCatching { sync(app) } } finally { running.set(false); done() }
            }, "world-sync").start()
        }

        private fun sync(app: Context) {
            if (!BackgroundNet.admit(app, JOB_SYNC, false).allowed) return
            val list = GalaxyList.parse(app.getSharedPreferences("worlds", Context.MODE_PRIVATE).getString("galaxy.list", null))
            BackgroundNet.session(app, JOB_SYNC, false) { session ->
                val bundles = WorldBundles(Pinned.root(app)) { url -> session.input(WorldBundles.httpOpen(url)) }
                list.filter { it.group == GalaxyList.GALAXYS }.forEach { g ->
                    if (g.isBundle) bundles.update(g.id, g.bundle, g.sha256)
                    else if (!OfflineCopy.complete(app, g.id)) android.os.Handler(app.mainLooper).post { OfflineCopy.download(app, g) }
                }
            }
        }
    }
}
