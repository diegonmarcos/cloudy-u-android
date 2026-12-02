package com.diegonmarcos.cloudme

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2038 E Android counted about 250 MB of Cache above the declared page set. What can hold it, and what now bounds it: the leftovers of interrupted work
 * in the page cache (a refetch's staging, a copy moved aside by a swap, half-written files, a body whose meta was never written) are removed when the
 * store opens; a refetch that throws leaves no staging; the WebView's own HTTP cache (a second copy of what the page cache stores) has a declared cap;
 * Cache & Data names each of them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CacheExtra2038Test {
    @get:Rule val tmp = TemporaryFolder()
    private val decl = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONObject("lnktree_cache")
    private val cfg = LnktreeCacheConfig.parse(decl)
    private fun w(root: File, path: String, n: Int) = File(root, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(n) { 5 }) }

    @Test fun `the store opens and removes what interrupted work left, and nothing a page holds`() {
        val root = tmp.newFolder("lnktree-cache")
        val s = LnktreeCacheStore(root)
        s.put("a", "https://a.example/", "text/html", null, 200, ByteArray(300) { 1 })
        s.put("a", "https://a.example/x.png", "image/png", null, 200, ByteArray(700) { 2 })
        s.put("a", "https://cdn.example/v.mp4", "video/mp4", null, 200, ByteArray(900) { 3 })
        val kept = s.totalBytes()
        w(root, ".staging/a/a/k1.body", 4000); w(root, ".staging/a/a/k1.meta", 40); w(root, ".staging/a/.shared/all/k2.body", 6000)
        w(root, ".old/a.123/k3.body", 2000)
        w(root, "a/k4.77-99.tmp", 500); w(root, "a/k5.77-99.mtmp", 50); w(root, "a/orphan.body", 1500)
        val s2 = LnktreeCacheStore(root); s2.openFor(cfg)
        val sw = s2.lastSweep!!
        assertEquals(7, sw.files); assertEquals(4000L + 40 + 6000 + 2000 + 500 + 50 + 1500, sw.bytes)
        assertEquals(mapOf("staging" to 10_040L, "old" to 2000L, "tmp" to 550L, "orphan" to 1500L), sw.byKind)
        assertFalse(File(root, ".staging").walkTopDown().any { it.isFile }); assertFalse(File(root, ".old").walkTopDown().any { it.isFile })
        assertEquals("every stored file stays", kept, s2.totalBytes())
        assertEquals(700L, s2.get("a", "https://a.example/x.png")!!.body.length()); assertNotNull(s2.get("a", "https://a.example/"))
        assertTrue(s2.sweepLeftovers().files == 0)
        assertTrue(sw.line().startsWith("CACHE_SWEEP files=7"))
    }

    @Test fun `a refetch whose fill throws leaves no staging behind and keeps the live copy`() {
        val root = tmp.newFolder("lnktree-cache")
        val s = LnktreeCacheStore(root); s.applyPolicy(cfg)
        val p = LnktreePage("a", "https://a.example/")
        s.put("a", p.url, "text/html", null, 200, "<html>old</html>".toByteArray())
        val thrown = runCatching { TtlPrefetch.page(p, cfg, s, { u -> s.stagingFor("a").put("a", u + "x", "text/plain", null, 200, ByteArray(10)); throw IllegalStateException("boom") }, TtlPrefetch.Action.REFETCH) }.exceptionOrNull()
        assertTrue(thrown is IllegalStateException)
        assertFalse("no staging is left", File(root, ".staging").walkTopDown().any { it.isFile })
        assertEquals("<html>old</html>", s.get("a", p.url)!!.body.readText())
    }

    @Test fun `the WebView HTTP cache has a declared cap, measured on its folder, and the decision clears only over it`() {
        assertEquals(64L * 1024 * 1024, cfg.webHttpCacheMaxBytes)
        assertEquals(0L, LnktreeCacheConfig.parse(JSONObject()).webHttpCacheMaxBytes)
        val cache = tmp.newFolder("cache")
        w(cache, "WebView/Default/HTTP Cache/Cache_Data/f_000001", 3000); w(cache, "WebView/Default/HTTP Cache/Code Cache/js/x", 700); w(cache, "lnktree-cache/a/1.body", 9999)
        assertEquals(3700L, WebHttpCache.bytes(WebHttpCache.dir(cache)))
        assertEquals(0L, WebHttpCache.bytes(File(cache, "nope")))
        assertTrue(WebHttpCache.over(3701, 3700)); assertFalse(WebHttpCache.over(3700, 3700)); assertFalse("no cap, never cleared", WebHttpCache.over(Long.MAX_VALUE, 0))
    }

    @Test fun `Cache and Data names the leftovers before the page cache, and the breakdown still sums to the whole tree`() {
        val data = tmp.newFolder("data"); val cache = File(data, "cache"); val code = File(data, "code_cache"); val files = File(data, "files")
        w(data, "cache/lnktree-cache/a/1.body", 5000); w(data, "cache/lnktree-cache/.staging/a/a/2.body", 4000); w(data, "cache/lnktree-cache/.old/a.1/3.body", 300)
        w(data, "cache/lnktree-cache/.spool/9.part", 77); w(data, "cache/WebView/Default/HTTP Cache/x", 3000); w(data, "code_cache/z", 11)
        val b = CacheManagerModel.buckets(data, cache, code, files).associate { it.label to it.folder.bytes }
        assertEquals(4000L, b["Page cache: refetch staging (leftover)"]); assertEquals(300L, b["Page cache: replaced copies (leftover)"]); assertEquals(77L, b["Page cache: downloads in progress (spool)"])
        assertEquals("the page cache row is what the pages hold", 5000L, b["Page cache"]); assertEquals(3000L, b["WebView HTTP cache"])
        assertEquals(FolderScan.of("all", data).bytes, b.values.sum())
        val clean = tmp.newFolder("clean"); w(clean, "cache/lnktree-cache/a/1.body", 10)
        assertTrue("no leftover, no row", CacheManagerModel.bucketSpecs(clean, File(clean, "cache"), null, File(clean, "files")).none { it.label.contains("leftover") })
    }
}
