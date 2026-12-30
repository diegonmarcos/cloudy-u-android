package com.diegonmarcos.cloudcalc

import java.text.DateFormat
import java.text.Normalizer
import java.util.Date

internal actual fun calcDateTime(atMs: Long, seconds: Boolean): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, if (seconds) DateFormat.MEDIUM else DateFormat.SHORT).format(Date(atMs))

internal actual fun calcSig6(x: Double): String = "%.6g".format(x)

internal actual fun calcFold(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

internal actual fun <T> calcLocked(lock: Any, block: () -> T): T = synchronized(lock, block)
