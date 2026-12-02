package com.diegonmarcos.cloudme

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * #2028 the page cache and mobile data. The app used 11.25 GB of mobile data in a month; these tests pin the mechanism and the rules that replace it:
 * a background download happens only on an unmetered network, only for a page with no copy (or one past ttl_days), each URL once (the loop detector),
 * nothing stored is deleted for size, and a metered network gets zero background bytes. The fixtures are a real HTTP server on the loopback interface
 * answered through the app's own GET ([HttpFetch]), so "0 bytes" is what the server saw, not what a fake counted.
 */
class DataSaver2028Test {
    @get:Rule val tmp = TemporaryFolder()
    private val day = LnktreeCacheConfig.DAY_MS
    private var now = 1_800_000_000_000L

    /** One answer of the fixture site. */
    private class R(val status: Int, val mime: String = "text/plain", val body: ByteArray = ByteArray(0), val location: String? = null)

    /** A small HTTP/1.1 server on 127.0.0.1 (plain sockets): every request and every body byte it sent is counted. */
    private class Site {
        val routes = ConcurrentHashMap<String, R>()
        val hits = ConcurrentHashMap<String, AtomicInteger>()
        val sent = AtomicLong()
        private val socket = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        val port: Int get() = socket.localPort
        val base: String get() = "http://127.0.0.1:$port"
        private val pool = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
        init {
            pool.execute {
                while (!socket.isClosed) {
                    val c = runCatching { socket.accept() }.getOrNull() ?: break
                    pool.execute { runCatching { c.use { serve(it) } } }
                }
            }
        }
        private fun serve(c: java.net.Socket) {
            val inp = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val path = inp.readLine()?.split(' ')?.getOrNull(1) ?: return
            while (true) { val l = inp.readLine() ?: break; if (l.isEmpty()) break }
            hits.computeIfAbsent(path) { AtomicInteger() }.incrementAndGet()
            val r = routes[path] ?: R(404)
            val head = StringBuilder("HTTP/1.1 ${r.status} X\r\nConnection: close\r\nContent-Type: ${r.mime}\r\nContent-Length: ${r.body.size}\r\n")
            if (r.location != null) head.append("Location: ${r.location}\r\n")
            val out = c.getOutputStream()
            out.write(head.append("\r\n").toString().toByteArray(Charsets.ISO_8859_1))
            if (r.status != 304) { out.write(r.body); sent.addAndGet(r.body.size.toLong()) }
            out.flush()
        }
        fun requests(): Int = hits.values.sumOf { it.get() }
        fun count(path: String): Int = hits[path]?.get() ?: 0
        fun close() { socket.close(); pool.shutdownNow() }
    }

    private val site = Site()
    @After fun stop() = site.close()

    /** The shipped shape of build.json::ui.lnktree_cache (LnktreeCacheDeclTest asserts the real declaration says the same). */
    private fun cfg(maxBytes: Long = 512L * 1024 * 1024, evict: Boolean = false, pages: Int = 3, files: Int = 8, minFree: Long = 0, attempts: Int = 1) = LnktreeCacheConfig(
        enabled = true, section = "pers", ttlMs = 30 * day, prefetchEnabled = true, prefetchConcurrency = pages, prefetchNetwork = "unmetered",
        prefetchMaxPages = 200, maxSubresourcesPerPage = 3000, maxBytes = maxBytes, holderMaxWebViews = 8, hardRefreshScope = "page", excludePages = emptySet(),
        strategy = LnktreeCacheConfig.CACHE_TTL, crossOrigin = true, scriptUrls = true, subresourceConcurrency = files, maxScriptMediaPerPage = 2500,
        fetchDeadlineMs = 60_000, maxFileBytes = 32L * 1024 * 1024, backgroundEnabled = true, backgroundNetwork = LnktreeCacheConfig.UNMETERED,
        attemptsPerPagePerDay = attempts, backgroundCrossOrigin = false, backgroundMinFreeBytes = minFree, backgroundHarvest = false, evictBySize = evict,
    )

    private class Rig(val store: LnktreeCacheStore, val auto: AutoFetch, val log: MutableList<String>, val unmetered: java.util.concurrent.atomic.AtomicBoolean, val free: AtomicLong, val done: AtomicInteger)

