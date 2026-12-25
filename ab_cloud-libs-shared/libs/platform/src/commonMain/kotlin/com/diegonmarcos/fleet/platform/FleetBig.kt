package com.diegonmarcos.fleet.platform

import com.ionspin.kotlin.bignum.integer.BigInteger

/**
 * #2361 an exact arbitrary-precision decimal on both targets (java.math is JVM only): [unscaled] × 10^-[scale], over a multiplatform BigInteger.
 * Plus, minus and times are exact; [div] and [setScale] round HALF_UP, as BigDecimal does with RoundingMode.HALF_UP.
 */
class FleetBig private constructor(val unscaled: BigInteger, val scale: Int) : Comparable<FleetBig> {
    operator fun plus(o: FleetBig): FleetBig = maxOf(scale, o.scale).let { s -> FleetBig(at(s) + o.at(s), s) }
    operator fun minus(o: FleetBig): FleetBig = plus(-o)
    operator fun times(o: FleetBig): FleetBig = FleetBig(unscaled * o.unscaled, scale + o.scale)
    operator fun unaryMinus(): FleetBig = FleetBig(-unscaled, scale)

    fun div(o: FleetBig, resultScale: Int): FleetBig {
        require(o.unscaled != BigInteger.ZERO) { "division by zero" }
        val shift = resultScale - scale + o.scale
        val n = if (shift >= 0) unscaled * pow10(shift) else unscaled
        val d = if (shift >= 0) o.unscaled else o.unscaled * pow10(-shift)
        return FleetBig(halfUp(n, d), resultScale)
    }

    fun setScale(n: Int): FleetBig = if (n >= scale) FleetBig(at(n), n) else FleetBig(halfUp(unscaled, pow10(scale - n)), n)

    private fun at(s: Int): BigInteger = unscaled * pow10(s - scale)

    override fun compareTo(other: FleetBig): Int = maxOf(scale, other.scale).let { at(it).compareTo(other.at(it)) }
    override fun equals(other: Any?): Boolean = other is FleetBig && compareTo(other) == 0
    override fun hashCode(): Int = toString().let { if ('.' in it) it.trimEnd('0').trimEnd('.') else it }.hashCode()

    /** Plain notation, [scale] decimals kept. */
    override fun toString(): String {
        val neg = unscaled < BigInteger.ZERO
        val digits = unscaled.abs().toString().padStart(maxOf(scale, 0) + 1, '0')
        val body = if (scale <= 0) (if (unscaled == BigInteger.ZERO) "0" else digits + "0".repeat(-scale)) else digits.dropLast(scale) + "." + digits.takeLast(scale)
        return if (neg) "-$body" else body
    }

    fun toDouble(): Double = toString().toDouble()

    companion object {
        private fun pow10(n: Int): BigInteger = BigInteger.parseString("1" + "0".repeat(n))

        private fun halfUp(n: BigInteger, d: BigInteger): BigInteger {
            val an = n.abs(); val ad = d.abs()
            var q = an / ad
            if ((an - q * ad) * BigInteger.fromInt(2) >= ad) q += BigInteger.ONE
            return if ((n < BigInteger.ZERO) != (d < BigInteger.ZERO)) -q else q
        }

        /** "-12.50", "3", "1.5E-7"; throws NumberFormatException otherwise, as BigDecimal(String) does. */
        fun of(text: String): FleetBig {
            val m = Regex("""^([+-]?)(\d*)(?:\.(\d*))?(?:[eE]([+-]?\d{1,6}))?$""").matchEntire(text.trim())
            if (m == null || (m.groupValues[2] + m.groupValues[3]).isEmpty()) throw NumberFormatException("not a decimal: $text")
            val (sign, whole, frac, exp) = m.destructured
            var v = BigInteger.parseString(whole + frac)
            if (sign == "-") v = -v
            val scale = frac.length - (exp.ifEmpty { "0" }.toInt())
            return if (scale < 0) FleetBig(v * pow10(-scale), 0) else FleetBig(v, scale)
        }

        fun of(v: Long): FleetBig = FleetBig(BigInteger.fromLong(v), 0)
    }
}
