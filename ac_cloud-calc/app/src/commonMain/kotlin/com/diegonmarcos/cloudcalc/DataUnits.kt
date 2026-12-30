package com.diegonmarcos.cloudcalc

import com.ionspin.kotlin.bignum.integer.BigInteger

/** The exact factor of a declared unit (the declaration holds the text). */
val Declarations.DataUnit.factor: Dec get() = Dec(factorText)

/**
 * Convert ▸ Network / Data: data rates, data sizes and transfer time, in exact decimal arithmetic.
 * Every declared factor is a power of two times a power of ten, so a conversion between two of them
 * is a terminating decimal and is kept to its last digit (no four-decimal cut, no float). Pure, so the
 * JVM suite holds each rule; the units themselves are build.json::ui.modes[network].unit_sets.
 */
object DataUnits {
    private val THOUSANDS = Regex("""-?\d{1,3}(,\d{3})+(\.\d+)?""")
    private val SCI_HIGH = Dec("1e21")
    private val SCI_LOW = Dec("1e-12")
    private val MINUTE = Dec(60)

    /** What the user typed as a number: spaces and _ ignored, 1,000,000 grouped, a lone comma a decimal comma. Null when it is not one. */
    fun parse(text: String): Dec? {
        var t = text.trim().replace(" ", "").replace("_", "").replace(" ", "")
        if (t.isEmpty()) return null
        t = when {
            THOUSANDS.matches(t) -> t.replace(",", "")
            t.count { it == ',' } == 1 && '.' !in t -> t.replace(',', '.')
            else -> t
        }
        return runCatching { Dec(t) }.getOrNull()
    }

    /** [x] / [y], exact when it terminates. */
    fun divide(x: Dec, y: Dec): Dec = x / y

    /** [x] of [from] in [to]: through the base unit, exactly. */
    fun convert(x: Dec, from: Declarations.DataUnit, to: Declarations.DataUnit): Dec = x * from.factor / to.factor

    /** Every digit, no trailing zeros, no exponent - except past 1e21 or under 1e-12, where the digits stay but an exponent carries the size. */
    fun plain(x: Dec): String {
        val s = x.strip()
        if (s.signum() == 0) return "0"
        val a = s.abs()
        return if (a >= SCI_HIGH || a < SCI_LOW) s.toString() else s.toPlainString()
    }

    /** Seconds to move [size] of [sizeUnit] at [rate] of [rateUnit]; null when the rate is not above zero or the size is negative. */
    fun seconds(size: Dec, sizeUnit: Declarations.DataUnit, rate: Dec, rateUnit: Declarations.DataUnit): Dec? {
        if (rate.signum() <= 0 || size.signum() < 0) return null
        return size * sizeUnit.factor / (rate * rateUnit.factor)
    }

    /**
     * A duration for reading: under a second in ms (3 decimals), under a minute in s (2 decimals),
     * from a minute on d / h / min / s rounded to the second with the zero parts left out ("5 min 20 s").
     */
    fun duration(s: Dec): String {
        if (s.signum() <= 0) return "0 s"
        if (s < Dec.ONE) {
            val ms = (s * Dec(1000)).round(3)
            if (ms.signum() == 0) return "< 0.001 ms"
            if (ms < Dec(1000)) return plain(ms) + " ms"
        }
        val two = s.round(2)
        if (two < MINUTE) return plain(two) + " s"
        var rest = s.toBigInteger()
        val parts = mutableListOf<String>()
        for ((unit, len) in listOf("d" to 86_400L, "h" to 3_600L, "min" to 60L)) {
            val q = rest / BigInteger.fromLong(len)
            if (q > BigInteger.ZERO) parts += "$q $unit"
            rest %= BigInteger.fromLong(len)
        }
        if (rest > BigInteger.ZERO) parts += "$rest s"
        return parts.joinToString(" ")
    }

    /** The exact-seconds line under a duration of a minute or more ("320 s"), to the millisecond; "" below a minute. */
    fun secondsLine(s: Dec): String = if (s < MINUTE) "" else plain(s.round(3)) + " s"
}