    private fun rig(c: LnktreeCacheConfig, root: File = tmp.newFolder(), unmeteredWhile: ((Int) -> Boolean)? = null): Rig {
        val store = LnktreeCacheStore(root, { now })
        val log = Collections.synchronizedList(ArrayList<String>())
        val un = java.util.concurrent.atomic.AtomicBoolean(true); val free = AtomicLong(Long.MAX_VALUE); val done = AtomicInteger()
        val auto = AutoFetch(c, FetchLedger(File(root, FetchLedger.FILE)) { now }, store, { un.get() && (unmeteredWhile?.invoke(done.get()) ?: true) },
            { u, onChunk -> HttpFetch.get(u, 5_000, 5_000, c, onChunk).also { done.incrementAndGet() } }, { log += it }, { free.get() }, { "wifi" }, { now })
        return Rig(store, auto, log, un, free, done)
    }

    private val html = "text/html"
    /** A whole page: stylesheet (naming a background), script, image, a dead image (404), an empty script (200, no bytes), a moved image (302). */
    private fun okPage(dir: String, images: Int = 1, imageBytes: Int = 300) {
        val imgs = (1..images).joinToString("") { "<img src=\"i$it.png\">" }
        site.routes["/$dir/"] = R(200, html, "<html><link rel=\"stylesheet\" href=\"style.css\"><script src=\"app.js\"></script><script src=\"empty.js\"></script>$imgs<img src=\"gone.png\"><img src=\"moved.png\"></html>".toByteArray())
        site.routes["/$dir/style.css"] = R(200, "text/css", "body{background:url(bg.png)}".toByteArray())
        site.routes["/$dir/bg.png"] = R(200, "image/png", ByteArray(200) { 1 })
        site.routes["/$dir/app.js"] = R(200, "application/javascript", "var a=1;".toByteArray())
        site.routes["/$dir/empty.js"] = R(200, "application/javascript")
        (1..images).forEach { site.routes["/$dir/i$it.png"] = R(200, "image/png", ByteArray(imageBytes) { 2 }) }
        site.routes["/$dir/moved.png"] = R(302, location = "/$dir/target.png")
        site.routes["/$dir/target.png"] = R(200, "image/png", ByteArray(100) { 3 })
        // gone.png has no route: 404
    }
    private fun page(dir: String) = LnktreePage(dir, "${site.base}/$dir/")
    private fun okFiles(dir: String, images: Int = 1) = listOf("/$dir/", "/$dir/style.css", "/$dir/bg.png", "/$dir/app.js", "/$dir/empty.js", "/$dir/gone.png", "/$dir/moved.png", "/$dir/target.png") + (1..images).map { "/$dir/i$it.png" }

    @Test fun `a metered network gets zero background bytes from the job, the pager and an opened page`() {
        okPage("a"); okPage("b")
        val r = rig(cfg()); r.unmetered.set(false)
        val out = r.auto.run(listOf(page("a"), page("b")))
        assertEquals(listOf("gate-closed", "gate-closed"), out.map { it.result })
        assertEquals("gate-closed", r.auto.page(page("a"), "pager").result)      // PageFetchQueue: a page not on screen
        assertEquals("gate-closed", r.auto.page(page("b"), "open").result)       // the completion of an opened page
        assertNull(r.auto.fetch("${site.base}/a/style.css", "a", "miss"))        // a file the open page asked for
        assertEquals("the server was never asked", 0, site.requests()); assertEquals(0L, site.sent.get())
        assertEquals(0L, r.auto.ledger.value("t.bytes")); assertEquals(0L, r.auto.ledger.value("t.fetches"))
        assertTrue("the stop is logged once with its reason: ${r.log}", r.log.count { it.startsWith("AUTO_FETCH_STOPPED reason=metered") } == 1)
        assertEquals("a refused page keeps its attempt of the day", 0L, r.auto.ledger.attempts("a"))
        // the network rule: only the capability AND Android's own verdict together mean unmetered (a metered Wi-Fi or hotspot is metered)
        assertTrue(NetRule.unmetered(true, false)); assertFalse(NetRule.unmetered(false, false)); assertFalse(NetRule.unmetered(true, true)); assertFalse(NetRule.unmetered(false, true))
    }

