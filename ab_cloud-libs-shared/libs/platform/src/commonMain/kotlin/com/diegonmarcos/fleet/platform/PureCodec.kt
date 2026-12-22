package com.diegonmarcos.fleet.platform

/**
 * #2216 S4, promoted unchanged from Cloud C3 PureCodec (#2207): the three things the shared (wasm-compiled) files used java.net and java.time for, in plain Kotlin: percent-encoding the way java.net.URLEncoder / URLDecoder do it
 * (UTF-8; a space is '+'; A-Z a-z 0-9 . - * _ stay), ISO dates as epoch days, and an epoch millisecond as "yyyy-MM-dd HH:mm" UTC.
 */
object PureCodec {
    private const val HEX = "0123456789ABCDEF"

    fun encode(s: String): String {
        val sb = StringBuilder()
        for (b in s.encodeToByteArray()) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            when {
                ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '.' || ch == '-' || ch == '*' || ch == '_' -> sb.append(ch)
                ch == ' ' -> sb.append('+')
                else -> sb.append('%').append(HEX[c shr 4]).append(HEX[c and 15])
            }
        }
        return sb.toString()
    }

    /** Throws IllegalArgumentException on a malformed escape, as URLDecoder does (callers wrap it in runCatching). */
    fun decode(s: String): String {
        val out = ArrayList<Byte>(s.length)
        var i = 0
        while (i < s.length) {
            when (val ch = s[i]) {
                '+' -> { out.add(' '.code.toByte()); i++ }
                '%' -> {
                    require(i + 2 <= s.length - 1) { "incomplete escape" }
                    val hi = HEX.indexOf(s[i + 1].uppercaseChar()); val lo = HEX.indexOf(s[i + 2].uppercaseChar())
                    require(hi >= 0 && lo >= 0) { "bad escape" }
                    out.add(((hi shl 4) or lo).toByte()); i += 3
                }
                else -> { out.addAll(ch.toString().encodeToByteArray().toList()); i++ }
            }
        }
        return out.toByteArray().decodeToString()
    }

    /** Days since 1970-01-01 of a proleptic Gregorian date. */
    fun epochDay(y: Int, m: Int, d: Int): Long {
        val yy = (if (m <= 2) y - 1 else y).toLong()
        val era = (if (yy >= 0) yy else yy - 399) / 400
        val yoe = yy - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    private fun leap(y: Int) = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0
    private val MONTH_DAYS = intArrayOf(31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)

    /** "yyyy-MM-dd" (strict ISO, a real calendar date) as epoch days, else null. */
    fun parseIsoDate(date: String): Long? {
        val m = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(date) ?: return null
        val y = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt(); val d = m.groupValues[3].toInt()
        if (mo !in 1..12) return null
        val max = if (mo == 2 && leap(y)) 29 else MONTH_DAYS[mo - 1]
        return if (d in 1..max) epochDay(y, mo, d) else null
    }

    /** An epoch millisecond as "yyyy-MM-dd HH:mm" (UTC). */
    fun isoMinute(epochMs: Long): String {
        val days = epochMs.floorDiv(86_400_000L)
        val minOfDay = (epochMs.mod(86_400_000L) / 60_000L).toInt()
        val z = days + 719468
        val era = (if (z >= 0) z else z - 146096) / 146097
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val y = (yoe + era * 400 + (if (m <= 2) 1 else 0)).toInt()
        fun p2(n: Int) = n.toString().padStart(2, '0')
        return "${y.toString().padStart(4, '0')}-${p2(m)}-${p2(d)} ${p2(minOfDay / 60)}:${p2(minOfDay % 60)}"
    }
}

/** #2207 java.util.TreeMap-free `toSortedMap()`: the entries in key order (insertion order of a LinkedHashMap), usable on the wasm page. */
fun <K : Comparable<K>, V> Map<K, V>.sortedByKey(): Map<K, V> = keys.sorted().associateWith { getValue(it) }
