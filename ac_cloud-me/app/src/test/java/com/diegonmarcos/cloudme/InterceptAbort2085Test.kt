package com.diegonmarcos.cloudme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #2085 Prof > Contact > VCard Professional showed the WebView's "Web page not available ... net::ERR_CONNECTION_ABORTED" on a phone that was online
 * (Wi-Fi plus a WireGuard VPN). ERR_CONNECTION_ABORTED is Chromium's net error for a socket that ended with ECONNABORTED (Android aborts an app's
 * sockets when the VPN's network changes): it is the WebView's OWN network load that failed, never an intercepted answer (those fail as ERR_FAILED,
 * ERR_UNEXPECTED or a 404). The cache handed that main frame to the network because, under cache_ttl, a stored page missing a file it names (the card
 * script after #2048 dropped its mark, a refill the background rules refuse) is not painted; nothing then stood in for the failed load, though the
 * page's own HTML was stored, and the kept WebView kept the error page once its Retry panel was gone with the visit. Now: a network failure of the
 * main frame reloads the page with its stored copy (OfflineFallback), a kept WebView left on a failed load loads again, and every cache answer passes
 * InterceptGuard (complete and valid, or null). Pure JVM.
 */
class InterceptAbort2085Test {
    @get:Rule val tmp = TemporaryFolder()
    private val now = 1_000_000_000_000L
    private fun cfg(strategy: String) = LnktreeCacheConfig(
        enabled = true, section = "prof", ttlMs = 30 * LnktreeCacheConfig.DAY_MS, prefetchEnabled = true, prefetchConcurrency = 2,
        prefetchNetwork = "connected", prefetchMaxPages = 0, maxSubresourcesPerPage = 0, maxBytes = 500_000_000,
        holderMaxWebViews = 8, hardRefreshScope = "page", excludePages = emptySet(), strategy = strategy,
    )
    private fun store() = LnktreeCacheStore(tmp.newFolder(), { now })
    private val id = "contact-vcard-professional"
    private val page = "https://linktree.diegonmarcos.com/vcard-professional.html"
    private val js = "https://linktree.diegonmarcos.com/vcard-card.js"
    private val css = "https://linktree.diegonmarcos.com/vcard-card.css"
    private val html = "<html><head><link rel=\"stylesheet\" href=\"vcard-card.css\"></head><body data-card=\"professional\"><main id=\"vcard\"></main>" +
        "<nav class=\"vc-back\"><a href=\"index.html#contact\">Back to Contact</a></nav><script src=\"vcard-card.js\" defer></script></body></html>"
    private val strategies = listOf(LnktreeCacheConfig.CACHE_TTL, LnktreeCacheConfig.CACHE_THEN_LIVE, LnktreeCacheConfig.STALE_WHILE_REVALIDATE, LnktreeCacheConfig.NETWORK_FIRST)

    /** The page as the phone held it: its HTML and stylesheet stored, the card script not (its 404 mark dropped by #2048, the refill refused). */
    private fun incomplete() = store().also { s ->
        s.put(id, page, "text/html", "utf-8", 200, html.toByteArray())
        s.put(id, css, "text/css", null, 200, "main{}".toByteArray())
    }

    @Test fun `the failing condition - an incomplete copy goes to the network, and the failed load is answered from the stored page`() {
        val s = incomplete()
        // as before: cache_ttl does not paint the copy, the main frame is the WebView's own network load (the one that ended ERR_CONNECTION_ABORTED)
        assertNull(LnktreeResolver.serve(id, page, cfg(LnktreeCacheConfig.CACHE_TTL), s, { null }, {}, page))
        // the page sees the network failure of its main frame and the cache holds the page: it loads again, answered from the stored copy
        assertTrue(OfflineFallback.network(-6, "net::ERR_CONNECTION_ABORTED"))
        val arm = OfflineFallback.Arm({ now })
        assertTrue(arm.arm(id))
        assertTrue(arm.take(id)); assertFalse("one load only", arm.take(id))
        for (strategy in strategies) {
            val served = LnktreeResolver.serve(id, page, cfg(strategy), s, { null }, {}, page, offline = true)
            assertNotNull("$strategy: no offline copy for the failed main frame", served)
            assertEquals("$strategy", "offline-cache", served!!.source)
            val r = InterceptGuard.reply(served, isMain = true)
            assertNotNull("$strategy: the offline copy was refused", r)
            assertEquals(200, r!!.status); assertEquals("OK", r.reason)
            assertEquals(html, r.body.use { String(it.readBytes()) })
        }
    }

    @Test fun `a kept WebView left on the error page loads again when it is shown`() {
        // the WebView's error page is not empty ("Web page not available" and its text): the #2023 blank check alone left it on screen
        assertFalse(WebLoadState.keptNeedsReload(100, "\"57\""))
        assertTrue(WebLoadState.keptNeedsReload(100, "\"57\"", failed = true))
        assertFalse("still loading: left alone", WebLoadState.keptNeedsReload(40, "\"57\"", failed = true))
    }

    @Test fun `only a network failure arms the fallback, once per window`() {
        for (d in listOf("net::ERR_CONNECTION_ABORTED", "net::ERR_CONNECTION_RESET", "net::ERR_INTERNET_DISCONNECTED", "net::ERR_NAME_NOT_RESOLVED", "net::ERR_TIMED_OUT", "net::ERR_NETWORK_CHANGED"))
            assertTrue(d, OfflineFallback.network(-1, d))
        for (d in listOf("net::ERR_UNKNOWN_URL_SCHEME", "net::ERR_BLOCKED_BY_CLIENT", "net::ERR_CERT_AUTHORITY_INVALID", "net::ERR_FAILED", "net::ERR_ABORTED"))
            assertFalse(d, OfflineFallback.network(-1, d))
        assertTrue(OfflineFallback.network(-2, null)); assertFalse(OfflineFallback.network(-10, null))
        var t = now; val arm = OfflineFallback.Arm({ t }, 30_000)
        assertTrue(arm.arm(id)); assertFalse("a copy that fails too is not reloaded in a loop", arm.arm(id))
        t += 31_000; assertTrue(arm.arm(id))
        // no stored page: nothing stands in, the error shows (the resolver answers nothing)
        assertNull(LnktreeResolver.serve(id, page, cfg(LnktreeCacheConfig.CACHE_TTL), store(), { null }, {}, page, offline = true))
    }

    /**
     * THE guard: whatever the store holds for the main frame, whatever the network answers and whatever strategy runs, the answer handed to the
     * WebView for a main frame is null (its own network) or a 200 with a readable, non-empty body and a reason phrase. Never an empty, null or
     * throwing stream, never 0/204/3xx, never an empty reason.
     */
    @Test fun `no interception path returns a null, empty or invalid response for a main frame`() {
        val stored: List<Pair<String, (LnktreeCacheStore) -> Unit>> = listOf(
            "nothing" to { _ -> },
            "a page" to { s -> s.put(id, page, "text/html", "utf-8", 200, html.toByteArray()); s.put(id, css, "text/css", null, 200, "main{}".toByteArray()); s.put(id, js, "application/javascript", null, 200, "1".toByteArray()) },
            "an incomplete page" to { s -> s.put(id, page, "text/html", "utf-8", 200, html.toByteArray()) },
            "an empty 200" to { s -> s.put(id, page, "text/html", "utf-8", 200, ByteArray(0)) },
            "a 404 mark" to { s -> s.put(id, page, "text/html", null, 404, ByteArray(0)) },
            "a capped mark" to { s -> s.put(id, page, "text/html", null, LnktreePrefetch.VIDEO_CAPPED, ByteArray(0)) },
            "a 204" to { s -> s.put(id, page, "text/html", null, 204, ByteArray(0)) },
            "a 301" to { s -> s.put(id, page, "text/html", null, 301, "x".toByteArray()) },
        )
        val nets: List<Pair<String, (String) -> Fetched?>> = listOf(
            "down" to { _ -> null }, "empty 200" to { _ -> Fetched("text/html", null, 200, ByteArray(0)) },
            "404" to { _ -> Fetched("text/html", null, 404, ByteArray(0)) }, "page" to { _ -> Fetched("text/html", "utf-8", 200, html.toByteArray()) },
            "throws" to { _ -> throw java.io.IOException("Software caused connection abort") },
        )
        var answered = 0
        for (strategy in strategies) for ((what, plant) in stored) for ((net, fetch) in nets) for (offline in listOf(false, true)) for (vanish in listOf(false, true)) {
            val s = store(); plant(s)
            val served = runCatching { LnktreeResolver.serve(id, page, cfg(strategy), s, { runCatching { fetch(it) }.getOrNull() }, {}, page, offline) }.getOrNull()
            if (vanish) served?.body?.delete()   // a commit, trim or hard refresh removed the body between the lookup and the open
            val r = InterceptGuard.reply(served, isMain = true)
            val at = "$strategy stored=$what net=$net offline=$offline vanished=$vanish"
            if (r == null) continue
            answered++
            assertEquals(at, 200, r.status); assertTrue(at, r.reason.isNotBlank()); assertTrue(at, r.mime.isNotBlank())
            assertTrue("$at: empty body", r.body.use { it.readBytes() }.isNotEmpty())
        }
        assertTrue("the guard answered nothing at all", answered > 0)
    }

    @Test fun `the guard itself - a bad answer is refused, a sub-resource mark stays a 404`() {
        val dir = tmp.newFolder(); val f = File(dir, "b").apply { writeText("x") }; val empty = File(dir, "e").apply { writeBytes(ByteArray(0)) }
        assertNull(InterceptGuard.reply(null, true))
        assertNull(InterceptGuard.reply(Served("text/html", null, 200, empty), true))
        assertNull(InterceptGuard.reply(Served("text/html", null, 404, f), true))
        assertNull(InterceptGuard.reply(Served("", null, 200, f), true))
        assertNull(InterceptGuard.reply(Served("text/html", null, 200, File(dir, "gone")), true))
        for (st in listOf(0, 99, 204, 205, 301, 302, 600)) assertNull("$st", InterceptGuard.reply(Served("text/css", null, st, f), false))
        assertEquals(404, InterceptGuard.reply(Served("image/png", null, 404, empty), false)!!.status)   // #2048: an image mark is served as the 404 it is
        assertEquals("Not Found", InterceptGuard.reply(Served("image/png", null, 404, empty), false)!!.reason)
        assertEquals(200, InterceptGuard.reply(Served("text/css", null, 200, empty), false)!!.status)   // an empty stylesheet is a valid file
    }
}
