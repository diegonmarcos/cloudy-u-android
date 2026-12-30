package com.diegonmarcos.cloudcalc

import com.ionspin.kotlin.bignum.integer.BigInteger

/**
 * An exact decimal on both targets (java.math is JVM only): [unscaled] x 10^-[scale], [scale] possibly negative. The slice of
 * java.math.BigDecimal the converters use, with its plain and scientific spellings.
 */
class Dec private constructor(val unscaled: BigInteger, val scale: Int) : Comparable<Dec> {
    constructor(v: Int) : this(BigInteger.fromInt(v), 0)
    constructor(text: String) : this(parse(text))
    private constructor(p: Pair<BigInteger, Int>) : this(p.first, p.second)

    operator fun plus(o: Dec): Dec = maxOf(scale, o.scale).let { Dec(at(it) + o.at(it), it) }
    operator fun minus(o: Dec): Dec = maxOf(scale, o.scale).let { Dec(at(it) - o.at(it), it) }
    operator fun times(o: Dec): Dec = Dec(unscaled * o.unscaled, scale + o.scale)
    fun abs(): Dec = if (signum() < 0) Dec(-unscaled, scale) else this
    fun signum(): Int = unscaled.compareTo(BigInteger.ZERO).coerceIn(-1, 1)
    fun pow(n: Int): Dec = (1..n).fold(ONE) { acc, _ -> acc * this }

    /** Exact when the quotient terminates, else rounded half even to 34 significant digits (DECIMAL128). */
    operator fun div(o: Dec): Dec {
        require(o.signum() != 0) { "division by zero" }
        val g = unscaled.abs().gcd(o.unscaled.abs())
        var n = unscaled / g
        var d = o.unscaled / g
        if (d < BigInteger.ZERO) { n = -n; d = -d }
        var rest = d
        var twos = 0
        var fives = 0
        while (rest % TWO == BigInteger.ZERO) { rest /= TWO; twos++ }
        while (rest % FIVE == BigInteger.ZERO) { rest /= FIVE; fives++ }
        val base = scale - o.scale
        if (rest == BigInteger.ONE) {
            val k = maxOf(twos, fives)
            return Dec(n * pow10(k) / d, base + k)
        }
        var shift = PRECISION + digits(d) - digits(n)
        if (digits(halfEven(shifted(n, shift), shifted(d, -shift))) > PRECISION) shift--
        return Dec(halfEven(shifted(n, shift), shifted(d, -shift)), base + shift).strip()
    }

    /** At [places] decimals, half up. */
    fun round(places: Int): Dec = if (places >= scale) Dec(at(places), places) else {
        val d = pow10(scale - places)
        val an = unscaled.abs()
        var q = an / d
        if ((an - q * d) * TWO >= d) q += BigInteger.ONE
        Dec(if (signum() < 0) -q else q, places)
    }

    /** At [n] significant digits, half up. */
    fun significant(n: Int): Dec = digits(unscaled).let { if (it <= n) this else round(scale - (it - n)) }

    /** No trailing zeros. */
    fun strip(): Dec {
        if (signum() == 0) return ZERO
        var u = unscaled
        var s = scale
        while (u % TEN == BigInteger.ZERO) { u /= TEN; s-- }
        return Dec(u, s)
    }

    fun toBigInteger(): BigInteger = round(0).unscaled

    fun toPlainString(): String {
        val d = unscaled.abs().toString()
        val body = when {
            scale <= 0 -> if (signum() == 0) "0" else d + "0".repeat(-scale)
            else -> d.padStart(scale + 1, '0').let { it.dropLast(scale) + "." + it.takeLast(scale) }
        }
        return if (signum() < 0) "-$body" else body
    }

    /** BigDecimal's own spelling: an exponent when the scale is negative or the value is under 1e-6. */
    override fun toString(): String {
        val d = unscaled.abs().toString()
        val adjusted = d.length - 1 - scale
        if (scale >= 0 && adjusted >= -6) return toPlainString()
        val mantissa = if (d.length == 1) d else d.take(1) + "." + d.drop(1)
        return (if (signum() < 0) "-" else "") + mantissa + "E" + (if (adjusted >= 0) "+" else "") + adjusted
    }

    fun toDouble(): Double = toString().toDouble()

    private fun at(s: Int): BigInteger = unscaled * pow10(s - scale)
    override fun compareTo(other: Dec): Int = maxOf(scale, other.scale).let { at(it).compareTo(other.at(it)) }
    override fun equals(other: Any?): Boolean = other is Dec && compareTo(other) == 0
    override fun hashCode(): Int = strip().toString().hashCode()

    companion object {
        private const val PRECISION = 34
        private val TWO = BigInteger.fromInt(2)
        private val FIVE = BigInteger.fromInt(5)
        private val TEN = BigInteger.fromInt(10)
        private val NUMBER = Regex("""([+-]?)(\d*)(?:\.(\d*))?(?:[eE]([+-]?\d{1,4}))?""")
        val ZERO = Dec(0)
        val ONE = Dec(1)

        private fun pow10(n: Int): BigInteger = BigInteger.parseString("1" + "0".repeat(n))
        private fun shifted(v: BigInteger, by: Int): BigInteger = if (by > 0) v * pow10(by) else v
        private fun digits(v: BigInteger): Int = v.abs().toString().length
        private fun halfEven(n: BigInteger, d: BigInteger): BigInteger {
            val an = n.abs()
            var q = an / d
            val twice = (an - q * d) * TWO
            if (twice > d || (twice == d && q % TWO != BigInteger.ZERO)) q += BigInteger.ONE
            return if (n < BigInteger.ZERO) -q else q
        }

        private fun parse(text: String): Pair<BigInteger, Int> {
            val m = NUMBER.matchEntire(text)
            if (m == null || (m.groupValues[2] + m.groupValues[3]).isEmpty()) throw NumberFormatException("not a decimal: $text")
            val (sign, whole, frac, exp) = m.destructured
            val v = BigInteger.parseString(whole + frac)
            return (if (sign == "-") -v else v) to frac.length - exp.ifEmpty { "0" }.toInt()
        }
    }
}
