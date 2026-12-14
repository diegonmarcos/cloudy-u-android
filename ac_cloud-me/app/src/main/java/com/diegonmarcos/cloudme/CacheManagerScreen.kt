package com.diegonmarcos.cloudme

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.fleetconfigs.ConfigsCard
import com.diegonmarcos.superapp.fleetconfigs.ConfigsRow
import com.diegonmarcos.superapp.fleetconfigs.ConfigsRowAction
import com.diegonmarcos.superapp.fleetconfigs.ConfigsSubheading
import com.diegonmarcos.superapp.fleetconfigs.ConfigsTable
import com.diegonmarcos.superapp.themebg.ThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** #2028 the WebView's site storage (IndexedDB, Cache Storage, local storage) per origin, as WebStorage reports it. Main thread only. */
object SiteStorage {
    /** origin -> bytes used; the callback runs on the main thread. */
    fun usage(done: (Map<String, Long>) -> Unit) {
        try {
            android.webkit.WebStorage.getInstance().getOrigins { m ->
                val out = HashMap<String, Long>()
                (m as? Map<*, *>)?.values?.forEach { o -> (o as? android.webkit.WebStorage.Origin)?.let { out[it.origin] = it.usage } }
                done(out)
            }
        } catch (e: Exception) { android.util.Log.w("CloudMeWeb", "SITE_STORAGE unavailable ${e.message}"); done(emptyMap()) }
    }
    fun clear(origin: String) { try { android.webkit.WebStorage.getInstance().deleteOrigin(origin) } catch (e: Exception) { android.util.Log.w("CloudMeWeb", "SITE_STORAGE clear failed ${e.message}") } }
    fun clearAll() { try { android.webkit.WebStorage.getInstance().deleteAllData() } catch (e: Exception) { android.util.Log.w("CloudMeWeb", "SITE_STORAGE clear failed ${e.message}") } }

    /** #2028 decision 7: site storage counts as cache. An origin over the declared cap (site_storage.max_mb_per_origin) is cleared; logged per origin. */
    fun enforce(cfg: LnktreeCacheConfig = LnktreeCache.config) {
        if (cfg.siteStorageMaxBytes <= 0) return
        usage { u ->
            for (o in CacheManagerModel.overCap(u, cfg.siteStorageMaxBytes)) {
                android.util.Log.i("CloudMeWeb", "SITE_STORAGE origin=$o bytes=${u[o]} cap=${cfg.siteStorageMaxBytes} action=cleared")
                clear(o)
            }
        }
    }
}

/** What Android's own storage screen shows for this app (StorageStatsManager): app, data (cache included) and cache bytes; null when unavailable. */
private fun androidStats(ctx: Context): Triple<Long, Long, Long>? = try {
    val ssm = ctx.getSystemService(android.app.usage.StorageStatsManager::class.java)
    val st = ssm.queryStatsForPackage(android.os.storage.StorageManager.UUID_DEFAULT, ctx.packageName, android.os.Process.myUserHandle())
    Triple(st.appBytes, st.dataBytes, st.cacheBytes)
} catch (e: Exception) { null }

/** #2038 the STATIC side of the page: the declared size of every page (the CI measurement shipped as an asset). Read once, no cache folder is touched. */
class CacheStatic(val sizes: PageSizes) {
    val pages: List<LnktreePage> = sizes.ids().mapNotNull { id -> sizes.of(id)?.let { LnktreePage(id, it.url) } }
    companion object {
        @Volatile private var loaded: CacheStatic? = null
        fun of(ctx: Context): CacheStatic = loaded ?: CacheStatic(try { PageSizes.parse(ctx.assets.open(PageSizes.ASSET).bufferedReader().use { it.readText() }) } catch (e: java.io.IOException) { PageSizes.NONE }).also { loaded = it }
    }
}

