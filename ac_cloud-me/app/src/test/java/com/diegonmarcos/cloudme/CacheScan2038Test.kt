package com.diegonmarcos.cloudme

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * #2038 Configs > Cache & Data was stuck on "Measuring the device…": nothing was drawn until one block had read everything. The scan under
 * test reads one value at a time into its own cell. With a disk that is slow, that fails or that never answers: every declared page is
 * there from the start, each row says what its read is doing, a failure or a silence never blocks the next row, the late answer still
 * arrives, and the last answers are kept for the next opening. Robolectric only for org.json and the clipboard.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CacheScan2038Test {
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun tearDown() { scope.cancel() }

    private val a = LnktreePage("a", "https://site.example/a.html"); private val b = LnktreePage("b", "https://site.example/b.html"); private val c = LnktreePage("c", "https://site.example/c.html")
    private val static = listOf(a, b, c)
    private fun usage(n: Long) = LnktreeCacheStore.PageUsage(n, 1, n * 10, 2, 0)
    private fun pageRow(p: LnktreePage, n: Long) = CacheManagerModel.PageRow(p.id, p.url, null, usage(n), 1_700_000_000_000L, "complete", 0, 1_700_000_000_500L to "fill complete start",
        mapOf("wifi" to n, "mobile" to 0L, "other" to 0L), mapOf("wifi" to n * 2, "mobile" to 0L, "other" to 0L), 3L)

    /** A disk whose reads wait on [gate] (closed = slow), fail for the ids of [failing], and never answer for the ids of [stuck] until [late] opens. */
    private inner class FakeDisk(val gate: CountDownLatch = CountDownLatch(0), val failing: Set<String> = emptySet(), val stuck: Set<String> = emptySet(), val late: CountDownLatch = CountDownLatch(1), val androidStats: Triple<Long, Long, Long>? = Triple(10L, 30L, 20L)) : CacheDisk {
        val reads = AtomicInteger()
        private fun slow() { reads.incrementAndGet(); assertTrue("the gate never opened", gate.await(20, TimeUnit.SECONDS)) }
        override fun pages(): List<LnktreePage> { slow(); return static }
        override fun row(p: LnktreePage, memo: LnktreeCacheStore.ScanMemo): CacheManagerModel.PageRow {
            slow()
            if (p.id in stuck) late.await(20, TimeUnit.SECONDS)
            if (p.id in failing) throw java.io.IOException("the folder of ${p.id} cannot be listed")
            return pageRow(p, 100L * (p.id[0] - 'a' + 1))
        }
        override fun folderSpecs(): List<CacheManagerModel.FolderSpec> { slow(); return listOf(CacheManagerModel.FolderSpec("Page cache", "cache", File("/x/cache")), CacheManagerModel.FolderSpec("data/no_backup", "data", File("/x/no_backup"))) }
        override fun folder(spec: CacheManagerModel.FolderSpec, seen: MutableSet<Any>): CacheManagerModel.Bucket {
            slow()
            if (spec.label in failing) throw SecurityException("no access")
            return CacheManagerModel.Bucket(spec.label, spec.kind, spec.dir.path, FolderScan.Folder(spec.label, 5000, 51, 1_700_000_000_000L, 1_600_000_000_000L))
        }
        override fun android(): Triple<Long, Long, Long>? { slow(); return androidStats }
        override fun store(): CacheScan.StoreTotals { slow(); return CacheScan.StoreTotals(9000, 4000, 123456) }
        override fun ledger(): Map<String, Long> { slow(); return mapOf("d.bytes.wifi" to 7L, "t.loops" to 2L) }
    }

    private fun until(what: String, ms: Long = 15_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) { if (System.currentTimeMillis() > end) throw AssertionError("timed out waiting for: $what"); Thread.sleep(10) }
    }

    @Test fun `every declared page is listed before the disk answers anything, then the rows fill one by one`() {
        val gate = CountDownLatch(1); val disk = FakeDisk(gate)
        val scan = CacheScan(disk, scope, Dispatchers.IO, timeoutMs = 60_000)
        scan.start(static)
        assertEquals("the static list is the page list at once", static, scan.pages)
        assertTrue(scan.running)
        until("the first read to start") { disk.reads.get() >= 1 }
        assertEquals("the first read is in flight and nothing has answered", Cell.Status.READING, scan.android.status)
        assertNull(scan.android.value); assertTrue("no row was read yet", scan.rows.values.none { it.value != null }); assertEquals(0, scan.passes)
        assertEquals("reading…", scan.android.note(System.currentTimeMillis()))
        gate.countDown()
        until("the pass to end") { scan.passes == 1 && !scan.running }
        assertEquals(listOf(Cell.Status.OK, Cell.Status.OK, Cell.Status.OK), static.map { scan.rows[it.id]!!.status })
        assertEquals(listOf(100L, 200L, 300L), static.map { scan.rows[it.id]!!.value!!.stored.docBytes })
        assertEquals(Triple(10L, 30L, 20L), scan.android.value); assertEquals(9000L, scan.store.value!!.storeBytes); assertEquals(7L, scan.ledger.value!!["d.bytes.wifi"])
        assertEquals(listOf("Page cache", "data/no_backup"), scan.folderSpecs.value!!.map { it.label })
        assertEquals(51, scan.folders["data/no_backup"]!!.value!!.folder.files)
        assertEquals("a fresh answer needs no note", "", scan.rows["a"]!!.note(System.currentTimeMillis()))
    }

    @Test fun `a read that fails says why and blocks nothing`() {
        val disk = FakeDisk(failing = setOf("b", "Page cache"), androidStats = null)
        val scan = CacheScan(disk, scope, Dispatchers.IO, timeoutMs = 60_000)
        scan.start(static)
        until("the pass to end") { scan.passes == 1 }
        assertEquals(Cell.Status.ERROR, scan.rows["b"]!!.status)
        assertEquals("could not be read: IOException: the folder of b cannot be listed", scan.rows["b"]!!.note(0))
        assertEquals("the rows after it were read", Cell.Status.OK, scan.rows["c"]!!.status); assertEquals(Cell.Status.OK, scan.rows["a"]!!.status)
        assertEquals(Cell.Status.ERROR, scan.android.status); assertTrue(scan.android.note(0), scan.android.note(0).contains("Android gave no storage numbers"))
        assertEquals(Cell.Status.ERROR, scan.folders["Page cache"]!!.status); assertTrue(scan.folders["Page cache"]!!.note(0).contains("SecurityException: no access"))
        assertEquals("the folder after the failed one was measured", Cell.Status.OK, scan.folders["data/no_backup"]!!.status)
    }

    @Test fun `a read that does not answer in time says so, the scan goes on, and the late answer still arrives`() {
        val late = CountDownLatch(1); val disk = FakeDisk(stuck = setOf("a"), late = late)
        val scan = CacheScan(disk, scope, Dispatchers.IO, timeoutMs = 1_000)
        scan.start(static)
        until("the pass to end without the stuck row") { scan.passes == 1 }
        val stuck = scan.rows["a"]!!
        assertEquals(Cell.Status.TIMEOUT, stuck.status); assertNull(stuck.value)
        assertTrue(stuck.note(stuck.since + 4_000), stuck.note(stuck.since + 4_000).startsWith("no answer after 4 s, still reading"))
        assertEquals("the other rows did not wait for it", listOf(Cell.Status.OK, Cell.Status.OK), listOf("b", "c").map { scan.rows[it]!!.status })
        assertNotNull(scan.folders["data/no_backup"]!!.value)
        late.countDown()
        until("the late answer") { scan.rows["a"]!!.status == Cell.Status.OK }
        assertEquals(100L, scan.rows["a"]!!.value!!.stored.docBytes)
    }

    @Test fun `the last answers are kept and shown with their time when the page opens again, while the new read runs`() {
        val file = File(tmp.newFolder(), CacheScanStore.FILE)
        val first = CacheScan(FakeDisk(), scope, Dispatchers.IO, timeoutMs = 60_000, clock = { 1_800_000_000_000L }, keep = CacheScanStore(file))
        first.start(static)
        until("the first pass and its file") { first.passes == 1 && file.isFile && file.length() > 0 }
        val saved = CacheScanStore(file).load()!!
        assertEquals(setOf("a", "b", "c"), saved.rows.keys); assertEquals(pageRow(b, 200), saved.rows["b"]!!.value); assertEquals(1_800_000_000_000L, saved.rows["b"]!!.at)
        assertEquals(Cell.Status.IDLE, saved.rows["b"]!!.status)
        assertEquals(Triple(10L, 30L, 20L), saved.android!!.value); assertEquals(CacheScan.StoreTotals(9000, 4000, 123456), saved.store!!.value)
        assertEquals(51, saved.folders["data/no_backup"]!!.value!!.folder.files)
        // a new process: the same file, a disk that does not answer yet
        val gate = CountDownLatch(1); val disk = FakeDisk(gate)
        val again = CacheScan(disk, scope, Dispatchers.IO, timeoutMs = 60_000, keep = CacheScanStore(file))
        again.start(static)
        until("the kept answers to show") { again.rows.size == 3 && again.android.value != null && again.android.status == Cell.Status.READING }
        assertEquals("no row waited for the disk", 200L, again.rows["b"]!!.value!!.stored.docBytes)
        assertTrue("the kept value is shown while its new read runs", again.android.status == Cell.Status.READING && again.android.note(0).startsWith("reading… (shown: the read of "))
        assertEquals("last read " + CacheScan.clockTime(1_800_000_000_000L), again.rows["b"]!!.note(0))
        gate.countDown()
        until("the new pass") { again.passes == 1 }
        assertEquals(Cell.Status.OK, again.rows["b"]!!.status)
        assertNull("a file that is not ours is ignored", CacheScanStore.decode("not json")); assertNull(CacheScanStore(File(tmp.root, "absent.json")).load())
    }

    @Test fun `a second start while a pass runs starts nothing, one page can be read again alone`() {
        val gate = CountDownLatch(1); val disk = FakeDisk(gate)
        val scan = CacheScan(disk, scope, Dispatchers.IO, timeoutMs = 60_000)
        scan.start(static); scan.start(static); scan.start(static)
        until("the first read") { disk.reads.get() >= 1 }
        Thread.sleep(100)
        assertEquals("one pass, one read in flight", 1, disk.reads.get())
        gate.countDown()
        until("the pass") { scan.passes == 1 }
        val n = disk.reads.get()
        scan.refresh(b)
        until("the page and the store totals read again") { disk.reads.get() == n + 2 }
        assertEquals(1, scan.passes)
    }

    // ---- the store: one pass reads a meta file once

    private val cfg = LnktreeCacheConfig(
        enabled = true, section = "pers", ttlMs = 30 * LnktreeCacheConfig.DAY_MS, prefetchEnabled = true, prefetchConcurrency = 1, prefetchNetwork = "unmetered", prefetchMaxPages = 200,
        maxSubresourcesPerPage = 20000, maxBytes = 512L * 1024 * 1024, holderMaxWebViews = 8, hardRefreshScope = "page", excludePages = emptySet(), strategy = LnktreeCacheConfig.CACHE_TTL,
        crossOrigin = true, backgroundEnabled = true, evictBySize = false, cacheVersionWipes = false, assetsPermanent = true, documentMimes = listOf("html", "json"),
        documentSuffixes = listOf(".html", ".json", ".json.js"), backgroundMinFreeBytes = 1024L * 1024 * 1024, attemptsPerPagePerDay = 4, siteStorageMaxBytes = 50L * 1024 * 1024,
    )

    @Test fun `a pass with the memo gives the same rows as one without, and reads a shared file once`() {
        val now = 1_800_000_000_000L
        val root = tmp.newFolder(); val s = LnktreeCacheStore(root, { now }); s.openFor(cfg)
        val video = "https://cdn.example/v.mp4"
        for (p in listOf(a, b)) {
            s.registerPage(p.id, p.url)
            s.put(p.id, p.url, "text/html", null, 200, ByteArray(1000))
            s.put(p.id, "https://site.example/data.json.js", "application/javascript", null, 200, ByteArray(500))
            s.put(p.id, video, "video/mp4", null, 200, ByteArray(9000))
            s.put(p.id, "https://cdn.example/gone.jpg", "image/jpeg", null, 404, ByteArray(0))
        }
        s.writeRefs("a", listOf("https://site.example/data.json.js", video, "https://cdn.example/gone.jpg"))
        s.writeRefs("b", listOf("https://site.example/data.json.js", video, "https://cdn.example/gone.jpg", "https://cdn.example/not-yet.jpg"))
        val ledger = FetchLedger(File(root, FetchLedger.FILE)) { now }
        val plain = listOf(a, b, c).map { CacheManagerModel.row(it, cfg, s, ledger, PageSizes.NONE) }
        val memo = LnktreeCacheStore.ScanMemo()
        val fast = listOf(a, b, c).map { p -> s.withMemo(memo) { CacheManagerModel.row(p, cfg, s, ledger, PageSizes.NONE) } }
        assertEquals(plain, fast)
        assertEquals(listOf("complete", "incomplete", "no copy"), fast.map { it.state })
        // the memo is the pass's own view: a file deleted afterwards is still answered from it inside the pass, and read from the disk outside it
        val shared = s.shared!!.metaFile(LnktreeCacheStore.SHARED_ID, video)
        assertTrue(shared.isFile); assertTrue(shared.delete())
        assertNotNull("inside the pass: answered from the memo, the disk was not asked again", s.withMemo(memo) { s.get("a", video) })
        assertNull("outside the pass: the disk as it is", s.get("a", video))
        assertNull("a new pass has a new memo", s.withMemo(LnktreeCacheStore.ScanMemo()) { s.get("a", video) })
    }

    @Test fun `the folders are listed first and measured one by one with the same result as the whole breakdown`() {
        val data = tmp.newFolder("data"); val cache = File(data, "cache"); val code = File(data, "code_cache"); val files = File(data, "files")
        fun w(path: String, n: Int) = File(data, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(n)) }
        w("cache/lnktree-cache/a/1.body", 5000); w("cache/other/y", 70); w("code_cache/z", 11); w("files/cloud-me-api/r.json", 90); w("shared_prefs/p.xml", 20)
        w("no_backup/updater/apk-cache/cloud-mail.apk", 77_000); w("no_backup/updater/apk-cache/cloud-mail.apk.record", 120); w("no_backup/updater/apk-cache/cloud-nav.apk", 50_000); w("no_backup/androidx.work.workdb/x", 300)
        val specs = CacheManagerModel.bucketSpecs(data, cache, code, files)
        val labels = specs.map { it.label }
        assertTrue("the updater's APK downloads have a row of their own: $labels", CacheManagerModel.APK_STORE_LABEL in labels)
        assertTrue("whatever else is in no_backup keeps its own name", "data/no_backup/androidx.work.workdb" in labels)
        assertFalse("no_backup is no longer one unexplained row", "data/no_backup" in labels)
        val seen = HashSet<Any>()
        val measured = specs.map { CacheManagerModel.scan(it, seen) }
        assertEquals(CacheManagerModel.buckets(data, cache, code, files), measured)
        assertEquals(127_120L, measured.first { it.label == CacheManagerModel.APK_STORE_LABEL }.folder.bytes)
        assertEquals("nothing is left out and nothing is counted twice", FolderScan.of("all", data).bytes, measured.sumOf { it.folder.bytes })
        // the named store lists its real files, largest first, and counts every one
        val store = CacheManagerModel.namedStore(CacheManagerModel.APK_STORE_LABEL, File(data, "no_backup/updater"), "the rule", max = 2)
        assertEquals(3, store.files); assertEquals(127_120L, store.bytes); assertEquals("the rule", store.rule)
        assertEquals(listOf("apk-cache/cloud-mail.apk" to 77_000L, "apk-cache/cloud-nav.apk" to 50_000L), store.shown.map { it.path.replace(File.separatorChar, '/') to it.bytes })
        assertEquals(0, CacheManagerModel.namedStore("x", File(data, "absent"), "r").files)
    }

    @Test fun `the page table follows the manifest and the declared sizes, sorted and filtered as asked`() {
        val sizes = PageSizes.parse("""{"pages":{"a":{"url":"u","bytes":1000,"files":1},"b":{"url":"u","bytes":4000,"files":1},"c":{"url":"u","bytes":2000,"files":1}}}""")
        fun usageOf(doc: Long, asset: Long) = LnktreeCacheStore.PageUsage(doc, 1, asset, 1, 0)
        val rows = mapOf("a" to pageRow(a, 0).copy(stored = usageOf(500, 500), state = "complete"), "b" to pageRow(b, 0).copy(stored = usageOf(100, 900), state = "incomplete"))
        fun t(sort: CacheManagerModel.Sort, f: CacheManagerModel.Filter = CacheManagerModel.Filter.ALL) = CacheManagerModel.table(static, sizes, { rows[it] }, sort, f)
        assertEquals(listOf(CacheManagerModel.TableRow("b", 4000, 1000, 25, "incomplete"), CacheManagerModel.TableRow("c", 2000, null, null, "not read"), CacheManagerModel.TableRow("a", 1000, 1000, 100, "complete")), t(CacheManagerModel.Sort.DECLARED))
        assertEquals(listOf("a", "b", "c"), t(CacheManagerModel.Sort.NAME).map { it.id })
        assertEquals(listOf("a", "b", "c"), t(CacheManagerModel.Sort.PERCENT).map { it.id })
        assertEquals(listOf("a", "b", "c"), t(CacheManagerModel.Sort.ON_DISK).map { it.id })
        assertEquals(listOf("a"), t(CacheManagerModel.Sort.NAME, CacheManagerModel.Filter.COMPLETE).map { it.id })
        assertEquals(listOf("b"), t(CacheManagerModel.Sort.NAME, CacheManagerModel.Filter.INCOMPLETE).map { it.id })
        assertEquals(listOf("c"), t(CacheManagerModel.Sort.NAME, CacheManagerModel.Filter.UNREAD).map { it.id })
        assertEquals(emptyList<String>(), t(CacheManagerModel.Sort.NAME, CacheManagerModel.Filter.NO_COPY).map { it.id })
        assertNull(CacheManagerModel.percent(0, 5)); assertNull(CacheManagerModel.percent(null, 5)); assertEquals(150, CacheManagerModel.percent(100, 150))
    }

    @Test fun `the JSON and CSV exports round-trip, and the file is named after the app, the time and the build`() {
        val r = report()
        val o = org.json.JSONObject(CacheExport.json(r))
        assertEquals("Cloud Me", o.getString("app")); assertEquals("abc12345", o.getString("build")); assertEquals(1_800_000_000_000L, o.getLong("report_time"))
        val pages = o.getJSONArray("pages")
        assertEquals(3, pages.length())
        val first = pages.getJSONObject(0)
        assertEquals(CacheExport.CSV_COLUMNS.toSet(), first.keys().asSequence().toSet())
        assertEquals("a", first.getString("page")); assertEquals(11500L, first.getLong("declared_bytes")); assertEquals(1100L, first.getLong("on_disk_bytes")); assertEquals("complete", first.getString("state")); assertEquals("OK", first.getString("read_status"))
        assertTrue("a page that was not read has no size, not a zero", pages.getJSONObject(2).isNull("on_disk_bytes")); assertEquals("IDLE", pages.getJSONObject(2).getString("read_status"))
        assertEquals(100L, o.getJSONObject("android_storage").getLong("data_bytes")); assertEquals("data/no_backup", o.getJSONArray("folders").getJSONObject(0).getString("folder"))
        assertEquals("none", o.getJSONObject("policy").getString("Size cap")); assertEquals("3 declared", o.getJSONObject("totals").getString("Pages"))
        val csv = CacheExport.csv(r).trimEnd('\n').split("\n")
        assertEquals(CacheExport.CSV_COLUMNS.joinToString(","), csv[0]); assertEquals(4, csv.size)
        assertTrue(csv[1], csv[1].startsWith("a,https://site.example/a.html,11500,5,0,1100,100,1,1000,2,0,9,complete,0,"))
        assertTrue("a value with a comma or a quote is quoted", CacheExport.csv(CacheExport.Report("A", "b", "c", 0, emptyList(), listOf(CacheExport.PageLine("x,\"y\"", "u", null, null)), emptyList(), Cell(), emptyList(), emptyList(), emptyList())).contains("\"x,\"\"y\"\"\",u,"))
        assertTrue(CacheExport.fileName(r, "json"), Regex("^cloud-me-cache-\\d{8}-\\d{4}-abc12345\\.json$").matches(CacheExport.fileName(r, "json")))
        assertTrue(CacheExport.fileName(r, "csv").endsWith(".csv"))
        for (secret in listOf("token", "password", "authorization", "cookie")) assertFalse("the export holds no $secret", CacheExport.json(r).lowercase().contains(secret))
    }

    @Test fun `a named store is part of the Markdown and JSON report with its rule and its files`() {
        val store = CacheManagerModel.NamedStore(CacheManagerModel.APK_STORE_LABEL, "/data/x/no_backup/updater", "kept until installed", 1610612736L, 51, listOf(CacheManagerModel.StoreFile("apk-cache/cloud-mail.apk", 280_000_000L, 1_700_000_000_000L)))
        val base = report()
        val r = CacheExport.Report(base.app, base.build, base.built, base.time, base.totals, base.pages, base.folders, base.android, base.dataUse, base.loops, base.policy, listOf(store))
        val md = CacheExport.markdown(r)
        assertTrue(md, md.contains("## APK downloads (updater)") && md.contains("| Size | 1.50 GB |") && md.contains("| Files | 51 |") && md.contains("| Rule | kept until installed |") && md.contains("| apk-cache/cloud-mail.apk | 267.0 MB |"))
        val s = org.json.JSONObject(CacheExport.json(r)).getJSONArray("stores").getJSONObject(0)
        assertEquals(51, s.getInt("files")); assertEquals("apk-cache/cloud-mail.apk", s.getJSONArray("listed").getJSONObject(0).getString("file"))
    }

    // ---- Export > Copy as Markdown

    private fun report(): CacheExport.Report {
        val declared = PageSizes.parse("""{"measured_at":"2026-12-02T14:19:55Z","totals":{"unique_bytes":123456,"unique_files":7,"unmeasurable_files":2},"pages":{
            "a":{"url":"https://site.example/a.html","bytes":11500,"files":5,"document_bytes":1500,"asset_bytes":10000,"unmeasurable":[]}}}""")
        return CacheExport.Report(
            "Cloud Me", "abc12345", "2026-12-02 16:00:00 UTC", 1_800_000_000_000L, listOf("Pages" to "3 declared", "Free storage" to "1.00 GB"),
            listOf(CacheExport.PageLine("a", a.url, declared.of("a"), Cell(pageRow(a, 100), 1_800_000_000_000L, Cell.Status.OK)),
                CacheExport.PageLine("b|x", b.url, null, Cell(null, 0, Cell.Status.ERROR, "IOException: boom")), CacheExport.PageLine("c", c.url, null, null)),
            listOf(Cell(CacheManagerModel.Bucket("data/no_backup", "data", "/x", FolderScan.Folder("data/no_backup", 1610612736L, 51, 1_700_000_000_000L, 0)), 1_800_000_000_000L, Cell.Status.OK)),
            Cell(Triple(100L, 300L, 200L), 1_800_000_000_000L, Cell.Status.OK), listOf("Downloaded today" to "wifi 722.3 MB"), listOf("Loop detector" to "today 0"), listOf("Size cap" to "none"),
        )
    }

    @Test fun `the Markdown report holds the build, the totals, a table row per page, the folders, the data use, the loop detector and the policy`() {
        val md = CacheExport.markdown(report())
        val lines = md.lines()
        assertEquals("# Cloud Me: Cache & Data", lines[0])
        assertTrue(md, "- Build: abc12345 (2026-12-02 16:00:00 UTC)" in lines)
        for (h in listOf("## Totals", "## Pages: declared size and on disk (3)", "## Android storage", "## Data and Cache by folder", "## Data use", "## Loop detector", "## Policy")) assertTrue("$h is missing", h in lines)
        val head = "| " + CacheExport.PAGE_COLUMNS.joinToString(" | ") + " |"
        val at = lines.indexOf(head)
        assertTrue("the page table has no header", at > 0)
        assertEquals("|" + CacheExport.PAGE_COLUMNS.joinToString("|") { " --- " } + "|", lines[at + 1])
        val rows = lines.drop(at + 2).takeWhile { it.startsWith("|") }
        assertEquals(3, rows.size)
        fun cells(l: String) = l.replace("\\|", "\u0000").trim('|').split("|").map { it.trim().replace("\u0000", "|") }
        for (r in rows) assertEquals("every row has every column: $r", CacheExport.PAGE_COLUMNS.size, cells(r).size)
        assertEquals(listOf("a", "11.2 kB", "5", "1.1 kB", "100 B", "1000 B", "3", "complete"), cells(rows[0]).take(8))
        assertEquals("a pipe in a value does not break the table", "b|x", cells(rows[1])[0]); assertEquals("could not be read: IOException: boom", cells(rows[1]).last())
        assertEquals(listOf("c", "not measured"), cells(rows[2]).take(2)); assertEquals("not read yet", cells(rows[2]).last())
        assertTrue(md.contains("| data/no_backup | data | 1.50 GB | 51 |")); assertTrue(md.contains("| Data | 100 B |")); assertTrue(md.contains("| Downloaded today | wifi 722.3 MB |")); assertTrue(md.contains("| Size cap | none |"))
    }

    @Test fun `Copy as Markdown reaches the clipboard`() {
        val app = RuntimeEnvironment.getApplication()
        val md = CacheExport.markdown(report())
        assertTrue(ExternalLinks.copy(app, md))
        val clip = (app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip
        assertEquals(md, clip!!.getItemAt(0).text.toString())
        assertFalse("the page wires the action to the report and the clipboard", !BuroLlcTestData.text("app/src/main/java/com/diegonmarcos/cloudme/CacheManagerScreen.kt").contains("ExternalLinks.copy(ctx, md)"))
    }

    @Test fun `the declared scan timeout is read from the declaration`() {
        val decl = org.json.JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONObject("lnktree_cache")
        assertEquals(decl.getJSONObject("manager").getInt("scan_timeout_s") * 1000L, LnktreeCacheConfig.parse(decl).scanTimeoutMs)
        assertTrue(LnktreeCacheConfig.parse(decl).scanTimeoutMs in 1_000L..60_000L)
    }
}
