package com.diegonmarcos.cloudme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** #2028 Configs > Cache & Data: every number the page shows comes from here (the declared sizes, the on-device sizes, the ledger), so it is tested without a device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CacheManager2028Test {
    @get:Rule val tmp = TemporaryFolder()
    private val now = 1_800_000_000_000L
    private val cfg = LnktreeCacheConfig(
        enabled = true, section = "pers", ttlMs = 30 * LnktreeCacheConfig.DAY_MS, prefetchEnabled = true, prefetchConcurrency = 1, prefetchNetwork = "unmetered", prefetchMaxPages = 200,
        maxSubresourcesPerPage = 20000, maxBytes = 512L * 1024 * 1024, holderMaxWebViews = 8, hardRefreshScope = "page", excludePages = emptySet(), strategy = LnktreeCacheConfig.CACHE_TTL,
        crossOrigin = true, backgroundEnabled = true, evictBySize = false, cacheVersionWipes = false, assetsPermanent = true, documentMimes = listOf("html", "json"),
        documentSuffixes = listOf(".html", ".json", ".json.js"), backgroundMinFreeBytes = 1024L * 1024 * 1024, attemptsPerPagePerDay = 4, siteStorageMaxBytes = 50L * 1024 * 1024,
    )
    private val a = LnktreePage("a", "https://site.example/a.html"); private val b = LnktreePage("b", "https://site.example/b.html")
    private val video = "https://cdn.example/v.mp4"; private val onlyA = "https://cdn.example/a-only.jpg"

    private fun filled(): Pair<LnktreeCacheStore, FetchLedger> {
        val root = tmp.newFolder(); val s = LnktreeCacheStore(root, { now }); s.openFor(cfg)
        for (p in listOf(a, b)) {
            s.registerPage(p.id, p.url)
            s.put(p.id, p.url, "text/html", null, 200, ByteArray(1000))
            s.put(p.id, "https://site.example/data.json.js", "application/javascript", null, 200, ByteArray(500))
            s.put(p.id, "https://site.example/style.css", "text/css", null, 200, ByteArray(300))
            s.put(p.id, video, "video/mp4", null, 200, ByteArray(9000))                       // another host: stored once, shared
            s.put(p.id, "https://cdn.example/gone.jpg", "image/jpeg", null, 404, ByteArray(0))
        }
        s.put("a", onlyA, "image/jpeg", null, 200, ByteArray(700))
        s.writeRefs("a", listOf("https://site.example/data.json.js", "https://site.example/style.css", video, "https://cdn.example/gone.jpg", onlyA))
        s.writeRefs("b", listOf("https://site.example/data.json.js", "https://site.example/style.css", video, "https://cdn.example/gone.jpg", "https://cdn.example/not-yet.jpg"))
        val l = FetchLedger(File(root, FetchLedger.FILE)) { now }
        l.add(4000, "wifi", "a"); l.add(250, "mobile", "a", user = true); l.loop("a"); l.loop("a"); l.result("a", "fill complete start"); l.flush()
        return s to l
    }

    private val sizes = PageSizes.parse("""{"measured_at":"2026-12-02T14:19:55Z","totals":{"unique_bytes":123456,"unique_files":7,"unmeasurable_files":2},"pages":{
        "a":{"url":"https://site.example/a.html","bytes":11500,"files":5,"own_host_bytes":1800,"other_host_bytes":9700,"document_bytes":1500,"asset_bytes":10000,"media_files":2,"media_bytes":9700,"video_files":1,"video_bytes":9000,"unmeasurable":[{"url":"https://cdn.example/gone.jpg","reason":"http 404"}]},
        "dead":{"url":"https://x.example/","bytes":0,"files":0,"unmeasurable":[{"url":"https://x.example/","reason":"http 403"}]}}}""")

    @Test fun `a page row shows the declared size, the stored documents and assets apart, the date, the state, the last result, the bytes per network and the loop hits`() {
        val (s, l) = filled()
        val r = CacheManagerModel.row(a, cfg, s, l, sizes)
        assertEquals(11500L, r.declared!!.bytes); assertEquals(9000L, r.declared!!.videoBytes); assertEquals(1, r.declared!!.unmeasurable)
        assertEquals("documents: the page and its data file", 2, r.stored.docFiles); assertEquals("assets: the stylesheet, the shared video, its own image", 3, r.stored.assetFiles); assertEquals(1, r.stored.marks)
        assertTrue(r.stored.docBytes >= 1500); assertTrue(r.stored.assetBytes >= 10_000); assertTrue("meta files are small", r.stored.bytes < 14_000)
        assertEquals(now, r.cachedAt); assertEquals("complete", r.state); assertEquals(0, r.missing)
        assertEquals("fill complete start", r.lastResult!!.second)
        assertEquals(mapOf("wifi" to 4000L, "mobile" to 250L, "other" to 0L), r.today); assertEquals(r.today, r.total); assertEquals(2L, r.loops)
        val rb = CacheManagerModel.row(b, cfg, s, l, sizes)
        assertNull("a page the measurement does not hold says so", rb.declared); assertEquals("incomplete", rb.state); assertEquals(1, rb.missing); assertEquals(0L, rb.loops)
        assertEquals("no copy", CacheManagerModel.row(LnktreePage("c", "https://site.example/c.html"), cfg, s, l, sizes).state)
        assertTrue(CacheManagerModel.declared(r.declared).contains("other hosts")); assertEquals("not measured", CacheManagerModel.declared(null))
        assertTrue("an unmeasured page is never shown as 0", CacheManagerModel.declared(sizes.of("dead")).startsWith("could not be measured"))
        assertEquals(123456L, sizes.uniqueBytes); assertEquals(2, sizes.size); assertEquals(0, PageSizes.parse("not json").size)
    }

    @Test fun `clearing one page keeps the files another page still uses, and clears nothing else`() {
        val (s, _) = filled()
        assertTrue(s.clearPageExclusive("a", listOf("a", "b")) > 0)
        assertNull(s.get("a", a.url)); assertNull("its own shared file goes", s.get("b", onlyA))
        assertNotNull("the page b is whole", s.get("b", b.url)); assertEquals("the video b names stays", 9000L, s.get("b", video)!!.body.length())
        assertEquals(0, CacheManagerModel.row(a, cfg, s, FetchLedger(File(s.root, "x")), sizes).stored.docFiles)
    }

    @Test fun `the folder breakdown names every folder, sums to the whole tree and counts a hard-linked file once`() {
        val data = tmp.newFolder("data"); val cache = File(data, "cache"); val code = File(data, "code_cache"); val files = File(data, "files")
        fun w(path: String, n: Int) = File(data, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(n)) }
        w("cache/lnktree-cache/a/1.body", 5000); w("cache/WebView/Default/HTTP Cache/x", 3000); w("cache/other-thing/y", 70); w("code_cache/z", 11)
        w("app_webview/Default/IndexedDB/db", 40_000); w("app_webview/Default/Service Worker/CacheStorage/c", 60_000); w("app_webview/pref_store", 9)
        w("files/inventory_photos/p1.img", 800); w("files/cloud-me-api/r.json", 90); w("files/unknown-writer/big.bin", 77_000); w("databases/work.db", 600); w("shared_prefs/p.xml", 20)
        val link = File(data, "cache/lnktree-cache/b/1.body").apply { parentFile!!.mkdirs() }
        val linked = runCatching { java.nio.file.Files.createLink(link.toPath(), File(data, "cache/lnktree-cache/a/1.body").toPath()) }.isSuccess
        val b = CacheManagerModel.buckets(data, cache, code, files)
        val by = b.associate { it.label to it.folder.bytes }
        assertEquals(if (linked) 5000L else 10_000L, by["Page cache"]); assertEquals(3000L, by["WebView HTTP cache"]); assertEquals(11L, by["Code cache"]); assertEquals(70L, by["cache/other-thing"])
        assertEquals(40_000L, by["WebView site storage/IndexedDB"]); assertEquals(60_000L, by["WebView site storage/Service Worker"]); assertEquals(9L, by["WebView profile/pref_store"])
        assertEquals(800L, by["Inventory photos"]); assertEquals(90L, by["API cache"]); assertEquals("a folder nobody declared has a row of its own", 77_000L, by["files/unknown-writer"])
        assertEquals(600L, by["data/databases"]); assertEquals(20L, by["data/shared_prefs"])
        val whole = FolderScan.of("all", data)
        assertEquals("nothing is left out and nothing is counted twice", whole.bytes, b.sumOf { it.folder.bytes })
        assertEquals(whole.files, b.sumOf { it.folder.files })
        assertEquals(3000L + 70 + 11 + (if (linked) 5000 else 10_000), b.filter { it.kind == "cache" }.sumOf { it.folder.bytes })
        assertTrue(b.first { it.label == "Page cache" }.folder.newest > 0)
        assertEquals("1.50 GB", CacheManagerModel.human(1610612736L)); assertEquals("495.0 MB", CacheManagerModel.human(495L * 1024 * 1024)); assertEquals("12 B", CacheManagerModel.human(12))
    }

    @Test fun `the policy rows state the declaration and an origin over the site storage cap is the one cleared`() {
        val p = CacheManagerModel.policy(cfg).toMap()
        assertTrue(p["Background downloads"]!!.startsWith("unmetered Wi-Fi only")); assertTrue(p["Assets (images, videos, CSS, JS, fonts)"]!!.startsWith("downloaded once"))
        assertTrue(p["Page documents (HTML, data files)"]!!.contains("30 days")); assertEquals("none: nothing is deleted for size", p["Size cap"]); assertEquals("wipes nothing", p["App update"])
        assertTrue(p["Site storage per origin"]!!.contains("50.0 MB"))
        val usage = mapOf("https://a.example" to 49L * 1024 * 1024, "https://b.example" to 51L * 1024 * 1024, "https://c.example" to 900L * 1024 * 1024)
        assertEquals(listOf("https://b.example", "https://c.example"), CacheManagerModel.overCap(usage, cfg.siteStorageMaxBytes))
        assertTrue(CacheManagerModel.overCap(usage, 0).isEmpty())
        assertFalse(cfg.backgroundHarvest)
    }
}
