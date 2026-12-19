package com.diegonmarcos.cloudc3.cloud

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

/**
 * #2207 stage B: the number texts the pages print without String.format / java.util.Locale (so they are shared with the wasm page), with the rounding java's
 * `%.Nf` uses (HALF_UP on the printed digits) and `%,d` grouping, in the US locale.
 */
object C3Fmt {
    /** `%.[n]f` (US locale). */
    fun fixed(v: Double, n: Int): String {
        if (v.isNaN()) return "NaN"
        if (v.isInfinite()) return if (v > 0) "Infinity" else "-Infinity"
        val scale = 10.0.pow(n)
        val r = floor(abs(v) * scale + 0.5).toLong()
        val neg = v < 0 || (v == 0.0 && 1.0 / v < 0)
        val digits = r.toString().padStart(n + 1, '0')
        val whole = digits.dropLast(n)
        val frac = digits.takeLast(n)
        return (if (neg) "-" else "") + whole + (if (n > 0) ".$frac" else "")
    }

    /** `%,d`. */
    fun grouped(v: Long): String {
        val s = abs(v).toString()
        val out = StringBuilder()
        s.forEachIndexed { i, c -> if (i > 0 && (s.length - i) % 3 == 0) out.append(','); out.append(c) }
        return (if (v < 0) "-" else "") + out
    }
}
