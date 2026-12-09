package com.diegonmarcos.cloudlib.pdf

/**
 * #2059 page ranges as a person types them: "1-3, 5, 8-" (1-based, inclusive; an open end runs to the last page). [parse] gives
 * 0-based ranges, or null when any part is malformed or outside 1..[pageCount], so a bad entry is refused instead of guessed.
 */
object PdfRanges {
    fun parse(text: String, pageCount: Int): List<IntRange>? {
        if (pageCount < 1) return null
        val parts = text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        val out = ArrayList<IntRange>()
        for (part in parts) {
            val bits = part.split('-').map { it.trim() }
            val range = when (bits.size) {
                1 -> bits[0].toIntOrNull()?.let { it..it }
                2 -> {
                    val a = bits[0].ifEmpty { "1" }.toIntOrNull()
                    val b = bits[1].ifEmpty { pageCount.toString() }.toIntOrNull()
                    if (a != null && b != null) a..b else null
                }
                else -> null
            } ?: return null
            if (range.first < 1 || range.last > pageCount || range.first > range.last) return null
            out += (range.first - 1)..(range.last - 1)
        }
        return out
    }

    /** Every page on its own: the ranges of a split into single pages. */
    fun everyPage(pageCount: Int): List<IntRange> = (0 until pageCount).map { it..it }

    /** A file name for part [index] (0-based) of [base]: "report-part2-pages3-5.pdf". */
    fun partName(base: String, index: Int, range: IntRange): String {
        val stem = base.removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "document" }
        val pages = if (range.first == range.last) "page${range.first + 1}" else "pages${range.first + 1}-${range.last + 1}"
        return "$stem-part${index + 1}-$pages.pdf"
    }
}
