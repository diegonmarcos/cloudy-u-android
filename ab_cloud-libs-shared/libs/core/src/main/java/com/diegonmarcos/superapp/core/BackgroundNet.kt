package com.diegonmarcos.superapp.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File
import java.io.IOException

/**
 * #2029 C / #2039 THE fleet gate for background bytes. Every job that moves data declares itself in its app's
 * build.json::background_network.jobs[] (the libs' own jobs in libs/core/bgnet-jobs.json), baked here as BuildConfig.BG_NET_JOBS
 * by bgnet.gradle: { id, metered: never | user_only | budget | allowed, metered_budget_mb_per_day, unmetered_budget_mb_per_run,
 * max_attempts, store }. An undeclared job id is refused (and fails CI: cloud-android-bgnet-guard.py G3).
 *  - [workNetworkType] / [jobInfoNetwork]: the scheduler constraint (UNMETERED for never, and for user_only unless the user started
 *    it; CONNECTED otherwise).
 *  - [admit]: may this job move bytes now, on the ACTIVE network (NOT_METERED; unknown = metered; the reading AutoUpdatePrefs uses).
 *  - [open]: a [Session] that re-checks the network while it runs ([Session.mayRead]), counts bytes ([Session.count], [Session.input],
 *    [Session.output]) and writes one ledger row on [Session.close]. [http] wraps an HttpURLConnection, [webViewGate] answers
 *    shouldInterceptRequest of an offscreen WebView, [engine] is the count-only hook of engines that own their sockets.
 *  - [ledger]: bytes per job, day and network, 35 days, in files/bgnet (Configs > Cache & Data > Data use reads it).
 * Tests: BackgroundNetTest (rules, ledger, session, streams) and BackgroundNetPolicyTest (this app's own declaration).
 */
object BackgroundNet {
    enum class Metered(val key: String) {
        NEVER("never"), USER_ONLY("user_only"), BUDGET("budget"), ALLOWED("allowed");
        companion object {
            /** Anything not declared is [NEVER]. */
            fun of(s: String?): Metered = values().firstOrNull { it.key == s?.trim() } ?: NEVER
        }
    }

    enum class Net(val key: String) { UNMETERED("unmetered"), METERED("metered"), NONE("none") }

    data class Job(
        val id: String,
        val metered: Metered,
        val meteredMbPerDay: Long = 0,
        val unmeteredMbPerRun: Long = 0,
        val maxAttempts: Int = 0,
        val store: String = "",
    )

    data class Admit(val allowed: Boolean, val reason: String, val network: Net)

    const val MB: Long = 1L shl 20
    private val ID = Regex("[a-z0-9][a-z0-9._-]*")

    /** The baked declaration: `id|metered|mb_per_day|mb_per_run|max_attempts|store` joined by `;`. */
    fun parse(compact: String): List<Job> = compact.split(';').mapNotNull { e ->
        val f = e.split('|')
        val id = f[0].trim()
        if (!ID.matches(id)) null
        else Job(id, Metered.of(f.getOrNull(1)), f.getOrNull(2)?.trim()?.toLongOrNull() ?: 0L, f.getOrNull(3)?.trim()?.toLongOrNull() ?: 0L,
            f.getOrNull(4)?.trim()?.toIntOrNull() ?: 0, f.getOrNull(5)?.trim().orEmpty())
    }

    private val baked: List<Job> by lazy { parse(BuildConfig.BG_NET_JOBS) }
    @Volatile internal var declaredForTest: List<Job>? = null
    /** Network reading for tests (and the emulator): replaces the ConnectivityManager reading when set. */
    @Volatile var networkForTest: (() -> Net)? = null

    fun declared(): List<Job> = declaredForTest ?: baked
    fun job(jobId: String): Job? = declared().firstOrNull { it.id == jobId }

    /** True when [jobId] may only run on an unmetered network for this kind of start (an undeclared job: always). */
    fun unmeteredOnly(jobId: String, userInitiated: Boolean = false): Boolean = when (job(jobId)?.metered) {
        Metered.BUDGET, Metered.ALLOWED -> false
        Metered.USER_ONLY -> !userInitiated
        else -> true
    }

    /** androidx.work.NetworkType name for the job's constraint: `NetworkType.valueOf(BackgroundNet.workNetworkType("id"))`. */
    fun workNetworkType(jobId: String, userInitiated: Boolean = false): String = if (unmeteredOnly(jobId, userInitiated)) "UNMETERED" else "CONNECTED"

    /** JobInfo network type for JobScheduler callers. */
    fun jobInfoNetwork(jobId: String, userInitiated: Boolean = false): Int =
        if (unmeteredOnly(jobId, userInitiated)) android.app.job.JobInfo.NETWORK_TYPE_UNMETERED else android.app.job.JobInfo.NETWORK_TYPE_ANY

