package com.diegonmarcos.superapp.appstore

import android.content.Context
import android.util.Log
import com.diegonmarcos.superapp.updater.Fleet
import com.diegonmarcos.superapp.updater.UpdateProgress
import com.diegonmarcos.superapp.updater.apk.VerifiedApk

/**
 * #625 — DOWNLOAD FIRST, INSTALL ONE BY ONE; #2432 both at once.
 *
 * ## What was wrong
 *
 * [Fleet.installAllLocked] already worked this way for the constellation pass:
 * phase 1 fetches every APK, phase 2 walks the staged list and commits. The
 * Store ▸ Phone batch did NOT. It called one function per row that resolved,
 * downloaded and installed that row before looking at the next one, so a batch
 * of ten was ten interleaved fetch/prompt pairs: every confirmation dialog was
 * followed by a wait on the NEXT app's network fetch, and a network that died
 * half way left the phone half-updated with the rest never downloaded.
 *
 * This is that same two-phase shape, for BOTH kinds of row — a fleet member and
 * an external app — in one engine, so neither caller can grow its own ordering.
 *
 * ## What it guarantees
 *
 * - #2432 An app installs as soon as its own [Engine.stage] ends, while the
 *   others keep downloading; [Engine.install] never runs twice at once, and an
 *   install never holds a download back. The timeline test asserts it.
 * - A download failure costs its own app and nothing else. The failure is
 *   recorded as that app's [Outcome] and the other apps still install — the
 *   whole reason this returns a list rather than a count.
 * - Per-app outcomes, never a bare "N failed". A batch that reports only a
 *   count is a batch whose failures you cannot act on.
 * - Cancel is honoured between apps in both phases, and what had already been
 *   staged is NOT discarded: the bytes stay in [com.diegonmarcos.superapp.updater.cache.ApkCache]
 *   for the retry, which is the entire point of the ticket.
 */
object BatchInstall {

    private const val TAG = "Store/Batch"

    /** One row to act on. Exactly one of [fleetApp]/[external] decides the path,
     *  the same discrimination the single-row button makes. */
    class Target(
        val pkg: String,
        val label: String,
        val fleetApp: Fleet.App?,
        val external: SourceResolver.External?,
    )

    /** Per-app result. [installed] is "handed to an installer without error",
     *  which for the PackageInstaller channel means a confirmation may still be
     *  pending — [message] carries anything worth showing. */
    class Outcome(val target: Target, val downloaded: Boolean, val installed: Boolean, val message: String?)

    enum class Phase { DOWNLOAD, INSTALL }

    /**
     * The two steps, as a seam.
     *
     * Not an abstraction for its own sake: the ORDER of these calls is the
     * guarantee this object exists to make, and a guarantee about ordering can
     * only be tested if something can watch the order. [default] is the real
     * one, and it is the only one any production caller passes.
     */
    interface Engine {
        fun stage(ctx: Context, t: Target): VerifiedApk
        fun install(ctx: Context, t: Target, apk: VerifiedApk): String?
    }

    /** The real engine: [FleetInstall] for a fleet member, [ExternalInstall]
     *  for an external app. Both are already split into stage/install. */
    fun engine(cfg: SourceResolver.Config): Engine = object : Engine {
        override fun stage(ctx: Context, t: Target): VerifiedApk {
            val fleetApp = t.fleetApp
            return if (fleetApp != null) FleetInstall.stage(ctx, fleetApp)
            else ExternalInstall.stage(ctx, cfg, t.external ?: SourceResolver.resolve(cfg, t.pkg))
        }
        override fun install(ctx: Context, t: Target, apk: VerifiedApk): String? {
            val fleetApp = t.fleetApp
            return if (fleetApp != null) FleetInstall.install(ctx, fleetApp, apk)
            else ExternalInstall.install(ctx, t.external ?: SourceResolver.resolve(cfg, t.pkg), apk)
        }
    }

