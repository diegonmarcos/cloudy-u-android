package com.diegonmarcos.cloudlib.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2059 merge, extract, split and the page ranges a person types. Pages are told apart by width. */
class PdfPageToolsTest {
    private val three = PdfEditSession.blank(listOf(200f to 300f, 300f to 200f, 400f to 400f))
    private val two = PdfEditSession.blank(listOf(500f to 100f, 600f to 100f))

    private fun widths(bytes: ByteArray) = PdfEditSession.open(bytes).use { s -> (0 until s.pageCount).map { s.pageSize(it).width } }

    @Test fun `merging appends the other file's pages after the last page`() {
        val out = PdfEditSession.open(three).use { s -> assertEquals(2, s.append(two)); s.save() }
        assertEquals(listOf(200f, 300f, 400f, 500f, 600f), widths(out))
    }

    @Test fun `extract keeps the asked pages in the asked order and skips unknown ones`() {
        PdfEditSession.open(three).use { s ->
            assertEquals(listOf(400f, 200f), widths(s.extract(listOf(2, 0, 9))))
            assertEquals("the source is untouched", 3, s.pageCount)
        }
    }

    @Test fun `extracting no page is refused`() {
        PdfEditSession.open(three).use { s -> assertTrue(runCatching { s.extract(listOf(7)) }.isFailure) }
    }

    @Test fun `split gives one file per range`() {
        val parts = PdfEditSession.open(three).use { it.split(listOf(0..1, 2..2)) }
        assertEquals(listOf(listOf(200f, 300f), listOf(400f)), parts.map { widths(it) })
    }

    @Test fun `ranges parse 1-based input into 0-based ranges, open ends included`() {
        assertEquals(listOf(0..2, 4..4, 7..9), PdfRanges.parse("1-3, 5; 8-", 10))
        assertEquals(listOf(0..1), PdfRanges.parse(" -2 ", 10))
        assertEquals(listOf(2..2), PdfRanges.parse("3", 3))
    }

    @Test fun `bad ranges are refused, never guessed`() {
        listOf("", "0", "3-2", "a", "1-2-3", "2-11", ",").forEach { assertNull(it, PdfRanges.parse(it, 10)) }
        assertNull("past the last page", PdfRanges.parse("4", 3))
        assertNull(PdfRanges.parse("1", 0))
    }

    @Test fun `every page and part names`() {
        assertEquals(listOf(0..0, 1..1, 2..2), PdfRanges.everyPage(3))
        assertEquals("report-part2-pages3-5.pdf", PdfRanges.partName("report.pdf", 1, 2..4))
        assertEquals("document-part1-page1.pdf", PdfRanges.partName(".pdf", 0, 0..0))
    }
}
