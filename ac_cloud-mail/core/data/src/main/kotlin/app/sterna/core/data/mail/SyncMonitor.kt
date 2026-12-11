package app.sterna.core.data.mail

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * #2077 the one place the sync work reports to and the Sync page and the list's status strip read from: the last fetch, the last
 * check for new mail, the queue, the current download and its speed, the errors, and the commands (check now, start fetch, pause,
 * resume). Pure Kotlin with an injected clock, so a JVM test drives it. In memory by design: the QUEUE itself is the persisted
 * `fetch_queue`; this holds what the running process observed.
 */
data class CurrentDownload(val label: String, val doneBytes: Long, val totalBytes: Long)

data class MonitorError(val atMs: Long, val where: String, val message: String)

data class SyncMonitorState(
    val lastFetchMs: Long? = null,
    val lastCheckMs: Long? = null,
    val lastCheckOk: Boolean? = null,
    val lastCheckNote: String? = null,
    val checks: Long = 0,
    val checking: Boolean = false,
    val online: Boolean = true,
    val paused: Boolean = false,
    val queueDepth: Int = 0,
    val current: CurrentDownload? = null,
    val speedBytesPerSec: Long = 0,
    val itemsDone: Long = 0,
    val errors: List<MonitorError> = emptyList(),
    /** #2078 the last opens, newest first ([OpenTrace]). */
    val openTraces: List<OpenTraceLine> = emptyList(),
    /** #2078 what the last projection tick cost. */
    val projection: ProjectionStats = ProjectionStats(),
)

/** #2078 the 1 s projection's cost: the last tick, and how many ticks the gate skipped / reconciles ran since the process started. */
data class ProjectionStats(
    val tickMs: Long = 0,
    val mailboxesProjected: Int = 0,
    val ticksSkipped: Long = 0,
    val reconciles: Long = 0,
    val coreWaitMs: Long = 0,
)

/** Bytes per second over a sliding window ([windowMs]) of what finished downloading. */
class SpeedMeter(private val windowMs: Long = 5_000, private val now: () -> Long = System::currentTimeMillis) {
    private val samples = ArrayDeque<Pair<Long, Long>>()

    @Synchronized fun add(bytes: Long) {
        samples.addLast(now() to bytes)
        trim()
    }

    @Synchronized fun bytesPerSec(): Long {
        trim()
        if (samples.isEmpty()) return 0
        return samples.sumOf { it.second } * 1000 / windowMs
    }

    private fun trim() {
        val cut = now() - windowMs
        while (samples.isNotEmpty() && samples.first().first < cut) samples.removeFirst()
    }
}

class SyncMonitorHub(private val now: () -> Long = System::currentTimeMillis) {
    private val _state = MutableStateFlow(SyncMonitorState())
    val state: StateFlow<SyncMonitorState> = _state.asStateFlow()
    private val speed = SpeedMeter(now = now)

    private val _checkNow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val _fetchNow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The "Check now" button. */
    val checkNowRequests: SharedFlow<Unit> = _checkNow.asSharedFlow()

    /** The "Start fetch" button. */
    val fetchRequests: SharedFlow<Unit> = _fetchNow.asSharedFlow()

    fun requestCheckNow() { _checkNow.tryEmit(Unit) }
    fun requestFetch() { _fetchNow.tryEmit(Unit) }
    fun pause() = _state.update { it.copy(paused = true) }
    fun resume() = _state.update { it.copy(paused = false) }
    val paused: Boolean get() = _state.value.paused

    fun checkStarted() = _state.update { it.copy(checking = true) }

    fun checkFinished(outcome: CheckOutcome) = _state.update {
        val ok = outcome is CheckOutcome.Ok
        it.copy(
            checking = false,
            lastCheckMs = if (outcome is CheckOutcome.Busy) it.lastCheckMs else now(),
            lastCheckOk = if (outcome is CheckOutcome.Busy) it.lastCheckOk else ok,
            lastCheckNote = outcome.note(),
            checks = it.checks + 1,
            online = outcome !is CheckOutcome.Offline,
            errors = if (outcome is CheckOutcome.Failed) it.errors.withError(MonitorError(now(), "check", outcome.message)) else it.errors,
        )
    }

