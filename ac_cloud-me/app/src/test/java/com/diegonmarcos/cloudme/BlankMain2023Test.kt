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
 * #2023 a page's cached copy that is not a page (an empty 200, a non-200 mark) is neither stored nor painted, under the strategy the app ships
 * (cache_ttl) and the others. It used to be stored by the fill and painted for ttl_days: a blank dark page with nothing to say why. Pure JVM.
 */
class BlankMain2023Test {
    @get:Rule val tmp = TemporaryFolder()
    private val now = 1_000_000_000_000L
    private fun cfg(strategy: String) = LnktreeCacheConfig(
        enabled = true, section = "pers", ttlMs = 7 * LnktreeCacheConfig.DAY_MS, prefetchEnabled = true, prefetchConcurrency = 2,
        prefetchNetwork = "connected", prefetchMaxPages = 0, maxSubresourcesPerPage = 0, maxBytes = 500_000_000,
        holderMaxWebViews = 8, hardRefreshScope = "page", excludePages = emptySet(), strategy = strategy,
    )
    private fun store() = LnktreeCacheStore(tmp.newFolder(), { now })
    private val page = "https://diegonmarcos.github.io/mySocials/menu.html?embed=1"
    private val css = "https://diegonmarcos.github.io/mySocials/empty.css"
    private fun html(s: String) = Fetched("text/html", "utf-8", 200, s.toByteArray())
    private val strategies = listOf(LnktreeCacheConfig.CACHE_TTL, LnktreeCacheConfig.CACHE_THEN_LIVE, LnktreeCacheConfig.STALE_WHILE_REVALIDATE, LnktreeCacheConfig.NETWORK_FIRST)

    @Test fun `the rule - a page is a 200 with something in it`() {
        assertTrue(MainCopy.storable(200, "<html>".toByteArray()))
        assertTrue(MainCopy.storable(200, "\u00e9".toByteArray()))
        assertFalse(MainCopy.storable(200, ByteArray(0)))
        assertFalse(MainCopy.storable(200, " \n\t\r ".toByteArray()))
        assertFalse(MainCopy.storable(404, "<html>".toByteArray()))
        assertTrue(MainCopy.servable(200, 1)); assertFalse(MainCopy.servable(200, 0)); assertFalse(MainCopy.servable(404, 10)); assertFalse(MainCopy.servable(410, 0))
    }

    @Test fun `the fill does not store an empty or blank 200 as the page, and reports the page as failed`() {
        for (body in listOf("", "  \n ")) {
            val s = store()
            assertNull(LnktreePrefetch.fill(LnktreePage("menu", page), cfg(LnktreeCacheConfig.CACHE_TTL), s, { html(body) }, null))
            assertNull("an empty answer became the page's copy", s.get("menu", page))
            assertEquals("failed", TtlPrefetch.page(LnktreePage("menu", page), cfg(LnktreeCacheConfig.CACHE_TTL), s, { html(body) }).result)
        }
        // a real page is stored as before
        val s = store()
        assertNotNull(LnktreePrefetch.fill(LnktreePage("menu", page), cfg(LnktreeCacheConfig.CACHE_TTL), s, { html("<html><body>Casa Marcos</body></html>") }, null))
        assertEquals(200, s.get("menu", page)!!.status)
    }

    @Test fun `a stored main frame that is empty or a non-200 mark is never painted - it is dropped and the page goes to the network`() {
        for (strategy in strategies) for ((status, body) in listOf(200 to ByteArray(0), 404 to ByteArray(0), 410 to ByteArray(0))) {
            val s = store(); var asked = 0
            s.put("menu", page, "text/html", "utf-8", status, body)
            val served = LnktreeResolver.serve("menu", page, cfg(strategy), s, { null }, { asked++ }, page)
            assertNull("$strategy painted a stored $status with ${body.size} bytes", served)
            assertNull("$strategy kept the bad copy", s.get("menu", page))
            if (strategy == LnktreeCacheConfig.CACHE_TTL || strategy == LnktreeCacheConfig.CACHE_THEN_LIVE) assertEquals("$strategy did not ask for the refill", 1, asked)
        }
    }

    @Test fun `a good copy is still painted from the cache, and an empty stylesheet is still a valid file`() {
        for (strategy in listOf(LnktreeCacheConfig.CACHE_TTL, LnktreeCacheConfig.CACHE_THEN_LIVE, LnktreeCacheConfig.STALE_WHILE_REVALIDATE)) {
            val s = store()
            s.put("menu", page, "text/html", "utf-8", 200, "<html><body>Casa Marcos</body></html>".toByteArray())
            s.put("menu", css, "text/css", null, 200, ByteArray(0))
            assertEquals("<html><body>Casa Marcos</body></html>", LnktreeResolver.serve("menu", page, cfg(strategy), s, { null }, {}, page)!!.body.readText())
            assertNotNull("$strategy: the empty stylesheet of a good page", LnktreeResolver.serve("menu", css, cfg(strategy), s, { null }, {}, page))
            assertNotNull(s.get("menu", page))
        }
    }
}
