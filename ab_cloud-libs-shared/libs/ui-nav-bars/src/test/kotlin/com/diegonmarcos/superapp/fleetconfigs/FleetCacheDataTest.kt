package com.diegonmarcos.superapp.fleetconfigs

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import org.json.JSONObject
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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * #2030 / #2031 Configs > Cache & Data, the shared tab of every app: the page is STATIC FIRST (its rows exist before anything is
 * read), each row is read off the caller's thread and fills in alone, and a slow, failing or silent reader never holds the page or
 * another row. Also: the folder walk on real files, the export shapes, and that the Markdown reaches the clipboard.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FleetCacheDataTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun reading(bytes: Long, files: Long = 1) = CacheReading(bytes, files, 1_700_000_000_000L)
    private fun spec(id: String, kind: String = CacheKind.CACHE, loader: CacheLoader) = CacheRowSpec(id, id, kind, "/data/$id", loader)

    /** Timeouts fired by hand: the test decides when a row ran out of time. */
    private class Timers {
        val pending = ArrayList<Runnable>()
        val after: (Long, Runnable) -> Unit = { _, r -> synchronized(pending) { pending.add(r) } }
        fun fire() = synchronized(pending) { pending.toList().also { pending.clear() } }.forEach { it.run() }
    }

    private fun await(what: String, cond: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!cond()) { if (System.nanoTime() > end) throw AssertionError("timed out waiting for: $what"); Thread.sleep(5) }
    }

    @Test fun the_page_has_every_row_at_once_while_a_slow_scanner_is_still_running_then_fills_per_row() {
        val pool = Executors.newCachedThreadPool()
        val gate = CountDownLatch(1)
        val started = CountDownLatch(1)
        val timers = Timers()
        val changes = AtomicInteger()
        val model = FleetCacheModel(
            specs = listOf(
                spec("slow") { started.countDown(); gate.await(); reading(500) },
                spec("fast", CacheKind.DATA) { reading(7) },
            ),
            launch = { pool.execute(it) }, after = timers.after, now = { 42L },
        )
        model.onChange = { changes.incrementAndGet() }
        // before anything was asked: both rows are there, with no figure
        assertEquals(listOf("slow", "fast"), model.rows().map { it.spec.id })
        assertTrue(model.rows().all { it.state is CacheRowState.Reading && it.state.last == null })

        val t0 = System.nanoTime()
        model.refresh()
        val rowsNow = model.rows()                       // must answer while "slow" is blocked
        assertTrue("refresh + rows took too long", System.nanoTime() - t0 < TimeUnit.SECONDS.toNanos(2))
        assertEquals(2, rowsNow.size)
        assertTrue(started.await(10, TimeUnit.SECONDS))

        // the fast row fills in alone, the slow one still says reading
        await("fast row done") { model.row("fast")?.state is CacheRowState.Done }
        assertEquals(CacheStamped(reading(7), 42L), model.row("fast")!!.state.last)
        assertTrue(model.row("slow")!!.state is CacheRowState.Reading)
        assertTrue(model.busy())
        assertEquals(Pair(7L, true), model.total(CacheKind.DATA))
        assertEquals(Pair(0L, false), model.total(CacheKind.CACHE))

        gate.countDown()
        await("slow row done") { model.row("slow")?.state is CacheRowState.Done }
        assertEquals(500L, model.row("slow")!!.state.last!!.reading.bytes)
        assertFalse(model.busy())
        assertTrue(changes.get() >= 3)                   // refresh, fast, slow: the page was told each time
        pool.shutdownNow()
    }

    @Test fun a_failing_scanner_marks_its_own_row_with_the_reason_and_never_blocks_the_others() {
        val model = FleetCacheModel(
            specs = listOf(
                spec("broken") { throw java.io.IOException("Permission denied") },
                spec("ok") { reading(11) },
            ),
            launch = { it.run() }, after = { _, _ -> },
        )
        model.refresh()
        val broken = model.row("broken")!!.state
        assertTrue(broken is CacheRowState.Failed)
        assertEquals("IOException: Permission denied", (broken as CacheRowState.Failed).why)
        assertNull(broken.last)
        assertEquals(11L, model.row("ok")!!.state.last!!.reading.bytes)
        assertFalse(model.busy())
    }

    @Test fun a_scanner_that_never_answers_times_out_per_row_and_a_late_answer_still_fills_the_row() {
        val pool = Executors.newCachedThreadPool()
        val gate = CountDownLatch(1)
        val sawCancel = AtomicInteger()
        val timers = Timers()
        val model = FleetCacheModel(
            specs = listOf(
                spec("stuck") { cancelled -> gate.await(); if (cancelled()) sawCancel.incrementAndGet(); reading(9) },
                spec("ok") { reading(1) },
            ),
            launch = { pool.execute(it) }, after = timers.after, timeoutMs = 20_000,
        )
        model.refresh()
        await("ok row done") { model.row("ok")?.state is CacheRowState.Done }
        timers.fire()                                    // 20 s passed
        val stuck = model.row("stuck")!!.state
        assertTrue(stuck is CacheRowState.TimedOut)
        assertEquals(20_000L, (stuck as CacheRowState.TimedOut).afterMs)
        assertTrue("the finished row is not touched by another row's timeout", model.row("ok")!!.state is CacheRowState.Done)
        assertFalse(model.busy())                        // nothing is "reading" any more: the page is not held

        gate.countDown()                                 // the reader answers after all
        await("late answer") { model.row("stuck")?.state is CacheRowState.Done }
        assertEquals(1, sawCancel.get())                 // and it was told to stop
        pool.shutdownNow()
    }

    @Test fun the_last_good_reading_stays_on_screen_with_its_time_while_reading_and_after_an_error() {
        var fail = false
        var clock = 100L
        val saved = java.util.concurrent.ConcurrentHashMap<String, CacheStamped>()
        val store = object : CacheResultStore {
            override fun load(): Map<String, CacheStamped> = saved.toMap()
            override fun save(id: String, value: CacheStamped) { saved[id] = value }
        }
        val queue = ArrayList<Runnable>()
        val model = FleetCacheModel(listOf(spec("a") { if (fail) throw IllegalStateException("gone") else reading(64) }),
            launch = { queue.add(it) }, after = { _, _ -> }, now = { clock }, store = store)
        model.refresh(); queue.removeAt(0).run()
        assertEquals(CacheStamped(reading(64), 100L), saved["a"])

        clock = 200L; fail = true
        model.refresh()
        val again1 = model.row("a")!!.state                // being read again: the old figure and its time are still shown
        assertTrue(again1 is CacheRowState.Reading)
        assertEquals(CacheStamped(reading(64), 100L), again1.last)
        queue.removeAt(0).run()
        val failed = model.row("a")!!.state
        assertTrue(failed is CacheRowState.Failed)
        assertEquals(100L, failed.last!!.at)
        assertEquals(100L, model.measuredAt())

        // a new process: the saved reading shows as soon as the first background task ran, before the (slow) reader answered
        val gate = CountDownLatch(1)
        val pool = Executors.newCachedThreadPool()
        val again = FleetCacheModel(listOf(spec("a") { gate.await(); reading(70) }), launch = { pool.execute(it) }, after = { _, _ -> }, now = { 300L }, store = store)
        assertNull(again.row("a")!!.state.last)            // the constructor read nothing
        again.refresh()
        await("saved reading restored") { again.row("a")?.state?.last != null }
        assertTrue(again.row("a")!!.state is CacheRowState.Reading)
        assertEquals(CacheStamped(reading(64), 100L), again.row("a")!!.state.last)
        gate.countDown()
        await("new reading") { again.row("a")?.state is CacheRowState.Done }
        await("new reading saved") { saved["a"]?.at == 300L }
        assertEquals(CacheStamped(reading(70), 300L), saved["a"])
        pool.shutdownNow()
    }

    @Test fun refreshing_one_row_leaves_the_others_as_they_are() {
        val n = AtomicInteger()
        val model = FleetCacheModel(listOf(spec("a") { reading(n.incrementAndGet().toLong()) }, spec("b") { reading(100) }), launch = { it.run() }, after = { _, _ -> })
        model.refresh()
        model.refresh(listOf("a"))
        assertEquals(2L, model.row("a")!!.state.last!!.reading.bytes)
        assertEquals(2, n.get())
    }

    // ── the folder walk, on real files ────────────────────────────────────────────────────────────────────────────

    private fun file(dir: File, name: String, bytes: Int, mtime: Long = 1_000_000L): File =
        File(dir, name).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(bytes)); setLastModified(mtime) }

    @Test fun the_walk_counts_size_files_and_newest_per_first_level_folder() {
        val cache = tmp.newFolder("cache")
        file(cache, "WebView/Default/HTTP Cache/a", 3000, 5_000_000L)
        file(cache, "WebView/Default/HTTP Cache/b", 1000, 9_000_000L)
        file(cache, "image_cache/x.png", 70)
        file(cache, "loose.tmp", 11)
        val r = CacheFolderWalk.scan(cache)
        assertEquals(4081L, r.bytes)
        assertEquals(4L, r.files)
        assertEquals(9_000_000L, r.newest)
        assertEquals(listOf("WebView", "image_cache", CacheFolderWalk.LOOSE), r.children.map { it.name })   // largest first
        assertEquals(CacheChild("WebView", 4000, 2, 9_000_000L), r.children[0])
        assertEquals("WebView HTTP cache", FleetCacheFolders.childNote(FleetCacheFolders.ID_CACHE, "WebView"))
        assertEquals(CacheReading(0, 0, 0), CacheFolderWalk.scan(File(cache, "missing")))
    }

    @Test fun a_hard_link_is_one_file_and_a_symbolic_link_is_not_followed() {
        val dir = tmp.newFolder("files")
        val a = file(dir, "store/a.bin", 5000)
        val linked = runCatching { java.nio.file.Files.createLink(File(dir, "pages/a.bin").apply { parentFile!!.mkdirs() }.toPath(), a.toPath()) }.isSuccess
        val outside = tmp.newFolder("outside"); file(outside, "big", 9000)
        runCatching { java.nio.file.Files.createSymbolicLink(File(dir, "link").toPath(), outside.toPath()) }
        val r = CacheFolderWalk.scan(dir)
        assertEquals(if (linked) 5000L else 10_000L, r.bytes)
        assertEquals(if (linked) 1L else 2L, r.files)
    }

    @Test fun every_folder_of_the_data_directory_has_a_row_with_no_declaration_and_data_plus_cache_is_everything() {
        val data = tmp.newFolder("data")
        file(data, "cache/c1", 100); file(data, "code_cache/c2", 20)
        file(data, "files/f1", 300); file(data, "no_backup/apk/big.apk", 4000)
        file(data, "databases/app.db", 500); file(data, "shared_prefs/p.xml", 60)
        file(data, "app_webview/Default/Local Storage/ls", 700)
        file(data, "app_textures/t", 8); file(data, "stray.txt", 1)
        val specs = FleetCacheFolders.specs(data)
        assertEquals(
            listOf("cache_dir", "code_cache", "files", "no_backup", "databases", "shared_prefs", "app_webview", "other"),
            specs.map { it.id },
        )
        val model = FleetCacheModel(specs, launch = { it.run() }, after = { _, _ -> })
        assertTrue(model.rows().all { it.state is CacheRowState.Reading })     // the rows are known before the disk is read
        model.refresh()
        fun bytes(id: String) = model.row(id)!!.state.last!!.reading.bytes
        assertEquals(100L, bytes("cache_dir")); assertEquals(20L, bytes("code_cache"))
        assertEquals(4000L, bytes("no_backup")); assertEquals(700L, bytes("app_webview"))
        assertEquals(listOf("apk"), model.row("no_backup")!!.state.last!!.reading.children.map { it.name })
        assertEquals(9L, bytes("other"))                                        // app_textures + stray.txt: no folder is unaccounted for
        assertEquals(setOf("app_textures", CacheFolderWalk.LOOSE), model.row("other")!!.state.last!!.reading.children.map { it.name }.toSet())
        assertEquals(Pair(120L, true), model.total(CacheKind.CACHE))
        assertEquals(Pair(300L + 4000 + 500 + 60 + 700 + 9, true), model.total(CacheKind.DATA))
        assertEquals(data.walkTopDown().filter { it.isFile }.sumOf { it.length() }, model.total(CacheKind.CACHE).first + model.total(CacheKind.DATA).first)
    }

    @Test fun the_walk_stops_when_its_row_is_cancelled() {
        val dir = tmp.newFolder("many")
        repeat(600) { file(dir, "sub/f$it", 1) }
        val t = runCatching { CacheFolderWalk.scan(dir, cancelled = { true }) }.exceptionOrNull()
        assertTrue(t is CacheScanTimeout)
    }

    @Test fun clear_empties_the_folder_and_keeps_it() {
        val cache = tmp.newFolder("c")
        file(cache, "a/b/c", 10); file(cache, "d", 1)
        assertEquals(2, CacheFolderWalk.clear(cache))
        assertTrue(cache.isDirectory)
        assertEquals(0, cache.listFiles()!!.size)
        assertEquals(0, CacheFolderWalk.clear(null))
    }

    // ── export ───────────────────────────────────────────────────────────────────────────────────────────────────

    private fun reportRows(): List<CacheRow> {
        val model = FleetCacheModel(
            listOf(
                spec("android", CacheKind.ANDROID) { CacheReading(300, 0, 0, listOf(CacheChild("App", 100, 0, 0), CacheChild("Data", 150, 0, 0), CacheChild("Cache", 50, 0, 0))) },
                spec("cache_dir") { CacheReading(2048, 3, 1_700_000_000_000L, listOf(CacheChild("WebView", 2000, 2, 1_700_000_000_000L), CacheChild("a,b \"q\"", 48, 1, 0))) },
                spec("files", CacheKind.DATA) { throw IllegalStateException("no | access") },
                spec("sites", CacheKind.SITES) { CacheReading(10, 0, 0, listOf(CacheChild("https://example.org", 10, 0, 0))) },
            ),
            launch = { it.run() }, after = { _, _ -> }, now = { 1_700_000_100_000L },
        )
        model.refresh()
        return model.rows()
    }

    private val meta = FleetCacheReport.Meta("Cloud X", "com.x", "1.2.0 (7)", "abc123def456", 1_700_000_200_000L)

    @Test fun markdown_report_has_a_table_per_group_with_one_shape() {
        val md = FleetCacheReport.markdown(meta, reportRows())
        assertTrue(md.startsWith("# Cache & Data: Cloud X\n"))
        for (needle in listOf("- Package: `com.x`", "- Version: 1.2.0 (7)", "- Build: abc123def456", "## Android storage", "## Cache by folder: 2.00 KB", "## Data by folder: 0 B", "## Site storage per origin (WebView)")) {
            assertTrue("missing $needle in\n$md", needle in md)
        }
        val table = md.lines().filter { it.startsWith("|") }
        assertEquals(4, table.count { it == "| Row | Folder | Size | Files | Newest | State | Measured |" })
        assertEquals(4, table.count { it == "|---|---|---:|---:|---|---|---|" })
        // every table line has the same seven cells, a `|` inside a cell is escaped
        assertTrue(table.all { line -> line.replace("\\|", "").count { it == '|' } == 8 })
        assertTrue(table.any { it.contains("| cache_dir | WebView | 1.95 KB | 2 |") })
        assertTrue(table.any { it.contains("error: IllegalStateException: no \\| access") })
        assertTrue(table.any { it.contains("https://example.org") })
    }

    @Test fun csv_and_json_round_trip() {
        val rows = reportRows()
        val csv = FleetCacheReport.csv(rows).trim().lines()
        assertEquals("group,row,folder,path,state,bytes,size,files,newest,measured", csv[0])
        assertEquals(1 + 4 + 3 + 2 + 1, csv.size)        // header, a line per row, a line per first-level folder
        assertTrue(csv.any { it.startsWith("cache,cache_dir,WebView,/data/cache_dir,done,2000,") })
        assertTrue(csv.any { it.contains("\"a,b \"\"q\"\"\"") })   // a comma or a quote in a folder name is quoted
        assertTrue(csv.any { it.startsWith("data,files,,/data/files,error: IllegalStateException: no | access,,,") })

        val o = JSONObject(FleetCacheReport.json(meta, rows))
        assertEquals("com.x", o.getString("package")); assertEquals("abc123def456", o.getString("build"))
        val arr = o.getJSONArray("rows")
        assertEquals(4, arr.length())
        val cache = arr.getJSONObject(1)
        assertEquals("cache_dir", cache.getString("id")); assertEquals("done", cache.getString("state"))
        assertEquals(rows[1].state.last!!.reading, CacheReading.fromJson(cache.getJSONObject("reading")))
        assertEquals("error", arr.getJSONObject(2).getString("state"))
        assertEquals("IllegalStateException: no | access", arr.getJSONObject(2).getString("error"))
        assertFalse(arr.getJSONObject(2).has("reading"))
        assertEquals("cache-data_com.x_20231114-2216_abc123def456.csv".length, FleetCacheReport.fileName(meta, "csv").length)
        assertTrue(FleetCacheReport.fileName(meta, "json").matches(Regex("""cache-data_com\.x_\d{8}-\d{4}_abc123def456\.json""")))
    }

    @Test fun copy_as_markdown_reaches_the_clipboard_and_share_carries_the_text() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val md = FleetCacheReport.markdown(meta, reportRows())
        assertTrue(FleetCacheAndroid.copyMarkdown(ctx, md))
        val clip = (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        assertNotNull(clip)
        assertEquals(md, clip!!.getItemAt(0).text.toString())

        val chooser = FleetCacheAndroid.shareIntent("a,b\n", "text/csv", "cache-data.csv")
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION") val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/csv", send.type)
        assertEquals("a,b\n", send.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test fun the_device_rows_are_resolved_without_measuring_and_cover_android_cache_data_and_sites() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val specs = FleetCacheAndroid.specs(ctx)
        assertEquals(
            listOf("android", "cache_dir", "code_cache", "external_cache", "files", "no_backup", "databases", "shared_prefs", "app_webview", "other", "external_files", "sites"),
            specs.map { it.id },
        )
        assertEquals(CacheKind.ALL, specs.map { it.kind }.distinct())
        // a page over these rows shows them all before a single loader ran
        val ran = AtomicInteger()
        val model = FleetCacheModel(specs.map { s -> s.copy(loader = CacheLoader { ran.incrementAndGet(); CacheReading(0, 0, 0) }) }, launch = { }, after = { _, _ -> })
        model.refresh()
        assertEquals(12, model.rows().size)
        assertTrue(model.rows().all { it.state is CacheRowState.Reading })
        assertEquals(0, ran.get())
    }
}
