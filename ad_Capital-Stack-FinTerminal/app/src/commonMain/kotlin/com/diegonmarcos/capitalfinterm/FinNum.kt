package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.fleetFormat
import com.ionspin.kotlin.bignum.integer.BigInteger
import kotlin.math.abs

/*
 * #2490 the number texts of the app's java calls, one answer on Android and in the browser (FinNumParityTest holds them against the JDK):
 * [finFmt] is String.format(Locale.US, ...), [finFixedExact] is BigDecimal(v).setScale(n, HALF_UP).toPlainString().
 */

/** The shortest decimal form of |v| as its digits and the count of digits before the point (may be negative). */
private fun shortest(v: Double): Pair<String, Int> {
    val s = abs(v).toString()
    val e = s.indexOfAny(charArrayOf('e', 'E'))
    val mantissa = if (e < 0) s else s.substring(0, e)
    val exponent = if (e < 0) 0 else s.substring(e + 1).toInt()
    val dot = mantissa.indexOf('.')
    val whole = if (dot < 0) mantissa else mantissa.substring(0, dot)
    val digits = whole + if (dot < 0) "" else mantissa.substring(dot + 1)
    val zeros = digits.indexOfFirst { it != '0' }.let { if (it < 0) digits.length else it }
    return digits.substring(zeros) to whole.length - zeros + exponent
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
