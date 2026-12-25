package com.diegonmarcos.cloudcalc.num

import com.ionspin.kotlin.bignum.integer.BigInteger
import kotlin.math.abs

/**
 * An exact decimal, value = (-1 if [neg]) × [digits] × 10^-[scale]: the slice of java.math.BigDecimal the logic modules use, on both
 * targets. Every rounding is HALF_UP. [digits] carries no leading zero ("0" is zero).
 */
data class Dec(val neg: Boolean, val digits: String, val scale: Int) {
    val isZero: Boolean get() = digits == "0"
    val signum: Int get() = if (isZero) 0 else if (neg) -1 else 1

    fun abs(): Dec = copy(neg = false)

    fun movePointRight(n: Int): Dec = copy(scale = scale - n).let { if (it.scale < 0) it.setScale(0) else it }

    /** BigDecimal.setScale(n, HALF_UP). */
    fun setScale(n: Int): Dec {
        if (n >= scale) return copy(digits = if (isZero) "0" else digits + "0".repeat(n - scale), scale = n)
        val drop = scale - n
        val padded = digits.padStart(drop + 1, '0')
        var kept = padded.dropLast(drop)
        if (padded[padded.length - drop] >= '5') kept = increment(kept)
        return copy(digits = kept.trimStart('0').ifEmpty { "0" }, scale = n)
    }

    /** BigDecimal.round(MathContext(p, HALF_UP)): at most [p] significant digits. */
    fun round(p: Int): Dec {
        if (digits.length <= p) return this
        val r = setScale(scale - (digits.length - p))
        return if (r.digits.length > p) r.copy(digits = r.digits.dropLast(1), scale = r.scale - 1) else r
    }

    fun stripTrailingZeros(): Dec {
        if (isZero) return copy(scale = 0)
        val t = digits.trimEnd('0')
        return copy(digits = t, scale = scale - (digits.length - t.length))
    }

    fun toPlainString(): String {
        val sign = if (signum < 0) "-" else ""
        if (scale <= 0) return sign + if (isZero) "0" else digits + "0".repeat(-scale)
        val d = digits.padStart(scale + 1, '0')
        return sign + d.dropLast(scale) + "." + d.takeLast(scale)
    }

    /** BigDecimal.toString(): scientific below 1e-6 and whenever the scale is negative. */
    override fun toString(): String {
        val adjusted = digits.length - 1 - scale
        if (scale >= 0 && adjusted >= -6) return toPlainString()
        val sign = if (signum < 0) "-" else ""
        return sign + digits.take(1) + (if (digits.length > 1) "." + digits.drop(1) else "") + "E" + (if (adjusted >= 0) "+" else "") + adjusted
    }

    fun toDouble(): Double = toString().toDouble()

    companion object {
        val ZERO = Dec(false, "0", 0)

        private fun increment(s: String): String {
            val c = s.toCharArray()
            var i = c.size - 1
            while (i >= 0) {
                if (c[i] != '9') { c[i] = c[i] + 1; return c.concatToString() }
                c[i] = '0'; i--
            }
            return "1" + c.concatToString()
        }

        /** BigDecimal.valueOf(v): the shortest decimal form of a finite [v]. */
        fun shortest(v: Double): Dec {
            require(!v.isNaN() && !v.isInfinite()) { "not a finite number: $v" }
            val t = abs(v).toString()
            val mantissa = t.substringBefore('E').substringBefore('e')
            val exp = t.substringAfter('E', t.substringAfter('e', "0")).toInt()
            val whole = mantissa.substringBefore('.')
            val frac = mantissa.substringAfter('.', "").trimEnd('0')
            val digits = (whole + frac).trimStart('0').ifEmpty { "0" }
            return Dec(v < 0, digits, if (digits == "0") 0 else frac.length - exp)
        }

        /** BigDecimal(v): the exact binary value of a finite [v]. */
        fun exact(v: Double): Dec {
            require(!v.isNaN() && !v.isInfinite()) { "not a finite number: $v" }
            val bits = v.toRawBits()
            val e = ((bits shr 52) and 0x7ffL).toInt()
            var m = bits and 0xfffffffffffffL
            if (e != 0) m = m or (1L shl 52)
            var x = if (e == 0) -1074 else e - 1075
            if (m == 0L) return ZERO
            while (m and 1L == 0L && x < 0) { m = m shr 1; x++ }
            val b = BigInteger.fromLong(m)
            return if (x >= 0) Dec(v < 0, (b shl x).toString(), 0)
            else Dec(v < 0, (b * BigInteger.fromInt(5).pow(-x)).toString(), -x)
        }
    }
}
