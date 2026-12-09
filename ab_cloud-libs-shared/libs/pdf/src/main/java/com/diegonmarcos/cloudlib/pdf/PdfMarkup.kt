package com.diegonmarcos.cloudlib.pdf

import java.util.Locale

/** #2059 one glyph of page text in PDF user space (y up): its box and the character(s) it draws. */
data class PdfGlyph(val text: String, val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    val cx: Float get() = (x0 + x1) / 2
    val cy: Float get() = (y0 + y1) / 2
    val height: Float get() = y1 - y0
}

/** One marked line: the box the annotation's quad covers and the text under it. */
data class PdfLineBox(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val text: String)

/** The three text markups, their PDF subtype and default colour (0xRRGGBB). */
enum class PdfMarkupKind(val subtype: String, val defaultRgb: Int) {
    Highlight("Highlight", 0xFFEB3B),
    Underline("Underline", 0x1976D2),
    StrikeOut("StrikeOut", 0xD32F2F),
}

/**
 * #2059 text markup on a selection, as plain Kotlin (no PdfBox, no Android): which glyphs a dragged rectangle selects, how they
 * group into lines, the QuadPoints a viewer reads, and the appearance stream that draws the mark in any viewer.
 */
object PdfMarkup {

    /** The glyphs whose centre lies in the rectangle spanned by [a] and [b] (either corner order), in reading order. */
    fun select(glyphs: List<PdfGlyph>, a: PdfPoint, b: PdfPoint): List<PdfGlyph> {
        val left = minOf(a.x, b.x); val right = maxOf(a.x, b.x)
        val bottom = minOf(a.y, b.y); val top = maxOf(a.y, b.y)
        return glyphs.filter { it.text.isNotBlank() && it.cx in left..right && it.cy in bottom..top }
    }

    /**
     * Groups [selected] into lines: a glyph joins a line when its centre is within half the line's height of the line's centre.
     * Lines come top to bottom, glyphs left to right; a gap wider than a quarter of the height reads as a space.
     */
    fun lines(selected: List<PdfGlyph>): List<PdfLineBox> {
        val groups = ArrayList<MutableList<PdfGlyph>>()
        for (g in selected.sortedByDescending { it.cy }) {
            val line = groups.firstOrNull { l ->
                val y0 = l.minOf { it.y0 }; val y1 = l.maxOf { it.y1 }
                kotlin.math.abs(g.cy - (y0 + y1) / 2) <= maxOf(y1 - y0, g.height) / 2
            }
            if (line != null) line.add(g) else groups.add(mutableListOf(g))
        }
        return groups.map { l ->
            val sorted = l.sortedBy { it.x0 }
            val h = sorted.maxOf { it.height }
            val text = StringBuilder()
            sorted.forEachIndexed { i, g ->
                if (i > 0 && g.x0 - sorted[i - 1].x1 > h / 4) text.append(' ')
                text.append(g.text)
            }
            PdfLineBox(sorted.minOf { it.x0 }, sorted.minOf { it.y0 }, sorted.maxOf { it.x1 }, sorted.maxOf { it.y1 }, text.toString())
        }.sortedByDescending { it.y1 }
    }

    /** The covered text, one line per line box. */
    fun text(lines: List<PdfLineBox>): String = lines.joinToString("\n") { it.text }

    /** QuadPoints, eight numbers per line in the order viewers expect: top-left, top-right, bottom-left, bottom-right. */
    fun quadPoints(lines: List<PdfLineBox>): FloatArray =
        lines.flatMap { listOf(it.x0, it.y1, it.x1, it.y1, it.x0, it.y0, it.x1, it.y0) }.toFloatArray()

    /** The union of the line boxes, padded by [pad]: the annotation's /Rect. Empty input has no rectangle. */
    fun bounds(lines: List<PdfLineBox>, pad: Float = 1f): FloatArray? {
        if (lines.isEmpty()) return null
        return floatArrayOf(lines.minOf { it.x0 } - pad, lines.minOf { it.y0 } - pad, lines.maxOf { it.x1 } + pad, lines.maxOf { it.y1 } + pad)
    }

    /**
     * The appearance in page space. Highlight fills each line under a Multiply blend (resource /GS0) so the text stays readable;
     * Underline draws a rule near the bottom; StrikeOut draws one through the middle. Rule width scales with the line height.
     */
    fun appearance(kind: PdfMarkupKind, lines: List<PdfLineBox>, rgb: Int = kind.defaultRgb): String {
        val r = ((rgb shr 16) and 0xFF) / 255f; val g = ((rgb shr 8) and 0xFF) / 255f; val b = (rgb and 0xFF) / 255f
        val s = StringBuilder()
        when (kind) {
            PdfMarkupKind.Highlight -> {
                s.append("/GS0 gs ${n(r)} ${n(g)} ${n(b)} rg\n")
                for (l in lines) s.append("${n(l.x0)} ${n(l.y0)} ${n(l.x1 - l.x0)} ${n(l.y1 - l.y0)} re f\n")
            }
            PdfMarkupKind.Underline, PdfMarkupKind.StrikeOut -> {
                s.append("${n(r)} ${n(g)} ${n(b)} RG\n")
                for (l in lines) {
                    val h = l.y1 - l.y0
                    val w = maxOf(0.5f, h * 0.07f)
                    val y = if (kind == PdfMarkupKind.Underline) l.y0 + h * 0.08f else l.y0 + h * 0.42f
                    s.append("${n(w)} w ${n(l.x0)} ${n(y)} m ${n(l.x1)} ${n(y)} l S\n")
                }
            }
        }
        return s.toString()
    }

    private fun n(v: Float): String = String.format(Locale.US, "%.3f", v)
}