    /** The declared attempt cap of [jobId] ([fallback] when it declares none): a worker returns retry() only below it. */
    fun maxAttempts(jobId: String, fallback: Int = 5): Int = job(jobId)?.maxAttempts?.takeIf { it > 0 } ?: fallback

    /**
     * Pure: may [jobId] (declared as [job]) move [next] more bytes on [net]. [meteredToday] is what it already moved on metered
     * networks today (the ledger plus the open session), [runBytes] what this run moved.
     */
    fun decide(job: Job?, jobId: String, net: Net, userInitiated: Boolean, meteredToday: Long, runBytes: Long, next: Long = 0): Admit {
        if (job == null) return Admit(false, "undeclared job $jobId", net)
        if (net == Net.NONE) return Admit(false, "no network", net)
        if (net == Net.UNMETERED) {
            val cap = job.unmeteredMbPerRun * MB
            return if (cap > 0 && runBytes + next > cap) Admit(false, "run budget ${job.unmeteredMbPerRun} MB reached", net)
            else Admit(true, "unmetered", net)
        }
        return when (job.metered) {
            Metered.NEVER -> Admit(false, "metered network: unmetered Wi-Fi only", net)
            Metered.USER_ONLY -> if (userInitiated) Admit(true, "metered, started by the user", net)
                else Admit(false, "metered network: only when started by the user", net)
            Metered.BUDGET -> when {
                userInitiated -> Admit(true, "metered, started by the user", net)
                meteredToday + next > job.meteredMbPerDay * MB -> Admit(false, "metered day budget ${job.meteredMbPerDay} MB reached", net)
                else -> Admit(true, "metered, within the day budget", net)
            }
            Metered.ALLOWED -> Admit(true, "metered allowed", net)
        }
    }

    /** The ACTIVE network: unmetered only when it says NOT_METERED; no network = [Net.NONE]; anything unreadable = metered. */
    fun network(ctx: Context): Net {
        networkForTest?.let { return it() }
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return Net.METERED
            val n = cm.activeNetwork ?: return Net.NONE
            val caps = cm.getNetworkCapabilities(n) ?: return Net.METERED
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) Net.UNMETERED else Net.METERED
        } catch (t: Throwable) { Net.METERED }
    }

    fun ledgerDir(ctx: Context): File = File(ctx.applicationContext.filesDir, "bgnet")
    fun ledger(ctx: Context): BackgroundNetLedger = BackgroundNetLedger(ledgerDir(ctx))

    /** One check, no transfer. A refusal is written to the ledger (refused + reason). */
    fun admit(ctx: Context, jobId: String, userInitiated: Boolean): Admit {
        val l = ledger(ctx)
        val a = decide(job(jobId), jobId, network(ctx), userInitiated, l.meteredToday(jobId), 0)
        if (!a.allowed) l.add(jobId, a.network.key, 0, 0, runs = 0, refused = 1, reason = a.reason)
        return a
    }

    /** Opens a counted run of [jobId]; close it (or use [session]). [Session.admit] says whether it may start at all. */
    fun open(ctx: Context, jobId: String, userInitiated: Boolean): Session {
        val app = ctx.applicationContext ?: ctx
        return Session(jobId, job(jobId), userInitiated, { network(app) }, ledger(app))
    }

    /** [block] runs with an open [Session], closed afterwards (with the failure, if any, as the store's last result). */
    fun <T> session(ctx: Context, jobId: String, userInitiated: Boolean, block: (Session) -> T): T {
        val s = open(ctx, jobId, userInitiated)
        var err: Throwable? = null
        try { return block(s) } catch (t: Throwable) { err = t; throw t } finally { s.close(err) }
    }

    /** An HttpURLConnection run of [jobId]: refused before any connection when the job may not run now. */
    fun http(ctx: Context, url: java.net.URL, jobId: String, userInitiated: Boolean): BackgroundNetHttp {
        val s = open(ctx, jobId, userInitiated)
        if (!s.admit.allowed) { s.close(); throw BackgroundNetRefused(jobId, s.admit.reason) }
        return BackgroundNetHttp(url.openConnection() as java.net.HttpURLConnection, s)
    }

    fun webViewGate(ctx: Context, jobId: String, userInitiated: Boolean): BackgroundNetWebViewGate =
        BackgroundNetWebViewGate(ctx.applicationContext ?: ctx, jobId, userInitiated)

    fun engine(ctx: Context, jobId: String): BackgroundNetEngine {
        val app = ctx.applicationContext ?: ctx
        return BackgroundNetEngine(jobId, job(jobId), { network(app) }, ledger(app))
    }

    /** #2030 a store's last refresh result for one not fed by a declared job's session (e.g. a user-started fill). */
    fun storeRefreshed(ctx: Context, storeId: String, result: String, bytes: Long, jobId: String, detail: String) =
        ledger(ctx).storeResult(storeId, result, bytes, jobId, detail)
}

