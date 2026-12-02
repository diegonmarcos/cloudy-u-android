package com.diegonmarcos.superapp.torrent

import java.io.File

/**
 * THE TORRENT ENGINE API. One instance per process ([TorrentEngines.get] on Android); the UI calls it, nothing else
 * touches the BitTorrent session.
 *
 *   add          [addMagnet], [addTorrentFile], [addTorrentBytes]  -> [AddResult] (never throws)
 *   track        [refresh] -> every torrent's [TorrentStatus] (progress, rates, seeds, peers, state); call it about once a second
 *   control      [pause], [resume], [remove] (optionally with the files), [setSeeding]
 *   save path    [TorrentSettings.saveDir] for new torrents, or `saveDir` per add
 *   seeding      per torrent ([setSeeding]) and by policy ([TorrentSettings.seedAfterComplete], [TorrentSettings.seedRatioLimit])
 *
 * #2039 WHEN THE SESSION RUNS. Never on its own:
 *   - a process start opens nothing. Every torrent that was running when the last process ended is loaded PAUSED ([loadOnce]),
 *     so it moves again only when the user resumes it;
 *   - the session opens only for a torrent the user has added or resumed, and only while the active network is
 *     [NetClass.UNMETERED] ([network], read through [networkProbe] on every call). On any other network the session is CLOSED
 *     (no socket at all) and those torrents are [TorrentStatus.held]; it reopens when the network is unmetered again;
 *   - the session closes as soon as no torrent is meant to run (all paused, or finished and not seeding);
 *   - seeding is off unless the user turns it on ([TorrentSettings.seedAfterComplete] or a torrent's own switch) and then stops at
 *     the ratio limit or the time limit, whichever comes first;
 *   - every byte the session moves is counted into [bytes], split by the kind of network it moved on.
 *
 * It owns the list (persisted through [TorrentStore], re-added to the session when it opens) and the finished-torrent policy;
 * the session itself is a [TorrentBackend]. A session that cannot start (libtorrent missing on the device, no storage) is
 * [EngineState.Unavailable] with a reason, and every call answers with that reason instead of throwing.
 */
