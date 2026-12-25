package com.diegonmarcos.fleet.platform

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

/** #2361 the separators of a printed amount. */
class FleetLocale(val group: Char, val decimal: Char, val symbolFirst: Boolean) {
    companion object {
        val US = FleetLocale(',', '.', true)
        val DE = FleetLocale('.', ',', false)
    }
}

/**
 * #2216 S4 the number texts the pages print without String.format / java.util.Locale, promoted from Cloud C3 C3Fmt (#2207 stage B): java's `%.Nf`
 * rounding (HALF_UP on the printed digits) and `%,d` grouping, in the US locale. [format] is `String.format(Locale.ROOT, ...)` for the conversions the
 * fleet's screens use (%s %d %f %.Nf %,d %x %X %c %b %% %n, positional %1$s, width and the '-' '0' ',' '+' flags); any other conversion throws, so a pattern
 * the two targets would print differently never ships silently. `String.format` itself cannot be shimmed for the browser (Kotlin resolves it without an
 * import), so screen code calls [fleetFormat], which is this on both targets.
 */
object FleetFmt {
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

    /** A grouped number with [decimals] places in [locale] (what NumberFormat.getNumberInstance printed with fixed fraction digits). */
    fun number(v: Double, decimals: Int, locale: FleetLocale = FleetLocale.US): String {
        if (v.isNaN() || v.isInfinite()) return fixed(v, decimals)
        val t = fixed(v, decimals)
        val whole = grouped(t.removePrefix("-").substringBefore('.').toLong()).replace(',', locale.group)
        val frac = t.substringAfter('.', "")
        val zero = t.all { it == '-' || it == '0' || it == '.' }
        return (if (t.startsWith("-") && !zero) "-" else "") + whole + (if (frac.isEmpty()) "" else "${locale.decimal}$frac")
    }

    /** An amount with its currency [symbol], before the number (US, GB) or after it (DE). */
    fun currency(v: Double, symbol: String, decimals: Int = 2, locale: FleetLocale = FleetLocale.US): String {
        val n = number(v, decimals, locale)
        val sign = if (n.startsWith("-")) "-" else ""
        val body = n.removePrefix("-")
        return if (locale.symbolFirst) "$sign$symbol$body" else "$sign$body $symbol"
    }

    /** A fraction as a percentage: 0.1234 with one decimal is "12.3%". */
    fun percent(fraction: Double, decimals: Int = 0, locale: FleetLocale = FleetLocale.US): String = number(fraction * 100, decimals, locale) + "%"

    private val SPEC = Regex("""%(\d+\$)?([-#+ 0,(]*)(\d+)?(\.\d+)?([a-zA-Z%])""")

    fun format(pattern: String, vararg args: Any?): String {
        val out = StringBuilder()
        var last = 0
        var next = 0
        for (m in SPEC.findAll(pattern)) {
            out.append(pattern, last, m.range.first)
            last = m.range.last + 1
            val conv = m.groupValues[5]
            if (conv == "%") { out.append('%'); continue }
            if (conv == "n") { out.append('\n'); continue }
            val idx = m.groupValues[1].takeIf { it.isNotEmpty() }?.dropLast(1)?.toInt()?.minus(1) ?: next++
            require(idx in args.indices) { "format '$pattern': no argument ${idx + 1}" }
            val flags = m.groupValues[2]
            val width = m.groupValues[3].toIntOrNull() ?: 0
            val precision = m.groupValues[4].takeIf { it.isNotEmpty() }?.drop(1)?.toInt()
            val a = args[idx]
            var body = when (conv) {
                "s", "S" -> (if (precision != null) a.toString().take(precision) else a.toString()).let { if (conv == "S") it.uppercase() else it }
                "d" -> integral(a, conv).let { v -> if (',' in flags) grouped(v) else v.toString() }
                "x", "X" -> hex(a, conv).let { if (conv == "X") it.uppercase() else it }
                "f" -> fixed(number(a, conv), precision ?: 6).let { t -> if (',' in flags) groupFixed(t) else t }
                "c" -> when (a) { is Char -> a.toString(); is Int -> a.toChar().toString(); else -> throw IllegalArgumentException("format %c: $a") }
                "b", "B" -> (a != null && (a !is Boolean || a)).toString().let { if (conv == "B") it.uppercase() else it }
                else -> throw IllegalArgumentException("format '$pattern': %$conv is not one the fleet's screens use (FleetFmt)")
            }
            if ('+' in flags && conv in setOf("d", "f") && !body.startsWith("-")) body = "+$body"
            if (body.length < width) {
                body = when {
                    '-' in flags -> body.padEnd(width)
                    '0' in flags && conv in setOf("d", "f", "x", "X") -> {
                        val sign = if (body.startsWith("-") || body.startsWith("+")) body.take(1) else ""
                        sign + body.drop(sign.length).padStart(width - sign.length, '0')
                    }
                    else -> body.padStart(width)
                }
            }
            out.append(body)
        }
        out.append(pattern, last, pattern.length)
        return out.toString()
    }

    private fun integral(a: Any?, c: String): Long = when (a) {
        is Long -> a; is Int -> a.toLong(); is Short -> a.toLong(); is Byte -> a.toLong()
        else -> throw IllegalArgumentException("format %$c needs an integer, got ${a?.let { it::class.simpleName }}")
    }

    /** java's %x: the two's complement of the argument's own width for a negative value. */
    private fun hex(a: Any?, c: String): String = when (a) {
        is Int -> a.toUInt().toString(16); is Short -> a.toUShort().toString(16); is Byte -> a.toUByte().toString(16)
        is Long -> a.toULong().toString(16)
        else -> throw IllegalArgumentException("format %$c needs an integer, got ${a?.let { it::class.simpleName }}")
    }

    private fun number(a: Any?, c: String): Double = when (a) {
        is Double -> a; is Float -> a.toDouble()
        else -> throw IllegalArgumentException("format %$c needs a floating point number, got ${a?.let { it::class.simpleName }}")
    }

    private fun groupFixed(t: String): String {
        val neg = t.startsWith("-")
        val whole = t.removePrefix("-").substringBefore('.')
        val frac = t.substringAfter('.', "")
        return (if (neg) "-" else "") + grouped(whole.toLong()).removePrefix("-") + (if (frac.isNotEmpty()) ".$frac" else "")
    }
}

/** `String.format(Locale.ROOT, ...)` on both targets ([FleetFmt.format]); the scripted rename of `.format(` lands here (#2216 S3). */
fun String.fleetFormat(vararg args: Any?): String = FleetFmt.format(this, *args)
