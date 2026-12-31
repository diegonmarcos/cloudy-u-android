package com.diegonmarcos.cloudme

import com.diegonmarcos.superapp.vcard.QrCode
import android.app.Application
import com.google.zxing.qrcode.decoder.Decoder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2035 the `qr_links` block: the QR code drawn for a card is generated from its address, and decoding the code gives the address back.
 * #2514 the two Websites pages that used it are gone (their links are on the VCards, VCard2514Test). Robolectric only for org.json.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Websites2035Test {
    private val links = MeLinks.parse(BuroLlcTestData.text("data/web/me-links.json"))
        @Test fun `the code generated for a site decodes to its address`() {
        for (url in listOf("https://linktree.diegonmarcos.com/", "https://example.com/a?b=c#d")) {
            val m = QrLinks.matrix(url)
            assertTrue("$url: not a square code", m.size >= 21 && m.all { it.size == m.size })
            assertEquals(url, Decoder().decode(m).text)
        }
    }

    @Test fun `the picture is black on white, whole modules, with the quiet zone`() {
        val url = "https://linktree.diegonmarcos.com/"
        val m = QrLinks.matrix(url)
        val r = QrLinks.raster(url, 720)
        val n = m.size + 2 * QrLinks.QUIET
        assertEquals(720 / n, r.scale); assertEquals(n * r.scale, r.size); assertEquals(r.size * r.size, r.argb.size)
        assertTrue("the picture is far smaller than asked", r.size > 600 && r.size <= 720)
        assertEquals("only black and white", setOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), r.argb.toSet())
        fun px(x: Int, y: Int) = r.argb[y * r.size + x]
        for (i in 0 until QrLinks.QUIET * r.scale) { assertEquals(0xFFFFFFFF.toInt(), px(i, i)); assertEquals(0xFFFFFFFF.toInt(), px(r.size - 1 - i, r.size / 2)) }
        // every module is one solid square of its colour
        for (y in m.indices) for (x in m.indices) {
            val want = if (m[y][x]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            val x0 = (x + QrLinks.QUIET) * r.scale; val y0 = (y + QrLinks.QUIET) * r.scale
            assertEquals(want, px(x0, y0)); assertEquals(want, px(x0 + r.scale - 1, y0 + r.scale - 1))
        }
        assertEquals("a tiny target still draws one pixel a module", 1, QrLinks.raster(url, 10).scale)
    }

    @Test fun `an item naming an entry the table does not hold has no address, and is not guessed`() {
        val b = JSONObject("""{"kind":"qr_links","items":[{"link":"no-such-entry","label":"X"},{"label":"no link"},{"link":"lnktree-default"}]}""")
        assertEquals(listOf(QrItem("no-such-entry", "X", ""), QrItem("lnktree-default", links.first { it.id == "lnktree-default" }.label, "https://linktree.diegonmarcos.com/")), QrLinks.items(b, links))
        assertEquals(emptyList<QrItem>(), QrLinks.items(JSONObject("""{"kind":"qr_links"}"""), links))
    }

    @Test fun `the downloaded file is named after the card`() {
        assertEquals("qr-linktree.png", QrLinks.fileName("Linktree")); assertEquals("qr-vcard-professional.png", QrLinks.fileName("VCard  Professional!"))
        assertEquals("qr-code.png", QrLinks.fileName("///"))
    }
}
