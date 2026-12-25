package com.diegonmarcos.superapp.appstore

import com.diegonmarcos.superapp.updater.FleetIdentity

/**
 * #1944 The full update progress the Store's "running in the background" card shows, from the [JobBoard] rows (the same keyed
 * state the Store page and the Activity panel read, so the card cannot disagree with them). Pure: a JVM test executes it.
 *
 *   first line   totals: apps, overall percent, running / queued / done / failed, bytes done of the known total
 *   one line per app   name · phase · percent · bytes · queue position · last error
 *   [moreLine]   "+N more" once the rows pass [MAX_ROWS] (the notification is bounded; the Store page lists all)
 */
object StoreProgressCard {
    const val MAX_ROWS = 20   // #2175 one line per app of a 15-20 app run; the shade shows its first 13 rows, the hub card every one

    // #1965 the declared "Background Apps" card fields (fleet-notify BackgroundCards.Store; StoreBackgroundCardTest binds them).
    const val F_PROGRESS = "Progress"
    const val F_APP = "App"
    const val F_SPEED = "Speed"
    const val F_STATE = "State"
    /** #2126 P3 the batch's downloaded bytes of the known total; the "(done/total B)" tail is what the SuperApp's bar graphic reads. */
    const val F_DOWNLOAD = "Download"
    /** #2175 P2 the text block, in order: State, Download Queue, Install, Speed, then the App rows. */
    const val F_DOWNLOAD_QUEUE = "Download Queue"
    const val F_INSTALL = "Install"
    /** #2175 P1 (iii) the status indicator word: [UP_TO_DATE], [UPDATING] or [WAITING]. */
    const val F_STATUS = "Status"
    const val UP_TO_DATE = "Up to date"
    const val UPDATING = "Updating"
    const val WAITING = "Updates waiting"
    const val PAUSED_BY_YOU = " · paused by you"

    /**
     * #2175 The figures of one update run, from the board rows (all the apps of the run, planned up front) and, when no run is on
     * the board, from the persisted queue ([pendingN] apps, [pendingBytes]). Pure.
     *  - outdated = every app of the run not yet installed or failed (queued, downloading, verifying, installing); downloading and
     *    installing are the parts of it in that stage;
     *  - [downloadedBytes] / [totalBytes] = the overall download bar: every app counts at its full size, an app past its download
     *    (verifying, installing, installed) as fully downloaded;
     *  - [installedN] / [apps] = the overall install bar.
     */
    data class Run(
        val apps: Int, val totalBytes: Long, val downloadedBytes: Long,
        val outdatedN: Int, val outdatedBytes: Long,
        val downloadingN: Int, val downloadingBytes: Long, val queuedN: Int, val queuedBytes: Long,
        val installingN: Int, val installQueuedN: Int, val installedN: Int, val failedN: Int,
        val installs: Boolean, val networkBytes: Long, val updating: Boolean, val pendingN: Int,
    )

    private fun size(r: JobBoard.Row) = maxOf(r.total, r.bytes)

    fun figures(rows: List<JobBoard.Row>, pendingN: Int = 0, pendingBytes: Long = 0, running: Boolean = false): Run {
        val open = rows.filter { !it.finished }
        val dl = rows.filter { it.phase == JobBoard.Phase.DOWNLOADING }
        val q = rows.filter { it.phase == JobBoard.Phase.QUEUED && it.waitingFor != "install" }
        // #2432 downloads run beside an install: a download being verified is not an app being installed
        val inst = rows.filter { it.phase == JobBoard.Phase.INSTALLING || it.phase == JobBoard.Phase.VERIFYING && (it.fetched || it.installed) }
        val installed = rows.count { it.phase == JobBoard.Phase.DONE && it.installed }
        val downloaded = rows.sumOf { r ->
            when (r.phase) {
                JobBoard.Phase.DOWNLOADING, JobBoard.Phase.FAILED -> r.bytes
                JobBoard.Phase.QUEUED, JobBoard.Phase.PAUSED -> if (r.waitingFor == "install") size(r) else r.bytes
                else -> size(r)
            }
        }
        val idle = open.isEmpty()
        return Run(
            apps = rows.size, totalBytes = rows.sumOf { size(it) }, downloadedBytes = downloaded,
            outdatedN = if (idle) pendingN else open.size, outdatedBytes = if (idle) pendingBytes else open.sumOf { size(it) },
            downloadingN = dl.size, downloadingBytes = dl.sumOf { size(it) }, queuedN = q.size, queuedBytes = q.sumOf { size(it) },
            installingN = inst.size,
            installQueuedN = open.size - inst.size,
            installedN = installed, failedN = rows.count { it.phase == JobBoard.Phase.FAILED },
            installs = rows.any { it.staged || it.installed },
            networkBytes = rows.sumOf { it.bytes },
            // #2432 paused or merely waiting entries are not an update under way
            updating = running || open.any { it.phase != JobBoard.Phase.PAUSED && (it.phase != JobBoard.Phase.QUEUED || it.staged) },
            pendingN = pendingN,
        )
    }

    fun status(r: Run): String = when { r.updating -> UPDATING; r.pendingN > 0 -> WAITING; else -> UP_TO_DATE }