/** A transfer the gate refused (an IOException, so the caller's network error path takes it). */
class BackgroundNetRefused(val jobId: String, val reason: String) : IOException("$jobId: $reason")

/**
 * One counted run of a job. [mayRead] re-reads the network (at most once a second) and refuses when the job may not move [mayRead]'s
 * bytes there; [count] attributes bytes to the network they moved on; [close] writes the ledger row (and the store's last result).
 */
class Session internal constructor(
    val jobId: String,
    val job: BackgroundNet.Job?,
    val userInitiated: Boolean,
    private val readNet: () -> BackgroundNet.Net,
    private val ledger: BackgroundNetLedger,
    private val clock: () -> Long = System::currentTimeMillis,
) : java.io.Closeable {
    private val lock = Any()
    private val meteredBefore = ledger.meteredToday(jobId)
    private var net: BackgroundNet.Net = readNet()
    private var netAt = clock()
    private val down = LongArray(2)
    private val up = LongArray(2)
    private var refused = 0
    private var closed = false
    /** The check at open. */
    val admit: BackgroundNet.Admit = BackgroundNet.decide(job, jobId, net, userInitiated, meteredBefore, 0)
    var lastReason: String = if (admit.allowed) "" else admit.reason
        private set

    private fun idx(n: BackgroundNet.Net) = if (n == BackgroundNet.Net.UNMETERED) 0 else 1
    fun bytes(): Long = synchronized(lock) { down.sum() + up.sum() }
    fun meteredBytes(): Long = synchronized(lock) { down[1] + up[1] }

    fun network(): BackgroundNet.Net = synchronized(lock) {
        val now = clock()
        if (now - netAt >= 1000L || now < netAt) { net = readNet(); netAt = now }
        net
    }

    /** May [next] more bytes move now? A refusal is remembered ([lastReason]) and counted in the ledger row. */
    fun mayRead(next: Long): Boolean {
        val n = network()
        val a = synchronized(lock) { BackgroundNet.decide(job, jobId, n, userInitiated, meteredBefore + down[1] + up[1], down.sum() + up.sum(), next) }
        if (!a.allowed) synchronized(lock) { refused++; lastReason = a.reason }
        return a.allowed
    }

    fun count(downBytes: Long, upBytes: Long) {
        val n = network()
        synchronized(lock) { down[idx(n)] += maxOf(0L, downBytes); up[idx(n)] += maxOf(0L, upBytes) }
    }

    fun input(s: java.io.InputStream): java.io.InputStream = BackgroundNetIn(s, this)
    fun output(s: java.io.OutputStream): java.io.OutputStream = BackgroundNetOut(s, this)

    override fun close() = close(null)

    fun close(error: Throwable?) {
        val rows = synchronized(lock) {
            if (closed) return
            closed = true
            longArrayOf(down[0], up[0], down[1], up[1])
        }
        val startNet = admit.network
        val startIdx = if (startNet == BackgroundNet.Net.UNMETERED) 0 else 1
        val refusedTotal = synchronized(lock) { refused } + if (admit.allowed) 0 else 1
        // one row per network that moved bytes; the run itself (and its refusals) count once, on the network it started on
        for (i in 0..1) {
            val d = rows[i * 2]
            val u = rows[i * 2 + 1]
            val here = i == startIdx
            if (d == 0L && u == 0L && !here) continue
            val key = when {
                i == 0 -> BackgroundNet.Net.UNMETERED.key
                here && startNet == BackgroundNet.Net.NONE -> BackgroundNet.Net.NONE.key
                else -> BackgroundNet.Net.METERED.key
            }
            ledger.add(jobId, key, d, u, runs = if (here) 1 else 0, refused = if (here) refusedTotal else 0, reason = if (here) lastReason else "")
        }
        val store = job?.store.orEmpty()
        if (store.isNotEmpty()) {
            val total = rows.sum()
            val result = when {
                error != null && error !is BackgroundNetRefused -> "failed"
                !admit.allowed || error is BackgroundNetRefused || (refusedTotal > 0 && total == 0L) -> "refused"
                else -> "ok"
            }
            ledger.storeResult(store, result, total, jobId, error?.message ?: lastReason)
        }
    }
}

internal class BackgroundNetIn(inner: java.io.InputStream, private val s: Session) : java.io.FilterInputStream(inner) {
    private fun gate(n: Long) { if (!s.mayRead(n)) throw BackgroundNetRefused(s.jobId, s.lastReason) }
    override fun read(): Int { gate(1); val r = super.read(); if (r >= 0) s.count(1, 0); return r }
    override fun read(b: ByteArray, off: Int, len: Int): Int { gate(len.toLong()); val n = super.read(b, off, len); if (n > 0) s.count(n.toLong(), 0); return n }
}

