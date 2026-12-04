package com.diegonmarcos.cloudme

import android.app.Application
import com.google.zxing.qrcode.decoder.Decoder
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2035 the Websites page (Prof > Contact > Websites): its cards are the me-links entries the page file names, and the QR code drawn for a
 * card is generated from that entry's address: decoding the generated code gives the address back. No address is typed in the page file and
 * no image ships. Robolectric only for org.json. test/test-contact-2035.sh holds the declaration rules with a mutation each.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Websites2035Test {
    private val links = MeLinks.parse(BuroLlcTestData.text("data/web/me-links.json"))
    private fun block(path: String): JSONObject = JSONArray(BuroLlcTestData.text(path)).let { assertEquals(1, it.length()); it.getJSONObject(0) }

    @Test fun `Prof Websites is the Linktree site, the landpage and LinkedIn, each from its me-links entry`() {
        val b = block("data/ui/prof/contact-websites.json")
        assertEquals("qr_links", b.getString("kind"))
        assertFalse("the page file types an address", b.toString().contains("http"))
        assertEquals(
            listOf(QrLinks.Item("lnktree-default", "Linktree", "https://linktree.diegonmarcos.com/"), QrLinks.Item("prof-professional", "Landpage", "https://diegonmarcos.com/"),
                QrLinks.Item("social-linkedin", "LinkedIn", "https://linkedin.com/in/diegonmarcos")),
            QrLinks.items(b, links),
        )
    }

    @Test fun `the code generated for each site decodes to its address`() {
        for (item in QrLinks.items(block("data/ui/prof/contact-websites.json"), links)) {
            val m = QrLinks.matrix(item.url)
            assertTrue("${item.id}: not a square code", m.size >= 21 && m.all { it.size == m.size })
            assertEquals(item.id, item.url, Decoder().decode(m).text)
        }
        assertEquals("https://example.com/a?b=c#d", Decoder().decode(QrLinks.matrix("https://example.com/a?b=c#d")).text)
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
        assertEquals(listOf(QrLinks.Item("no-such-entry", "X", ""), QrLinks.Item("lnktree-default", links.first { it.id == "lnktree-default" }.label, "https://linktree.diegonmarcos.com/")), QrLinks.items(b, links))
        assertEquals(emptyList<QrLinks.Item>(), QrLinks.items(JSONObject("""{"kind":"qr_links"}"""), links))
    }

    @Test fun `the downloaded file is named after the card`() {
        assertEquals("qr-linktree.png", QrLinks.fileName("Linktree")); assertEquals("qr-vcard-professional.png", QrLinks.fileName("VCard  Professional!"))
        assertEquals("qr-code.png", QrLinks.fileName("///"))
    }

    @Test fun `the vCard page of the Contact row is the page of Lnktree, written once`() {
        // #2048 the Lnktree copy left with its row (owner order): the address is the one lnktree-vcard-professional declares
        val mine = block("data/ui/prof/contact-vcard-professional.json")
        val lt = JSONObject(BuroLlcTestData.text("data/web/me-links.json")).getJSONArray("entries").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.single { it.getString("id") == "lnktree-vcard-professional" }
        assertEquals("fragment", mine.getString("kind")); assertEquals("web", mine.getString("id"))
        assertEquals(lt.getString("url"), mine.getString("url")); assertEquals(mine.getString("url"), mine.getString("link"))
        val table = JSONObject(BuroLlcTestData.text("data/web/me-links.json")).getJSONArray("entries").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        val e = table.single { it.optJSONArray("path")?.optString(0) == "contact-vcard-professional" }
        assertEquals("lnktree-vcard-professional", e.getString("mirror_of")); assertEquals("lnktree-vcard-professional", e.getJSONObject("source").getString("entry"))
        assertFalse("the mirror types its own address", e.getJSONObject("source").has("literal"))
        // the page is a cached web page like the one it mirrors
        val cfg = LnktreeCacheConfig.parse(JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONObject("lnktree_cache"))
        assertEquals(lt.getString("url"), LnktreePages.fromStack("contact-vcard-professional", JSONArray(BuroLlcTestData.text("data/ui/prof/contact-vcard-professional.json")), cfg)!!.url)
    }
}
