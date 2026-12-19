package com.diegonmarcos.cloudc3.cloud

/**
 * #2207 stage B: the wall-clock texts the pages print (HH:mm, HH:mm:ss) without java.text, so they are shared with the wasm page. The platform's UTC offset
 * is installed once by the shell (Android: MainActivity, the device zone; the wasm page: the browser's); UTC until one is installed.
 */
object C3Clock {
    var offsetMs: (Long) -> Long = { 0L }

    private fun two(n: Long) = n.toString().padStart(2, '0')

    private fun secondOfDay(atMs: Long): Long = ((atMs + offsetMs(atMs)) / 1000).mod(86_400L)

    fun hm(atMs: Long): String = secondOfDay(atMs).let { two(it / 3600) + ":" + two(it % 3600 / 60) }

    fun hms(atMs: Long): String = secondOfDay(atMs).let { two(it / 3600) + ":" + two(it % 3600 / 60) + ":" + two(it % 60) }
}