internal class BackgroundNetOut(inner: java.io.OutputStream, private val s: Session) : java.io.FilterOutputStream(inner) {
    private fun gate(n: Long) { if (!s.mayRead(n)) throw BackgroundNetRefused(s.jobId, s.lastReason) }
    override fun write(b: Int) { gate(1); out.write(b); s.count(0, 1) }
    override fun write(b: ByteArray, off: Int, len: Int) { gate(len.toLong()); out.write(b, off, len); s.count(0, len.toLong()) }
}

/** HttpURLConnection transport: [input] / [output] count and gate every buffer; [close] disconnects and closes the [session]. */
class BackgroundNetHttp internal constructor(val connection: java.net.HttpURLConnection, val session: Session) : java.io.Closeable {
    fun input(): java.io.InputStream = session.input(connection.inputStream)
    fun output(): java.io.OutputStream = session.output(connection.outputStream)
    override fun close() { runCatching { connection.disconnect() }; session.close() }
}

/**
 * Offscreen WebView transport: call [intercept] from shouldInterceptRequest. null = let the WebView load it; a refusal answers 403
 * with an empty body (and is counted once per [REFUSAL_ROW_MS] in the ledger). The WebView's own bytes cannot be counted here.
 */
class BackgroundNetWebViewGate internal constructor(private val ctx: Context, val jobId: String, private val userInitiated: Boolean) {
    @Volatile private var last: BackgroundNet.Admit? = null
    @Volatile private var lastAt = 0L
    @Volatile private var loggedAt = 0L

    fun allowed(): BackgroundNet.Admit {
        val now = System.currentTimeMillis()
        last?.let { if (now - lastAt in 0..1999) return it }
        val a = BackgroundNet.decide(BackgroundNet.job(jobId), jobId, BackgroundNet.network(ctx), userInitiated, 0, 0)
        if (!a.allowed && now - loggedAt > REFUSAL_ROW_MS) {
            loggedAt = now
            BackgroundNet.ledger(ctx).add(jobId, a.network.key, 0, 0, runs = 0, refused = 1, reason = a.reason)
        }
        last = a; lastAt = now
        return a
    }

    fun intercept(url: String): android.webkit.WebResourceResponse? {
        if (allowed().allowed) return null
        return android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Refused by BackgroundNet", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
    }

    companion object { const val REFUSAL_ROW_MS: Long = 60_000L }
}

/**
 * Count-only hook for engines that own their sockets (libtorrent, rclone, git): [admit] before (and while) running to pause or resume,
 * [report] the engine's cumulative counters; the growth is written to the ledger on the network it moved on ([flush], or every minute).
 */
class BackgroundNetEngine internal constructor(
    val jobId: String,
    private val job: BackgroundNet.Job?,
    private val readNet: () -> BackgroundNet.Net,
    private val ledger: BackgroundNetLedger,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private var seenDown = -1L
    private var seenUp = -1L
    private var pendDown = 0L
    private var pendUp = 0L
    private var pendNet = BackgroundNet.Net.METERED
    private var flushedAt = clock()

    fun admit(userInitiated: Boolean): BackgroundNet.Admit =
        BackgroundNet.decide(job, jobId, readNet(), userInitiated, ledger.meteredToday(jobId) + synchronized(lock) { if (pendNet == BackgroundNet.Net.METERED) pendDown + pendUp else 0L }, 0)

    /** The engine's own totals since it started (a counter that went backwards = the engine restarted). */
    fun report(totalDown: Long, totalUp: Long) {
        val n = readNet()
        var flushNow = false
        synchronized(lock) {
            val d = if (seenDown < 0 || totalDown < seenDown) 0L else totalDown - seenDown
            val u = if (seenUp < 0 || totalUp < seenUp) 0L else totalUp - seenUp
            seenDown = totalDown; seenUp = totalUp
            if (n != pendNet && (pendDown > 0 || pendUp > 0)) flushLocked()
            pendNet = if (n == BackgroundNet.Net.UNMETERED) n else BackgroundNet.Net.METERED
            pendDown += d; pendUp += u
            flushNow = clock() - flushedAt >= 60_000L
        }
        if (flushNow) flush()
    }

    fun flush() = synchronized(lock) { flushLocked() }

    private fun flushLocked() {
        flushedAt = clock()
        if (pendDown == 0L && pendUp == 0L) return
        ledger.add(jobId, pendNet.key, pendDown, pendUp, runs = 0, refused = 0, reason = "")
        pendDown = 0; pendUp = 0
    }
}