    private fun mbs(b: Long) = FleetIdentity.human(b)

    /** P2 line 1. */
    fun stateLine(r: Run) = "${r.outdatedN} (${mbs(r.outdatedBytes)}) outdated | ${r.downloadingN} (${mbs(r.downloadingBytes)}) downloading | ${r.installingN} installing"
    /** P2 line 2. */
    fun downloadQueueLine(r: Run) = "${r.downloadingN} (${mbs(r.downloadingBytes)}) downloading, ${r.queuedN} (${mbs(r.queuedBytes)}) in queue"
    /** P2 line 3; the tail "(a/b installed)" is what the SuperApp's install bar reads. */
    fun installLine(r: Run) = if (!r.installs) "no install in this run"
        else "${r.installingN} installing, ${r.installQueuedN} queued (${r.installedN}/${r.apps} installed)"
    /** P2 line 4: [nowBps] the live sum (null = idle), the average over the run since [startedAt]. */
    fun speedLine(nowBps: Long?, r: Run, startedAt: Long, now: Long): String {
        val dt = now - startedAt
        val avg = if (startedAt > 0 && dt >= 1000 && r.networkBytes > 0) speedText(r.networkBytes * 1000 / dt) else "0 B/s"
        return (if (nowBps == null) "idle now" else "${speedText(nowBps)} now") + ", $avg avg (since this update run started)"
    }

    /** #1965 bytes per second from two samples of one row; null without a usable earlier sample. */
    fun speed(prevBytes: Long, prevAt: Long, bytes: Long, now: Long): Long? {
        val dt = now - prevAt
        if (prevAt <= 0 || dt <= 0 || bytes < prevBytes) return null
        return (bytes - prevBytes) * 1000 / dt
    }

    fun speedText(bps: Long): String = "${FleetIdentity.human(bps)}/s"

    private val samples = HashMap<String, Pair<Long, Long>>()
    private var lastSpeeds: Map<String, Long> = emptyMap()
    private var lastSampleAt = 0L
    /** Two reads closer than this (the card's lines and its fields, built for one refresh) share one sample. */
    const val MIN_SAMPLE_GAP_MS = 500L

    /** #1965 The live speed of every downloading row, from the previous card refresh's byte counts (no new timer, no new probe). */
    @Synchronized
    fun speeds(rows: List<JobBoard.Row>, now: Long = System.currentTimeMillis()): Map<String, Long> {
        if (lastSampleAt > 0 && now - lastSampleAt in 0 until MIN_SAMPLE_GAP_MS) return lastSpeeds
        lastSampleAt = now
        val out = HashMap<String, Long>()
        rows.forEach { r ->
            if (r.phase != JobBoard.Phase.DOWNLOADING) { samples.remove(r.key); return@forEach }
            samples[r.key]?.let { (b, at) -> speed(b, at, r.bytes, now)?.let { out[r.key] = it } }
            samples[r.key] = r.bytes to now
        }
        samples.keys.retainAll(rows.map { it.key }.toSet())
        lastSpeeds = out
        return out
    }

