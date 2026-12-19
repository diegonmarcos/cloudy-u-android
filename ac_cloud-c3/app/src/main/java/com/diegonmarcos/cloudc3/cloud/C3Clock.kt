package com.diegonmarcos.cloudc3.cloud

import kotlin.time.Clock.System as ClockSystem
import kotlin.time.TimeSource

/**
 * #2207 stage B: the wall-clock texts the pages print (HH:mm, HH:mm:ss) without java.text, so they are shared with the wasm page. The platform's UTC offset
 * is installed once by the shell (Android: MainActivity, the device zone; the wasm page: the browser's); UTC until one is installed.
 */
object C3Clock {
    private val start = TimeSource.Monotonic.markNow()

    /** Wall-clock epoch millis. */
    fun nowMs(): Long = ClockSystem.now().toEpochMilliseconds()

    /** Monotonic millis since the first call (what SystemClock.uptimeMillis was used for: gaps between taps). */
    fun uptimeMs(): Long = start.elapsedNow().inWholeMilliseconds

    var offsetMs: (Long) -> Long = { 0L }

    private fun two(n: Long) = n.toString().padStart(2, '0')

    private fun secondOfDay(atMs: Long): Long = ((atMs + offsetMs(atMs)) / 1000).mod(86_400L)

    fun hm(atMs: Long): String = secondOfDay(atMs).let { two(it / 3600) + ":" + two(it % 3600 / 60) }

    fun hms(atMs: Long): String = secondOfDay(atMs).let { two(it / 3600) + ":" + two(it % 3600 / 60) + ":" + two(it % 60) }
}
