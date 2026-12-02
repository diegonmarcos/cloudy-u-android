package com.diegonmarcos.cloudme

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * #2038 3a the page load policy: "Prefetch on Wi-Fi" (the default) or "Lazy load", app-wide and per page, kept in files/load-policy.json.
 * Under Lazy load the background job downloads 0 bytes (its fetch is never called) and the section pager fills a lazy page only when it is
 * on screen. test/test-page-sizes-2028.sh S5 mutates the wiring red on the sources.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LoadPolicy2038Test {
    @get:Rule val tmp = TemporaryFolder()
    private val now = 1_800_000_000_000L
    private val pages = listOf(LnktreePage("a", "http://127.0.0.1:9/a.html"), LnktreePage("b", "http://127.0.0.1:9/b.html"), LnktreePage("c", "http://127.0.0.1:9/c.html"))

    /** The shipped shape of the background declaration (as DataSaver2028Test). */
    private fun cfg() = LnktreeCacheConfig(
        enabled = true, section = "pers", ttlMs = 30 * LnktreeCacheConfig.DAY_MS, prefetchEnabled = true, prefetchConcurrency = 3, prefetchNetwork = "unmetered",
        prefetchMaxPages = 200, maxSubresourcesPerPage = 20000, maxBytes = 512L * 1024 * 1024, holderMaxWebViews = 8, hardRefreshScope = "page", excludePages = emptySet(),
        strategy = LnktreeCacheConfig.CACHE_TTL, crossOrigin = true, scriptUrls = true, subresourceConcurrency = 8, maxScriptMediaPerPage = 20000,
        fetchDeadlineMs = 60_000, maxFileBytes = 32L * 1024 * 1024, backgroundEnabled = true, backgroundNetwork = LnktreeCacheConfig.UNMETERED,
        attemptsPerPagePerDay = 4, backgroundCrossOrigin = true, backgroundMinFreeBytes = 0, backgroundHarvest = false, evictBySize = false,
        cacheVersion = "2023", cacheVersionWipes = false, assetsPermanent = true, documentMimes = listOf("html", "json"), documentSuffixes = listOf(".html", ".htm", ".json", ".json.js"),
        retryFailedAfterMs = LnktreeCacheConfig.DAY_MS, streamToDisk = false, scanMaxBytes = 8L * 1024 * 1024,
    )

    /** What the background job does with the policy: [LoadPolicy.Choice.background] of every page, through the one fetch path. Returns (requests the network was asked, bytes it sent). */
    private fun backgroundRun(choice: LoadPolicy.Choice): Pair<Int, Long> {
        val root = tmp.newFolder(); val c = cfg()
        val store = LnktreeCacheStore(root, { now }); store.openFor(c)
        val asked = AtomicInteger(); val sent = AtomicLong()
        val ledger = FetchLedger(File(root, FetchLedger.FILE)) { now }
        val auto = AutoFetch(c, ledger, store, { true }, { _, _ ->
            asked.incrementAndGet(); val body = "<html><body>page</body></html>".toByteArray(); sent.addAndGet(body.size.toLong()); Fetched("text/html", null, 200, body)
        }, {}, { Long.MAX_VALUE }, { "wifi" }, { now })
        auto.run(choice.background(pages))
        return asked.get() to sent.get()
    }

    @Test fun `Lazy load downloads 0 bytes in the background, Prefetch on Wi-Fi fills the pages`() {
        val (askedPrefetch, bytesPrefetch) = backgroundRun(LoadPolicy.Choice())
        assertTrue("the control: Prefetch on Wi-Fi does download ($askedPrefetch requests)", askedPrefetch > 0 && bytesPrefetch > 0)
        assertEquals("Lazy load: no request and 0 bytes", 0 to 0L, backgroundRun(LoadPolicy.Choice(LoadPolicy.Mode.LAZY)))
        // per page: under Lazy load one page set to Prefetch on Wi-Fi is the only one filled; under Prefetch one page set to Lazy load is left out
        val onlyB = LoadPolicy.Choice(LoadPolicy.Mode.LAZY).withPage("b", LoadPolicy.Mode.PREFETCH)
        assertEquals(listOf("b"), onlyB.background(pages).map { it.id }); assertTrue(backgroundRun(onlyB).first > 0)
        assertEquals(listOf("a", "c"), LoadPolicy.Choice().withPage("b", LoadPolicy.Mode.LAZY).background(pages).map { it.id })
    }

    @Test fun `the background job exists only while some page is Prefetch on Wi-Fi`() {
        assertTrue(LoadPolicy.Choice().anyBackground)
        assertFalse(LoadPolicy.Choice(LoadPolicy.Mode.LAZY).anyBackground)
        assertTrue(LoadPolicy.Choice(LoadPolicy.Mode.LAZY).withPage("a", LoadPolicy.Mode.PREFETCH).anyBackground)
        assertFalse(LoadPolicy.Choice(LoadPolicy.Mode.LAZY).withPage("a", LoadPolicy.Mode.PREFETCH).withPage("a", null).anyBackground)
        assertTrue("a page override wins over the app-wide mode", LoadPolicy.Choice().withPage("a", LoadPolicy.Mode.LAZY).lazy("a"))
        assertFalse(LoadPolicy.Choice().withPage("a", LoadPolicy.Mode.LAZY).lazy("b"))
    }

    @Test fun `the choice is kept in a file and read back - a missing or broken file is the default, Prefetch on Wi-Fi`() {
        val f = File(tmp.newFolder(), LoadPolicy.FILE)
        assertEquals(LoadPolicy.Choice(), LoadPolicy.read(f))
        val c = LoadPolicy.Choice(LoadPolicy.Mode.LAZY, mapOf("lt-qrcode" to LoadPolicy.Mode.PREFETCH, "ig2" to LoadPolicy.Mode.LAZY))
        LoadPolicy.write(f, c)
        assertEquals(c, LoadPolicy.read(f))
        assertEquals("""{"mode":"lazy","pages":{"ig2":"lazy","lt-qrcode":"prefetch_wifi"}}""", f.readText())
        f.writeText("not json"); assertEquals(LoadPolicy.Choice(), LoadPolicy.read(f))
        f.writeText("""{"mode":"sometimes","pages":{"a":"never","b":"lazy"}}"""); assertEquals(LoadPolicy.Choice(LoadPolicy.Mode.PREFETCH, mapOf("b" to LoadPolicy.Mode.LAZY)), LoadPolicy.read(f))
        assertNull(LoadPolicy.Mode.of("x"))
    }

    @Test fun `the section pager fills a lazy page only when it is on screen`() {
        val lazy = setOf("b")
        val q = PageFetchQueue(listOf("a", "b", "c"), 0, lazy = { it in lazy })
        assertEquals("a", q.next()); q.complete("a")
        assertEquals("the lazy page off screen is skipped", "c", q.next()); q.complete("c")
        assertNull("nothing else is filled in the background", q.next())
        assertEquals(PageFetchQueue.State.IDLE, q.stateOf("b"))
        q.show("b"); assertEquals("opened, it is stored", "b", q.next()); q.complete("b")
        val all = PageFetchQueue(listOf("a", "b"), 0, lazy = { true })
        assertNull("app-wide Lazy load: the pager fetches nothing off screen", all.next())
        all.show("b"); assertEquals("b", all.next())
        assertEquals("the default (no policy) is the old order", "a", PageFetchQueue(listOf("a", "b"), 0).next())
    }

    @Test fun `the export's policy section names the load policy and the per-page choices`() {
        assertEquals("Load policy", CacheManagerModel.loadPolicy(LoadPolicy.Choice()).single().first)
        val lines = CacheManagerModel.loadPolicy(LoadPolicy.Choice(LoadPolicy.Mode.LAZY, mapOf("b" to LoadPolicy.Mode.PREFETCH, "a" to LoadPolicy.Mode.LAZY)))
        assertTrue(lines[0].second.startsWith("Lazy load"))
        assertEquals("Load policy per page" to "a: lazy, b: prefetch_wifi", lines[1])
    }
}