class TorrentEngine(
    private val backend: TorrentBackend,
    private val store: TorrentStore,
    val settings: TorrentSettings,
    /** Where a copy of each added .torrent is kept so the torrent can be re-added on the next launch. */
    private val keepDir: File,
    private val clock: () -> Long = { System.currentTimeMillis() },
    /** #2039 where the byte counters are kept between launches. */
    private val ledger: ByteLedger = MemoryLedger(),
) {
    @Volatile var state: EngineState = EngineState.Stopped
        private set

    private val entries = LinkedHashMap<String, TorrentEntry>()
    private val errors = HashMap<String, String>()
    /** The biggest size each torrent has reported: libtorrent can report 0 once a torrent is complete. */
    private val totals = HashMap<String, Long>()
    private var loaded = false

    // ── #2039 the network rule ───────────────────────────────────────────────

    /** The network the engine believes it is on. FAIL CLOSED: until a host says otherwise it is not unmetered and nothing may run. */
    @Volatile var network: NetClass = NetClass.METERED
        private set
    /** Reads the phone's active network; asked on every engine call so a change is seen within one poll. Null = only [setNetwork] moves it. */
    @Volatile var networkProbe: (() -> NetClass)? = null
    /** True only on an unmetered network: the one condition under which the session may be open. */
    val allowed: Boolean get() = network == NetClass.UNMETERED

    /** A torrent that is meant to transfer: not paused, and either unfinished or finished with seeding on. */
    private fun wants(e: TorrentEntry) = !e.paused && (!e.completed || e.seed)

    private fun probe() { networkProbe?.let { p -> setNetwork(runCatching { p() }.getOrDefault(NetClass.METERED)) } }

    /**
     * The network changed. Leaving unmetered closes the session at once (what crossed since the last count is booked under the new
     * network, so it is never shown as Wi-Fi traffic); arriving on unmetered reopens it when a torrent is waiting.
     */
    @Synchronized fun setNetwork(n: NetClass) {
        if (n == network) return
        loadOnce()
        network = n
        if (!allowed) closeSession()
        else if (entries.values.any(::wants) && state !is EngineState.Running) { openSession(); if (state is EngineState.Running) downloadStarted() }
    }

    /** The network the engine is waiting on, when a torrent is meant to run and the rule keeps the session closed; null otherwise. */
    @Synchronized fun waitingOn(): NetClass? { loadOnce(); probe(); return if (!allowed && entries.values.any(::wants)) network else null }

    // ── #2039 the byte counters ──────────────────────────────────────────────

    private var totalsBytes = ByteTotals()
    private var lastDown = 0L
    private var lastUp = 0L
    private var ledgerDirty = false
    private var ledgerSavedAt = 0L

    /** What the session has moved since counting began, by kind of network. */
    @Synchronized fun bytes(): ByteTotals { loadOnce(); return totalsBytes }

    @Synchronized fun resetBytes() { loadOnce(); totalsBytes = ByteTotals(since = clock()); ledgerDirty = true; saveLedger(true) }

    /** Adds what the session moved since the last call to the counters of the network it moved on. */
    private fun account(raw: Map<String, RawStatus>?) {
        if (state !is EngineState.Running) return
        val now = runCatching { backend.counters() }.getOrNull()
            ?: (raw ?: runCatching { backend.snapshot() }.getOrDefault(emptyMap())).values.let { v -> v.sumOf { it.downloaded } to v.sumOf { it.uploaded } }
        // a counter that went down (a torrent left the session) restarts the baseline; it is never booked as negative traffic
        val d = (now.first - lastDown).coerceAtLeast(0L); val u = (now.second - lastUp).coerceAtLeast(0L)
        lastDown = now.first; lastUp = now.second
        if (d == 0L && u == 0L) return
        val t = totalsBytes
        totalsBytes = (if (allowed) t.copy(down = t.down + d, up = t.up + u) else t.copy(otherDown = t.otherDown + d, otherUp = t.otherUp + u))
            .let { if (it.since == 0L) it.copy(since = clock()) else it }
        ledgerDirty = true
        saveLedger(false)
    }

    private fun saveLedger(force: Boolean) {
        if (!ledgerDirty) return
        val t = clock()
        if (!force && t - ledgerSavedAt < LEDGER_SAVE_MS) return
        ledgerSavedAt = t; ledgerDirty = false
        runCatching { ledger.save(totalsBytes) }
    }

    /** Seeding time per torrent (ms) and when it was last seen seeding, for the time limit. */
    private val seedMs = HashMap<String, Long>()
    private val seedTick = HashMap<String, Long>()

    /** Called after a torrent is added or resumed, or when the session reopens on an unmetered network (a transfer may have begun or
     *  is waiting): the host starts its foreground service, and so its notification, here. Never throws into the engine. */
    @Volatile var onDownloadStarted: (() -> Unit)? = null
    private fun downloadStarted() { runCatching { onDownloadStarted?.invoke() } }

    /** What the downloads are doing right now, for the background service ([TorrentActivity.keepAlive] is its run condition). */
    @Synchronized fun activity(): TorrentActivity = TorrentActivity.of(refresh())

    /**
     * #2039 THE PROCESS-START RULE: the list is read once per process, and every torrent that was still running when the last process
     * ended comes back PAUSED (and is saved so). Nothing a previous run left behind can open the session: only the user can.
     */
    private fun loadOnce() {
        if (loaded) return
        loaded = true
        var stopped = false
        store.load().forEach { e0 ->
            val e = if (wants(e0)) { stopped = true; e0.copy(paused = true) } else e0
            entries[e.id] = e
            if (e.totalBytes > 0) totals[e.id] = e.totalBytes
            seedMs[e.id] = e.seedMs
        }
        if (stopped) persist()
        totalsBytes = runCatching { ledger.load() }.getOrDefault(ByteTotals())
    }

    private fun persist() { runCatching { store.save(entries.values.toList()) } }

    /**
     * Loads the list and opens the session IF a torrent is meant to run and the network is unmetered; otherwise it opens nothing
     * (#2039: after a process start no torrent is meant to run, so a page or a service calling this cannot start a transfer).
     * Safe to call again.
     */
    @Synchronized fun start(): EngineState {
        loadOnce(); probe()
        if (state is EngineState.Running) return state
        if (!allowed || entries.values.none(::wants)) return state
        return openSession()
    }

    /** Opens the session and re-adds every remembered torrent (the ones not meant to run are added paused). Callers hold the rule. */
    private fun openSession(): EngineState {
        if (state is EngineState.Running) return state
        if (!allowed) return state
        try {
            backend.start()
        } catch (t: Throwable) {
            state = EngineState.Unavailable("BitTorrent engine unavailable: " + (t.message ?: t.javaClass.simpleName))
            return state
        }
        state = EngineState.Running
        lastDown = 0L; lastUp = 0L
        entries.values.toList().forEach { readd(it) }
        return state
    }

    /** Closes the session (every socket) after one last count. The list is untouched. */
    private fun closeSession() {
        if (state is EngineState.Running) {
            account(null)
            runCatching { backend.stop() }
            state = EngineState.Stopped
        }
        lastDown = 0L; lastUp = 0L
        seedTick.clear()
        saveLedger(true)
    }

    @Synchronized fun stop() {
        stopPolling()
        closeSession()
        state = EngineState.Stopped
    }

    /**
     * #2039 everything stops and stays stopped: each torrent that was running is paused (kept in the list, the user resumes it) and
     * the session is closed. The host calls it when its notification goes away (Stop, the foreground time budget, a service that
     * could not start), so nothing transfers without a notification.
     */
    @Synchronized fun halt() {
        loadOnce()
        entries.keys.toList().forEach { if (wants(entries.getValue(it))) pause(it) }
        closeSession()
    }

    private var ticker: Thread? = null

    /** Runs [refresh] every [intervalMs] on a daemon thread, so the finished-torrent policy (seed off / ratio limit) is applied
     *  while no screen is polling. Safe to call twice. */
    @Synchronized fun startPolling(intervalMs: Long = 5_000L) {
        if (ticker?.isAlive == true) return
        ticker = Thread({
            while (!Thread.currentThread().isInterrupted) {
                try { Thread.sleep(intervalMs) } catch (_: InterruptedException) { break }
                if (state is EngineState.Running) runCatching { refresh() }
            }
        }, "torrent-policy").apply { isDaemon = true; start() }
    }

    @Synchronized fun stopPolling() { ticker?.interrupt(); ticker = null }

    private fun readd(e: TorrentEntry) {
        errors.remove(e.id)
        val dir = File(e.savePath)
        val prep = TorrentPaths.prepare(dir)
        if (!prep.ok) { errors[e.id] = prep.why.orEmpty(); return }
        val paused = !wants(e)
        try {
            when {
                e.magnet != null -> backend.addMagnet(e.id, e.magnet, dir, paused)
                e.torrentFile != null && File(e.torrentFile).isFile -> backend.addTorrent(e.id, File(e.torrentFile), dir, paused)
                else -> { errors[e.id] = "The .torrent file is gone; remove the entry and add it again."; return }
            }
            // A session may add a torrent paused (libtorrent does): one that is meant to run is started explicitly.
            if (!paused) backend.resume(e.id)
        } catch (t: Throwable) { errors[e.id] = t.message ?: t.javaClass.simpleName }
    }

    // ── add ──────────────────────────────────────────────────────────────────

    @Synchronized fun addMagnet(uri: String, saveDir: File? = null, startPaused: Boolean = false): AddResult {
        val id = Magnet.infoHash(uri) ?: return AddResult.Invalid("Not a BitTorrent magnet link (needs xt=urn:btih:<info-hash>).")
        return add(id, Magnet.displayName(uri) ?: id, uri.trim(), null, saveDir, startPaused)
    }

    @Synchronized fun addTorrentFile(file: File, saveDir: File? = null, startPaused: Boolean = false): AddResult {
        val bytes = runCatching { file.readBytes() }.getOrElse { return AddResult.Invalid("Cannot read ${file.name}: ${it.message}") }
        return addTorrentBytes(file.name, bytes, saveDir, startPaused)
    }

    @Synchronized fun addTorrentBytes(label: String, bytes: ByteArray, saveDir: File? = null, startPaused: Boolean = false): AddResult {
        val meta = Magnet.parseTorrent(bytes) ?: return AddResult.Invalid("$label is not a valid .torrent file.")
        loadOnce()
        if (entries.containsKey(meta.infoHash)) return AddResult.Duplicate(meta.infoHash)
        val kept = File(keepDir, meta.infoHash + ".torrent")
        runCatching { keepDir.mkdirs(); kept.writeBytes(bytes) }.onFailure { return AddResult.Failed("Cannot keep the .torrent: ${it.message}") }
        val r = add(meta.infoHash, meta.name.ifEmpty { label.removeSuffix(".torrent") }, null, kept.path, saveDir, startPaused)
        if (r !is AddResult.Added) kept.delete()
        return r
    }

    /**
     * An add is a user action. #2039 on an unmetered network it opens the session (when the torrent is meant to run) and hands the
     * torrent over; on any other network the torrent is only kept in the list, [AddResult.Added.waiting], and no session is opened.
     */
    private fun add(id: String, name: String, magnet: String?, file: String?, saveDir: File?, paused: Boolean): AddResult {
        loadOnce(); probe()
        if (entries.containsKey(id)) return AddResult.Duplicate(id)
        val dir = saveDir ?: settings.saveDir
        val prep = TorrentPaths.prepare(dir)
        if (!prep.ok) return AddResult.Failed(prep.why.orEmpty())
        val live = allowed && !paused
        if (live && state !is EngineState.Running) openSession()
        if (live) (state as? EngineState.Unavailable)?.let { return AddResult.Unavailable(it.reason) }
        if (allowed && state is EngineState.Running) {
            try {
                if (magnet != null) backend.addMagnet(id, magnet, dir, paused) else backend.addTorrent(id, File(file!!), dir, paused)
                // A session may add a torrent paused (libtorrent does): one that is meant to run is started explicitly, no manual Resume.
                if (!paused) backend.resume(id)
            } catch (t: Throwable) {
                return AddResult.Failed(t.message ?: t.javaClass.simpleName)
            }
        }
        entries[id] = TorrentEntry(id, name, magnet, file, dir.path, clock(), paused, settings.seedAfterComplete, false)
        persist()
        if (!paused) downloadStarted()
        return AddResult.Added(id, waiting = !paused && !allowed)
    }

    // ── track ────────────────────────────────────────────────────────────────

    /** The finished-torrent policy runs here, then every torrent's status. */
    @Synchronized fun refresh(): List<TorrentStatus> {
        loadOnce(); probe()
        val raw = if (state is EngineState.Running) runCatching { backend.snapshot() }.getOrDefault(emptyMap()) else emptyMap()
        account(raw)
        val tick = clock()
        var changed = false
        for (id in entries.keys.toList()) {
            val r = raw[id] ?: continue
            if (r.totalBytes > 0) totals[id] = maxOf(totals[id] ?: 0L, r.totalBytes)
            var cur = entries.getValue(id)
            // The size is remembered across launches (a finished magnet torrent is re-added paused, with no metadata, and would show 0 B).
            totals[id]?.let { if (it != cur.totalBytes) { cur = cur.copy(totalBytes = it); changed = true } }
            if (r.name.isNotEmpty() && r.name != cur.name) { cur = cur.copy(name = r.name); changed = true }
            if (!cur.completed && done(r)) { cur = cur.copy(completed = true); changed = true }
            // #2039 seeding time: counted only while this torrent is really seeding, a gap (a closed session) is not counted
            if (cur.completed && cur.seed && !cur.paused && !r.paused) {
                val last = seedTick[id]
                if (last != null && tick > last) {
                    val ms = (seedMs[id] ?: 0L) + minOf(tick - last, MAX_SEED_TICK_MS)
                    seedMs[id] = ms
                    if (ms / SEED_SAVE_MS != cur.seedMs / SEED_SAVE_MS) { cur = cur.copy(seedMs = ms); changed = true }
                }
                seedTick[id] = tick
            } else seedTick.remove(id)
            if (cur.completed && cur.seed && (ratioReached(r) || timeReached(id))) { cur = cur.copy(seed = false, seedMs = seedMs[id] ?: cur.seedMs); changed = true }
            if (cur.completed && !cur.seed && !r.paused && !cur.paused) runCatching { backend.pause(id) }
            entries[id] = cur
        }
        if (changed) persist()
        // #2039 nothing is meant to run any more (all paused, or finished and not seeding): the session is closed, not left idling
        if (state is EngineState.Running && entries.values.none(::wants)) closeSession()
        val live = state is EngineState.Running
        return entries.values.map { status(it, if (live) raw[it.id] else null) }
    }

    fun list(): List<TorrentStatus> = refresh()

    @Synchronized fun status(id: String): TorrentStatus? = refresh().firstOrNull { it.id == id }

    private fun done(r: RawStatus) = r.phase == Phase.FINISHED || r.phase == Phase.SEEDING || (r.totalBytes > 0 && r.progress >= 1f && r.doneBytes >= r.totalBytes)

    private fun ratioReached(r: RawStatus): Boolean {
        val limit = settings.seedRatioLimit
        if (limit <= 0f) return false
        val base = maxOf(r.downloaded, r.totalBytes)
        return base > 0 && r.uploaded.toFloat() / base >= limit
    }

    private fun timeReached(id: String): Boolean {
        val limit = settings.seedTimeLimitMin
        return limit > 0 && (seedMs[id] ?: 0L) >= limit * 60_000L
    }

    private fun status(e: TorrentEntry, r: RawStatus?): TorrentStatus {
        val un = (state as? EngineState.Unavailable)?.reason
        val err = errors[e.id] ?: r?.error
        // #2039 meant to run, and the network rule keeps the session closed
        val held = wants(e) && !allowed
        val st = if (r == null) when {
            err != null -> TorrentState.ERROR
            e.completed -> if (e.paused) TorrentState.PAUSED else TorrentState.COMPLETED
            un != null -> TorrentState.ERROR
            e.paused -> TorrentState.PAUSED
            held -> TorrentState.QUEUED
            e.magnet != null -> TorrentState.METADATA
            else -> TorrentState.QUEUED
        } else when {
            err != null -> TorrentState.ERROR
            e.paused -> TorrentState.PAUSED
            e.completed -> if (r.paused || !e.seed) TorrentState.COMPLETED else TorrentState.SEEDING
            r.paused -> TorrentState.PAUSED
            else -> when (r.phase) {
                Phase.METADATA -> TorrentState.METADATA
                Phase.CHECKING -> TorrentState.CHECKING
                Phase.DOWNLOADING -> TorrentState.DOWNLOADING
                Phase.FINISHED, Phase.SEEDING -> TorrentState.COMPLETED
                Phase.UNKNOWN -> TorrentState.QUEUED
            }
        }
        val live = st != TorrentState.PAUSED && st != TorrentState.COMPLETED && st != TorrentState.ERROR
        return TorrentStatus(
            id = e.id, name = r?.name?.takeIf { it.isNotEmpty() } ?: e.name, state = st,
            progress = if (e.completed) 1f else r?.progress ?: 0f,
            totalBytes = totals[e.id] ?: r?.totalBytes ?: 0L, doneBytes = if (e.completed) (totals[e.id] ?: r?.totalBytes ?: 0L) else r?.doneBytes ?: 0L,
            downRate = if (live) r?.downRate ?: 0L else 0L, upRate = if (live) r?.upRate ?: 0L else 0L,
            seeds = if (live) r?.seeds ?: 0 else 0, peers = if (live) r?.peers ?: 0 else 0,
            uploaded = r?.uploaded ?: 0L, downloaded = r?.downloaded ?: 0L,
            savePath = e.savePath, magnet = e.magnet, seedEnabled = e.seed, addedAt = e.addedAt,
            error = err ?: if (st == TorrentState.ERROR) un else null,
            webSeeds = r?.webSeeds ?: 0,
            note = r?.note,
            held = held,
            seedMs = seedMs[e.id] ?: e.seedMs,
        )
    }

    // ── control ──────────────────────────────────────────────────────────────

    @Synchronized fun pause(id: String): Boolean {
        loadOnce()
        val e = entries[id] ?: return false
        if (state is EngineState.Running) runCatching { backend.pause(id) }
        entries[id] = e.copy(paused = true); persist()
        return true
    }

    /**
     * Resuming is a user action: it is what opens the session after a process start (#2039), on an unmetered network; on any other
     * network the torrent is marked to run and waits. Resuming a finished torrent starts seeding it, with a fresh time allowance.
     */
    @Synchronized fun resume(id: String): Boolean {
        loadOnce(); probe()
        val e = entries[id] ?: return false
        if (e.completed) { seedMs[id] = 0L; seedTick.remove(id) }
        entries[id] = e.copy(paused = false, seed = e.seed || e.completed, seedMs = if (e.completed) 0L else e.seedMs); persist()
        if (allowed) { if (state is EngineState.Running) runCatching { backend.resume(id) } else openSession() }
        downloadStarted()
        return true
    }

    /** Removes the torrent from the list and the session; [deleteFiles] also deletes what it downloaded. */
    @Synchronized fun remove(id: String, deleteFiles: Boolean = false): Boolean {
        loadOnce()
        val e = entries.remove(id) ?: return false
        if (state is EngineState.Running) runCatching { backend.remove(id, deleteFiles) }
        e.torrentFile?.let { File(it).delete() }
        errors.remove(id); totals.remove(id)
        persist()
        return true
    }

    /** Seed control: whether this torrent keeps uploading after it finishes. Takes effect at once on a finished torrent. */
    @Synchronized fun setSeeding(id: String, enabled: Boolean): Boolean {
        loadOnce(); probe()
        val e = entries[id] ?: return false
        // switching it on is the user's opt-in for this torrent: the time limit counts from here
        if (enabled) { seedMs[id] = 0L; seedTick.remove(id) }
        entries[id] = e.copy(seed = enabled, seedMs = if (enabled) 0L else e.seedMs); persist()
        if (e.completed && !e.paused) {
            if (!enabled) { if (state is EngineState.Running) runCatching { backend.pause(id) } }
            else {
                if (allowed) { if (state is EngineState.Running) runCatching { backend.resume(id) } else openSession() }
                downloadStarted()
            }
        }
        return true
    }

    /** Ids of the torrents that are downloading right now. */
    @Synchronized fun activeIds(): List<String> = refresh().filter { it.active }.map { it.id }

    @Synchronized fun pauseAll() { entries.keys.toList().forEach { pause(it) } }
    @Synchronized fun resumeAll() { entries.keys.toList().forEach { resume(it) } }

    private companion object {
        /** The byte counters are written at most this often while they move (and always when the session closes). */
        const val LEDGER_SAVE_MS = 10_000L
        /** The longest stretch one poll may add to a torrent's seeding time (a stalled poller must not jump the clock). */
        const val MAX_SEED_TICK_MS = 60_000L
        /** Seeding time is written to the list when it crosses a multiple of this. */
        const val SEED_SAVE_MS = 30_000L
    }
}
