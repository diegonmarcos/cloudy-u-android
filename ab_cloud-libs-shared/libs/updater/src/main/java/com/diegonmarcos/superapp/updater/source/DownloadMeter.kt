package com.diegonmarcos.superapp.updater.source

import android.content.Context
import com.diegonmarcos.superapp.core.BackgroundNet
import com.diegonmarcos.superapp.core.BackgroundNetEngine
import kotlinx.coroutines.asContextElement
import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext

/**
 * #2039 item 4: every byte [Download] streams (fleet APKs, their .sha256, GHCR blobs, vendor and F-Droid APKs of libs:appstore) is
 * counted in the BackgroundNet ledger (Configs > Cache & Data > Data use), under the job of the run that downloads it.
 *
 * Count-only: nothing here refuses or slows a transfer (the network rule of each job stays where it was: the scheduler constraint
 * from BackgroundGate and the run-time metered checks of AutoUpdatePrefs). A worker names its job with [job]
 * (`withContext(DownloadMeter.job(ctx, BackgroundGate.JOB_SELF_UPDATE)) { ... }`), a coroutine context element, so the name
 * follows the run across dispatcher threads. A download with no job named (a tap in the UI outside a worker) counts under
 * [FALLBACK_JOB], the user's update. Bytes are written per job through a [BackgroundNetEngine] (attributed to the network they
 * moved on) and flushed after each transfer ([flush]).
 * Tests: DownloadMeter2039Test (counting, job naming, the wiring of Download and of the workers, with planted defects).
 */
object DownloadMeter {
    /** A download no worker named: the user's own update (a tap in Configs or in the Store's UI). */
    const val FALLBACK_JOB = "update-now"

    private val current = ThreadLocal<String?>()
    @Volatile private var app: Context? = null
    private val meters = ConcurrentHashMap<String, Meter>()

    /** Test hook: replaces the ledger write (job, bytes) so the counting is checked without a device. */
    @Volatile internal var sinkForTest: ((String, Long) -> Unit)? = null

    private class Meter(val engine: BackgroundNetEngine) {
        val total = AtomicLong(0)
        init { engine.report(0, 0) }   // the engine's baseline: its first report counts nothing
    }

    /** The context element naming [jobId] for every download of the coroutine it is added to. */
    fun job(ctx: Context, jobId: String): CoroutineContext {
        app = ctx.applicationContext ?: ctx
        return element(jobId)
    }

    /** The element alone (no Context): what [job] adds; the tests use it directly. */
    internal fun element(jobId: String): CoroutineContext = current.asContextElement(jobId)

    /** The job the downloads of this thread / coroutine count under. */
    fun currentJob(): String = current.get() ?: FALLBACK_JOB

    /** [input] as a counted stream of the current job (unchanged when no context is known yet and no test sink is set). */
    fun wrap(input: InputStream): InputStream {
        val jobId = currentJob()
        val sink = sinkForTest ?: app?.let { ctx -> { j: String, n: Long -> count(ctx, j, n) } } ?: return input
        return Counted(input, onClose = { flush() }) { n -> sink(jobId, n) }
    }

    private fun count(ctx: Context, jobId: String, n: Long) {
        val m = meters.getOrPut(jobId) { Meter(BackgroundNet.engine(ctx, jobId)) }
        m.engine.report(m.total.addAndGet(n), 0)
    }

    /** Writes what the meters hold to the ledger (after each transfer; the engines also flush once a minute). */
    fun flush() { for (m in meters.values) runCatching { m.engine.flush() } }

    /** Counts every byte read through it; [onBytes] gets each read's size; [onClose] runs once the stream is closed (the flush). */
    class Counted(inner: InputStream, private val onClose: () -> Unit = {}, private val onBytes: (Long) -> Unit) : FilterInputStream(inner) {
        private var closed = false
        override fun close() {
            try { super.close() } catch (e: java.io.IOException) { if (!closed) { closed = true; runCatching(onClose) }; throw e }
            if (!closed) { closed = true; runCatching(onClose) }
        }
        override fun read(): Int { val r = super.read(); if (r >= 0) onBytes(1); return r }
        override fun read(b: ByteArray, off: Int, len: Int): Int { val n = super.read(b, off, len); if (n > 0) onBytes(n.toLong()); return n }
        override fun skip(n: Long): Long { val s = super.skip(n); if (s > 0) onBytes(s); return s }
    }
}
