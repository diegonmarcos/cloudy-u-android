package com.diegonmarcos.cloudcalc

import com.diegonmarcos.fleet.platform.FleetBig

/** The decimal cuts and roundings the screens show (java.math is JVM only): exact, on the digits as written. */
object Decimals {
    /** [x] at [digits] significant digits (half up), as a plain decimal. */
    fun significant(x: Double, digits: Int): String {
        val v = FleetBig.of(x.toString())
        val length = v.unscaled.abs().toString().length
        return (if (length > digits) v.setScale(v.scale - (length - digits)) else v).toString()
    }

    /** The plain decimal [plain] cut toward zero to at most [places] decimals, trailing zeros stripped; no "-0". */
    fun cut(plain: String, places: Int): String {
        val whole = plain.substringBefore('.')
        val out = stripped(whole, plain.substringAfter('.', "").take(places))
        return if (out == "-0") "0" else out
    }

    private fun stripped(whole: String, frac: String): String = frac.trimEnd('0').let { if (it.isEmpty()) whole else "$whole.$it" }

    /**
     * The magnitude of ±[whole].[frac] rounded to [places] decimals: ceiling and floor are of the signed number ([negative]),
     * truncate is toward zero. Trailing zeros stripped.
     */
    fun round(whole: String, frac: String, negative: Boolean, places: Int, mode: Rounding.Mode): String {
        val kept = frac.take(places).padEnd(places, '0')
        val rest = frac.drop(places).any { it != '0' }
        val away = rest && when (mode) {
            Rounding.Mode.ROUND_UP -> !negative
            Rounding.Mode.ROUND_DOWN -> negative
            Rounding.Mode.TRUNCATE -> false
        }
        val digits = (whole + kept).toCharArray()
        var out = digits.concatToString()
        if (away) {
            var i = digits.size - 1
            while (i >= 0 && digits[i] == '9') digits[i--] = '0'
            out = if (i < 0) "1" + digits.concatToString() else { digits[i] = digits[i] + 1; digits.concatToString() }
        }
        val head = out.dropLast(places).trimStart('0').ifEmpty { "0" }
        return stripped(head, out.takeLast(places))
    }
}
