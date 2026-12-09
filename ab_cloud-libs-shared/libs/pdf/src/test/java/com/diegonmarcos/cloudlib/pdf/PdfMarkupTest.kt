package com.diegonmarcos.cloudlib.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2059 text markup as plain Kotlin: selection, line grouping, QuadPoints, bounds and appearance. */
class PdfMarkupTest {

    /** One glyph per character, 6 units wide, the box 22% below and 78% above the baseline of a size-10 font. */
    private fun word(text: String, x: Float, baseline: Float): List<PdfGlyph> =
        text.mapIndexed { i, c -> PdfGlyph(c.toString(), x + i * 6f, baseline - 2.2f, x + i * 6f + 6f, baseline + 7.8f) }

    // Two lines: "Hello world" at baseline 700, "second" at baseline 680.
    private val page = word("Hello", 100f, 700f) + PdfGlyph(" ", 130f, 697.8f, 133f, 707.8f) + word("world", 136f, 700f) + word("second", 100f, 680f)

    @Test fun `a drag selects the glyphs whose centre it covers, in either corner order`() {
        val picked = PdfMarkup.select(page, PdfPoint(99f, 710f), PdfPoint(131f, 695f)).joinToString("") { it.text }
        assertEquals("Hello", picked)
        assertEquals(picked, PdfMarkup.select(page, PdfPoint(131f, 695f), PdfPoint(99f, 710f)).joinToString("") { it.text })
        assertEquals("a centre outside the drag is not taken", "Hell", PdfMarkup.select(page, PdfPoint(99f, 710f), PdfPoint(125f, 695f)).joinToString("") { it.text })
        assertTrue("blank glyphs never count", PdfMarkup.select(page, PdfPoint(130f, 697f), PdfPoint(133f, 708f)).isEmpty())
    }

    @Test fun `glyphs group into lines top to bottom, words split by their gap`() {
        val lines = PdfMarkup.lines(PdfMarkup.select(page, PdfPoint(0f, 0f), PdfPoint(500f, 800f)).shuffled(java.util.Random(7)))
        assertEquals(listOf("Hello world", "second"), lines.map { it.text })
        assertEquals(100f, lines[0].x0); assertEquals(166f, lines[0].x1)
        assertEquals(697.8f, lines[0].y0, 0.001f); assertEquals(707.8f, lines[0].y1, 0.001f)
        assertEquals(677.8f, lines[1].y0, 0.001f)
        assertEquals("Hello world\nsecond", PdfMarkup.text(lines))
    }

    @Test fun `QuadPoints run top-left, top-right, bottom-left, bottom-right per line`() {
        val q = PdfMarkup.quadPoints(listOf(PdfLineBox(10f, 20f, 50f, 30f, "a"), PdfLineBox(10f, 5f, 40f, 15f, "b")))
        assertEquals(listOf(10f, 30f, 50f, 30f, 10f, 20f, 50f, 20f, 10f, 15f, 40f, 15f, 10f, 5f, 40f, 5f), q.toList())
    }

    @Test fun `bounds are the padded union, and nothing has none`() {
        val b = PdfMarkup.bounds(listOf(PdfLineBox(10f, 20f, 50f, 30f, "a"), PdfLineBox(5f, 5f, 40f, 15f, "b")), pad = 1f)!!
        assertEquals(listOf(4f, 4f, 51f, 31f), b.toList())
        assertNull(PdfMarkup.bounds(emptyList()))
    }

    @Test fun `the appearance fills a highlight under a multiply blend and rules the other two`() {
        val line = listOf(PdfLineBox(10f, 100f, 60f, 110f, "x"))
        val hi = PdfMarkup.appearance(PdfMarkupKind.Highlight, line)
        assertTrue(hi, hi.startsWith("/GS0 gs 1.000 0.922 0.231 rg"))
        assertTrue(hi, hi.contains("10.000 100.000 50.000 10.000 re f"))
        val under = PdfMarkup.appearance(PdfMarkupKind.Underline, line)
        assertTrue(under, under.contains("10.000 100.800 m 60.000 100.800 l S"))
        assertTrue("a rule never multiplies", !under.contains("gs"))
        val strike = PdfMarkup.appearance(PdfMarkupKind.StrikeOut, line)
        assertTrue(strike, strike.contains("10.000 104.200 m 60.000 104.200 l S"))
        assertTrue(strike, strike.startsWith("0.827 0.184 0.184 RG"))
        assertEquals("one rule per line", 2, Regex(" l S").findAll(PdfMarkup.appearance(PdfMarkupKind.Underline, line + PdfLineBox(10f, 80f, 40f, 90f, "y"))).count())
    }

    @Test fun `each kind is its PDF subtype`() {
        assertEquals(listOf("Highlight", "Underline", "StrikeOut"), PdfMarkupKind.values().map { it.subtype })
    }
}
