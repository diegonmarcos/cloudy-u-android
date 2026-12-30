package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.fleetFormat
import com.ionspin.kotlin.bignum.integer.BigInteger
import kotlin.math.abs
import kotlin.math.roundToLong

/*
 * #2490 the number texts of the app's java calls, one answer on Android and in the browser (FinNumParityTest holds them against the JDK):
 * [finFmt] is String.format(Locale.US, ...), [finFixedExact] is BigDecimal(v).setScale(n, HALF_UP).toPlainString().
 */

/**
 * The shortest decimal form of |v| (finite) as its digits and the count of digits before the point (may be negative). Computed here from the bits
 * (Burger and Dybvig), never from Double.toString, which Kotlin/Wasm prints its own way.
 */
private fun shortest(v: Double): Pair<String, Int> {
    val bits = abs(v).toRawBits()
    val e = (bits ushr 52).toInt()
    val fraction = bits and 0xfffffffffffffL
    val f = if (e == 0) fraction else fraction or (1L shl 52)
    if (f == 0L) return "" to 1
    val power = (if (e == 0) 1 else e) - 1075
    // v = r / s; up and down are half the gap to the neighbouring doubles (the lower gap is half as wide at a power of two).
    val edge = if (e > 1 && fraction == 0L) 1 else 0
    var r = BigInteger.fromLong(f) shl (maxOf(power, 0) + 1 + edge)
    var s = BigInteger.ONE shl (maxOf(-power, 0) + 1 + edge)
    var up = BigInteger.ONE shl (maxOf(power, 0) + edge)
    var down = BigInteger.ONE shl maxOf(power, 0)
    val even = f and 1L == 0L
    fun over(x: BigInteger, y: BigInteger) = if (even) x >= y else x > y
    var point = 0
    while (over(r + up, s)) { s *= BigInteger.TEN; point++ }
    while (!over((r + up) * BigInteger.TEN, s)) { r *= BigInteger.TEN; up *= BigInteger.TEN; down *= BigInteger.TEN; point-- }
    val digits = StringBuilder()
    while (true) {
        r *= BigInteger.TEN; up *= BigInteger.TEN; down *= BigInteger.TEN
        val d = r / s
        r -= d * s
        val low = if (even) r <= down else r < down
        val high = over(r + up, s)
        var digit = d.toString()[0] - '0'
        if (high && (!low || r + r >= s)) digit++
        digits.append(digit)
        if (low || high) return digits.toString() to point
    }
}

/** [digits] cut to its first [keep] digits, rounded half up on the next one; a carry gives one digit more. */
private fun roundUp(digits: String, keep: Int): String {
    if (keep < 0) return ""
    val head = StringBuilder(digits.take(keep).padEnd(keep, '0'))
    if (digits.length <= keep || digits[keep] < '5') return head.toString()
    var i = head.length - 1
    while (i >= 0 && head[i] == '9') { head[i] = '0'; i-- }
    if (i < 0) head.insert(0, '1') else head[i] = head[i] + 1
    return head.toString()
}

private fun negative(v: Double): Boolean = v < 0 || (v == 0.0 && 1.0 / v < 0)

private fun nonFinite(v: Double): String = if (v.isNaN()) "NaN" else if (v > 0) "Infinity" else "-Infinity"

/** java's `%.[n]f`: HALF_UP on the shortest decimal form (not on the binary value). */
private fun javaFixed(v: Double, n: Int): String {
    if (!v.isFinite()) return nonFinite(v)
    val (digits, point) = shortest(v)
    val scaled = if (digits.isEmpty()) "" else roundUp(digits, point + n)
    val padded = scaled.padStart(n + 1, '0')
    val body = padded.dropLast(n) + if (n > 0) "." + padded.takeLast(n) else ""
    return if (negative(v)) "-$body" else body
}

/** java's `%.[n]e`. */
private fun javaScientific(v: Double, n: Int): String {
    if (!v.isFinite()) return nonFinite(v)
    val (digits, point) = shortest(v)
    var exponent = if (digits.isEmpty()) 0 else point - 1
    var m = if (digits.isEmpty()) "".padEnd(n + 1, '0') else roundUp(digits, n + 1)
    if (m.length > n + 1) { m = m.dropLast(1); exponent++ }
    val body = m.take(1) + (if (n > 0) "." + m.drop(1) else "") + "e" + (if (exponent < 0) "-" else "+") + abs(exponent).toString().padStart(2, '0')
    return if (negative(v)) "-$body" else body
}

/** Commas every three digits of the whole part of a fixed text. */
internal fun finGroup(t: String): String {
    val start = if (t.startsWith("-") || t.startsWith("+")) 1 else 0
    val end = t.indexOf('.').let { if (it < 0) t.length else it }
    val whole = t.substring(start, end)
    if (!whole.all { it.isDigit() }) return t
    val out = StringBuilder()
    whole.forEachIndexed { i, c -> if (i > 0 && (whole.length - i) % 3 == 0) out.append(','); out.append(c) }
    return t.substring(0, start) + out + t.substring(end)
}

private val SPEC = Regex("""%([-+,0]*)(\d+)?(?:\.(\d+))?([sdfex%])""")

/** String.format(Locale.US, [pattern], ...) for the conversions the app uses: %s %d %x %.Nf %.Ne %% with the flags - + , 0 and a width. */
fun finFmt(pattern: String, vararg args: Any?): String {
    var next = 0
    return SPEC.replace(pattern) { m ->
        val (flags, width, precision, conv) = m.destructured
        if (conv == "%") return@replace "%"
        val a = args[next++]
        if (conv != "f" && conv != "e") return@replace m.value.fleetFormat(a)
        val v = (a as Number).toDouble()
        var body = if (conv == "f") javaFixed(v, precision.ifEmpty { "6" }.toInt()) else javaScientific(v, precision.ifEmpty { "6" }.toInt())
        if (',' in flags) body = finGroup(body)
        if ('+' in flags && !negative(v) && !v.isNaN()) body = "+$body"
        val w = width.ifEmpty { "0" }.toInt()
        when {
            body.length >= w -> body
            '-' in flags -> body.padEnd(w)
            '0' in flags -> (if (body[0] == '-' || body[0] == '+') 1 else 0).let { s -> body.take(s) + body.drop(s).padStart(w - s, '0') }
            else -> body.padStart(w)
        }
    }
}

/** BigDecimal([v]).setScale([n], HALF_UP).toPlainString(): rounded on the double's exact binary value (5.525 is "5.52"). [v] is finite. */
fun finFixedExact(v: Double, n: Int): String {
    val bits = abs(v).toRawBits()
    val e = (bits ushr 52).toInt()
    val fraction = bits and 0xfffffffffffffL
    val mantissa = if (e == 0) fraction else fraction or (1L shl 52)
    val power = (if (e == 0) 1 else e) - 1075
    var scaled = BigInteger.fromLong(mantissa)
    repeat(n) { scaled *= BigInteger.TEN }
    val rounded = if (power >= 0) {
        scaled shl power
    } else {
        // half up: add half of the divisor, then cut.
        (scaled + (BigInteger.ONE shl (-power - 1))) shr -power
    }
    val digits = rounded.toString().padStart(n + 1, '0')
    val body = digits.dropLast(n) + if (n > 0) "." + digits.takeLast(n) else ""
    return if (v < 0 && rounded != BigInteger.ZERO) "-$body" else body
}

/** java.lang.Math.round: half up, and 0 for NaN (roundToLong throws there). */
fun javaRound(v: Double): Long = if (v.isNaN()) 0L else v.roundToLong()
