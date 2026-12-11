package app.sterna.core.data.mail

import java.util.concurrent.ConcurrentHashMap

/** The two core reads the gate asks (the open-path connection): implemented by [RustMailEngine], by a fake in a JVM test. */
interface ProjectionGatePort {
    /** The store's change counter; equal to the last value seen means nothing was written to the core since. */
    suspend fun changeToken(): Long

    /** The mailboxes of [localAccountId] with a message or an ended membership newer than [sinceSeq], and the counter read with them. */
    suspend fun dirtyMailboxes(localAccountId: String, sinceSeq: Long): Pair<Set<String>, Long>
}

/**
 * #2078 the 1 s projection keeps its clock but costs one core call when nothing changed. It decides, per tick and account, which of
 * the asked mailboxes need their list rows brought to the core's store:
 *
 *  - the change counter equals the one each asked mailbox was last brought up at: nothing, one core call, no Room read or write;
 *  - it moved: the dirty mailboxes since the oldest of those counters (one more core call), and only those, as a feed without the
 *    reconcile;
 *  - a mailbox never projected in this process, one the sync pass asked to reconcile ([requestReconcile]: it fetched or removed rows,
 *    or the mailbox list changed; "Check now"; "Start fetch"), and one whose counts still disagreed [MISMATCH_RETRY_MS] ago: a full
 *    projection with the reconcile (count compare, member walk, re-feed).
 *
 * Pure Kotlin over a port and a clock, so a JVM test drives it with fakes.
 */
class ProjectionGate(
    private val port: ProjectionGatePort,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** What one tick must do. [token] is the counter read first; hand it back through [projected] once a mailbox is done. */
    class Decision(
        val token: Long,
        /** The mailboxes to project, in the order asked. */
        val project: List<String>,
        /** The subset of [project] that runs the reconcile too. */
        val reconcile: Set<String>,
        internal val epoch: Long,
    ) {
        val skipped: Boolean get() = project.isEmpty()
    }

    private val projectedAt = ConcurrentHashMap<String, Long>()
    private val reconciledEpoch = ConcurrentHashMap<String, Long>()
    private val mismatchSince = ConcurrentHashMap<String, Long>()
    private val epochs = ConcurrentHashMap<String, Long>()

    private fun key(account: String, mailbox: String) = "$account\u0000$mailbox"

    suspend fun decide(account: String, asked: Collection<String>): Decision {
        val ids = asked.filter { it.isNotBlank() }.distinct()
        val token = port.changeToken()
        val epoch = (epochs[account] ?: 0L) + (epochs[ALL] ?: 0L)
        val project = LinkedHashSet<String>()
        val reconcile = HashSet<String>()
        val candidates = ArrayList<String>()
        var base = Long.MAX_VALUE
        for (mb in ids) {
            val k = key(account, mb)
            val at = projectedAt[k]
            if (at == null || reconciledEpoch[k] != epoch || retryDue(k)) {
                project += mb
                reconcile += mb
            } else if (at < token) {
                candidates += mb
                base = minOf(base, at)
            }
        }
        if (candidates.isNotEmpty()) {
            val (dirty, _) = port.dirtyMailboxes(account, base)
            for (mb in candidates) {
                if (mb in dirty) project += mb else projectedAt[key(account, mb)] = token
            }
        }
        return Decision(token, ids.filter { it in project }, reconcile, epoch)
    }

    /** [mailbox] was brought up to [decision]'s counter. [mismatch]: its counts still disagreed after the reconcile. */
    fun projected(account: String, mailbox: String, decision: Decision, mismatch: Boolean = false) {
        val k = key(account, mailbox)
        projectedAt[k] = decision.token
        if (mailbox in decision.reconcile) {
            reconciledEpoch[k] = decision.epoch
            if (mismatch) mismatchSince.putIfAbsent(k, now()) else mismatchSince.remove(k)
            if (mismatch) mismatchRetryAt[k] = now() + MISMATCH_RETRY_MS else mismatchRetryAt.remove(k)
        }
    }

    private val mismatchRetryAt = ConcurrentHashMap<String, Long>()

    private fun retryDue(k: String): Boolean = mismatchRetryAt[k]?.let { now() >= it } ?: false

    /** Every mailbox of [account] runs the reconcile on its next tick (a sync pass changed rows or folders, "Check now", "Start fetch"). */
    fun requestReconcile(account: String) {
        epochs.merge(account, 1L) { a, b -> a + b }
    }

    /** Every account's mailboxes run the reconcile on their next tick ("Check now", "Start fetch"). */
    fun requestReconcileAll() = requestReconcile(ALL)

    /** How many mailboxes of [account] currently disagree with the store's counts (the trace). */
    fun mismatches(account: String): Int = mismatchSince.keys.count { it.startsWith("$account\u0000") }

    fun forget(account: String) {
        for (m in listOf(projectedAt, reconciledEpoch, mismatchSince, mismatchRetryAt)) m.keys.removeIf { it.startsWith("$account\u0000") }
        epochs.remove(account)
    }

    companion object {
        /** The decision when the gate could not answer (an older core without the ops): the whole ask runs the full projection, as before #2078. */
        fun full(ids: Collection<String>) = Decision(-1L, ids.filter { it.isNotBlank() }.distinct(), ids.filter { it.isNotBlank() }.toSet(), 0L)

        private const val ALL = "\u0000all"

        /** A mailbox whose counts still disagree is reconciled again at most this often. */
        const val MISMATCH_RETRY_MS = 60_000L
    }
}
