package com.diegonmarcos.cloudtoolssmallllms.core

import java.math.BigDecimal
import java.math.MathContext
import java.util.Locale

// #2353 what src/commonMain reaches the JVM for; the browser twins are in src/wasmJsMain.

/** One value per thread. */
internal class PerThread<T : Any> {
    private val cell = ThreadLocal<T?>()
    fun get(): T? = cell.get()
    fun set(value: T) = cell.set(value)
}

/** [v] without trailing zeros and without an exponent. */
internal fun plainDecimal(v: Double): String = BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()

/** [x] with four decimals. */
internal fun fixed4(x: Double): String = String.format(Locale.ROOT, "%.4f", x)

/** [x] to three significant figures, plain. */
internal fun threeFigures(x: Double): String = BigDecimal(x).round(MathContext(3)).stripTrailingZeros().toPlainString()
