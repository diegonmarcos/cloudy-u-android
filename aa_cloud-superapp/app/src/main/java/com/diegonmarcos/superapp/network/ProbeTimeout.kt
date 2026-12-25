package com.diegonmarcos.superapp.network

/**
 * #2383 The failover probe's timeout, from measured latency: three times the slowest of the last [window] answers, never under
 * [floorMs] nor over [ceilingMs]. A round nobody answered doubles it, so a slow link gets the time to be measured.
 * Pure: compiled and mutated by 1_cicd/src/scripts/test/debug-gateway-keeper.test.sh.
 */
class ProbeTimeout(private val floorMs: Int, private val ceilingMs: Int, private val window: Int = 8) {
    private val samples = ArrayDeque<Long>()
    @Volatile var ms = floorMs; private set

    /** [latencyMs] of the quickest answer of a probe round, null when nobody answered. */
    @Synchronized fun observe(latencyMs: Long?) {
        ms = if (latencyMs == null) (ms * 2L).coerceAtMost(maxOf(floorMs, ceilingMs).toLong()).toInt() else {
            samples.addLast(latencyMs)
            if (samples.size > window) samples.removeFirst()
            (samples.max() * 3).coerceAtMost(ceilingMs.toLong()).coerceAtLeast(floorMs.toLong()).toInt()
        }
    }
}
