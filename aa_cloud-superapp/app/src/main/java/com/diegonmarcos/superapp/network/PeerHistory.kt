package com.diegonmarcos.superapp.network

import java.util.ArrayDeque

/**
 * #2136 the Mesh card's per-peer memory: a small ring buffer of each peer's cumulative rx+tx byte counter, one sample per
 * refresh the card already makes (no timer of its own), and the last handshake each peer ever showed in this process (what tells
 * "was up and dropped" from "never up"). Pure, so the rates, the window and the counter-reset rule are unit tested.
 *
 * [rates] is bytes per second between consecutive samples inside [windowMs]; a counter that went backwards (the tunnel restarted)
 * counts as 0 for that step, never a negative or a spike.
 */
class PeerHistory(
    private val windowMs: Long = WINDOW_MS,
    private val maxSamples: Int = MAX_SAMPLES,
    private val minGapMs: Long = MIN_GAP_MS,
) {
    private class Sample(val t: Long, val bytes: Long)

    private val samples = HashMap<String, ArrayDeque<Sample>>()
    private val seen = HashMap<String, Long>()

    /** Adds the peer's counters at [nowMs]; a sample closer than the minimum gap to the last one is skipped. */
    @Synchronized fun record(key: String, nowMs: Long, rx: Long, tx: Long, handshakeMs: Long = 0L) {
        if (key.isEmpty()) return
        if (handshakeMs > 0L) seen[key] = maxOf(seen[key] ?: 0L, handshakeMs)
        val q = samples.getOrPut(key) { ArrayDeque() }
        val last = q.peekLast()
        if (last != null && nowMs - last.t in 0 until minGapMs) return
        q.addLast(Sample(nowMs, rx.coerceAtLeast(0) + tx.coerceAtLeast(0)))
        while (q.size > maxSamples || (q.size > 1 && nowMs - q.peekFirst()!!.t > windowMs)) q.removeFirst()
    }

    /** Bytes per second between consecutive samples of [key] within the window ending at [nowMs]; empty with fewer than two samples. */
    @Synchronized fun rates(key: String, nowMs: Long): List<Double> {
        val q = samples[key]?.filter { nowMs - it.t <= windowMs } ?: return emptyList()
        return q.zipWithNext { a, b ->
            val dt = (b.t - a.t).coerceAtLeast(1L)
            val d = b.bytes - a.bytes
            if (d < 0) 0.0 else d * 1000.0 / dt
        }
    }

    /** The newest handshake [key] showed since this process started; 0 = never. */
    @Synchronized fun lastSeen(key: String): Long = seen[key] ?: 0L

    companion object {
        /** The sparkline covers the last hour. */
        const val WINDOW_MS = 60 * 60_000L
        /** At the card's 5 min cadence an hour is 12 samples; 24 leaves room for the event-driven refreshes. */
        const val MAX_SAMPLES = 24
        /** Event bursts (a tunnel coming up fires several refreshes) must not crowd the window. */
        const val MIN_GAP_MS = 60_000L
    }
}
