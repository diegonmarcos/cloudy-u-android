package com.diegonmarcos.superapp.ai

import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetFmt
import java.util.Locale
import kotlin.reflect.KClass

/*
 * #2367 the few JVM names src/commonMain/kotlin uses without an import (java.lang and kotlin.jvm are default imports on Android only),
 * declared for the browser in the lib's own package, so the chat's code is one text for both targets. Nothing here is compiled into an APK.
 */

internal object System {
    fun currentTimeMillis(): Long = FleetClock.nowMs()
}

internal object Math {
    /** java.lang.Math.round: half up. */
    fun round(v: Double): Long = kotlin.math.floor(v + 0.5).toLong()
}

/** A browser has one thread: one value is one value per thread. */
internal class ThreadLocal<T> {
    private var value: T? = null
    fun get(): T? = value
    fun set(v: T?) { value = v }
}

internal annotation class Volatile

internal annotation class Synchronized

internal inline fun <R> synchronized(@Suppress("UNUSED_PARAMETER") lock: Any, block: () -> R): R = block()

internal val <T : Any> T.javaClass: KClass<out T> get() = this::class

internal fun String.format(vararg args: Any?): String = FleetFmt.format(this, *args)

/** The fleet's screens print numbers in the US locale on both targets. */
internal fun String.format(@Suppress("UNUSED_PARAMETER") locale: Locale, vararg args: Any?): String = FleetFmt.format(this, *args)
