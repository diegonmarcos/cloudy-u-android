package com.diegonmarcos.cloudlib.pdf

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2059 the drawn signature: fitting pad strokes into a page box, placement, and the saved Stamp annotation. */
class PdfSignatureTest {
    // A 200 x 50 scrawl drawn on a pad, y down: from (10,10) to (210,60).
    private val scrawl = listOf(listOf(PdfPoint(10f, 60f), PdfPoint(110f, 10f), PdfPoint(210f, 60f)))

    @Test fun `ink bounds are the drawn strokes, not the pad`() {
        assertEquals(listOf(10f, 10f, 210f, 60f), PdfSignature.inkBounds(scrawl)!!.toList())
        assertNull(PdfSignature.inkBounds(emptyList()))
        assertNull(PdfSignature.inkBounds(listOf(emptyList())))
    }

    @Test fun `strokes fit the box with one scale, centred, top kept on top`() {
        // Box 100 x 100 at (50, 500): the 200 x 50 ink scales by 0.5 to 100 x 25, centred vertically (37.5 above and below).
        val f = PdfSignature.fit(scrawl, 50f, 500f, 100f, 100f).single()
        assertEquals(PdfPoint(50f, 537.5f), f[0])
        assertEquals("the pad's top (y 10) becomes the box's upper edge of the ink", PdfPoint(100f, 562.5f), f[1])
        assertEquals(PdfPoint(150f, 537.5f), f[2])
    }

    @Test fun `a dot stays a dot in the middle and empty strokes are dropped`() {
        val f = PdfSignature.fit(listOf(listOf(PdfPoint(5f, 5f)), emptyList()), 0f, 0f, 40f, 20f)
        assertEquals(listOf(listOf(PdfPoint(20f, 10f))), f)
        assertEquals(emptyList<List<PdfPoint>>(), PdfSignature.fit(emptyList(), 0f, 0f, 10f, 10f))
    }

    @Test fun `placement is 30 percent of the page wide with the pad's proportions, centred on the tap`() {
        val box = PdfSignature.placement(90f, 100f, 400f, 400f, 100f)
        listOf(30f, 85f, 120f, 30f).forEachIndexed { i, want -> assertEquals("box[$i]", want, box[i], 0.001f) }
    }

    @Test fun `a signature is saved as a printable stamp with its strokes drawn`() {
        val src = PdfEditSession.blank(listOf(400f to 600f, 300f to 300f))
        val out = PdfEditSession.open(src).use { s ->
            assertTrue(s.addSignature(1, scrawl, 50f, 100f, 100f, 100f))
            assertFalse("nothing drawn adds nothing", s.addSignature(0, emptyList(), 0f, 0f, 10f, 10f))
            s.save()
        }
        PdfEditSession.open(out).use { s ->
            assertEquals(0, s.signatureCount(0))
            assertEquals(1, s.signatureCount(1))
            assertEquals(listOf("Stamp"), s.annotations(1).map { it.subtype })
        }
        PDDocument.load(out).use { d ->
            val a = d.getPage(1).annotations.single()
            assertEquals("CloudSignature", a.cosObject.getNameAsString(COSName.NAME))
            assertTrue("printable", a.isPrinted)
            val drawn = a.appearance.normalAppearance.appearanceStream.contentStream.createInputStream().use { it.readBytes().toString(Charsets.ISO_8859_1) }
            assertTrue(drawn, drawn.contains("50.000 137.500 m\n100.000 162.500 l\n150.000 137.500 l\nS"))
            assertTrue(drawn, drawn.startsWith("0.051 0.278 0.631 RG 1.500 w"))
        }
    }
}
