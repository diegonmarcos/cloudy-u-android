package com.diegonmarcos.cloudme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * #2048 Prof > Contact > VCard Professional drew only its Back link: the stored copy of the page's card script was a known-missing mark (a 404
 * tombstone left by a fill that met the site mid-deploy), and the cache answered the WebView with it, so vcard-card.js never ran. A stored mark of a
 * page's script or stylesheet is never served, under every strategy: it is dropped, the WebView's network loads the file, the background refills
 * it. Images and data files keep their marks. The emulator walk (test/emulator-me-vcard-2048.sh, states prof-tomb / lnktree-tomb) plants the same
 * mark on a device and checks the card face is drawn. Pure JVM.
 */
class CriticalMark2048Test {
    @get:Rule val tmp = TemporaryFolder()
    private val now = 1_000_000_000_000L
    private fun cfg(strategy: String) = LnktreeCacheConfig(
        enabled = true, section = "prof", ttlMs = 30 * LnktreeCacheConfig.DAY_MS, prefetchEnabled = true, prefetchConcurrency = 2,
        prefetchNetwork = "connected", prefetchMaxPages = 0, maxSubresourcesPerPage = 0, maxBytes = 500_000_000,
        holderMaxWebViews = 8, hardRefreshScope = "page", excludePages = emptySet(), strategy = strategy,
    )
    private fun store() = LnktreeCacheStore(tmp.newFolder(), { now })
    private val page = "https://linktree.diegonmarcos.com/vcard-professional.html"
    private val js = "https://linktree.diegonmarcos.com/vcard-card.js"
    private val css = "https://linktree.diegonmarcos.com/vcard-card.css"
    private val png = "https://linktree.diegonmarcos.com/public/qr-code-diegonmarcos-vcf-professional-plain.png"
    private val shell = "<html><head><link rel=\"stylesheet\" href=\"vcard-card.css\"></head><body data-card=\"professional\"><main id=\"vcard\"></main>" +
        "<nav class=\"vc-back\"><a href=\"index.html#contact\">Back to Contact</a></nav><script src=\"vcard-card.js\" defer></script></body></html>"
    private val strategies = listOf(LnktreeCacheConfig.CACHE_TTL, LnktreeCacheConfig.CACHE_THEN_LIVE, LnktreeCacheConfig.STALE_WHILE_REVALIDATE, LnktreeCacheConfig.NETWORK_FIRST)

    @Test fun `the rule - only scripts and stylesheets, only marks`() {
        assertTrue(CriticalMark.blocks(404, js)); assertTrue(CriticalMark.blocks(410, css)); assertTrue(CriticalMark.blocks(404, "https://x.example/m.mjs?v=3"))
        assertFalse(CriticalMark.blocks(200, js)); assertFalse(CriticalMark.blocks(null, js))
        assertFalse(CriticalMark.blocks(404, png)); assertFalse(CriticalMark.blocks(404, "https://linktree.diegonmarcos.com/qrcodes.json"))
    }

    @Test fun `a stored 404 mark of the card script is not served - dropped, the network loads it, the refill is asked`() {
        for (strategy in strategies) for (status in listOf(404, 410)) for (sub in listOf(js, css)) {
            val s = store(); val asked = ArrayList<String>()
            s.put("contact-vcard-professional", page, "text/html", "utf-8", 200, shell.toByteArray())
            s.put("contact-vcard-professional", sub, "text/html", null, status, ByteArray(0))
            val served = LnktreeResolver.serve("contact-vcard-professional", sub, cfg(strategy), s, { null }, { asked += it }, page)
            assertNull("$strategy served a stored $status as $sub", served)
            assertNull("$strategy kept the $status mark of $sub", s.get("contact-vcard-professional", sub))
            assertEquals("$strategy did not ask for $sub again", listOf(sub), asked)
        }
    }

    @Test fun `the network-first fetch of the script replaces the mark with the file`() {
        val s = store()
        s.put("contact-vcard-professional", page, "text/html", "utf-8", 200, shell.toByteArray())
        s.put("contact-vcard-professional", js, "text/html", null, 404, ByteArray(0))
        // the dropped mark leaves no copy: the next request for the file (the refill) stores the live one
        LnktreeResolver.serve("contact-vcard-professional", js, cfg(LnktreeCacheConfig.CACHE_TTL), s, { null }, {}, page)
        s.put("contact-vcard-professional", js, "application/javascript", null, 200, "(function(){})();".toByteArray())
        val again = LnktreeResolver.serve("contact-vcard-professional", js, cfg(LnktreeCacheConfig.CACHE_TTL), s, { null }, {}, page)
        assertNotNull(again); assertEquals(200, again!!.status); assertEquals("(function(){})();", again.body.readText())
    }

    @Test fun `a good script and an image mark are served as before (the rule does not reach them)`() {
        for (strategy in listOf(LnktreeCacheConfig.CACHE_TTL, LnktreeCacheConfig.CACHE_THEN_LIVE, LnktreeCacheConfig.STALE_WHILE_REVALIDATE)) {
            val s = store()
            s.put("contact-vcard-professional", page, "text/html", "utf-8", 200, shell.toByteArray())
            s.put("contact-vcard-professional", js, "application/javascript", null, 200, "(function(){})();".toByteArray())
            s.put("contact-vcard-professional", css, "text/css", null, 200, "main{}".toByteArray())
            s.put("contact-vcard-professional", png, "text/html", null, 404, ByteArray(0))
            assertEquals("$strategy: the stored script", 200, LnktreeResolver.serve("contact-vcard-professional", js, cfg(strategy), s, { null }, {}, page)!!.status)
            // an image's mark stays a known skip (served as the 404 it is), so one dead image does not cost a request per open
            assertEquals("$strategy: the image mark", 404, LnktreeResolver.serve("contact-vcard-professional", png, cfg(strategy), s, { null }, {}, page)!!.status)
            assertNotNull(s.get("contact-vcard-professional", png))
        }
    }
}
