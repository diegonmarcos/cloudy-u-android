package app.sterna.core.data.mail

import android.util.Log

/**
 * #2078 one record per message open, begun at the row tap, with a millisecond stamp for every step on the way to the first paint
 * and to the tags: the logcat line (tag [MailTiming.TAG], `MailOpen`) and the Sync page's "Open timing" section both read it.
 * Instrumentation only: nothing here changes what an open does. A step stamped twice keeps its first stamp; a duration step
 * ([span]) records how long it took, a point step ([mark]) how long after the tap it happened.
 */
data class OpenTraceLine(
    val id: String,
    /** Point steps (ms after the tap) and duration steps (ms), in the order they were first stamped. */
    val steps: Map<String, Long>,
    /** Tap to first paint (`commit-visible`), null until the body is on screen. */
    val totalMs: Long?,
    /** `room`, `core`, `network` or `queued`. */
    val source: String?,
    /** Which of the sync locks were busy at the tap (`check`, `sync`, `drain`), empty when none. */
    val locks: String,
    val handoff: String?,
) {
    val overBudget: Boolean get() = (totalMs ?: 0L) > OpenTrace.BUDGET_MS

    fun format(): String = buildString {
        append("id=").append(id)
        append(" total=").append(totalMs ?: -1)
        append(" handoff=").append(handoff ?: "-")
        for ((k, v) in steps) append(' ').append(k).append('=').append(v)
        append(" src=").append(source ?: "-")
        append(" locks=").append(locks.ifEmpty { "none" })
    }
}

object OpenTrace {
    /** The budget of the ticket: tap to first paint. */
    const val BUDGET_MS = 1_000L
    const val STEP_COMMIT = "commit-visible"
    const val STEP_FINISHED = "page-finished"

    /** Called with the record every time it grows at a milestone (first paint, page finished, tags); set by the repository. */
    @Volatile var sink: ((OpenTraceLine) -> Unit)? = null

    /** The log; replaced in a JVM test, where android.util.Log does not exist. */
    @Volatile var logger: (String) -> Unit = { line -> try { Log.i(MailTiming.TAG, line) } catch (_: RuntimeException) {} }

    @Volatile var clockNs: () -> Long = System::nanoTime

    private class Rec(val id: String, val tapNs: Long) {
        val steps = LinkedHashMap<String, Long>()
        var source: String? = null
        var locks: String = ""
        var handoff: String? = null
    }

    private const val KEEP = 32
    private val live = object : LinkedHashMap<String, Rec>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Rec>?) = size > KEEP
    }

    fun begin(id: String, locks: String = "") {
        synchronized(live) { live[id] = Rec(id, clockNs()).also { it.locks = locks } }
    }

    /** A point step: ms after the tap, first stamp wins. Unknown ids (a neighbour page, a trace long gone) are ignored. */
    fun mark(id: String, step: String) {
        val line = synchronized(live) {
            val r = live[id] ?: return
            if (step !in r.steps) r.steps[step] = (clockNs() - r.tapNs) / 1_000_000
            if (step == STEP_COMMIT || step == STEP_FINISHED) r.toLine() else null
        }
        if (line != null) publish(line)
    }

    /** A duration step: [ms] spent in [step] (first stamp wins). */
    fun span(id: String, step: String, ms: Long) {
        synchronized(live) {
            val r = live[id] ?: return
            if (step !in r.steps) r.steps[step] = ms
        }
    }

    fun source(id: String, src: String) {
        synchronized(live) { live[id]?.let { if (it.source == null) it.source = src } }
    }

    fun handoff(id: String, hit: Boolean) {
        synchronized(live) { live[id]?.handoff = if (hit) "hit" else "miss" }
    }

    fun lineOf(id: String): OpenTraceLine? = synchronized(live) { live[id]?.toLine() }

    fun clear() = synchronized(live) { live.clear() }

    private fun Rec.toLine() = OpenTraceLine(id, LinkedHashMap(steps), steps[STEP_COMMIT], source, locks, handoff)

    private fun publish(line: OpenTraceLine) {
        logger(line.format() + if (line.overBudget) " OVER-BUDGET" else "")
        sink?.invoke(line)
    }
}
