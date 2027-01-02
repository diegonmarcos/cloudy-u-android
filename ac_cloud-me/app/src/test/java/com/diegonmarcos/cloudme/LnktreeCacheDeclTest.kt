package com.diegonmarcos.cloudme

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #1323 the declaration: build.json::ui.lnktree_cache, parsed by the class the app uses, and the real page files it applies to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LnktreeCacheDeclTest {
    private val decl = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONObject("lnktree_cache")
    private val cfg = LnktreeCacheConfig.parse(decl)

    @Test fun `the declared values are what the app reads`() {
        assertTrue(cfg.enabled)
        // #2019 the black icons of the embedded linktree were NOT a stale copy (the 2019 bump assumed so): the app's WebView allows algorithmic darkening and the
        // linktree pages declared no colour scheme, so the browser inverted their icon images and the pages' own invert(1) turned them black. The fix is on the
        // site (meta color-scheme, its dark-icons.test.ts); under cache_ttl a copy taken before it is shown for ttl_days with no live compare, so cache_version
        // must be at least the 2023 one that wipes those copies. Bump it again whenever a site fix must reach copies already on the phone.
        assertTrue("cache_version ${cfg.cacheVersion} keeps the copies taken before the linktree pages declared their colour scheme", (cfg.cacheVersion.toLongOrNull() ?: 0L) >= 2023L)
        assertEquals("lnktree", cfg.section)   // #1901 the Lnktree section was Proj; #2048 Proj is Lnktree > Projects
        assertTrue(cfg.cachedSections().containsAll(listOf("pers", "prof", "lnktree")))   // #1951 all sections
        assertEquals(30 * 24 * 60 * 60 * 1000L, cfg.ttlMs)   // #2028 the page documents are valid for 30 days (was 7); assets have no ttl
        assertTrue(cfg.prefetchEnabled)
        assertEquals(3, cfg.prefetchConcurrency)
        assertEquals("unmetered", cfg.prefetchNetwork)   // #2028 (was connected, #1951: the job ran on mobile data)
        assertTrue("#2028 finite: ${cfg.prefetchMaxPages}", cfg.prefetchMaxPages > 0)   // (was 0 = every page, #1951)
        assertTrue("#2028 finite: ${cfg.maxSubresourcesPerPage}", cfg.maxSubresourcesPerPage > 0)   // (was 0 = every file, #1957)
        assertEquals(8, cfg.holderMaxWebViews)
        assertEquals("page", cfg.hardRefreshScope)
        assertEquals(512L * 1024 * 1024, cfg.maxBytes)   // #1957 every file of every page, cross-origin media included (#1951 measured 62 MB same-origin only)
        assertTrue(cfg.excludePages.isEmpty())
        assertTrue(decl.getString("_doc").isNotBlank())
    }

    @Test fun `2028 the shipped declaration keeps background downloads off metered networks and evicts nothing for size`() {
        assertTrue(cfg.backgroundEnabled); assertTrue(cfg.backgroundUnmeteredOnly); assertEquals("unmetered", cfg.backgroundNetwork)
        assertFalse("max_cache_mb deletes nothing", cfg.evictBySize)
        assertTrue("a background fill stores other origins too (the CDN media a data file names), each once", cfg.backgroundCrossOrigin); assertTrue(cfg.forBackground().crossOrigin); assertTrue(cfg.forBackground().scriptUrls)
        assertTrue("assets are downloaded once and kept", cfg.assetsPermanent)
        assertTrue(cfg.isDocument("https://x.example/a/", "text/html")); assertTrue(cfg.isDocument("https://x.example/data-ig2.json.js", "application/javascript")); assertTrue(cfg.isDocument("https://x.example/d", "application/json"))
        for ((u, m) in listOf("https://x.example/a.css" to "text/css", "https://x.example/a.js" to "application/javascript", "https://x.example/v.mp4" to "video/mp4", "https://x.example/p.jpg" to "image/jpeg", "https://x.example/f.woff2" to "font/woff2"))
            assertTrue("an asset, permanent: $u", cfg.permanent(u, m))
        assertFalse("an app update wipes nothing", cfg.cacheVersionWipes)
        assertEquals("no video cap stops or deletes anything", 0L, cfg.videoMaxFileBytes); assertEquals(0L, cfg.videoMaxTotalBytes)
        assertEquals(setOf("video-total-cap", "video-file-cap", "cache-cap"), cfg.liftedMarks())
        assertTrue("downloads are streamed to disk", cfg.streamToDisk); assertTrue(cfg.scanMaxBytes > 0); assertTrue(cfg.maxFileBytes > 0)
        assertEquals(24L * 60 * 60 * 1000, cfg.retryFailedAfterMs)
        assertFalse("no offscreen WebView pass in the background", cfg.backgroundHarvest)
        assertEquals(4, cfg.attemptsPerPagePerDay)
        assertEquals(1024L * 1024 * 1024, cfg.backgroundMinFreeBytes)
        assertTrue(cfg.prefetchMaxPages > 0 && cfg.maxSubresourcesPerPage > 0 && cfg.maxScriptMediaPerPage > 0)
        assertFalse("no daily byte cap is declared (the loop detector is the safety net)", decl.getJSONObject("background").has("daily_budget_mb"))
        assertEquals("cache_version is not bumped by #2028 (a bump wipes every copy and downloads every page again)", "2023", cfg.cacheVersion)
        // absent = the behaviour before #2028, so an older declaration reads as it did
        val old = LnktreeCacheConfig.parse(JSONObject("""{"enabled":true,"section":"s","ttl_days":7}"""))
        assertTrue(old.evictBySize); assertFalse(old.backgroundEnabled); assertFalse(old.assetsPermanent); assertTrue(old.cacheVersionWipes); assertFalse(old.streamToDisk)
    }

    @Test fun `every value is parsed from the declaration, not defaulted`() {
        val c = LnktreeCacheConfig.parse(JSONObject("""{"enabled":true,"section":"s","ttl_days":0.5,"max_cache_mb":1,"holder_max_webviews":2,
            "hard_refresh_scope":"all","exclude_pages":["a","b"],"prefetch":{"enabled":true,"concurrency":5,"network":"connected","max_pages":4,"max_subresources_per_page":9}}"""))
        assertEquals(12 * 60 * 60 * 1000L, c.ttlMs); assertEquals(1024L * 1024, c.maxBytes); assertEquals(2, c.holderMaxWebViews)
        assertEquals("all", c.hardRefreshScope); assertEquals(setOf("a", "b"), c.excludePages)
        assertEquals(5, c.prefetchConcurrency); assertEquals("connected", c.prefetchNetwork); assertEquals(4, c.prefetchMaxPages); assertEquals(9, c.maxSubresourcesPerPage)
        assertFalse(c.caches("a")); assertTrue(c.caches("c"))
    }

    @Test fun `an absent or empty declaration turns the cache off`() {
        assertFalse(LnktreeCacheConfig.parse(null).enabled)
        assertFalse(LnktreeCacheConfig.parse(JSONObject()).enabled)
        assertFalse(LnktreeCacheConfig.parse(JSONObject("""{"ttl_days":7}""")).caches("leafy"))
    }

    @Test fun `the pages the cache covers are the https web pages of the section`() {
        val files = mapOf("leafy" to "prof/leafy", "nexus" to "prof/nexus", "stark" to "prof/stark", "astro" to "pers/astro", "prakriti" to "pers/prakriti", "lt-lnktree-site" to "lnktree/lt-lnktree-site",
            "personal" to "pers/personal", "ig0" to "pers/ig0", "orkut" to "pers/orkut", "personal-hub" to "pers/personal-hub",
            "health-profile" to "pers/trackers-top/trk-health/health-profile", "dd-shareholder" to "id/due-diligence/dd-shareholder", "pj-cg-omniverse" to "lnktree/pj-cg/pj-cg-omniverse", "lt-area-unix" to "lnktree/lt-area-unix")
        val got = files.mapNotNull { (id, f) -> LnktreePages.fromStack(id, JSONArray(BuroLlcTestData.text("data/ui/$f.json")), cfg) }
        assertEquals(setOf("leafy", "nexus", "stark", "astro", "prakriti", "lt-lnktree-site", "personal", "ig0", "orkut", "personal-hub", "pj-cg-omniverse"), got.map { it.id }.toSet())
        assertTrue(got.all { it.url.startsWith("https://") })
        val optOut = cfg.copy(excludePages = setOf("stark"))
        assertNull(LnktreePages.fromStack("stark", JSONArray(BuroLlcTestData.text("data/ui/prof/stark.json")), optOut))
    }
}