/** #2038 the DYNAMIC side on a real device: every call reads the disk (or asks Android) and is made off the main thread by [CacheScan]. */
class DeviceCacheDisk(private val ctx: Context, private val static: () -> CacheStatic) : CacheDisk {
    private val cfg get() = LnktreeCache.config
    override fun pages(): List<LnktreePage> = LnktreeCache.pages(ctx, cfg)
    override fun row(p: LnktreePage, memo: LnktreeCacheStore.ScanMemo): CacheManagerModel.PageRow {
        val store = LnktreeCache.store(ctx)
        return store.withMemo(memo) { CacheManagerModel.row(p, cfg, store, LnktreeCache.auto(ctx).ledger, static().sizes) }
    }
    override fun folderSpecs(): List<CacheManagerModel.FolderSpec> = CacheManagerModel.bucketSpecs(ctx.dataDir, ctx.cacheDir, ctx.codeCacheDir, ctx.filesDir, ctx.getExternalFilesDir(null), ctx.externalCacheDir)
    override fun folder(spec: CacheManagerModel.FolderSpec, seen: MutableSet<Any>): CacheManagerModel.Bucket = CacheManagerModel.scan(spec, seen)
    override fun android(): Triple<Long, Long, Long>? = androidStats(ctx)
    override fun store(): CacheScan.StoreTotals { val s = LnktreeCache.store(ctx); return CacheScan.StoreTotals(s.totalBytes(), s.shared?.totalBytes() ?: 0L, FreeSpace.of(s.root)) }
    /** #2038 data/no_backup: the one writer of it in this app is libs:updater's ApkCache; its declared rule is read from the library's own BuildConfig. */
    override fun stores(): List<CacheManagerModel.NamedStore> {
        val u = com.diegonmarcos.superapp.updater.BuildConfig.APK_CACHE_DIR
        val rule = "libs:updater ApkCache, folder no_backup/${CacheManagerModel.APK_STORE_DIR}/$u: a downloaded APK is kept until the device proves it installed; bound = free storage + what it holds - " +
            "${CacheManagerModel.human(com.diegonmarcos.superapp.updater.BuildConfig.APK_CACHE_RESERVE_BYTES)} reserve, between ${CacheManagerModel.human(com.diegonmarcos.superapp.updater.BuildConfig.APK_CACHE_MIN_BYTES)} and " +
            "${CacheManagerModel.human(com.diegonmarcos.superapp.updater.BuildConfig.APK_CACHE_MAX_BYTES)}; eviction ${com.diegonmarcos.superapp.updater.BuildConfig.APK_CACHE_EVICT} (release.apk_cache of the fleet declaration)"
        return listOf(CacheManagerModel.namedStore(CacheManagerModel.APK_STORE_LABEL, java.io.File(java.io.File(ctx.dataDir, CacheManagerModel.NO_BACKUP), CacheManagerModel.APK_STORE_DIR), rule))
    }
    override fun ledger(): Map<String, Long> {
        val l = LnktreeCache.auto(ctx).ledger
        val keys = listOf("d.bytes", "t.bytes", "d.user", "t.user", "d.fetches", "t.fetches", "d.loops", "t.loops", "d.reused", "t.reused") + CacheManagerModel.NETS.flatMap { listOf("d.bytes.$it", "t.bytes.$it") }
        return keys.associateWith { l.value(it) }
    }
}

/** The one scan of the process: it outlives the page, so the last answers are on screen the moment the tab is opened again. */
object CacheScans {
    @Volatile private var shared: CacheScan? = null
    fun of(ctx: Context): CacheScan = shared ?: synchronized(this) {
        shared ?: ctx.applicationContext.let { app ->
            CacheScan(DeviceCacheDisk(app) { CacheStatic.of(app) }, kotlinx.coroutines.MainScope(), timeoutMs = LnktreeCache.config.scanTimeoutMs, keep = CacheScanStore(java.io.File(app.filesDir, CacheScanStore.FILE)))
        }.also { shared = it }
    }
}

private fun date(ms: Long): String = CacheScan.clockTime(ms)

@Composable
private fun Action(label: String, c: ThemeColors, tag: String, onClick: () -> Unit) {
    Text(label, Modifier.testTag(tag).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp), color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
}

/** What a ledger row shows: the value once the ledger was read, else what the read is doing. */
private fun <T> shown(cell: Cell<T>, now: Long, text: (T) -> String): String {
    val v = cell.value; val n = cell.note(now)
    return if (v == null) n else text(v) + (if (n.isEmpty() || cell.status == Cell.Status.IDLE) "" else " · $n")
}