    /** #2078 an open's trace, newest first, one line per message (a later milestone of the same open replaces its line). */
    fun openTrace(line: OpenTraceLine) = _state.update { s ->
        s.copy(openTraces = (listOf(line) + s.openTraces.filterNot { it.id == line.id }).take(MAX_OPEN_TRACES))
    }

    /** #2078 one projection tick finished. [skipped]: the gate found nothing changed. */
    fun projectionTick(tickMs: Long, mailboxes: Int, skipped: Boolean = false, reconciles: Int = 0, coreWaitMs: Long = 0) = _state.update {
        val p = it.projection
        it.copy(projection = ProjectionStats(tickMs, mailboxes, p.ticksSkipped + if (skipped) 1 else 0, p.reconciles + reconciles, coreWaitMs))
    }

    fun queueDepth(depth: Int) = _state.update { if (it.queueDepth == depth) it else it.copy(queueDepth = depth) }

    fun downloadStarted(label: String, totalBytes: Long) = _state.update { it.copy(current = CurrentDownload(label, 0, totalBytes)) }

    fun downloadProgress(doneBytes: Long) = _state.update { s -> s.copy(current = s.current?.copy(doneBytes = doneBytes)) }

    fun downloadFinished(bytes: Long) {
        speed.add(bytes)
        _state.update { it.copy(current = null, itemsDone = it.itemsDone + 1, lastFetchMs = now(), speedBytesPerSec = speed.bytesPerSec()) }
    }

    /** The speed decays to zero once nothing finishes: asked by the page on each refresh. */
    fun refreshSpeed() = _state.update { it.copy(speedBytesPerSec = speed.bytesPerSec()) }

    fun fetchPassFinished() = _state.update { it.copy(current = null, lastFetchMs = now()) }

    fun error(where: String, message: String) = _state.update { it.copy(errors = it.errors.withError(MonitorError(now(), where, message))) }

    /** The newest first; the same error repeating every second (a dead link) renews its line instead of filling the list. */
    private fun List<MonitorError>.withError(e: MonitorError): List<MonitorError> {
        val head = firstOrNull()
        val rest = if (head != null && head.where == e.where && head.message == e.message) drop(1) else this
        return (listOf(e) + rest).take(MAX_ERRORS)
    }

    companion object {
        const val MAX_ERRORS = 50
        const val MAX_OPEN_TRACES = 20
    }
}

/** What one check for new mail found. */
sealed interface CheckOutcome {
    data class Ok(val accounts: Int) : CheckOutcome
    data object Offline : CheckOutcome
    /** A sync pass holds the account: it is itself the check. */
    data object Busy : CheckOutcome
    data class Failed(val message: String) : CheckOutcome

    fun note(): String? = when (this) {
        is Ok -> "$accounts account(s)"
        Offline -> "offline"
        Busy -> "sync pass running"
        is Failed -> message
    }
}

/**
 * #2077 owner decision: the check for new mail runs EVERY [INTERVAL_MS], always, foreground and background, on any network. A tick
 * never waits for the previous check (a slow link must not slow the clock): a tick that finds the previous check still running is
 * skipped and counted as Busy. "Check now" runs one at once.
 */
class OneSecondChecker(
    private val scope: CoroutineScope,
    private val hub: SyncMonitorHub,
    private val intervalMs: Long = INTERVAL_MS,
    private val check: suspend () -> CheckOutcome,
) {
    private val inFlight = AtomicBoolean(false)

    fun start(): Job = scope.launch {
        launch { hub.checkNowRequests.collect { runOnce() } }
        while (isActive) {
            runOnce()
            delay(intervalMs)
        }
    }

    private fun runOnce() {
        if (!inFlight.compareAndSet(false, true)) return
        scope.launch {
            hub.checkStarted()
            val outcome = try {
                check()
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                CheckOutcome.Failed(t.message ?: t.javaClass.simpleName)
            } finally {
                inFlight.set(false)
            }
            hub.checkFinished(outcome)
        }
    }

    companion object { const val INTERVAL_MS = 1_000L }
}
