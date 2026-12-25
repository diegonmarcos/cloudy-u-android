package com.diegonmarcos.cloudcalc.num

/**
 * String.format(Locale.ROOT, this, ...) on both targets, for the conversions the logic modules use: %s %d %f %g %x %X %%, the flags
 * ',' '+' '-' '0', width and precision. Anything else throws, so a pattern the targets would print differently never ships.
 */
fun String.fmt(vararg args: Any?): String {
    var next = 0
    return SPEC.replace(this) { m ->
        val (flags, widthText, precisionText, conv) = m.destructured
        if (conv == "%") return@replace "%"
        val a = args[next++]
        val precision = precisionText.toIntOrNull()
        var body = when (conv) {
            "s" -> a.toString()
            "d" -> (a as Number).toLong().toString().let { if (',' in flags) group(it) else it }
            "x", "X" -> {
                val hex = if (a is Long) a.toULong().toString(16) else (a as Int).toUInt().toString(16)
                if (conv == "X") hex.uppercase() else hex
            }
            "f" -> fixed(a as Double, precision ?: 6).let { if (',' in flags) group(it) else it }
            "g" -> general(a as Double, precision ?: 6)
            else -> throw IllegalArgumentException("format %$conv")
        }
        if ('+' in flags && !body.startsWith("-")) body = "+$body"
        val width = widthText.toIntOrNull() ?: 0
        if (body.length >= width) body
        else if ('-' in flags) body.padEnd(width)
        else if ('0' in flags) {
            val sign = if (body.startsWith("-") || body.startsWith("+")) body.take(1) else ""
            sign + body.drop(sign.length).padStart(width - sign.length, '0')
        } else body.padStart(width)
    }
}

private val SPEC = Regex("""%([-+0,]*)(\d*)(?:\.(\d+))?([a-zA-Z%])""")

/** "," every three integer digits of a printed number. */
private fun group(t: String): String {
    val neg = t.startsWith("-")
    val whole = t.removePrefix("-").substringBefore('.')
    val frac = if ('.' in t) "." + t.substringAfter('.') else ""
    return (if (neg) "-" else "") + whole.reversed().chunked(3).joinToString(",").reversed() + frac
}

private fun sign(v: Double) = if (v < 0 || (v == 0.0 && 1.0 / v < 0)) "-" else ""

/** %.[n]f: HALF_UP on the shortest decimal form, as java.util.Formatter rounds. */
private fun fixed(v: Double, n: Int): String {
    if (v.isNaN()) return "NaN"
    if (v.isInfinite()) return if (v > 0) "Infinity" else "-Infinity"
    return sign(v) + Dec.shortest(v).abs().setScale(n).toPlainString()
}

/** %.[p]g as java.util.Formatter: fixed while 1e-4 <= rounded < 1e[p], else d.ddde+XX; zeros are kept. */
private fun general(v: Double, p0: Int): String {
    if (v.isNaN() || v.isInfinite()) return fixed(v, 0)
    val p = if (p0 == 0) 1 else p0
    if (v == 0.0) return fixed(v, p - 1)
    val r = Dec.shortest(v).abs().round(p)
    val x = r.digits.length - 1 - r.scale
    if (x >= -4 && x < p) return sign(v) + r.setScale(p - 1 - x).toPlainString()
    val d = r.digits.take(p).padEnd(p, '0')
    val mantissa = d.take(1) + (if (p > 1) "." + d.drop(1) else "")
    return sign(v) + mantissa + "e" + (if (x < 0) "-" else "+") + kotlin.math.abs(x).toString().padStart(2, '0')
}