    @Test fun `on an unmetered network a full fill fetches every file exactly once and a second run downloads zero bytes`() {
        okPage("ok"); okPage("two")
        site.routes["/p304/"] = R(304, html)                                   // always "not modified" (the app sends no validator): never a page
        site.routes["/pempty/"] = R(200, html)                                 // a 200 with nothing in it (#2023)
        // /p404/ has no route
        val pages = listOf(page("ok"), page("two"), page("p304"), page("p404"), page("pempty"))
        val r = rig(cfg())
        val out = r.auto.run(pages).associate { it.page to it.result }
        assertEquals(mapOf("ok" to "complete", "two" to "complete", "p304" to "failed", "p404" to "failed", "pempty" to "failed"), out)
        for (f in okFiles("ok") + okFiles("two") + listOf("/p304/", "/p404/", "/pempty/")) assertEquals("asked once: $f", 1, site.count(f))
        assertEquals("nothing else was asked", okFiles("ok").size * 2 + 3, site.requests())
        assertTrue(r.store.complete("ok", page("ok").url)); assertEquals(404, r.store.get("ok", "${site.base}/ok/gone.png")!!.status)
        assertEquals("the redirect was followed and stored", 100L, r.store.get("ok", "${site.base}/ok/moved.png")!!.body.length())
        assertNull("an empty 200 is not stored as the page", r.store.get("pempty", page("pempty").url))
        assertEquals("every body byte is in the ledger, under its network kind", site.sent.get(), r.auto.ledger.value("t.bytes.wifi"))
        assertTrue(r.auto.ledger.value("t.page.ok.wifi") > 0)

        // the second run, the same day: a new process (the ledger and the store are read from disk again)
        val asked = site.requests(); val sent = site.sent.get()
        val r2 = rig(cfg(), r.store.root)
        val out2 = r2.auto.run(pages).associate { it.page to it.result }
        assertEquals(mapOf("ok" to "fresh", "two" to "fresh", "p304" to "attempted-today", "p404" to "attempted-today", "pempty" to "attempted-today"), out2)
        assertEquals("second run: no request", asked, site.requests()); assertEquals("second run: 0 bytes", sent, site.sent.get())

        // the next day: a page that always answers empty or non-200 is asked for once, and not again that day
        now += day
        val r3 = rig(cfg(), r.store.root)
        r3.auto.run(pages); r3.auto.run(pages); r3.auto.page(page("p404"), "pager"); r3.auto.page(page("pempty"), "open")
        assertEquals(asked + 3, site.requests())
        for (f in listOf("/p304/", "/p404/", "/pempty/")) assertEquals("once more the next day: $f", 2, site.count(f))
        for (f in okFiles("ok")) assertEquals("a fresh complete copy is never re-checked: $f", 1, site.count(f))
    }

    @Test fun `a second request for a stored URL within its ttl fetches zero bytes and is logged as a loop with its caller`() {
        okPage("ok")
        val r = rig(cfg()); r.auto.run(listOf(page("ok")))
        val css = "${site.base}/ok/style.css"; val asked = site.requests(); val sent = site.sent.get()
        val again = r.auto.fetch(css, "ok", "test-caller")
        assertEquals("not fetched", asked, site.requests()); assertEquals(sent, site.sent.get())
        assertEquals("the stored copy answers", "body{background:url(bg.png)}", String(again!!.body))
        val line = r.log.single { it.startsWith("AUTO_FETCH_LOOP") }
        assertTrue(line, line.contains("url=$css") && line.contains("page=ok") && line.contains("caller=test-caller") && line.contains("action=not-fetched"))
        assertEquals(1L, r.auto.ledger.value("t.loops")); assertEquals(1L, r.auto.ledger.value("d.loops"))
        // the same file asked for another page of the site: the stored copy is reused, still no network (counted apart from loops)
        assertNotNull(r.auto.fetch(css, "sibling", "job"))
        assertEquals(asked, site.requests()); assertEquals(1L, r.auto.ledger.value("t.reused")); assertEquals(1L, r.auto.ledger.value("t.loops"))
        // the main page too, and with no page named (any holder counts)
        assertNotNull(r.auto.fetch(page("ok").url, null, "job")); assertEquals(asked, site.requests()); assertEquals(2L, r.auto.ledger.value("t.loops"))
        // the detector survives a restart (it is on disk)
        val r2 = rig(cfg(), r.store.root); assertNotNull(r2.auto.fetch(css, "ok", "job")); assertEquals(asked, site.requests()); assertEquals(3L, r2.auto.ledger.value("t.loops"))
        // past ttl_days the URL may be downloaded again; a copy the user cleared may be downloaded again at once
        r2.store.clearPage("ok")
        assertNotNull(r2.auto.fetch(css, "ok", "job")); assertEquals(asked + 1, site.requests())
        now += 31 * day
        r2.store.put("ok", css, "text/css", null, 200, "old".toByteArray())
        assertNotNull(r2.auto.fetch(css, "ok", "job")); assertEquals(asked + 2, site.requests())
    }