    /**
     * #1965 The card's fields: Progress (the totals), Speed (the sum of the live rows, or "idle"), one App per row (the same row
     * text as [lines], with its speed), the "+N more" line, then [state] (the Store's former badge lines) as State fields.
     */
    fun fields(rows: List<JobBoard.Row>, overall: JobBoard.Overall, speeds: Map<String, Long>, state: List<String>,
               pendingN: Int = 0, pendingBytes: Long = 0, startedAt: Long = 0L, now: Long = System.currentTimeMillis(),
               running: Boolean = false, control: StoreQueue.Control = StoreQueue.Control()): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        // #2175 P2 the text block first (the collapsed card's row is its first line): State, Download Queue, Install, Speed, then the Apps
        val run = figures(rows, pendingN, pendingBytes, running)
        out += F_STATE to stateLine(run)
        // #2337 the card's two queue lines say when the user paused them
        out += F_DOWNLOAD_QUEUE to downloadQueueLine(run) + if (control.downloadPaused) PAUSED_BY_YOU else ""
        out += F_INSTALL to installLine(run) + if (control.installPaused) PAUSED_BY_YOU else ""
        out += F_SPEED to speedLine(if (speeds.isEmpty()) null else speeds.values.sum(), run, startedAt, now)
        val queueOrder0 = rows.filter { it.phase == JobBoard.Phase.QUEUED }.map { it.key }
        val ordered0 = rows.sortedBy { order(it.phase) }
        ordered0.take(MAX_ROWS).forEach { r ->
            out += F_APP to row(r, queueOrder0.indexOf(r.key).let { i -> if (i >= 0) i + 1 else 0 }, queueOrder0.size, speeds[r.key])
        }
        if (ordered0.size > MAX_ROWS) out += F_APP to "+${ordered0.size - MAX_ROWS} more"
        // every field the card had before #2175 follows, unchanged
        out += F_PROGRESS to if (rows.isEmpty()) "no updates running" else totals(rows, overall)
        // #2175 P1 (i) the overall download: every app of the run at its full size (the "(done/total B)" tail is what the bar reads)
        val bytes = run.downloadedBytes; val total = run.totalBytes
        if (total > 0) out += F_DOWNLOAD to "${FleetIdentity.human(bytes)} of ${FleetIdentity.human(total)} ($bytes/$total B)"
        out += F_STATUS to status(run)
        state.filter { it.isNotBlank() }.forEach { out += F_STATE to it }
        return out
    }

    /** The pre-#2175 field list, kept so a test proves nothing of the old card was lost. */
    internal fun legacyFields(rows: List<JobBoard.Row>, overall: JobBoard.Overall, speeds: Map<String, Long>, state: List<String>): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        out += F_PROGRESS to if (rows.isEmpty()) "no updates running" else totals(rows, overall)
        out += F_SPEED to if (speeds.isEmpty()) "idle" else speedText(speeds.values.sum())
        val bytes = rows.sumOf { it.bytes }; val total = rows.sumOf { it.total }
        if (total > 0) out += F_DOWNLOAD to "${FleetIdentity.human(bytes)} of ${FleetIdentity.human(total)} ($bytes/$total B)"
        val queueOrder = rows.filter { it.phase == JobBoard.Phase.QUEUED }.map { it.key }
        val ordered = rows.sortedBy { order(it.phase) }
        ordered.take(MAX_ROWS).forEach { r ->
            out += F_APP to row(r, queueOrder.indexOf(r.key).let { i -> if (i >= 0) i + 1 else 0 }, queueOrder.size, speeds[r.key])
        }
        if (ordered.size > MAX_ROWS) out += F_APP to "+${ordered.size - MAX_ROWS} more"
        state.filter { it.isNotBlank() }.forEach { out += F_STATE to it }
        return out
    }

    fun lines(rows: List<JobBoard.Row>, overall: JobBoard.Overall, speeds: Map<String, Long> = emptyMap()): List<String> {
        if (rows.isEmpty()) return emptyList()
        val queueOrder = rows.filter { it.phase == JobBoard.Phase.QUEUED }.map { it.key }
        val out = mutableListOf(totals(rows, overall))
        // Live work first, then the queue, then what finished: what moves is at the top of a bounded card.
        val ordered = rows.sortedBy { order(it.phase) }
        ordered.take(MAX_ROWS).forEach { out += row(it, queueOrder.indexOf(it.key).let { i -> if (i >= 0) i + 1 else 0 }, queueOrder.size, speeds[it.key]) }
        if (ordered.size > MAX_ROWS) out += "+${ordered.size - MAX_ROWS} more"
        return out
    }

    fun totals(rows: List<JobBoard.Row>, overall: JobBoard.Overall): String {
        val done = rows.count { it.phase == JobBoard.Phase.DONE }
        val failed = rows.count { it.phase == JobBoard.Phase.FAILED }
        val bytes = rows.sumOf { it.bytes }
        val total = rows.sumOf { it.total }
        return listOfNotNull(
            "${rows.size} app${if (rows.size == 1) "" else "s"}",
            "${overall.percent}%",
            if (overall.running > 0) "${overall.running} running" else null,
            if (overall.queued > 0) "${overall.queued} queued" else null,
            if (done > 0) "$done done" else null,
            if (failed > 0) "$failed failed" else null,
            if (total > 0) "${FleetIdentity.human(bytes)} of ${FleetIdentity.human(total)}" else null,
        ).joinToString(" · ")
    }

    fun row(r: JobBoard.Row, queuePos: Int, queueSize: Int, speed: Long? = null): String = listOfNotNull(
        r.label.ifEmpty { r.key },
        if (r.phase == JobBoard.Phase.DONE && r.installed) "installed" else phaseWord(r.phase),   // #2175 P2 the app's state word
        if (r.phase == JobBoard.Phase.DOWNLOADING && r.percent >= 0) "${r.percent}%" else null,
        if (r.phase == JobBoard.Phase.DOWNLOADING && speed != null) speedText(speed) else null,
        if (r.total > 0 && (r.phase == JobBoard.Phase.DOWNLOADING || r.bytes > 0)) "${FleetIdentity.human(r.bytes)} / ${FleetIdentity.human(r.total)}"
        else if (r.bytes > 0) FleetIdentity.human(r.bytes) else null,
        if (queuePos > 0) "#$queuePos of $queueSize in queue" + if (r.waitingFor.isNotEmpty()) " (waiting for the ${r.waitingFor} slot)" else "" else null,
        if (r.phase == JobBoard.Phase.FAILED && r.reason.isNotEmpty()) "error: ${r.reason}" else null,
    ).joinToString(" · ")

    fun phaseWord(p: JobBoard.Phase): String = p.name.lowercase()

    private fun order(p: JobBoard.Phase) = when (p) {
        JobBoard.Phase.DOWNLOADING, JobBoard.Phase.VERIFYING, JobBoard.Phase.INSTALLING -> 0
        JobBoard.Phase.QUEUED, JobBoard.Phase.PAUSED -> 1
        JobBoard.Phase.FAILED -> 2
        JobBoard.Phase.DONE -> 3
    }
}