/**
 * #2028 Configs > Cache & Data. Real values only: the declared sizes come from the CI measurement, the counters from the fetch ledger, every
 * size from the device. Nothing here downloads by itself; Refresh is the user's explicit refresh.
 * #2038 the page draws AT ONCE from the static data ([CacheStatic]: every declared page with its declared size, and the policy); each value
 * read from the device is a [Cell] filled by [CacheScan] in the background, one row at a time, with its own reading / failed / no-answer text,
 * and the answers of the last opening are shown until the new ones arrive. [scan] and [static] are the test seams.
 */
@Composable
fun CacheManagerScreen(modifier: Modifier = Modifier, scan: CacheScan? = null, static: CacheStatic? = null, ops: CachePageOps? = null) {
    val ctx = LocalContext.current.applicationContext
    // #2038 one page's Refresh / Clear (the page card and the table row's detail run the same two), and Open through the app's one target path
    val pageOps = ops ?: CachePageOps.Default
    val onTarget = LocalMeTarget.current
    val c = com.diegonmarcos.superapp.themebg.ThemeBackground.colors(true)
    val scope = rememberCoroutineScope()
    val st = remember(static) { static ?: CacheStatic.of(ctx) }
    val sc = remember(scan) { scan ?: CacheScans.of(ctx) }
    var origins by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var tick by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val cfg = LnktreeCache.config
    LaunchedEffect(sc) { sc.start(st.pages) }
    LaunchedEffect(tick) { SiteStorage.usage { origins = it } }
    fun io(msg: String, after: () -> Unit, block: () -> Unit) { scope.launch { withContext(Dispatchers.IO) { runCatching(block) }; note = msg; confirm = ""; after(); tick++ } }
    val now = System.currentTimeMillis()
    val pages = sc.pages.ifEmpty { st.pages }
    val read = pages.mapNotNull { sc.rows[it.id]?.value }
    fun report(): CacheExport.Report = CacheExport.Report(
        "Cloud Me", BuildConfig.GIT_SHORT_SHA, BuildConfig.BUILD_TIMESTAMP, System.currentTimeMillis(), CacheManagerScreenText.totals(st, pages, sc, now),
        pages.map { CacheExport.PageLine(it.id, it.url, st.sizes.of(it.id), sc.rows[it.id]) }, sc.folderSpecs.value.orEmpty().mapNotNull { sc.folders[it.label] }, sc.android,
        CacheManagerScreenText.dataUse(sc, now), CacheManagerScreenText.loops(sc, now), CacheManagerModel.policy(cfg) + CacheManagerModel.loadPolicy(LoadPolicy.current(ctx)), sc.stores.value.orEmpty(),
    )
    // #2038 Export > Save: the system's own "save to" picker (SAF); the file is written where the owner puts it and nowhere else
    var pendingSave by remember { mutableStateOf("") }
    val saver = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val text = pendingSave; pendingSave = ""
        if (uri != null && text.isNotEmpty()) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null }.getOrDefault(false) }
            note = if (ok) "Report saved" else "The report could not be saved"
        }
    }
    fun save(ext: String, text: (CacheExport.Report) -> String) { val r = report(); pendingSave = text(r); runCatching { saver.launch(CacheExport.fileName(r, ext)) }.onFailure { note = "No app on this phone saves files"; pendingSave = "" } }
    // #2038 3a the page load policy (Prefetch on Wi-Fi / Lazy load, app-wide and per page): kept in files/load-policy.json, applied at once
    var load by remember { mutableStateOf(LoadPolicy.current(ctx)) }
    val modeName = mapOf(LoadPolicy.Mode.PREFETCH to stringResource(R.string.cache_load_prefetch), LoadPolicy.Mode.LAZY to stringResource(R.string.cache_load_lazy))
    val savedText = stringResource(R.string.cache_load_saved, "%s")
    fun choose(c: LoadPolicy.Choice, what: String) { load = c; note = savedText.replace("%s", what); scope.launch { withContext(Dispatchers.IO) { runCatching { LoadPolicy.set(ctx, c) } } } }
    var sort by remember { mutableStateOf(CacheManagerModel.Sort.DECLARED) }
    var filter by remember { mutableStateOf(CacheManagerModel.Filter.ALL) }
    LazyColumn(modifier.fillMaxWidth().testTag("cache-manager").padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "totals") {
            ConfigsCard("Totals", c) {
                if (note.isNotEmpty()) ConfigsSubheading(note, c)
                for ((k, v) in CacheManagerScreenText.totals(st, pages, sc, now)) ConfigsRow(k, v, c)
                for ((k, v) in CacheManagerScreenText.dataUse(sc, now)) ConfigsRow(k, v, c)
                for ((k, v) in CacheManagerScreenText.loops(sc, now)) ConfigsRow(k, v, c)
                ConfigsRow("Reading the device", if (sc.running) "in progress: ${read.size} of ${pages.size} pages read" else "done: ${read.size} of ${pages.size} pages read", c, Modifier.testTag("cache-progress"))
                Row {
                    Action("Re-measure", c, "cache-remeasure") { note = ""; sc.restart(st.pages); tick++ }
                    if (confirm == "all") { Action("Confirm: clear the whole page cache", c, "cache-clear-all-confirm") { io("Page cache cleared", { sc.restart(st.pages) }) { LnktreeCache.store(ctx).clearAll() } }; Action("Cancel", c, "cache-cancel") { confirm = "" } }
                    else Action("Clear all", c, "cache-clear-all") { confirm = "all" }
                }
            }
        }
        item(key = "export") {
            ConfigsCard("Export", c) {
                ConfigsRow("Report", "totals, every page (declared and on disk), folders, data use, loop detector, policy, build", c)
                Row {
                    Action("Copy as Markdown", c, "cache-export-markdown") {
                        val md = CacheExport.markdown(report())
                        note = if (ExternalLinks.copy(ctx, md)) "Report copied as Markdown (${pages.size} pages, ${md.length} characters)" else "The report could not be copied"
                    }
                    Action("Save JSON", c, "cache-export-json") { save("json") { CacheExport.json(it) } }
                    Action("Save CSV", c, "cache-export-csv") { save("csv") { CacheExport.csv(it) } }
                }
                Row {
                    Action("Share JSON", c, "cache-share-json") {
                        val r = report()
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/json").putExtra(android.content.Intent.EXTRA_SUBJECT, CacheExport.fileName(r, "json")).putExtra(android.content.Intent.EXTRA_TEXT, CacheExport.json(r))
                        if (!ExternalLinks.starter(ctx)(android.content.Intent.createChooser(send, CacheExport.fileName(r, "json")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))) note = "No app on this phone takes a shared report"
                    }
                }
            }
        }
        item(key = "device") {
            ConfigsCard("Data and Cache on this device", c) {
                ConfigsSubheading("As Android's storage screen counts it", c)
                val a = sc.android
                val an = a.note(now)
                a.value?.let { (app, data, cache) -> ConfigsRow("App", CacheManagerModel.human(app), c); ConfigsRow("Data", CacheManagerModel.human(data - cache), c); ConfigsRow("Cache", CacheManagerModel.human(cache), c) }
                if (a.value == null || (an.isNotEmpty() && a.status != Cell.Status.IDLE)) ConfigsRow("Android storage numbers", an, c, Modifier.testTag("cache-android-state"))
                val specs = sc.folderSpecs.value
                if (specs == null) ConfigsRow("Folders", sc.folderSpecs.note(now), c, Modifier.testTag("cache-folders-state"))
                else for (kind in listOf("cache", "data")) {
                    val of = specs.filter { it.kind == kind }
                    val done = of.mapNotNull { sc.folders[it.label]?.value }
                    ConfigsSubheading((if (kind == "cache") "Cache" else "Data") + " by folder: " + CacheManagerModel.human(done.sumOf { it.folder.bytes }) + (if (done.size < of.size) " so far (${done.size} of ${of.size} folders read)" else ""), c)
                    ConfigsTable(listOf("Folder", "Size", "Files", "Newest"), of.sortedByDescending { sc.folders[it.label]?.value?.folder?.bytes ?: -1L }.map { s ->
                        val cell = sc.folders[s.label] ?: Cell()
                        val b = cell.value
                        if (b == null) listOf(s.label, cell.note(now), "", "") else listOf(s.label, CacheManagerModel.human(b.folder.bytes) + (if (cell.status == Cell.Status.OK || cell.status == Cell.Status.IDLE) "" else " · " + cell.note(now)), b.folder.files.toString(), date(b.folder.newest).take(10))
                    }, c)
                }
            }
        }
        item(key = "table") {
            ConfigsCard("Pages: declared size and on disk", c, Modifier.testTag("cache-table")) {
                Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())) { for (f in CacheManagerModel.Filter.values()) Action((if (f == filter) "● " else "") + f.label, c, "cache-filter-${f.name}") { filter = f } }
                Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())) { for (s in CacheManagerModel.Sort.values()) Action((if (s == sort) "▼ " else "") + s.name.lowercase().replace('_', ' '), c, "cache-sort-${s.name}") { sort = s } }
                val rows = CacheManagerModel.table(pages, st.sizes, { sc.rows[it]?.value }, sort, filter)
                // #2038 a page row is tappable: its detail has Refresh (this page), Clear (this page, confirmed) and Open (the page in the app); the Total line is not
                val refreshL = stringResource(R.string.cache_row_refresh); val clearL = stringResource(R.string.cache_row_clear); val openL = stringResource(R.string.cache_row_open)
                val confirmL = stringResource(R.string.cache_row_clear_confirm, "%s"); val cancelL = stringResource(R.string.cache_row_cancel)
                val refreshingL = stringResource(R.string.cache_row_refreshing, "%s"); val clearedL = stringResource(R.string.cache_row_cleared, "%s"); val openingL = stringResource(R.string.cache_row_opening, "%s")
                ConfigsTable(listOf("Page", "Declared", "On disk", "%", "State"), rows.map { listOf(it.id, it.declared?.let { b -> CacheManagerModel.human(b) } ?: "–", it.onDisk?.let { b -> CacheManagerModel.human(b) } ?: "…", it.percent?.toString() ?: "–", it.state) } +
                    listOf(listOf("Total (${rows.size})", CacheManagerModel.human(rows.sumOf { it.declared ?: 0L }), CacheManagerModel.human(rows.sumOf { it.onDisk ?: 0L }), "", "")), c,
                    rowTag = { i -> "cache-table-row-" + (rows.getOrNull(i)?.id ?: "total") },
                    rowActions = { i ->
                        val p = rows.getOrNull(i)?.let { r -> pages.firstOrNull { it.id == r.id } }
                        if (p == null) emptyList() else listOf(
                            ConfigsRowAction(refreshL, "cache-table-refresh-${p.id}") { io(refreshingL.replace("%s", p.id), { sc.refresh(p) }) { pageOps.refresh(ctx, p) } },
                        ) + (if (confirm == "table:" + p.id) listOf(
                            ConfigsRowAction(confirmL.replace("%s", p.id), "cache-table-clear-confirm-${p.id}") { io(clearedL.replace("%s", p.id), { sc.refresh(p) }) { pageOps.clear(ctx, p, pages) } },
                            ConfigsRowAction(cancelL, "cache-table-cancel-${p.id}") { confirm = "" },
                        ) else listOf(ConfigsRowAction(clearL, "cache-table-clear-${p.id}") { confirm = "table:" + p.id })) + listOf(
                            ConfigsRowAction(openL, "cache-table-open-${p.id}") { note = openingL.replace("%s", p.id); onTarget(CachePageOpen.target(p.id, p.url, CachePageOpen::sectionOf)) },
                        )
                    })
                if (note.isNotEmpty()) ConfigsRow(stringResource(R.string.cache_row_last), note, c, Modifier.testTag("cache-table-note"))
            }
        }
        item(key = "stores") {
            ConfigsCard("Named stores in Data", c, Modifier.testTag("cache-stores")) {
                val cell = sc.stores
                val list = cell.value
                if (list == null) ConfigsRow("Stores", cell.note(now), c)
                else for (s in list) {
                    ConfigsSubheading(s.label + ": " + CacheManagerModel.human(s.bytes) + " in ${s.files} files", c)
                    ConfigsRow("Folder", s.path, c); ConfigsRow("Rule", s.rule, c)
                    if (s.shown.isNotEmpty()) ConfigsTable(listOf("File", "Size", "Modified"), s.shown.map { listOf(it.path, CacheManagerModel.human(it.bytes), date(it.modified).take(10)) }, c)
                }
            }
        }
        item(key = "sites") {
            ConfigsCard("Site storage per origin (WebView)", c) {
                ConfigsRow("Cap per origin", if (cfg.siteStorageMaxBytes > 0) CacheManagerModel.human(cfg.siteStorageMaxBytes) + " (an origin over it is cleared at app start)" else "none", c)
                if (origins.isEmpty()) ConfigsRow("Origins", "none reported", c)
                origins.entries.sortedByDescending { it.value }.forEach { (o, n) ->
                    Row(Modifier.fillMaxWidth()) {
                        ConfigsRow(o, CacheManagerModel.human(n), c, Modifier.weight(1f))
                        Action("Clear", c, "site-clear") { SiteStorage.clear(o); note = "Site storage of $o cleared"; tick++ }
                    }
                }
                if (confirm == "sites") Row { Action("Confirm: clear all site storage", c, "site-clear-all-confirm") { SiteStorage.clearAll(); note = "All site storage cleared"; confirm = ""; tick++ }; Action("Cancel", c, "site-cancel") { confirm = "" } }
                else Action("Clear all site storage", c, "site-clear-all") { confirm = "sites" }
            }
        }
        item(key = "cache-extra") {
            // #2038 E what Android counts as Cache beyond the declared set: the WebView's own HTTP cache and the leftovers of interrupted work
            ConfigsCard(stringResource(R.string.cache_extra_title), c, Modifier.testTag("cache-extra")) {
                ConfigsRow(stringResource(R.string.cache_extra_title), stringResource(R.string.cache_extra_help), c)
                ConfigsRow(stringResource(R.string.cache_extra_webview_cap), if (cfg.webHttpCacheMaxBytes > 0) stringResource(R.string.cache_extra_webview_cap_value, CacheManagerModel.human(cfg.webHttpCacheMaxBytes)) else stringResource(R.string.cache_extra_none), c)
                val chk = WebHttpCache.last
                ConfigsRow(stringResource(R.string.cache_extra_webview_last), chk?.let { stringResource(R.string.cache_extra_webview_last_value, CacheManagerModel.human(it.bytes), date(it.at), it.action) } ?: stringResource(R.string.cache_extra_not_checked), c, Modifier.testTag("cache-extra-webview"))
                val sw = LnktreeCache.opened()?.lastSweep
                ConfigsRow(stringResource(R.string.cache_extra_leftovers), sw?.takeIf { it.files > 0 }?.let { stringResource(R.string.cache_extra_leftovers_value, it.files, CacheManagerModel.human(it.bytes), it.byKind.entries.joinToString(", ") { e -> e.key + " " + CacheManagerModel.human(e.value) }) } ?: stringResource(R.string.cache_extra_leftovers_none), c, Modifier.testTag("cache-extra-sweep"))
                val cleared = stringResource(R.string.cache_extra_cleared)
                Action(stringResource(R.string.cache_extra_clear_webview), c, "cache-extra-clear-webview") {
                    runCatching { android.webkit.WebView(ctx).apply { clearCache(true); destroy() } }; note = cleared; tick++
                }
            }
        }
        item(key = "load-policy") {
            ConfigsCard(stringResource(R.string.cache_load_title), c, Modifier.testTag("cache-load-policy")) {
                ConfigsRow(stringResource(R.string.cache_load_title), modeName.getValue(load.mode), c, Modifier.testTag("cache-load-mode"))
                ConfigsRow(modeName.getValue(load.mode), stringResource(if (load.mode == LoadPolicy.Mode.LAZY) R.string.cache_load_lazy_help else R.string.cache_load_prefetch_help), c)
                if (load.overrides.isNotEmpty()) ConfigsRow(stringResource(R.string.cache_load_overrides, load.overrides.size), load.overrides.entries.sortedBy { it.key }.joinToString(", ") { it.key + ": " + modeName.getValue(it.value) }, c)
                Row {
                    for (m in LoadPolicy.Mode.values()) Action((if (m == load.mode) "● " else "") + modeName.getValue(m), c, "cache-load-${m.id}") { choose(load.withMode(m), modeName.getValue(m)) }
                }
            }
        }
        item(key = "policy") { ConfigsCard("Policy (declared, read-only)", c) { CacheManagerModel.policy(cfg).forEach { (k, v) -> ConfigsRow(k, v, c) } } }
        // one card per declared page, in the declared order of size (static: the list does not move while the device is read)
        items(pages.sortedByDescending { st.sizes.of(it.id)?.bytes ?: 0L }, key = { "page:" + it.id }) { p ->
            val cell = sc.rows[p.id] ?: Cell()
            val r = cell.value
            ConfigsCard(p.id, c, Modifier.testTag("cache-page-${p.id}")) {
                ConfigsRow("URL", p.url, c)
                ConfigsRow("Declared size", CacheManagerModel.declared(st.sizes.of(p.id)), c, Modifier.testTag("cache-declared-${p.id}"))
                val state = cell.note(now)
                if (r == null || (state.isNotEmpty() && cell.status != Cell.Status.IDLE)) ConfigsRow("On device", state, c, Modifier.testTag("cache-state-${p.id}"))
                if (r != null) {
                    ConfigsRow("On device: documents", "${CacheManagerModel.human(r.stored.docBytes)} in ${r.stored.docFiles} files", c, Modifier.testTag("cache-docs-${p.id}"))
                    ConfigsRow("On device: assets", "${CacheManagerModel.human(r.stored.assetBytes)} in ${r.stored.assetFiles} files" + (if (r.stored.marks > 0) " · ${r.stored.marks} known-missing" else ""), c)
                    ConfigsRow("Cached", r.cachedAt?.let { date(it) + " · " + LnktreeResolver.age(it, System.currentTimeMillis()) + " ago" } ?: "–", c)
                    ConfigsRow("State", r.state + (if (r.missing > 0) " (${r.missing} files to fetch)" else ""), c)
                    ConfigsRow("Last refresh", r.lastResult?.let { it.second + " · " + date(it.first) } ?: "–", c)
                    ConfigsRow("Downloaded today", CacheManagerModel.nets(r.today), c)
                    ConfigsRow("Downloaded in total", CacheManagerModel.nets(r.total), c)
                    ConfigsRow("Loop detector", "${r.loops} repeated requests refused", c)
                    ConfigsRow("Read from the device", date(cell.at), c)
                }
                // #2038 3a this page's own load choice, or the app-wide one
                ConfigsRow(stringResource(R.string.cache_load_page), load.overrides[p.id]?.let { modeName.getValue(it) } ?: stringResource(R.string.cache_load_follow, modeName.getValue(load.mode)), c, Modifier.testTag("cache-load-${p.id}"))
                Row {
                    for (m in LoadPolicy.Mode.values()) Action((if (load.overrides[p.id] == m) "● " else "") + modeName.getValue(m), c, "cache-load-${p.id}-${m.id}") { choose(load.withPage(p.id, m), p.id + ": " + modeName.getValue(m)) }
                    if (load.overrides.containsKey(p.id)) Action(stringResource(R.string.cache_load_follow, modeName.getValue(load.mode)), c, "cache-load-${p.id}-follow") { choose(load.withPage(p.id, null), p.id + ": " + modeName.getValue(load.mode)) }
                }
                Row {
                    Action("Refresh", c, "cache-refresh-${p.id}") { io("Refreshing ${p.id}", { sc.refresh(p) }) { pageOps.refresh(ctx, p) } }
                    if (confirm == p.id) { Action("Confirm: clear ${p.id}", c, "cache-clear-confirm-${p.id}") { io("${p.id} cleared", { sc.refresh(p) }) { pageOps.clear(ctx, p, pages) } }; Action("Cancel", c, "cache-cancel-${p.id}") { confirm = "" } }
                    else Action("Clear", c, "cache-clear-${p.id}") { confirm = p.id }
                }
            }
        }
    }
}

