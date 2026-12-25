package com.diegonmarcos.superapp.appstore

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import com.diegonmarcos.superapp.appstore.dl.DlState
import com.diegonmarcos.superapp.appstore.dl.UserAction
import com.diegonmarcos.superapp.updater.Fleet
import com.diegonmarcos.superapp.updater.cache.ApkCache
import kotlin.concurrent.thread
import org.json.JSONObject

/**
 * #2337 THE ACTIONS of the two queues ([StoreQueue]): every control changes the persisted [StoreQueue.Control] (the engine, the auto
 * chain, the batches and the install gate all read it before they start anything) AND acts on the engine: pause and cancel on the
 * [com.diegonmarcos.superapp.appstore.dl.DownloadEngine], abandon on PackageInstaller sessions, a re-run of the verb on resume and
 * restart. Stopping verbs need a [UserAction], minted only where the user's buttons are (StoreActivityPanel.kt: the queue page's taps
 * and [storeQueueCardTap], the background card's buttons).
 */
object StoreQueueControl {
    private const val TAG = "StoreQueue"
    /** StoreAuto's declared store (device state), its own key. */
    private const val PREFS = "store_auto"
    private const val KEY = "queue_control"

    /** Bumped on every change: what the pages observe to repaint. */
    val changes = kotlinx.coroutines.flow.MutableStateFlow(0L)