    @Test fun `switching to metered in the middle of a run stops the fetches at once, and nothing fetched before is fetched again`() {
        okPage("ok", images = 6)
        // one file at a time, so "at once" is exact: the network turns metered when the third download has finished
        val c = cfg(pages = 1, files = 1)
        val r = rig(c, unmeteredWhile = { finished -> finished < 3 })
        val out = r.auto.run(listOf(page("ok")))
        assertEquals("three downloads, then none", 3, site.requests())
        assertEquals("partial", out.single().result); assertFalse(r.store.complete("ok", page("ok").url))
        assertTrue(r.log.any { it.startsWith("AUTO_FETCH_STOPPED reason=metered") })
        assertEquals("a run stopped by the network does not use up the page's attempt", 0L, r.auto.ledger.attempts("ok"))
        // unmetered again: the rest is fetched, every file exactly once over both runs
        val r2 = rig(c, r.store.root)
        assertEquals("complete", r2.auto.run(listOf(page("ok"))).single().result)
        for (f in okFiles("ok", 6)) assertEquals("once over both runs: $f", 1, site.count(f))
    }

    @Test fun `a body is cut off when the network turns metered while it arrives`() {
        site.routes["/big.bin"] = R(200, "application/octet-stream", ByteArray(4 * 1024 * 1024) { 5 })
        val r = rig(cfg())
        val chunks = AtomicInteger()
        val auto = AutoFetch(cfg(), r.auto.ledger, r.store, { chunks.get() == 0 }, { u, onChunk -> HttpFetch.get(u, 5_000, 5_000, cfg(), { n -> chunks.incrementAndGet(); onChunk(n) }) }, { r.log += it }, clock = { now })
        assertNull(auto.fetch("${site.base}/big.bin", "p", "job"))
        assertEquals("stopped at the first chunk", 1, chunks.get())
        assertTrue("only the first chunk was read: ${r.auto.ledger.value("t.bytes")}", r.auto.ledger.value("t.bytes") in 1..(64 * 1024))
        assertNull("a cut-off body is not stamped as downloaded", r.auto.ledger.stampedAt("${site.base}/big.bin"))
    }

    @Test fun `nothing is evicted for size, in the run or after it, and the cache may hold more than max_cache_mb`() {
        okPage("a", images = 5, imageBytes = 1000); okPage("b", images = 5, imageBytes = 1000)
        val pages = listOf(page("a"), page("b"))
        val c = cfg(maxBytes = 2_000)                       // the two pages hold about 12 kB: six times the cap
        val r = rig(c)
        val wiped = Collections.synchronizedList(ArrayList<String>()); r.store.onWipe = { wiped += it }
        assertTrue(r.auto.run(pages).all { it.result == "complete" })
        assertTrue("no file was deleted: $wiped", wiped.isEmpty())
        assertTrue("the store is over the old cap and whole: ${r.store.totalBytes()}", r.store.totalBytes() > 5 * c.maxBytes)
        for (p in pages) { assertTrue(r.store.complete(p.id, p.url)); (1..5).forEach { assertEquals(1000L, r.store.get(p.id, "${p.url}i$it.png")!!.body.length()) } }
        // every path that used to trim (after a fill, after an opened page, the live swap) deletes nothing under the declaration
        r.store.trimFor(c); LiveSwap.refresh(page("a"), c, r.store) { null }
        assertTrue(wiped.isEmpty()); assertTrue(r.store.complete("a", page("a").url))
        val asked = site.requests(); val sent = site.sent.get()
        assertTrue(rig(c, r.store.root).auto.run(pages).all { it.result == "fresh" })
        assertEquals("second run: 0 bytes", sent, site.sent.get()); assertEquals(asked, site.requests())
    }

