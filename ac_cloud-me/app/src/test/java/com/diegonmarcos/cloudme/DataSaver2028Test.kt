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
        val active = AtomicInteger(); val peak = AtomicInteger()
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
            val a = active.incrementAndGet(); peak.accumulateAndGet(a) { x, y -> maxOf(x, y) }
            try { answer(c, path) } finally { active.decrementAndGet() }
        }
        private fun answer(c: java.net.Socket, path: String) {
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
    private fun cfg(maxBytes: Long = 512L * 1024 * 1024, evict: Boolean = false, pages: Int = 3, files: Int = 8, minFree: Long = 0, attempts: Int = 4) = LnktreeCacheConfig(
        enabled = true, section = "pers", ttlMs = 30 * day, prefetchEnabled = true, prefetchConcurrency = pages, prefetchNetwork = "unmetered",
        prefetchMaxPages = 200, maxSubresourcesPerPage = 20000, maxBytes = maxBytes, holderMaxWebViews = 8, hardRefreshScope = "page", excludePages = emptySet(),
        strategy = LnktreeCacheConfig.CACHE_TTL, crossOrigin = true, scriptUrls = true, subresourceConcurrency = files, maxScriptMediaPerPage = 20000,
        fetchDeadlineMs = 60_000, maxFileBytes = 32L * 1024 * 1024, backgroundEnabled = true, backgroundNetwork = LnktreeCacheConfig.UNMETERED,
        attemptsPerPagePerDay = attempts, backgroundCrossOrigin = true, backgroundMinFreeBytes = minFree, backgroundHarvest = false, evictBySize = evict,
        cacheVersion = "2023", cacheVersionWipes = false, assetsPermanent = true, documentMimes = listOf("html", "json"), documentSuffixes = listOf(".html", ".htm", ".json", ".json.js"),
        retryFailedAfterMs = day, streamToDisk = true, scanMaxBytes = 8L * 1024 * 1024,
    )

    private class Rig(val store: LnktreeCacheStore, val auto: AutoFetch, val log: MutableList<String>, val unmetered: java.util.concurrent.atomic.AtomicBoolean, val free: AtomicLong, val done: AtomicInteger)

    private fun rig(c: LnktreeCacheConfig, root: File = tmp.newFolder(), unmeteredWhile: ((Int) -> Boolean)? = null): Rig {
        val store = LnktreeCacheStore(root, { now }); store.openFor(c)   // what the app does at every process start, an update included
        val log = Collections.synchronizedList(ArrayList<String>())
        val un = java.util.concurrent.atomic.AtomicBoolean(true); val free = AtomicLong(Long.MAX_VALUE); val done = AtomicInteger()
        val auto = AutoFetch(c, FetchLedger(File(root, FetchLedger.FILE)) { now }, store, { un.get() && (unmeteredWhile?.invoke(done.get()) ?: true) },
            { u, onChunk -> HttpFetch.get(u, 5_000, 5_000, c, onChunk, if (c.streamToDisk) store.spool else null).also { done.incrementAndGet() } }, { log += it }, { free.get() }, { "wifi" }, { now })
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
        val r = rig(cfg(attempts = 1))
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
        val r2 = rig(cfg(attempts = 1), r.store.root)
        val out2 = r2.auto.run(pages).associate { it.page to it.result }
        assertEquals(mapOf("ok" to "fresh", "two" to "fresh", "p304" to "attempted-today", "p404" to "attempted-today", "pempty" to "attempted-today"), out2)
        assertEquals("second run: no request", asked, site.requests()); assertEquals("second run: 0 bytes", sent, site.sent.get())

        // the next day: a page that always answers empty or non-200 is asked for once, and not again that day
        now += day
        val r3 = rig(cfg(attempts = 1), r.store.root)
        r3.auto.run(pages); r3.auto.run(pages); r3.auto.page(page("p404"), "pager"); r3.auto.page(page("pempty"), "open")
        assertEquals(asked + 3, site.requests())
        for (f in listOf("/p304/", "/p404/", "/pempty/")) assertEquals("once more the next day: $f", 2, site.count(f))
        for (f in okFiles("ok")) assertEquals("a fresh complete copy is never re-checked: $f", 1, site.count(f))
    }

    @Test fun `a second background request for a stored URL fetches zero bytes and is logged as a loop with its caller, whatever its age`() {
        okPage("ok")
        val r = rig(cfg()); r.auto.run(listOf(page("ok")))
        val css = "${site.base}/ok/style.css"; val asked = site.requests(); val sent = site.sent.get()
        val again = r.auto.fetch(css, "ok", "test-caller")
        assertEquals("not fetched", asked, site.requests()); assertEquals(sent, site.sent.get())
        assertEquals("the stored copy answers, from its file", "body{background:url(bg.png)}", again!!.file!!.readText()); assertEquals(0, again.body.size)
        val line = r.log.single { it.startsWith("AUTO_FETCH_LOOP") }
        assertTrue(line, line.contains("url=$css") && line.contains("page=ok") && line.contains("caller=test-caller") && line.contains("action=not-fetched"))
        assertEquals(1L, r.auto.ledger.value("t.loops")); assertEquals(1L, r.auto.ledger.value("d.loops")); assertEquals("counted for its page", 1L, r.auto.ledger.loops("ok"))
        // the same file asked for another page of the site: the stored copy is reused, still no network (counted apart from loops)
        assertNotNull(r.auto.fetch(css, "sibling", "job"))
        assertEquals(asked, site.requests()); assertEquals(1L, r.auto.ledger.value("t.reused")); assertEquals(1L, r.auto.ledger.value("t.loops"))
        // the page document too while it is fresh, and with no page named (any holder counts)
        assertNotNull(r.auto.fetch(page("ok").url, null, "job")); assertEquals(asked, site.requests()); assertEquals(2L, r.auto.ledger.value("t.loops"))
        // the detector does not depend on the process: after a restart the first request for a file stored before it is a loop
        now += 60_000
        val r2 = rig(cfg(), r.store.root); assertNotNull(r2.auto.fetch(css, "ok", "job")); assertEquals(asked, site.requests()); assertEquals(3L, r2.auto.ledger.value("t.loops"))
        // nor on age: an asset has no ttl. A year later it is still not downloaded
        now += 365 * day
        val r3 = rig(cfg(), r.store.root); assertNotNull(r3.auto.fetch(css, "ok", "job")); assertEquals(asked, site.requests()); assertEquals(4L, r3.auto.ledger.value("t.loops")); assertEquals("three of them named the page", 3L, r3.auto.ledger.loops("ok"))
        // a page DOCUMENT past ttl_days may be downloaded again; a copy the user cleared may be downloaded again at once
        assertNotNull(r3.auto.fetch(page("ok").url, "ok", "job")); assertEquals(asked + 1, site.requests())
        r3.store.clearPage("ok")
        assertNotNull(r3.auto.fetch(css, "ok", "job")); assertEquals(asked + 2, site.requests())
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
        val old = cfg(maxBytes = 2_000, evict = true).copy(backgroundEnabled = false, prefetchNetwork = "connected", prefetchMaxPages = 0, maxSubresourcesPerPage = 0, assetsPermanent = false, streamToDisk = false, ttlMs = 7 * day)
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

    @Test fun `a background fill stores the files of other origins too, each once`() {
        // the same server under another host name is another origin: a CDN image in the HTML, a media URL named by a data file, one seen at run time
        val other = "http://localhost:${site.port}"
        site.routes["/x/"] = R(200, html, "<html><script src=\"data.js\"></script><img src=\"$other/cdn/a.png\"><img src=\"own.png\"></html>".toByteArray())
        site.routes["/x/data.js"] = R(200, "application/javascript", "var m=[\"$other/cdn/b.jpg\",\"${site.base}/x/c.jpg\"];".toByteArray())
        site.routes["/x/own.png"] = R(200, "image/png", ByteArray(10)); site.routes["/x/c.jpg"] = R(200, "image/jpeg", ByteArray(10))
        site.routes["/cdn/a.png"] = R(200, "image/png", ByteArray(10)); site.routes["/cdn/b.jpg"] = R(200, "image/jpeg", ByteArray(10)); site.routes["/cdn/runtime.png"] = R(200, "image/png", ByteArray(10))
        val r = rig(cfg())
        assertEquals("complete", r.auto.run(listOf(page("x")), { listOf("$other/cdn/runtime.png") }).single().result)
        for (f in listOf("/x/", "/x/data.js", "/x/own.png", "/x/c.jpg", "/cdn/a.png", "/cdn/b.jpg", "/cdn/runtime.png")) assertEquals(f, 1, site.count(f))
        assertTrue(cfg().forBackground().crossOrigin)
        val asked = site.requests()
        assertEquals("fresh", rig(cfg(), r.store.root).auto.run(listOf(page("x"))).single().result); assertEquals(asked, site.requests())
    }

    /** The shape of mySocials: every page loads the data files as scripts, and one data file names hundreds of videos and images on a CDN (another host). */
    private fun ig(videos: Int = 509, images: Int = 929): Triple<List<String>, List<String>, List<String>> {
        val cdn = "http://localhost:${site.port}"
        val v = (1..videos).map { "/cdn/v$it.mp4" }; val i = (1..images).map { "/cdn/p$it.jpg" }; val dead = (1..3).map { "/cdn/dead$it.mp4" }
        for (d in listOf("ig", "ig0")) {
            site.routes["/$d.html"] = R(200, html, "<html><link rel=\"stylesheet\" href=\"style.css\"><script src=\"data-ig2.json.js\"></script><script src=\"script.js\"></script><img src=\"avatar-$d.png\"></html>".toByteArray())
            site.routes["/avatar-$d.png"] = R(200, "image/png", ByteArray(300) { 4 })
        }
        site.routes["/style.css"] = R(200, "text/css", "body{background:url(bg.png)}".toByteArray()); site.routes["/bg.png"] = R(200, "image/png", ByteArray(200) { 1 })
        site.routes["/script.js"] = R(200, "application/javascript", "var a=1;".toByteArray())
        site.routes["/data-ig2.json.js"] = R(200, "application/javascript", ("globalThis.D=[" + (v + i + dead).joinToString(",") { "\"$cdn$it\"" } + "]").toByteArray())
        v.forEach { site.routes[it] = R(200, "video/mp4", ByteArray(2000) { 6 }) }; i.forEach { site.routes[it] = R(200, "image/jpeg", ByteArray(500) { 7 }) }
        return Triple(v, i, dead)
    }
    private fun igPage(d: String) = LnktreePage(d, "${site.base}/$d.html")
    private val igOwn = listOf("/ig.html", "/ig0.html", "/avatar-ig.png", "/avatar-ig0.png", "/style.css", "/bg.png", "/script.js", "/data-ig2.json.js")

    @Test fun `a full fill over an ig2-like site downloads each of its 509 videos and 929 images exactly once, and a second full run downloads zero bytes`() {
        val (v, i, dead) = ig()
        val pages = listOf(igPage("ig"), igPage("ig0"))
        val r = rig(cfg())
        val wiped = Collections.synchronizedList(ArrayList<String>()); r.store.onWipe = { wiped += it }
        assertEquals(listOf("complete", "complete"), r.auto.run(pages).map { it.result })
        for (f in v + i + dead + igOwn) assertEquals("downloaded exactly once: $f", 1, site.count(f))
        assertEquals("and nothing else was asked", v.size + i.size + dead.size + igOwn.size, site.requests())
        assertEquals("every body byte went over the unmetered network", site.sent.get(), r.auto.ledger.value("t.bytes.wifi")); assertEquals(0L, r.auto.ledger.value("t.bytes.mobile"))
        assertEquals("no loop was needed to get there", 0L, r.auto.ledger.value("t.loops"))
        assertTrue("downloads in parallel stay within pages x files: ${site.peak.get()}", site.peak.get() <= 3 * 8)
        for (p in pages) { assertTrue(r.store.complete(p.id, p.url)); assertEquals(2000L, r.store.get(p.id, "http://localhost:${site.port}${v.last()}")!!.body.length()) }
        assertTrue("the whole set is stored, far over max_cache_mb in proportion: ${r.store.totalBytes()}", r.store.totalBytes() >= v.size * 2000L + i.size * 500L)
        assertTrue("nothing was deleted: $wiped", wiped.isEmpty()); assertEquals("no spool file is left", 0, r.store.spool.listFiles()?.size ?: 0)

        // the second full run, a new process: nothing is asked, nothing is downloaded
        val asked = site.requests(); val sent = site.sent.get()
        now += 60_000
        val r2 = rig(cfg(), r.store.root)
        assertEquals(listOf("fresh", "fresh"), r2.auto.run(pages).map { it.result })
        assertEquals("second run: no request", asked, site.requests()); assertEquals("second run: 0 bytes", sent, site.sent.get())
        // and the pager and an opened page, which run the same path
        assertEquals("fresh", r2.auto.page(igPage("ig"), "pager").result); assertEquals("fresh", r2.auto.page(igPage("ig0"), "open").result)
        assertEquals(asked, site.requests())
    }

    @Test fun `an app update downloads zero bytes - a new cache_version wipes nothing, and the wipe it replaced downloaded everything again`() {
        val (v, i, _) = ig(videos = 40, images = 60)
        val pages = listOf(igPage("ig"), igPage("ig0"))
        val r = rig(cfg()); r.auto.run(pages)
        val asked = site.requests(); val sent = site.sent.get(); val bytes = r.store.totalBytes()
        // the update: a new process, a new build with another cache_version (the last two updates bumped it: 2019, then 2023)
        now += day
        val updated = cfg().copy(cacheVersion = "2099")
        val store = LnktreeCacheStore(r.store.root, { now })
        assertFalse("the update wipes nothing", store.openFor(updated)); assertEquals(bytes, store.totalBytes())
        val r2 = rig(updated, r.store.root)
        assertEquals(listOf("fresh", "fresh"), r2.auto.run(pages).map { it.result })
        assertEquals("after the update: no request", asked, site.requests()); assertEquals("after the update: 0 bytes", sent, site.sent.get())
        for (f in v + i) assertEquals(1, site.count(f))
        // the mechanism it replaces (cache_version_wipes absent = true, head 505fd8c8): the same update deletes every copy and the next run downloads the whole set again
        val before = updated.copy(cacheVersion = "2100", cacheVersionWipes = true)
        assertTrue(LnktreeCacheStore(r.store.root, { now }).openFor(before))
        rig(before, r.store.root).auto.run(pages)
        assertEquals("the wipe made every file a second download", 2 * asked, site.requests())
    }

    @Test fun `a file stored again is never absent for a page reading it at the same moment, so it is not downloaded twice`() {
        // run 46926801700 (x86_64): the update test's first fill asked 112 times for 111 files. The fill stores again the 404 tombstone AutoFetch has just
        // stored; put() deleted the old meta before renaming the new one, and the other page's findAny() read in between, saw no copy and asked again
        val store = LnktreeCacheStore(tmp.newFolder(), { now })
        val dead = "http://localhost:1/cdn/dead1.mp4"; val img = "http://127.0.0.1:1/bg.png"
        store.put("ig", dead, "text/plain", null, 404, ByteArray(0)); store.put("ig", img, "image/png", null, 200, ByteArray(200) { 1 })
        val stop = java.util.concurrent.atomic.AtomicBoolean(); val writes = AtomicInteger()
        val writer = Thread { while (!stop.get()) { store.put("ig", dead, "text/plain", null, 404, ByteArray(0)); store.put("ig", img, "image/png", null, 200, ByteArray(200) { 1 }); writes.incrementAndGet() } }
        writer.start()
        var reads = 0; var absent = 0
        val end = System.nanoTime() + 1_500_000_000L
        try { while (System.nanoTime() < end) { reads++; if (store.findAny(dead) == null) absent++; if (store.get("ig", img) == null) absent++ } } finally { stop.set(true); writer.join() }
        assertTrue("the writer ran: ${writes.get()}", writes.get() > 100)
        assertEquals("reads that found no copy while it was stored again ($reads reads, ${writes.get()} writes)", 0, absent)
        assertEquals(404, store.findAny(dead)!!.second.status); assertEquals(200L, store.get("ig", img)!!.body.length())
        assertEquals("no temporary file is left", emptyList<String>(), store.pageDir("ig").list()!!.filter { it.endsWith("tmp") })
    }

    @Test fun `past ttl_days only the page documents are downloaded again - every stored asset is reused, none is downloaded`() {
        val (v, i, dead) = ig(videos = 40, images = 60)
        val r = rig(cfg()); assertEquals("complete", r.auto.run(listOf(igPage("ig"))).single().result)
        val media = "http://localhost:${site.port}${v.first()}"; val inode = r.store.get("ig", media)!!.body
        now += 31 * day
        site.routes["/ig.html"] = R(200, html, String(site.routes["/ig.html"]!!.body).replace("<html>", "<html><!-- v2 -->").toByteArray())
        val r2 = rig(cfg(), r.store.root)
        val out = r2.auto.run(listOf(igPage("ig"))).single()
        assertEquals(TtlPrefetch.Action.REFETCH, out.action); assertEquals("replaced", out.result)
        assertEquals("the page document: again", 2, site.count("/ig.html")); assertEquals("its data file: again", 2, site.count("/data-ig2.json.js"))
        for (f in v + i + listOf("/style.css", "/bg.png", "/script.js", "/avatar-ig.png")) assertEquals("an asset is never downloaded again: $f", 1, site.count(f))
        for (f in dead) assertEquals("a dead reference is asked again only with its page: $f", 2, site.count(f))
        assertTrue(r2.store.get("ig", igPage("ig").url)!!.body.readText().contains("v2")); assertTrue(r2.store.complete("ig", igPage("ig").url))
        assertEquals("the asset is the file it was", inode.absolutePath, r2.store.get("ig", media)!!.body.absolutePath); assertEquals(2000L, inode.length())
        assertEquals(0L, r2.auto.ledger.value("t.loops"))
        // a declared version change of the page (invalidate.rules) does the same, at once, and only for the pages it names
        val asked = site.requests()
        val v2 = cfg().copy(invalidate = listOf("${site.base}/ig.html" to "2"))
        val r3 = rig(v2, r.store.root)
        assertEquals(TtlPrefetch.Action.REFETCH, r3.auto.run(listOf(igPage("ig"))).single().action)
        assertEquals("documents and dead references only", asked + 2 + dead.size, site.requests())
        assertEquals("fresh", rig(v2, r.store.root).auto.run(listOf(igPage("ig"))).single().result); assertEquals(asked + 2 + dead.size, site.requests())
    }

    @Test fun `a download is streamed to disk through one 64 kB buffer, never held in memory, and a body over max_file_mb is not started`() {
        val big = 24 * 1024 * 1024
        site.routes["/big.mp4"] = R(200, "video/mp4", ByteArray(big) { 9 })
        val r = rig(cfg())
        val f = r.auto.fetch("${site.base}/big.mp4", "p", "job")!!
        assertEquals("no body bytes in memory", 0, f.body.size); assertEquals(big.toLong(), f.file!!.length()); assertEquals(big.toLong(), f.size)
        r.store.put("p", "${site.base}/big.mp4", f)
        assertEquals("stored by a rename, the spool is empty", 0, r.store.spool.listFiles()?.size ?: 0); assertEquals(big.toLong(), r.store.get("p", "${site.base}/big.mp4")!!.body.length())
        // the copy itself: whatever the body size, the largest piece ever held is the one buffer
        var largest = 0; var writes = 0
        val sink = object : java.io.OutputStream() { override fun write(b: Int) { writes++ }; override fun write(b: ByteArray, off: Int, len: Int) { writes++; largest = maxOf(largest, len); assertEquals(BoundedRead.BUFFER, b.size) } }
        val copied = AtomicLong()
        val res = BoundedRead.copy(java.io.ByteArrayInputStream(ByteArray(5 * 1024 * 1024)), sink, 0, 0, copied = copied)
        assertEquals(0, (res as BoundedRead.Result.Ok).bytes.size); assertEquals(5L * 1024 * 1024, copied.get()); assertTrue(largest <= BoundedRead.BUFFER); assertTrue(writes >= 80)
        assertTrue(BoundedRead.copy(java.io.ByteArrayInputStream(ByteArray(300_000)), sink, 100_000, 0) is BoundedRead.Result.TooLarge)
        // a body announced as larger than max_file_mb: a known skip (file-cap), no body read
        val small = cfg().copy(maxFileBytes = 1024 * 1024)
        val r2 = rig(small)
        val capped = r2.auto.fetch("${site.base}/big.mp4", "p", "job")!!
        assertEquals(LnktreePrefetch.VIDEO_CAPPED, capped.status); assertEquals("file-cap", capped.encoding); assertEquals(0L, r2.auto.ledger.value("t.bytes"))
    }

    @Test fun `a mark left by a cap that is no longer declared reads as not stored, so the file is downloaded once`() {
        site.routes["/v/"] = R(200, html, "<html><video><source src=\"clip.mp4\"></video></html>".toByteArray())
        site.routes["/v/clip.mp4"] = R(200, "video/mp4", ByteArray(700) { 8 })
        val clip = "${site.base}/v/clip.mp4"
        // the state a build before #2028 left: the page stored, its video marked video-total-cap (the 96 MB cap) and so counted as "known"
        val root = tmp.newFolder(); val old = LnktreeCacheStore(root, { now })
        old.put("v", page("v").url, html, null, 200, site.routes["/v/"]!!.body); old.writeRefs("v", listOf(clip))
        old.put("v", clip, "video/mp4", null, LnktreePrefetch.VIDEO_CAPPED, ByteArray(0), "video-total-cap")
        assertTrue("before: complete without the video", old.complete("v", page("v").url))
        val r = rig(cfg(), root)
        assertNull(r.store.get("v", clip)); assertFalse(r.store.complete("v", page("v").url))
        assertEquals("complete", r.auto.run(listOf(page("v"))).single().result)
        assertEquals(1, site.count("/v/clip.mp4")); assertEquals("the page document is not downloaded for it", 0, site.count("/v/")); assertEquals(700L, r.store.get("v", clip)!!.body.length())
        assertEquals("fresh", rig(cfg(), root).auto.run(listOf(page("v"))).single().result); assertEquals(1, site.requests())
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

    @Test fun `an explicit user refresh on a metered network downloads the page document and reuses every stored asset`() {
        okPage("ok")
        val r = rig(cfg()); r.auto.run(listOf(page("ok")))
        r.unmetered.set(false); now += 2 * day
        val asked = site.requests()
        // the pull-down: the page's documents are deleted (its assets stay), then refilled by the user's path
        assertTrue(LnktreeResolver.hardRefresh("ok", cfg(), r.store) > 0)
        assertNull(r.store.get("ok", page("ok").url)); assertNotNull("an asset survives the pull-down", r.store.get("ok", "${site.base}/ok/i1.png"))
        assertEquals("gate-closed", r.auto.page(page("ok"), "open").result); assertEquals(asked, site.requests())
        val o = r.auto.userPage(page("ok"))
        assertEquals("complete", o.result); assertEquals("one request: the page document", asked + 1, site.requests()); assertEquals(2, site.count("/ok/"))
        for (f in okFiles("ok") - "/ok/") assertEquals("not downloaded again: $f", 1, site.count(f))
        assertTrue(r.auto.ledger.value("d.user") > 0)
        assertEquals("fill complete user", r.auto.ledger.lastResult("ok")!!.second)
        // a file the refreshed document newly names is not downloaded on the metered network (the page on screen loads it itself); it comes on the next unmetered run
        site.routes["/ok/"] = R(200, html, String(site.routes["/ok/"]!!.body).replace("</html>", "<img src=\"new.png\"></html>").toByteArray()); site.routes["/ok/new.png"] = R(200, "image/png", ByteArray(50))
        LnktreeResolver.hardRefresh("ok", cfg(), r.store)
        assertEquals("partial", r.auto.userPage(page("ok")).result); assertEquals(0, site.count("/ok/new.png")); assertEquals(3, site.count("/ok/"))
        r.unmetered.set(true)
        assertEquals("complete", r.auto.page(page("ok"), "pager").result); assertEquals(1, site.count("/ok/new.png")); assertEquals(3, site.count("/ok/"))
        assertEquals("fresh", r.auto.page(page("ok"), "pager").result); assertEquals(asked + 3, site.requests())
    }

}
