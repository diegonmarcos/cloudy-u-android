package com.diegonmarcos.superapp.appstore

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import com.diegonmarcos.superapp.appstore.dl.DlState
import com.diegonmarcos.superapp.appstore.dl.DownloadStore
import com.diegonmarcos.superapp.appstore.dl.UserAction
import com.diegonmarcos.superapp.updater.Fleet
import com.diegonmarcos.superapp.updater.cache.ApkCache
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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

    // ── #2432 what is staged on disk, and the queues as every surface reads them ──

    /** The staged APKs and the queues as of the last look ([syncHistory], which every queue change triggers). */
    val staged = kotlinx.coroutines.flow.MutableStateFlow<List<StoreQueue.Staged>>(emptyList())
    val live = kotlinx.coroutines.flow.MutableStateFlow(StoreQueue.Model(emptyList(), emptyList()))

    /** Every APK in the cache that is downloaded, verified and newer than what is installed, so one left by an earlier run is in the
     *  Install queue from the start. Reads the disk. */
    fun stagedNow(ctx: Context): List<StoreQueue.Staged> = runCatching {
        val app = ctx.applicationContext
        val entries = ApkCache.entries(app).filter { !it.partial }
        if (entries.isEmpty()) return@runCatching emptyList<StoreQueue.Staged>()
        val out = LinkedHashMap<String, StoreQueue.Staged>()
        fun add(pkg: String, label: String, appId: String, source: String, e: ApkCache.Entry) {
            val handed = StoreInstallWatch.pending(app, pkg)
            out[pkg] = StoreQueue.Staged(pkg, label, appId, e.record?.versionCode?.let { "v$it" }.orEmpty(), e.bytes, e.file.name, source,
                waiting = handed != null && ApkCache.noteOf(app, pkg)?.stage != ApkCache.STAGE_INSTALL,
                error = ApkCache.noteOf(app, pkg)?.takeIf { it.stage == ApkCache.STAGE_INSTALL }?.message.orEmpty())
        }
        // only apps with a file of theirs are looked at: this runs on every queue change
        val held = fleet.filter { a -> entries.any { e -> e.record?.let { it.pkg == a.pkg || it.pkg == a.altId } ?: e.file.name.startsWith("fleet-${a.id}-") } }
        for (a in held) StoreStages.actionableFor(app, a)?.let { add(a.pkg, a.label, a.id, "fleet release", it) }
        val ours = fleet.flatMap { listOfNotNull(it.pkg, it.altId) }.toSet()
        entries.filter { it.record != null && it.record!!.pkg !in ours }.sortedBy { it.record!!.versionCode }.forEach { e ->
            val r = e.record!!
            val here = runCatching { androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(app.packageManager.getPackageInfo(r.pkg, 0)) }.getOrNull()
            if (here == null || here < r.versionCode) add(r.pkg, r.pkg, "", "external / F-Droid", e)
        }
        out.values.toList()
    }.getOrDefault(emptyList())

    /** The surfaces' Get / Install / Resume / Retry / Restart of a fleet app: through the queues. Blocking; the failure to show, or null. */
    fun get(ctx: Context, app: Fleet.App): String? = StoreStages.auto(ctx, app).let { s -> s.text.takeIf { s.failedAt != null } }

    /** The same for an external app: a batch of one, so it is in both queues while it runs. */
    fun get(ctx: Context, t: BatchInstall.Target, cfg: SourceResolver.Config): String? =
        BatchInstall.run(ctx, listOf(t), BatchInstall.engine(cfg)).single().let { if (it.installed) null else it.message }

    /** The model's inputs as they are now. Reads the disk: not for the main thread on a hot path. */
    fun model(ctx: Context, control: StoreQueue.Control = load(ctx)): StoreQueue.Model =
        StoreQueue.build(StoreEngine.engineOrNull()?.state?.value.orEmpty(), StoreJobs.board.rows(), StoreAuto.queueEntries(ctx), control, stagedNow(ctx))

    private fun buildOf(ctx: Context, pkg: String) = StoreAuto.queueEntries(ctx).firstOrNull { it.key == pkg }?.version.orEmpty()

    // ── #2407 the history ─────────────────────────────────────────────────────

    private const val HISTORY = "queue_history"
    private const val HISTORY_DELAY_MS = 250L
    private val historian = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "store-queue-history").apply { isDaemon = true } }
    private val historyDue = AtomicBoolean()
    @Volatile private var watched: Context? = null
    private val boardMoved: () -> Unit = { watched?.let { noteHistory(it) } }

    /** Every board transition from now on is looked at for the history. */
    fun watch(ctx: Context) {
        watched = ctx.applicationContext
        StoreJobs.addObserver(boardMoved)
    }

    /** Something may have finished: look soon, off the caller's thread; a burst of progress events is one look. */
    fun noteHistory(ctx: Context) {
        val app = ctx.applicationContext
        if (historyDue.compareAndSet(false, true)) historian.schedule(Runnable {
            historyDue.set(false)
            runCatching { syncHistory(app) }.onFailure { Log.w(TAG, "history: ${it.message}") }
        }, HISTORY_DELAY_MS, TimeUnit.MILLISECONDS)
    }

    fun history(ctx: Context): StoreHistory.Book = runCatching {
        StoreHistory.fromJson(ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(HISTORY, null)?.let { JSONObject(it) })
    }.getOrDefault(StoreHistory.Book())

    @SuppressLint("ApplySharedPref")
    private fun saveHistory(ctx: Context, book: StoreHistory.Book) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(HISTORY, StoreHistory.toJson(book).toString()).commit()
        changes.value = changes.value + 1
    }

    /** Records what finished since the last look. Reads the disk: not for the main thread. */
    @Synchronized
    fun syncHistory(ctx: Context, now: Long = System.currentTimeMillis()) {
        val app = ctx.applicationContext
        val control = load(app)
        // before the engine is built its persisted records say the same, and reading them starts nothing
        val jobs = StoreEngine.engineOrNull()?.state?.value ?: DownloadStore(File(app.filesDir, "store-downloads.json")).load()
        val onDisk = stagedNow(app)
        staged.value = onDisk
        val m = StoreQueue.build(jobs, StoreJobs.board.rows(), StoreAuto.queueEntries(app), control, onDisk)
        live.value = m
        val all = m.download + m.install
        // a Clear hides a finished record, never the entry's next run
        val back = all.filter { it.pending }.map { "${it.queue.mark}:${it.key}" }.filter { it in control.cleared }.toSet()
        if (back.isNotEmpty()) update(app) { it.copy(cleared = it.cleared - back) }
        val before = history(app)
        val after = StoreHistory.observe(before, all, now, BuildConfig.QUEUE_HISTORY_MAX,
            jobs.filter { it.state != DlState.CANCELLED }.associate { it.pkg.ifEmpty { it.id } to it.addedAt },
        ) { if (it.queue == StoreQueue.Q.INSTALL) installFields(app, it.key) else emptyList() }
        if (after != before) saveHistory(app, after)
    }

    /** Retry from History: the queue's entry if it still has one, else one made from the record; then the same Restart. */
    fun retry(ctx: Context, r: StoreHistory.Record) {
        val now = model(ctx).of(r.queue).firstOrNull { it.key == r.key }
        if (now?.pending == true) return
        restart(ctx, now ?: StoreQueue.Entry(r.queue, r.key, r.label, StoreQueue.Group.FAILED, "failed",
            StoreActivity.Item(r.key, r.label, r.key, StoreActivity.Phase.FAILED, total = r.total,
                engineId = StoreEngine.get(ctx).state.value.firstOrNull { it.pkg.ifEmpty { it.id } == r.key && it.state == DlState.FAILED }?.id),
            version = r.version, appId = r.appId))
    }

    /** Empties the history, and drops the finished records behind it from both queues (never one that still has work pending). */
    @Synchronized
    fun clearHistory(ctx: Context) {
        syncHistory(ctx)
        val m = model(ctx)
        val busy = (m.download + m.install).filter { it.pending }.map { it.key }.toSet()
        StoreQueue.Q.values().forEach { q -> clear(ctx, q, busy) }
        saveHistory(ctx, history(ctx).cleared())
    }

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
        syncHistory(ctx)
    }

    fun restart(ctx: Context, e: StoreQueue.Entry) {
        ask(ctx, listOf(e.key))
        synchronized(this) { saveHistory(ctx, history(ctx).again(e.queue, e.key)) }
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

    /** Drops finished records from the list; never touches running work. [keep]: apps left alone. */
    fun clear(ctx: Context, q: StoreQueue.Q, keep: Set<String> = emptySet()) {
        val gone = StoreQueue.clearable(model(ctx).of(q)).map { it.key } - keep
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