    fun load(ctx: Context): StoreQueue.Control = runCatching {
        StoreQueue.Control.fromJson(ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)?.let { JSONObject(it) })
    }.getOrDefault(StoreQueue.Control())

    /** commit(), not apply(): a pause must survive the process dying right after it. */
    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun update(ctx: Context, f: (StoreQueue.Control) -> StoreQueue.Control): StoreQueue.Control {
        val before = load(ctx)
        val after = f(before)
        if (after == before) return after
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, after.toJson().toString()).commit()
        changes.value = changes.value + 1
        return after
    }

    fun downloadHeld(ctx: Context, pkg: String) = load(ctx).downloadHeld(pkg)
    fun installHeld(ctx: Context, pkg: String) = load(ctx).installHeld(pkg)
    /** An explicit ask (a row tap, a batch button): what the user stopped or paused of these apps is asked again. */
    fun ask(ctx: Context, pkgs: Collection<String>) { update(ctx) { it.ask(pkgs) } }
    fun noteInstall(ctx: Context, pkg: String) { update(ctx) { it.intend(pkg) } }
    fun landed(ctx: Context, pkg: String) { update(ctx) { it.landed(pkg) } }

    private val fleet by lazy { runCatching { Fleet.parseStore(BuildConfig.CONSTELLATION_FLEET_B64) }.getOrDefault(emptyList()) }
    private fun appOf(e: StoreQueue.Entry) = fleet.firstOrNull { it.pkg == e.key }

    /** The model's inputs as they are now. Reads the disk: not for the main thread on a hot path. */
    fun model(ctx: Context, control: StoreQueue.Control = load(ctx)): StoreQueue.Model =
        StoreQueue.build(StoreEngine.engineOrNull()?.state?.value.orEmpty(), StoreJobs.board.rows(), StoreAuto.queueEntries(ctx), control)

    private fun buildOf(ctx: Context, pkg: String) = StoreAuto.queueEntries(ctx).firstOrNull { it.key == pkg }?.version.orEmpty()

    // ── one entry ─────────────────────────────────────────────────────────────

    fun pause(ctx: Context, e: StoreQueue.Entry, by: UserAction) {
        update(ctx) { it.pause(e.queue, e.key) }
        val id = e.item.engineId
        if (e.queue == StoreQueue.Q.DOWNLOAD && id != null) StoreEngine.get(ctx).pause(id, by)
        markPaused(e.key, e.queue)
    }

    fun resume(ctx: Context, e: StoreQueue.Entry) {
        update(ctx) { it.resume(e.queue, e.key) }
        rerun(ctx, listOf(e))
    }

    /** Cancel and drop: the partial download is deleted, the install session abandoned. */
    fun stop(ctx: Context, e: StoreQueue.Entry, by: UserAction) {
        val build = buildOf(ctx, e.key)
        update(ctx) { it.remove(StoreQueue.Removed(e.queue, e.key, e.label, build)) }
        if (e.queue == StoreQueue.Q.DOWNLOAD) e.item.engineId?.let { StoreEngine.get(ctx).cancel(it, by) }
        else abandon(ctx, e.key)
        StoreJobs.board.remove(e.key)
        StoreJobs.refresh()
    }

    fun restart(ctx: Context, e: StoreQueue.Entry) {
        ask(ctx, listOf(e.key))
        StoreAuto.restart(ctx, e.appId)
        ApkCache.clearNote(ctx.applicationContext, e.key)
        val id = e.item.engineId
        if (e.queue == StoreQueue.Q.DOWNLOAD && id != null) StoreEngine.get(ctx).restart(id)
        StoreJobs.board.remove(e.key)
        rerun(ctx, listOf(e))
    }

    fun moveToTop(ctx: Context, e: StoreQueue.Entry) {
        update(ctx) { it.moveToTop(e.key) }
        e.item.engineId?.let { id -> StoreEngine.get(ctx).moveToTop(id) }
    }

    // ── a whole queue ─────────────────────────────────────────────────────────

    fun pauseAll(ctx: Context, q: StoreQueue.Q, by: UserAction) {
        update(ctx) { it.pauseQueue(q) }
        if (q == StoreQueue.Q.DOWNLOAD) StoreEngine.get(ctx).pauseAll(by)
        model(ctx).of(q).filter { it.group == StoreQueue.Group.PAUSED }.forEach { markPaused(it.key, q) }
        StoreJobs.refresh()
    }

    fun resumeAll(ctx: Context, q: StoreQueue.Q) {
        val paused = model(ctx).of(q).filter { it.group == StoreQueue.Group.PAUSED }
        update(ctx) { it.resumeQueue(q) }
        rerun(ctx, paused)
    }

    fun stopAll(ctx: Context, q: StoreQueue.Q, by: UserAction) { StoreQueue.stoppable(model(ctx).of(q)).forEach { stop(ctx, it, by) } }

    fun restartAll(ctx: Context, q: StoreQueue.Q) {
        StoreQueue.restartable(model(ctx).of(q)).forEach { restart(ctx, it) }
    }

    /** Drops finished records from the list; never touches running work. */
    fun clear(ctx: Context, q: StoreQueue.Q) {
        val gone = StoreQueue.clearable(model(ctx).of(q)).map { it.key }
        if (q == StoreQueue.Q.DOWNLOAD) StoreEngine.get(ctx).forget(gone)
        update(ctx) { it.clear(q, gone) }
        StoreJobs.refresh()
    }

    // ── what the engine needs doing ──────────────────────────────────────────

    private fun markPaused(pkg: String, q: StoreQueue.Q) {
        val r = StoreJobs.board.row(pkg) ?: return
        if (r.phase == JobBoard.Phase.INSTALLING) return   // the running install session finishes
        if (q == StoreQueue.Q.INSTALL && r.phase != JobBoard.Phase.QUEUED) return
        StoreJobs.board.paused(pkg, if (q == StoreQueue.Q.INSTALL) "install" else "")
        StoreJobs.refresh()
    }

    /** Resume and restart run the entry's verb again, so what was asked (download, or download then install) completes. */
    private fun rerun(ctx: Context, entries: List<StoreQueue.Entry>) {
        val app = ctx.applicationContext
        val intents = load(app).intents
        val engine = StoreEngine.get(app)
        for (e in entries) {
            val install = e.queue == StoreQueue.Q.INSTALL || e.key in intents || StoreAuto.queueEntries(app).any { it.key == e.key }
            val fleetApp = appOf(e)
            e.item.engineId?.let { if (!load(app).downloadHeld(e.key)) engine.resume(it) }
            if (fleetApp == null) continue   // an external app has no fleet verb: its engine record (if any) is all there is
            StoreJobs.board.remove(e.key)
            thread(name = "store-queue-${fleetApp.id}") {
                runCatching {
                    val s = if (install) StoreStages.install(app, fleetApp) else StoreStages.download(app, fleetApp)
                    if (install && s.id == "installed") StoreAuto.landedByQueue(app, fleetApp.id)
                }.onFailure { Log.w(TAG, "resume ${fleetApp.id}: ${it.message}") }
                StoreJobs.refresh()
            }
        }
    }

    /** Abandons this app's PackageInstaller sessions (an install already being written by `pm` finishes; nothing can stop it). */
    private fun abandon(ctx: Context, pkg: String) {
        runCatching {
            val pi = ctx.packageManager.packageInstaller
            pi.mySessions.filter { it.appPackageName == pkg }.forEach { pi.abandonSession(it.sessionId) }
        }.onFailure { Log.w(TAG, "abandon $pkg: ${it.message}") }
        StoreInstallWatch.forget(ctx, pkg)
    }

    /** The install queue's extra fields: the live session and what the installer last said. */
    fun installFields(ctx: Context, pkg: String): List<Pair<String, String>> {
        val session = runCatching { ctx.packageManager.packageInstaller.mySessions.filter { it.appPackageName == pkg }.joinToString { "${it.sessionId}" } }.getOrDefault("")
        val result = ApkCache.installerStatusOf(ctx, pkg) ?: ApkCache.noteOf(ctx, pkg)?.message
        return listOf("Session id" to session.ifEmpty { "no open session" }, "Installer result" to (result ?: "none yet"))
    }

    // ── the background card's two buttons ────────────────────────────────────

    const val PAUSE_DOWNLOADS = "pause-downloads"
    const val RESUME_DOWNLOADS = "resume-downloads"
    const val PAUSE_INSTALLS = "pause-installs"
    const val RESUME_INSTALLS = "resume-installs"

    /** (id, label) of the card's per-queue Pause/Resume: one per queue that has something pending or is paused. */
    fun cardButtons(ctx: Context): List<Pair<String, String>> {
        val c = load(ctx)
        val m = model(ctx, c)
        return listOfNotNull(
            (if (c.downloadPaused) RESUME_DOWNLOADS to "Resume downloads" else PAUSE_DOWNLOADS to "Pause downloads")
                .takeIf { c.downloadPaused || m.download.any { it.pending } },
            (if (c.installPaused) RESUME_INSTALLS to "Resume installs" else PAUSE_INSTALLS to "Pause installs")
                .takeIf { c.installPaused || m.install.any { it.pending } },
        )
    }
}
