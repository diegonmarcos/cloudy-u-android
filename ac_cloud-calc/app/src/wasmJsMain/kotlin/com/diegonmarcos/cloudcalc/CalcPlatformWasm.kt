package com.diegonmarcos.cloudcalc

@JsFun("(t, s) => new Date(t).toLocaleString(undefined, { dateStyle: 'short', timeStyle: s ? 'medium' : 'short' })")
private external fun jsDateTime(atMs: Double, seconds: Boolean): String

@JsFun("(x) => x.toPrecision(6)")
private external fun jsSig6(x: Double): String

@JsFun("(s) => s.normalize('NFD').replace(/\\p{Mn}+/gu, '').toLowerCase()")
private external fun jsFold(s: String): String

internal actual fun calcDateTime(atMs: Long, seconds: Boolean): String = jsDateTime(atMs.toDouble(), seconds)
internal actual fun calcSig6(x: Double): String = jsSig6(x)
internal actual fun calcFold(s: String): String = jsFold(s)
internal actual fun <T> calcLocked(lock: Any, block: () -> T): T = block()