/** #2038 one page's Refresh and Clear, as the page card has always run them; [Default] is the app's, a test passes its own. Called off the main thread. */
interface CachePageOps {
    fun refresh(ctx: Context, p: LnktreePage)
    fun clear(ctx: Context, p: LnktreePage, all: List<LnktreePage>)

    object Default : CachePageOps {
        override fun refresh(ctx: Context, p: LnktreePage) { LnktreeCache.hardRefresh(ctx, p.id); LnktreeCache.refill(ctx, p.id, p.url) }
        override fun clear(ctx: Context, p: LnktreePage, all: List<LnktreePage>) { LnktreeCache.store(ctx).clearPageExclusive(p.id, all.map { it.id }) }
    }
}

/** #2038 Open from a Cache & Data row: the page inside the app (`page:<section>/<page>`, the app's one target path), else its URL in the browser. */
object CachePageOpen {
    fun target(id: String, url: String, sectionOf: (String) -> String?): String = sectionOf(id)?.let { "page:$it/$id" } ?: url

    /** The cached section that declares page [id] (the sections LnktreeCache.pages walks), or null. */
    fun sectionOf(id: String): String? = LnktreeCache.config.cachedSections().firstOrNull { s -> Sections.byId(s)?.path(id)?.lastOrNull()?.id == id }
}

