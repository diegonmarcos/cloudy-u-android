package com.diegonmarcos.cloudlib.pdf

import java.util.Date
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2059 the visible face of a digital signature: box placement, text lines, the stream. */
class PdfSignatureAppearanceTest {
    @Test fun `the default box is bottom right inside the page`() {
        val v = PdfSignatureAppearance.defaultBox(2, PdfPageSize(200f, 300f))
        assertEquals(2, v.page)
        assertEquals(176f, v.x1, 0.01f)
        assertEquals(24f, v.y0, 0.01f)
        assertEquals(80f, v.width, 0.01f)
        assertEquals(28f, v.height, 0.01f)
        assertTrue(v.x0 > 0f && v.y1 < 300f)
    }

    @Test fun `the default box follows the media box origin`() {
        val v = PdfSignatureAppearance.defaultBox(0, PdfPageSize(200f, 300f, originX = 10f, originY = 20f))
        assertEquals(186f, v.x1, 0.01f)
        assertEquals(44f, v.y0, 0.01f)
    }

    @Test fun `an empty box is refused`() {
        try { PdfSignatureAppearance.Visible(0, 5f, 5f, 5f, 9f); org.junit.Assert.fail("empty box") } catch (_: IllegalArgumentException) { }
    }

    @Test fun `the lines carry the claim and leave out empty parts`() {
        val at = Date(0)
        val full = PdfSignatureAppearance.lines("Ada", "approved", "Madrid", at, "Signed by", Locale.US)
        assertEquals(listOf("Signed by", "Ada", "approved", "Madrid"), full.take(4))
        assertEquals(5, full.size)
        val bare = PdfSignatureAppearance.lines("Ada", null, " ", at, "Signed by", Locale.US)
        assertEquals(3, bare.size)
    }

    @Test fun `the stream escapes string delimiters and non-Latin text`() {
        assertEquals("a\\(b\\)\\\\c?", PdfSignatureAppearance.escape("a(b)\\c中"))
        val s = PdfSignatureAppearance.content(listOf("one", "t(w)o"), 80f, 28f, 8f)
        assertTrue(s.contains("(one) Tj"))
        assertTrue(s.contains("(t\\(w\\)o) Tj"))
        assertTrue(s.contains("/F0 8.00 Tf"))
        assertEquals(1, Regex("T\\*").findAll(s).count())
    }

    @Test fun `the font size stays between 5 and 11 points`() {
        val tall = PdfSignatureAppearance.Visible(0, 0f, 0f, 100f, 400f)
        val flat = PdfSignatureAppearance.Visible(0, 0f, 0f, 100f, 4f)
        assertEquals(11f, PdfSignatureAppearance.fontSize(tall, 2), 0f)
        assertEquals(5f, PdfSignatureAppearance.fontSize(flat, 5), 0f)
        assertFalse(PdfSignatureAppearance.fontSize(tall, 0).isNaN())
    }
}
