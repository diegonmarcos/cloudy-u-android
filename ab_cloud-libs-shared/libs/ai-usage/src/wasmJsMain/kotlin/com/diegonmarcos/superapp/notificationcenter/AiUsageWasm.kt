package com.diegonmarcos.superapp.notificationcenter

@JsFun("(v, n) => v.toFixed(n)")
private external fun jsFixed(v: Double, n: Int): String

internal actual fun usageFixed(v: Double, n: Int): String = jsFixed(v, n)
