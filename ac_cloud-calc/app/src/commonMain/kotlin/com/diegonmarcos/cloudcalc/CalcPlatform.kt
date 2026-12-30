package com.diegonmarcos.cloudcalc

/** The device's short date and time of [atMs], with seconds when [seconds]. */
internal expect fun calcDateTime(atMs: Long, seconds: Boolean): String

/** [x] at 6 significant digits, as C's %.6g writes it. */
internal expect fun calcSig6(x: Double): String

/** [s] lower-cased with accents and diacritics removed, for search. */
internal expect fun calcFold(s: String): String

/** [block] while holding [lock] (the browser has one thread). */
internal expect fun <T> calcLocked(lock: Any, block: () -> T): T
