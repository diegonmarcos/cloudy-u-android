package com.diegonmarcos.cloudlib.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2059 the two-handle text selection as plain Kotlin: reading order, nearest glyph, the range between handles, where the handles sit. */
class PdfSelectionTest {
    private fun g(t: String, x: Float, y: Float) = PdfGlyph(t, x, y, x + 6f, y + 10f)

    // Two lines, given out of order: line 2 (y 100) is "cd", line 1 (y 120) is "ab".
    private val raw = listOf(g("d", 16f, 100f), g("b", 16f, 120f), g("c", 10f, 100f), g("a", 10f, 120f), PdfGlyph(" ", 30f, 100f, 33f, 110f))
    private val ordered = PdfSelection.reading(raw)

    @Test fun `reading order is top line first, left to right, blanks dropped`() {
        assertEquals(listOf("a", "b", "c", "d"), ordered.map { it.text })
    }

    @Test fun `the nearest glyph is the one under the touch, else the closest box`() {
        assertEquals(2, PdfSelection.nearest(ordered, PdfPoint(12f, 104f)))
        assertEquals(1, PdfSelection.nearest(ordered, PdfPoint(60f, 126f)))
        assertEquals(-1, PdfSelection.nearest(emptyList(), PdfPoint(0f, 0f)))
    }

    @Test fun `the range between handles is inclusive, either order, clamped`() {
        assertEquals(listOf("b", "c"), PdfSelection.range(ordered, 1, 2).map { it.text })
        assertEquals(listOf("b", "c"), PdfSelection.range(ordered, 2, 1).map { it.text })
        assertEquals(listOf("a", "b", "c", "d"), PdfSelection.range(ordered, -5, 99).map { it.text })
        assertEquals(emptyList<PdfGlyph>(), PdfSelection.range(emptyList(), 0, 1))
    }

    @Test fun `handles sit at the start of the first glyph and the end of the last`() {
        val (start, end) = PdfSelection.handles(PdfSelection.range(ordered, 1, 2))!!
        assertEquals(PdfPoint(16f, 120f), start)
        assertEquals(PdfPoint(16f, 100f), end)
        assertNull(PdfSelection.handles(emptyList()))
    }

    @Test fun `a selection across two lines marks both lines`() {
        val lines = PdfMarkup.lines(PdfSelection.range(ordered, 1, 2))
        assertEquals(2, lines.size)
        assertEquals(listOf("b", "c"), lines.sortedByDescending { it.y1 }.map { it.text })
        assertTrue(PdfMarkup.quadPoints(lines).size == 16)
    }
}