    /**
     * Run [targets] through the two queues. Blocking; call off the main thread.
     *
     * [onPhase] is told which phase, which row and how far along, so the caller
     * can label the progress row with "↓ 3/10" and then "3/10" without
     * re-deriving the batch's shape.
     */
    fun run(
        ctx: Context,
        targets: List<Target>,
        engine: Engine,
        onPhase: (Phase, Target, Int, Int) -> Unit = { _, _, _, _ -> },
    ): List<Outcome> {
        val outcomes = LinkedHashMap<String, Outcome>()
        targets.forEach { outcomes[it.pkg] = Outcome(it, downloaded = false, installed = false, message = null) }

        // #2432 Two queues walking side by side: up to 3 downloads (JobRunner's gate), and each app goes to the install slot (ONE at a
        // time: PackageInstaller sessions collide) the moment its download ends. Every row is its own keyed job.
        UpdateProgress.beginDownload()   // a Cancel stopped its own batch, not this one
        StoreJobs.install()
        StoreQueueControl.watch(ctx)
        StoreQueueControl.ask(ctx, targets.map { it.pkg })
        fun note(t: Target, downloaded: Boolean, installed: Boolean, message: String?) =
            synchronized(outcomes) { outcomes[t.pkg] = Outcome(t, downloaded, installed, message) }
        val started = java.util.concurrent.atomic.AtomicInteger()
        fun install(t: Target, apk: VerifiedApk) = UpdateProgress.withKey(t.pkg) {
            StoreJobs.runner.install(t.pkg) {
                when {
                    UpdateProgress.cancelRequested -> note(t, true, false, "downloaded and kept in the cache — cancelled before it was installed")
                    StoreQueueControl.installHeld(ctx, t.pkg) -> {
                        StoreJobs.board.paused(t.pkg, "install")
                        note(t, true, false, "downloaded and kept in the cache — ${StoreStages.HELD_IN_QUEUE}")
                    }
                    else -> {
                        onPhase(Phase.INSTALL, t, started.incrementAndGet(), targets.size)
                        val msg = engine.install(ctx, t, apk)
                        note(t, true, msg == null, msg)
                    }
                }
            }
        }
        val downloads = java.util.concurrent.Executors.newFixedThreadPool(targets.size.coerceIn(1, 3))
        val installs = java.util.concurrent.Executors.newCachedThreadPool()
        val installing = java.util.concurrent.ConcurrentLinkedQueue<java.util.concurrent.Future<*>>()
        try {
            targets.mapIndexed { i, t ->
                StoreJobs.board.begin(t.pkg, t.label)
                downloads.submit(Runnable {
                    if (UpdateProgress.cancelRequested) { note(t, false, false, "cancelled before it was downloaded"); return@Runnable }
                    if (StoreQueueControl.downloadHeld(ctx, t.pkg)) {
                        StoreJobs.board.paused(t.pkg)
                        note(t, false, false, StoreStages.HELD_IN_QUEUE)
                        return@Runnable
                    }
                    onPhase(Phase.DOWNLOAD, t, i + 1, targets.size)
                    try {
                        val apk = UpdateProgress.withKey(t.pkg) { StoreJobs.runner.download(t.pkg) { engine.stage(ctx, t) } }
                        note(t, true, false, null)
                        StoreJobs.board.phase(t.pkg, JobBoard.Phase.QUEUED, "install")
                        installing.add(installs.submit { install(t, apk) })
                    } catch (c: java.util.concurrent.CancellationException) {
                        note(t, false, false, "cancelled while downloading")
                    } catch (th: Throwable) {
                        // One dead source must not cost the other nine their install.
                        val why = th.message ?: th.javaClass.simpleName
                        Log.w(TAG, "download ${t.label}: $why")
                        StoreJobs.board.fail(t.pkg, why)
                        note(t, false, false, why)
                    }
                })
            }.forEach { it.get() }
            installing.forEach {
                try { it.get() } catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e }
            }
        } finally { downloads.shutdown(); installs.shutdown() }
        // No row stays open past the batch (a cancelled or failed one was already closed by its own event).
        targets.forEach { StoreJobs.board.settle(it.pkg) }
        return targets.mapNotNull { outcomes[it.pkg] }
    }
}