/** #2038 the rows of the Totals card as text: the page draws them and the export writes the same lines. */
object CacheManagerScreenText {
    fun totals(st: CacheStatic, pages: List<LnktreePage>, sc: CacheScan, now: Long): List<Pair<String, String>> {
        val read = pages.mapNotNull { sc.rows[it.id]?.value }
        val states = if (read.isEmpty()) "not read yet" else "${read.count { it.state == "complete" }} complete · ${read.count { it.state == "incomplete" }} incomplete · ${read.count { it.state == "no copy" }} with no copy" + (if (read.size < pages.size) " (of the ${read.size} read so far)" else "")
        val s = st.sizes
        return listOf(
            "Pages" to "${pages.size} declared · $states",
            "Declared size of all pages" to (if (s.size == 0) "not measured" else "${CacheManagerModel.human(s.uniqueBytes)} in ${s.uniqueFiles} files, each counted once (${s.unmeasurableFiles} could not be measured); measured ${s.measuredAt}"),
            "Page cache on this device" to shown(sc.store, now) { "${CacheManagerModel.human(it.storeBytes)} (documents ${CacheManagerModel.human(read.sumOf { r -> r.stored.docBytes })}; files shared between pages ${CacheManagerModel.human(it.sharedBytes)})" },
            "Free storage" to shown(sc.store, now) { CacheManagerModel.human(it.free) },
        )
    }
    fun dataUse(sc: CacheScan, now: Long): List<Pair<String, String>> = listOf(
        "Downloaded today" to shown(sc.ledger, now) { l -> CacheManagerModel.nets(CacheManagerModel.NETS.associateWith { l["d.bytes.$it"] ?: 0L }) + " · ${l["d.fetches"] ?: 0} requests" },
        "Downloaded in total" to shown(sc.ledger, now) { l -> CacheManagerModel.nets(CacheManagerModel.NETS.associateWith { l["t.bytes.$it"] ?: 0L }) + " · ${l["t.fetches"] ?: 0} requests" },
        "Of which your own refreshes" to shown(sc.ledger, now) { l -> "today ${CacheManagerModel.human(l["d.user"] ?: 0L)} · total ${CacheManagerModel.human(l["t.user"] ?: 0L)}" },
    )
    fun loops(sc: CacheScan, now: Long): List<Pair<String, String>> = listOf(
        "Loop detector" to shown(sc.ledger, now) { l -> "today ${l["d.loops"] ?: 0} · total ${l["t.loops"] ?: 0} repeated requests refused (0 bytes each); stored copies reused across pages: ${l["t.reused"] ?: 0}" },
    )
}
