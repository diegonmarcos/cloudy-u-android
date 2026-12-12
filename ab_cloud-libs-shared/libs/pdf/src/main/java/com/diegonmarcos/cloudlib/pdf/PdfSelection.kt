package com.diegonmarcos.cloudlib.pdf

/**
 * #2059 text selection with two handles, as plain Kotlin: the page's glyphs in reading order, the glyph nearest a touch, the range
 * between two handle positions (either order) and where the handles sit. The viewer draws the handles and, on a markup button, turns
 * the range into lines with [PdfMarkup.lines].
 */
object PdfSelection {

    /** [glyphs] in reading order: lines top to bottom (a glyph joins a line within half its height of the line's centre), each left to right. */
    fun reading(glyphs: List<PdfGlyph>): List<PdfGlyph> {
        class Line(var cy: Float, var h: Float, val members: MutableList<PdfGlyph>)
        val lines = ArrayList<Line>()
        for (g in glyphs.filter { it.text.isNotBlank() }.sortedByDescending { it.cy }) {
            val line = lines.firstOrNull { kotlin.math.abs(g.cy - it.cy) <= maxOf(it.h, g.height) / 2 }
            if (line == null) lines.add(Line(g.cy, g.height, mutableListOf(g)))
            else { line.members.add(g); line.h = maxOf(line.h, g.height) }
        }
        return lines.sortedByDescending { it.cy }.flatMap { l -> l.members.sortedBy { it.x0 } }
    }

    /** The index in [ordered] of the glyph whose box is nearest [p] (inside a box is distance 0); -1 for no glyphs. */
    fun nearest(ordered: List<PdfGlyph>, p: PdfPoint): Int {
        var best = -1
        var bestD = Float.MAX_VALUE
        ordered.forEachIndexed { i, g ->
            val dx = maxOf(g.x0 - p.x, 0f, p.x - g.x1)
            val dy = maxOf(g.y0 - p.y, 0f, p.y - g.y1)
            val d = dx * dx + dy * dy
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    /** The glyphs from handle position [a] to [b] inclusive, in reading order; handles may be crossed. Out-of-range indexes are clamped. */
    fun range(ordered: List<PdfGlyph>, a: Int, b: Int): List<PdfGlyph> {
        if (ordered.isEmpty()) return emptyList()
        val lo = minOf(a, b).coerceIn(0, ordered.size - 1)
        val hi = maxOf(a, b).coerceIn(0, ordered.size - 1)
        return ordered.subList(lo, hi + 1)
    }

    /** Where the two handles are drawn: the start handle at the bottom-left of the first glyph, the end handle at the bottom-right of the last. Null for an empty selection. */
    fun handles(selected: List<PdfGlyph>): Pair<PdfPoint, PdfPoint>? {
        val first = selected.firstOrNull() ?: return null
        val last = selected.last()
        return PdfPoint(first.x0, first.y0) to PdfPoint(last.x1, last.y0)
    }
}