    @Test fun `the mechanism before 2028 - trimming to max_cache_mb during the run made every run download the same files again`() {
        okPage("a", images = 5, imageBytes = 1000); okPage("b", images = 5, imageBytes = 1000)
        val pages = listOf(page("a"), page("b"))
        // the declaration of head 505fd8c8 in small: any network, no gate, the cap evicts (evict_by_size absent = true), the set is larger than the cap
        val old = cfg(maxBytes = 2_000, evict = true).copy(backgroundEnabled = false, prefetchNetwork = "connected", prefetchMaxPages = 0, maxSubresourcesPerPage = 0)
        val store = LnktreeCacheStore(tmp.newFolder(), { now })
        val get = { u: String -> HttpFetch.get(u, 5_000, 5_000, old) }
        TtlPrefetch.run(pages, old, store, get)
        val first = site.sent.get(); val firstAsked = site.requests()
        assertTrue("the run deleted what it had fetched", pages.any { !store.complete(it.id, it.url) })
        val perRun = (2..4).map { val before = site.sent.get(); TtlPrefetch.run(pages, old, store, get); site.sent.get() - before }
        assertTrue("every later run downloads again: $perRun (first $first)", perRun.all { it > 0 })
        assertTrue("requests keep growing: ${site.requests()} > $firstAsked", site.requests() > firstAsked)
        assertTrue("some file was downloaded on every run", site.hits.values.any { it.get() >= 4 })
    }

    @Test fun `a background fill stays on the page's own origin and its declared caps`() {
        // the same server under another host name is another origin: a CDN image in the HTML, and a media URL named by a data file
        val other = "http://localhost:${site.port}"
        site.routes["/x/"] = R(200, html, "<html><script src=\"data.js\"></script><img src=\"$other/cdn/a.png\"><img src=\"own.png\"></html>".toByteArray())
        site.routes["/x/data.js"] = R(200, "application/javascript", "var m=[\"$other/cdn/b.jpg\",\"${site.base}/x/c.jpg\"];".toByteArray())
        site.routes["/x/own.png"] = R(200, "image/png", ByteArray(10)); site.routes["/x/c.jpg"] = R(200, "image/jpeg", ByteArray(10))
        site.routes["/cdn/a.png"] = R(200, "image/png", ByteArray(10)); site.routes["/cdn/b.jpg"] = R(200, "image/jpeg", ByteArray(10))
        val r = rig(cfg())
        assertEquals("complete", r.auto.run(listOf(page("x")), { listOf("$other/cdn/runtime.png") }).single().result)
        assertEquals(0, site.count("/cdn/a.png")); assertEquals(0, site.count("/cdn/b.jpg")); assertEquals(0, site.count("/cdn/runtime.png"))
        for (f in listOf("/x/", "/x/data.js", "/x/own.png", "/x/c.jpg")) assertEquals(f, 1, site.count(f))
        assertTrue(cfg().crossOrigin); assertFalse(cfg().forBackground().crossOrigin)   // a stored copy of another origin may still answer; the background does not download one
    }

    @Test fun `low free storage pauses new background downloads and deletes nothing`() {
        okPage("a"); okPage("b")
        val c = cfg(minFree = 1024L * 1024 * 1024)
        val r = rig(c); r.auto.run(listOf(page("a")))
        val asked = site.requests(); val bytes = r.store.totalBytes()
        r.free.set(c.backgroundMinFreeBytes - 1)
        assertEquals("low-storage", r.auto.closedBy())
        assertEquals("gate-closed", r.auto.run(listOf(page("a"), page("b"))).last().result)
        assertEquals(asked, site.requests()); assertEquals("what is stored stays", bytes, r.store.totalBytes()); assertTrue(r.store.complete("a", page("a").url))
        r.free.set(c.backgroundMinFreeBytes)
        assertEquals("complete", r.auto.run(listOf(page("b"))).single().result)
    }

    @Test fun `an explicit user refresh refills the page on a metered network, and only that`() {
        okPage("ok")
        val r = rig(cfg()); r.auto.run(listOf(page("ok")))
        r.unmetered.set(false); now += 2 * day
        val asked = site.requests()
        // the pull-down: the page's copy is deleted, then refilled by the user's path
        assertTrue(LnktreeResolver.hardRefresh("ok", cfg(), r.store) > 0)
        assertEquals("gate-closed", r.auto.page(page("ok"), "open").result); assertEquals(asked, site.requests())
        val o = r.auto.userPage(page("ok"))
        assertEquals("complete", o.result); assertEquals(asked + okFiles("ok").size, site.requests())
        assertTrue(r.auto.ledger.value("d.user") > 0)
        assertEquals("fill complete user", r.auto.ledger.lastResult("ok")!!.second)
        // and the copy it stored is protected by the loop detector like any other
        r.unmetered.set(true)
        assertEquals("fresh", r.auto.page(page("ok"), "pager").result); assertEquals(asked + okFiles("ok").size, site.requests())
    }
}
