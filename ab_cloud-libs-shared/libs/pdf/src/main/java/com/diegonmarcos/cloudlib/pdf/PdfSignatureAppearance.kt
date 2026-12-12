package com.diegonmarcos.cloudlib.pdf

import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * #2059 the visible face of a digital signature, as plain Kotlin: where the box sits on a page and the text it shows. The text is
 * what the signer claims (name, reason, place, time), never a statement that the signature is valid: a viewer proves that from the
 * signature itself.
 */
object PdfSignatureAppearance {
    /** Where a visible signature goes: [page] (0-based) and the box [x0], [y0], [x1], [y1] in that page's PDF space. */
    data class Visible(val page: Int, val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
        init { require(x1 > x0 && y1 > y0) { "the signature box is empty" } }
        val width: Float get() = x1 - x0
        val height: Float get() = y1 - y0
    }

    /** The default box: bottom right of [page], 40% of the page width wide and 14% of the width high, [margin] points from the edges. */
    fun defaultBox(page: Int, size: PdfPageSize, margin: Float = 24f): Visible {
        val w = size.width * 0.4f
        val h = size.width * 0.14f
        val x1 = size.originX + size.width - margin
        val y0 = size.originY + margin
        return Visible(page, x1 - w, y0, x1, y0 + h)
    }

    /** The lines the box shows, top to bottom; empty parts are left out. */
    fun lines(signer: String, reason: String?, location: String?, at: Date, signedBy: String = "Digitally signed by", locale: Locale = Locale.getDefault()): List<String> {
        val out = ArrayList<String>()
        out.add(signedBy)
        out.add(signer)
        if (!reason.isNullOrBlank()) out.add(reason)
        if (!location.isNullOrBlank()) out.add(location)
        out.add(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(at))
        return out
    }

    /** The font size that fits [lineCount] lines of the box's height, never above 11 nor below 5 points. */
    fun fontSize(box: Visible, lineCount: Int): Float = (box.height * 0.8f / maxOf(1, lineCount) / 1.2f).coerceIn(5f, 11f)

    /** The appearance stream body for a box of [w] x [h] with [font] as /F0: a thin frame and the lines from the top left. Text is escaped for a PDF string. */
    fun content(lines: List<String>, w: Float, h: Float, size: Float): String {
        val s = StringBuilder()
        s.append("0.1 0.2 0.5 RG 0.6 w 0.3 0.3 ${n(w - 0.6f)} ${n(h - 0.6f)} re S\n")
        s.append("0.1 0.2 0.5 rg BT /F0 ${n(size)} Tf ${n(size * 1.2f)} TL 3 ${n(h - 2 - size)} Td\n")
        lines.forEachIndexed { i, l -> if (i > 0) s.append("T*\n"); s.append("(${escape(l)}) Tj\n") }
        s.append("ET\n")
        return s.toString()
    }

    /** Characters a Helvetica string can carry (Latin-1 range, as WinAnsi): others become '?'; the PDF string delimiters are escaped. */
    fun escape(t: String): String = buildString {
        for (c in t) when {
            c == '(' || c == ')' || c == '\\' -> append('\\').append(c)
            c.code in 32..126 || c.code in 161..255 -> append(c)
            else -> append('?')
        }
    }

    private fun n(v: Float): String = String.format(Locale.US, "%.2f", v)
}
