package com.diegonmarcos.superapp.fleetconfigs

import android.app.usage.StorageStatsManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.TrafficStats
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.storage.StorageManager
import android.webkit.WebStorage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.themebg.ThemeColors
import com.diegonmarcos.superapp.uinavbars.R
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Test tags of Configs > Cache & Data (also UiAutomator resource ids). */
public object FleetCacheTags {
    public const val PAGE: String = "fleetcfg_cache"
    public const val SECTIONS: String = "fleetcfg_cache_sections"
    public const val REMEASURE: String = "fleetcfg_cache_remeasure"
    public const val CLEAR: String = "fleetcfg_cache_clear"
    public const val CLEAR_CONFIRM: String = "fleetcfg_cache_clear_confirm"
    public const val CANCEL: String = "fleetcfg_cache_cancel"
    public const val COPY_MD: String = "fleetcfg_cache_copy_md"
    public const val SHARE_CSV: String = "fleetcfg_cache_share_csv"
    public const val SHARE_JSON: String = "fleetcfg_cache_share_json"
    public const val NOTE: String = "fleetcfg_cache_note"
    public const val SITE_CLEAR: String = "fleetcfg_cache_site_clear"
    public const val SITE_CLEAR_CONFIRM: String = "fleetcfg_cache_site_clear_confirm"
    public fun group(kind: String): String = "fleetcfg_cache_group_$kind"
    public fun row(id: String): String = "fleetcfg_cache_row_$id"
    public fun state(id: String): String = "fleetcfg_cache_state_$id"
    /** #2030 the line of one undeclared folder (its path under the data directory). */
    public fun undeclared(path: String): String = "fleetcfg_cache_undeclared_$path"
    public const val STORES_NONE: String = "fleetcfg_cache_stores_none"
    /** #2039 the Data use card, one job's line, a store's last refresh line and its Clear / Confirm. */
    public const val DATA_USE: String = "fleetcfg_cache_data_use"
    public const val DATA_USE_UID: String = "fleetcfg_cache_data_use_uid"
    public fun dataUseJob(id: String): String = "fleetcfg_cache_data_use_$id"
    public fun storeLast(id: String): String = "fleetcfg_cache_store_last_$id"
    public fun storeRefresh(id: String): String = "fleetcfg_cache_store_refresh_$id"
    public fun storeClear(id: String): String = "fleetcfg_cache_store_clear_$id"
    public fun storeClearConfirm(id: String): String = "fleetcfg_cache_store_clear_confirm_$id"
}

/** The device side of the page: this app's own directories, Android's storage figures, WebView site storage, the saved readings. */
public object FleetCacheAndroid {
    private val pool = Executors.newCachedThreadPool(daemon("fleetcfg-cache"))
    private val timer = Executors.newSingleThreadScheduledExecutor(daemon("fleetcfg-cache-timer"))
    @Volatile private var shared: FleetCacheModel? = null

    private fun daemon(name: String) = ThreadFactory { r -> Thread(r, name).apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    /** The one model of this process: a reopened page shows the readings it already has at once. Builds no reading itself. */
    public fun model(context: Context): FleetCacheModel = shared ?: synchronized(this) {
        shared ?: FleetCacheModel(
            specs = specs(context.applicationContext),
            launch = { pool.execute(it) },
            after = { ms, r -> timer.schedule(r, ms, TimeUnit.MILLISECONDS) },
            store = PrefsStore(context.applicationContext),
        ).also { shared = it }
    }

    /** Android's figures, the folder rows of [FleetCacheFolders] and the WebView origins. Only paths are resolved here; nothing is measured. */
    public fun specs(ctx: Context, stores: List<CacheStoreDecl> = FleetConfigs.current.cacheStores, details: List<FleetCacheDetail> = FleetCacheDetails.all()): List<CacheRowSpec> {
        val dataDir = File(ctx.applicationInfo.dataDir)
        val folders = FleetCacheFolders.specs(
            dataDir = dataDir,
            cacheDir = File(dataDir, "cache"),
            codeCacheDir = File(dataDir, "code_cache"),
            filesDir = File(dataDir, "files"),
            noBackupDir = File(dataDir, "no_backup"),
            // the external folders are resolved by their loaders: asking Android for them can create them and touch the disk
            externalCacheDir = null,
            externalFilesDir = null,
        )
        val external = listOf(
            CacheRowSpec(FleetCacheFolders.ID_EXTERNAL_CACHE, "external cache", CacheKind.CACHE, "", CacheLoader { c -> scanOrEmpty(ctx.externalCacheDir, c) }),
            CacheRowSpec(FleetCacheFolders.ID_EXTERNAL_FILES, "external files", CacheKind.DATA, "", CacheLoader { c -> scanOrEmpty(ctx.getExternalFilesDir(null), c) }),
        )
        val android = CacheRowSpec(FleetCacheFolders.ID_ANDROID, "Android", CacheKind.ANDROID, "", CacheLoader { androidStats(ctx) })
        val sites = CacheRowSpec(FleetCacheFolders.ID_SITES, "WebView", CacheKind.SITES, File(dataDir, "app_webview").path, CacheLoader { c -> siteStorage(dataDir, c) })
        // #2030 the declared stores (by name) and the app's own sections; their paths are resolved by their loaders, off the main thread
        val declared = FleetCacheStores.specs(stores) { path ->
            FleetCacheStores.resolve(path, dataDir, { runCatching { ctx.externalCacheDir }.getOrNull() }, { runCatching { ctx.getExternalFilesDir(null) }.getOrNull() })
        }
        return listOf(android) + folders.filter { it.kind == CacheKind.CACHE } + external[0] + folders.filter { it.kind == CacheKind.DATA } + external[1] + sites +
            declared + FleetCacheDetails.specs(details)
    }

    private fun scanOrEmpty(dir: File?, cancelled: () -> Boolean): CacheReading =
        if (dir == null) CacheReading(0, 0, 0) else CacheFolderWalk.scan(dir, emptySet(), cancelled)

    /** App, Data and Cache as Android's storage screen counts them (StorageStatsManager, this app's own package: no grant needed). */
    public fun androidStats(ctx: Context): CacheReading {
        val ssm = ctx.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
        val st = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, ctx.packageName, Process.myUserHandle())
        // Android's "Data" is dataBytes without the cache; its "Cache" is cacheBytes
        val kids = listOf(CacheChild(ANDROID_APP, st.appBytes, 0, 0), CacheChild(ANDROID_DATA, st.dataBytes - st.cacheBytes, 0, 0), CacheChild(ANDROID_CACHE, st.cacheBytes, 0, 0))
        return CacheReading(st.appBytes + st.dataBytes, 0, 0, kids)
    }

    public const val ANDROID_APP: String = "App"
    public const val ANDROID_DATA: String = "Data"
    public const val ANDROID_CACHE: String = "Cache"

    /**
     * WebView site storage per origin (WebStorage). An app with no WebView profile on disk is not asked: asking would load the
     * WebView provider and create the profile.
     */
    private fun siteStorage(dataDir: File, cancelled: () -> Boolean): CacheReading {
        if (!File(dataDir, "app_webview").isDirectory) return CacheReading(0, 0, 0)
        val latch = CountDownLatch(1)
        var out: List<CacheChild> = emptyList()
        var failure: Throwable? = null
        Handler(Looper.getMainLooper()).post {
            try {
                WebStorage.getInstance().getOrigins { map ->
                    out = (map as? Map<*, *>).orEmpty().values.mapNotNull { it as? WebStorage.Origin }.map { CacheChild(it.origin.orEmpty(), it.usage, 0, 0) }
                    latch.countDown()
                }
            } catch (t: Throwable) { failure = t; latch.countDown() }
        }
        while (!latch.await(200, TimeUnit.MILLISECONDS)) if (cancelled()) throw CacheScanTimeout("WebView did not answer")
        failure?.let { throw it }
        val kids = out.sortedByDescending { it.bytes }
        return CacheReading(kids.sumOf { it.bytes }, 0, 0, kids)
    }

    /** Deletes the site storage of one origin (WebStorage; on the main thread). */
    public fun clearSite(origin: String) {
        Handler(Looper.getMainLooper()).post { runCatching { WebStorage.getInstance().deleteOrigin(origin) } }
    }

    /** Empties the cache folder and the external cache (what [FleetCacheTags.CLEAR] does after its confirmation). Off the main thread. */
    public fun clearCache(ctx: Context): Int = CacheFolderWalk.clear(ctx.cacheDir) + CacheFolderWalk.clear(runCatching { ctx.externalCacheDir }.getOrNull())

    /** #2039 what the Data use card and the stores' last refresh lines show, read from the BackgroundNet ledger (off the main thread). */
    public data class DataUseReading(val jobs: List<FleetDataUse.JobUse>, val stores: Map<String, FleetDataUse.StoreResult>, val at: Long) {
        public companion object { public val EMPTY: DataUseReading = DataUseReading(emptyList(), emptyMap(), 0L) }
    }

    public fun dataUse(ctx: Context, decl: FleetConfigsDecl = FleetConfigs.current): DataUseReading {
        val dir = File(ctx.filesDir, FleetDataUse.DIR)
        val now = System.currentTimeMillis()
        return DataUseReading(FleetDataUse.summary(decl.bgnetJobs, FleetDataUse.rows(dir), FleetDataUse.day(now)), FleetDataUse.stores(dir), now)
    }

    /** #2039 per-store Clear: deletes what [st]'s declared path holds (never offered where [FleetStoreClear.notOffered] says no). Off the main thread. */
    public fun clearStore(ctx: Context, st: CacheStoreDecl): Int {
        if (FleetStoreClear.notOffered(st) != null) return 0
        val dataDir = File(ctx.applicationInfo.dataDir)
        return FleetStoreClear.clear(FleetCacheStores.resolve(st.path, dataDir, { runCatching { ctx.externalCacheDir }.getOrNull() }, { runCatching { ctx.getExternalFilesDir(null) }.getOrNull() }))
    }

    public fun meta(ctx: Context, decl: FleetConfigsDecl = FleetConfigs.current): FleetCacheReport.Meta =
        FleetCacheReport.Meta(decl.name, ctx.packageName, runCatching { platformInstalledVersion(ctx, decl) }.getOrDefault(decl.version), decl.sha, System.currentTimeMillis())

    /** Puts [markdown] on the clipboard; false when the clipboard refused it. */
    public fun copyMarkdown(ctx: Context, markdown: String): Boolean = runCatching {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Cache & Data", markdown))
    }.isSuccess

    /** The share-sheet intent of an export: the text itself (no file is written, nothing leaves the phone unless the user picks a target). */
    public fun shareIntent(text: String, mime: String, fileName: String): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, fileName).putExtra(Intent.EXTRA_TITLE, fileName),
        fileName,
    )

    internal fun run(block: () -> Unit) { pool.execute { runCatching(block) } }

    /** The last good reading of each row, in this app's own private preferences. */
    private class PrefsStore(private val ctx: Context) : CacheResultStore {
        private fun prefs() = ctx.getSharedPreferences("fleetcfg_cache_data", Context.MODE_PRIVATE)
        override fun load(): Map<String, CacheStamped> = prefs().all.mapNotNull { (k, v) ->
            runCatching { JSONObject(v as String).let { k to CacheStamped(CacheReading.fromJson(it.getJSONObject("reading")), it.getLong("at")) } }.getOrNull()
        }.toMap()
        override fun save(id: String, value: CacheStamped) {
            prefs().edit().putString(id, JSONObject().put("at", value.at).put("reading", value.reading.toJson()).toString()).apply()
        }
    }
}

/**
 * #2030 / #2031 Configs > Cache & Data, for every app with no declaration: Android's storage figures, Cache and Data by folder
 * (size, files, newest date, each first-level folder), WebView site storage per origin with Clear, Clear cache folder (confirmed),
 * and Export (Markdown to the clipboard, CSV and JSON to the share sheet).
 *
 * The page draws at once from [model]'s rows; every figure is read in the background and fills in per row (reading, error with its
 * reason, timeout), over the last good reading and its time. Nothing here waits on the disk.
 */
@Composable
public fun FleetCachePage(dark: Boolean, modifier: Modifier = Modifier, model: FleetCacheModel = FleetCacheAndroid.model(LocalContext.current)) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(FleetCacheTags.PAGE).padding(horizontal = 10.dp)) {
        FleetCacheSections(dark, model = model)
    }
}

/**
 * The cards of [FleetCachePage] with no scrolling of their own, for an app whose own Cache page (Cloud Nav's map caches, a page
 * cache manager) carries them below its own sections: the generic breakdown is then never lost to the richer page.
 */
@Composable
public fun FleetCacheSections(dark: Boolean, modifier: Modifier = Modifier, model: FleetCacheModel = FleetCacheAndroid.model(LocalContext.current)) {
    val ctx = LocalContext.current
    val c = ThemeBackground.colors(dark)
    var version by remember(model) { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    DisposableEffect(model) {
        val main = Handler(Looper.getMainLooper())
        model.onChange = { main.post { version++ } }
        model.refresh()
        onDispose { model.onChange = {} }
    }
    val rows = remember(model, version) { model.rows() }
    // #2039 the BackgroundNet ledger: per-job data use and each store's last refresh result, read again on Re-measure and after a Clear
    var useTick by remember { mutableIntStateOf(0) }
    var use by remember { mutableStateOf(FleetCacheAndroid.DataUseReading.EMPTY) }
    LaunchedEffect(useTick) { use = withContext(Dispatchers.IO) { runCatching { FleetCacheAndroid.dataUse(ctx) }.getOrDefault(FleetCacheAndroid.DataUseReading.EMPTY) } }
    val jobs = remember { FleetConfigs.current.bgnetJobs }
    val cleared = stringResource(R.string.fleetcfg_cache_cleared)
    val copied = stringResource(R.string.fleetcfg_cache_copied)
    val copyFailed = stringResource(R.string.fleetcfg_cache_copy_failed)
    Column(modifier.fillMaxWidth().testTag(FleetCacheTags.SECTIONS), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        run {
            val at = remember(version) { model.measuredAt() }
            Text(
                if (rows.any { it.state is CacheRowState.Reading }) stringResource(R.string.fleetcfg_cache_measuring)
                else if (at > 0L) stringResource(R.string.fleetcfg_cache_measured, FleetCacheReport.date(at)) else "",
                Modifier.padding(top = 4.dp), color = c.inkDim, fontSize = 11.sp,
            )
        }
        val stores = remember { FleetConfigs.current.cacheStores }
        CacheKind.PAGE.forEach { kind ->
            val mine = rows.filter { it.spec.kind == kind }
            if (kind == CacheKind.DETAIL) {
                // #2030 each section an app contributes is its own card, titled by the app
                mine.forEach { r ->
                    SectionCard(r.spec.label, Icons.Filled.Storage, c, Modifier.testTag(FleetCacheTags.group(kind))) {
                        FleetCacheDetails.of(r.spec.id)?.note?.takeIf { it.isNotBlank() }?.let { Text(it, color = c.inkDim, fontSize = 10.sp) }
                        FolderRow(r, c)
                    }
                }
            } else if (kind == CacheKind.STORES) {
                DataUseCard(use, c)
                SectionCard(stringResource(R.string.fleetcfg_cache_stores), Icons.Filled.Storage, c, Modifier.testTag(FleetCacheTags.group(kind))) {
                    if (mine.isEmpty()) Text(stringResource(R.string.fleetcfg_cache_stores_none), Modifier.testTag(FleetCacheTags.STORES_NONE), color = c.inkDim, fontSize = 11.sp)
                    mine.forEach { r ->
                        val st = FleetCacheStores.storeOf(r.spec.id, stores)
                        StoreRow(r, st, c, use.stores[st?.id.orEmpty()], FleetDataUse.jobsOf(st?.id.orEmpty(), jobs), onRefresh = { decl ->
                            note = ctx.getString(R.string.fleetcfg_cache_store_refreshing, decl.label)
                            FleetCacheAndroid.run {
                                val said = FleetStoreRefresh.run(decl.id).orEmpty()
                                Handler(Looper.getMainLooper()).post { note = decl.label + ": " + said; useTick++ }
                                model.refresh(listOf(r.spec.id, FleetCacheFolders.ID_ANDROID))
                            }
                        }) { decl ->
                            FleetCacheAndroid.run {
                                val n = FleetCacheAndroid.clearStore(ctx, decl)
                                Handler(Looper.getMainLooper()).post { note = ctx.getString(R.string.fleetcfg_cache_store_cleared, decl.label, n); useTick++ }
                                model.refresh(listOf(r.spec.id, FleetCacheFolders.ID_ANDROID))
                            }
                        }
                    }
                    UndeclaredRows(remember(version) { FleetCacheStores.undeclared(rows, stores) }, c)
                }
            } else {
                val folders = kind == CacheKind.CACHE || kind == CacheKind.DATA
                val title = stringResource(
                    when (kind) {
                        CacheKind.ANDROID -> R.string.fleetcfg_cache_android
                        CacheKind.CACHE -> R.string.fleetcfg_cache_by_folder
                        CacheKind.DATA -> R.string.fleetcfg_cache_data_by_folder
                        else -> R.string.fleetcfg_cache_sites
                    },
                )
                val total = if (!folders) "" else FleetCacheReport.human(mine.sumOf { it.state.last?.reading?.bytes ?: 0L }) + if (mine.all { it.state is CacheRowState.Done }) "" else " …"
                SectionCard(title, Icons.Filled.Storage, c, Modifier.testTag(FleetCacheTags.group(kind)), state = total) {
                    if (kind == CacheKind.ANDROID) Text(stringResource(R.string.fleetcfg_cache_android_note), color = c.inkDim, fontSize = 10.sp)
                    mine.forEach { r ->
                        when (kind) {
                            CacheKind.ANDROID -> AndroidRows(r, c)
                            CacheKind.SITES -> SiteRows(r, c) { origin, msg ->
                                FleetCacheAndroid.clearSite(origin); note = msg
                                // WebView deletes on its own thread: the origins are read again a moment later
                                FleetCacheAndroid.run { Thread.sleep(600); model.refresh(listOf(r.spec.id)) }
                            }
                            else -> FolderRow(r, c)
                        }
                    }
                }
            }
        }
        run {
            SectionCard(stringResource(R.string.fleetcfg_cache_actions), Icons.Filled.Storage, c) {
                if (note.isNotEmpty()) Text(note, Modifier.testTag(FleetCacheTags.NOTE), color = c.accent, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionButton(stringResource(R.string.fleetcfg_cache_remeasure), c, FleetCacheTags.REMEASURE) { note = ""; model.refresh(); useTick++ }
                    if (!confirm) ActionButton(stringResource(R.string.fleetcfg_cache_clear), c, FleetCacheTags.CLEAR) { confirm = true }
                }
                if (confirm) {
                    Text(stringResource(R.string.fleetcfg_cache_clear_note), color = c.inkDim, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActionButton(stringResource(R.string.fleetcfg_cache_clear_confirm), c, FleetCacheTags.CLEAR_CONFIRM) {
                            confirm = false
                            // deleting is disk work too: off the main thread, then the cache rows are read again
                            FleetCacheAndroid.run { FleetCacheAndroid.clearCache(ctx); model.refresh(listOf(FleetCacheFolders.ID_CACHE, FleetCacheFolders.ID_EXTERNAL_CACHE, FleetCacheFolders.ID_ANDROID)) }
                            note = cleared
                        }
                        ActionButton(stringResource(R.string.fleetcfg_cache_cancel), c, FleetCacheTags.CANCEL) { confirm = false }
                    }
                }
                Text(stringResource(R.string.fleetcfg_cache_export), Modifier.padding(top = 4.dp), color = c.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionButton(stringResource(R.string.fleetcfg_cache_copy_md), c, FleetCacheTags.COPY_MD) {
                        note = if (FleetCacheAndroid.copyMarkdown(ctx, FleetCacheReport.markdown(FleetCacheAndroid.meta(ctx), model.rows(), stores, use.jobs, use.stores))) copied else copyFailed
                    }
                    ActionButton(stringResource(R.string.fleetcfg_cache_share_csv), c, FleetCacheTags.SHARE_CSV) {
                        val meta = FleetCacheAndroid.meta(ctx)
                        open(ctx, FleetCacheAndroid.shareIntent(FleetCacheReport.csv(model.rows()), "text/csv", FleetCacheReport.fileName(meta, "csv")))
                    }
                    ActionButton(stringResource(R.string.fleetcfg_cache_share_json), c, FleetCacheTags.SHARE_JSON) {
                        val meta = FleetCacheAndroid.meta(ctx)
                        open(ctx, FleetCacheAndroid.shareIntent(FleetCacheReport.json(meta, model.rows(), stores, use.jobs, use.stores), "application/json", FleetCacheReport.fileName(meta, "json")))
                    }
                }
            }
        }
        Column(Modifier.padding(bottom = 48.dp)) {}
    }
}

/** What a row says about itself right now: "reading…", an error with its reason, a timeout, or nothing when its figure is current. */
@Composable
private fun stateText(s: CacheRowState): String = when (s) {
    is CacheRowState.Reading -> stringResource(R.string.fleetcfg_cache_reading)
    is CacheRowState.Failed -> stringResource(R.string.fleetcfg_cache_error, s.why)
    is CacheRowState.TimedOut -> stringResource(R.string.fleetcfg_cache_timeout, (s.afterMs / 1000).toInt())
    is CacheRowState.Done -> ""
}

/** The state line under a row that is not current: the state, and the time of the reading still shown. */
@Composable
private fun StateLine(r: CacheRow, c: ThemeColors) {
    val s = r.state
    if (s is CacheRowState.Done) return
    val last = s.last?.let { "  ·  " + stringResource(R.string.fleetcfg_cache_last, FleetCacheReport.date(it.at)) }.orEmpty()
    Text(
        stateText(s) + last, Modifier.testTag(FleetCacheTags.state(r.spec.id)),
        color = if (s is CacheRowState.Reading) c.inkDim else c.accent, fontSize = 11.sp,
    )
}

@Composable
private fun figures(bytes: Long, files: Long, newest: Long): String {
    val parts = ArrayList<String>()
    parts += FleetCacheReport.human(bytes)
    if (files > 0) parts += stringResource(R.string.fleetcfg_cache_files, files.toInt())
    if (newest > 0) parts += stringResource(R.string.fleetcfg_cache_newest, FleetCacheReport.date(newest).take(10))
    return parts.joinToString("  ·  ")
}

/** One line: a name (monospace when it is a folder) and its figures, both wrapping. */
@Composable
private fun Line(name: String, value: String, c: ThemeColors, modifier: Modifier = Modifier, indent: Boolean = false, mono: Boolean = true) {
    Row(modifier.fillMaxWidth().padding(start = if (indent) 12.dp else 0.dp, top = 1.dp, bottom = 1.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            name, Modifier.weight(0.42f), color = if (indent) c.inkDim else c.ink, fontSize = if (indent) 11.sp else 12.sp,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default, fontWeight = if (indent) FontWeight.Normal else FontWeight.Medium,
        )
        Text(value, Modifier.weight(0.58f), color = if (indent) c.inkDim else c.ink, fontSize = if (indent) 11.sp else 12.sp, textAlign = TextAlign.End)
    }
}

private const val MAX_CHILDREN = 24

/** A folder row: its total, its state, then each first-level folder (largest first). */
@Composable
private fun FolderRow(r: CacheRow, c: ThemeColors) {
    val last = r.state.last?.reading
    Column(Modifier.fillMaxWidth().testTag(FleetCacheTags.row(r.spec.id))) {
        Line(r.spec.label, when {
            last == null -> stateText(r.state).ifEmpty { "–" }
            last.files == 0L && last.bytes == 0L -> stringResource(R.string.fleetcfg_cache_empty)
            else -> figures(last.bytes, last.files, last.newest)
        }, c)
        if (last != null) StateLine(r, c)
        last?.children.orEmpty().take(MAX_CHILDREN).forEach { k ->
            val what = FleetCacheFolders.childNote(r.spec.id, k.name)
            Line(k.name + if (what.isEmpty()) "" else " ($what)", figures(k.bytes, k.files, k.newest), c, indent = true)
        }
        val more = (last?.children?.size ?: 0) - MAX_CHILDREN
        if (more > 0) Text(stringResource(R.string.fleetcfg_cache_more, more), Modifier.padding(start = 12.dp), color = c.inkDim, fontSize = 10.sp)
    }
}

/** Android's App, Data and Cache: the three rows are there at once, each "reading…" until StorageStatsManager answered. */
@Composable
private fun AndroidRows(r: CacheRow, c: ThemeColors) {
    val kids = r.state.last?.reading?.children.orEmpty().associate { it.name to it.bytes }
    val waiting = stateText(r.state).ifEmpty { "–" }
    Column(Modifier.fillMaxWidth().testTag(FleetCacheTags.row(r.spec.id))) {
        for ((key, label) in listOf(
            FleetCacheAndroid.ANDROID_APP to R.string.fleetcfg_cache_android_app,
            FleetCacheAndroid.ANDROID_DATA to R.string.fleetcfg_cache_android_data,
            FleetCacheAndroid.ANDROID_CACHE to R.string.fleetcfg_cache_android_cache,
        )) Line(stringResource(label), kids[key]?.let { FleetCacheReport.human(it) } ?: waiting, c, mono = false)
        if (kids.isNotEmpty()) StateLine(r, c)
    }
}

/** WebView site storage: one line per origin with Clear, which asks for a confirmation first (Confirm / Cancel under that origin). */
@Composable
private fun SiteRows(r: CacheRow, c: ThemeColors, onClear: (String, String) -> Unit) {
    val last = r.state.last?.reading
    var asking by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().testTag(FleetCacheTags.row(r.spec.id))) {
        if (last == null) Line(r.spec.label, stateText(r.state).ifEmpty { "–" }, c, mono = false)
        else {
            StateLine(r, c)
            if (last.children.isEmpty()) Text(stringResource(R.string.fleetcfg_cache_sites_none), color = c.inkDim, fontSize = 12.sp)
            last.children.forEach { o ->
                val msg = stringResource(R.string.fleetcfg_cache_site_cleared, o.name)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Line(o.name, FleetCacheReport.human(o.bytes), c, Modifier.weight(1f))
                    if (asking != o.name) ActionButton(stringResource(R.string.fleetcfg_cache_site_clear), c, FleetCacheTags.SITE_CLEAR) { asking = o.name }
                }
                if (asking == o.name) Row(Modifier.padding(start = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionButton(stringResource(R.string.fleetcfg_cache_site_clear_confirm), c, FleetCacheTags.SITE_CLEAR_CONFIRM) { asking = null; onClear(o.name, msg) }
                    ActionButton(stringResource(R.string.fleetcfg_cache_cancel), c, FleetCacheTags.CANCEL) { asking = null }
                }
            }
        }
    }
}

/**
 * #2030 One declared store: its name with size, entries, newest date and age; what it holds; its path, refetch cost, invalidation
 * rule and whether it survives an update; then its first-level entries (largest first).
 */
@Composable
private fun StoreRow(
    r: CacheRow, st: CacheStoreDecl?, c: ThemeColors, result: FleetDataUse.StoreResult? = null, fillers: List<BgNetJobDecl> = emptyList(),
    onRefresh: (CacheStoreDecl) -> Unit = {},
    onClear: (CacheStoreDecl) -> Unit = {},
) {
    val last = r.state.last?.reading
    val now = remember(r.state) { System.currentTimeMillis() }
    var asking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp).testTag(FleetCacheTags.row(r.spec.id))) {
        Line(r.spec.label, when {
            last == null -> stateText(r.state).ifEmpty { "–" }
            last.files == 0L && last.bytes == 0L -> stringResource(R.string.fleetcfg_cache_empty)
            else -> listOfNotNull(
                FleetCacheReport.human(last.bytes),
                stringResource(R.string.fleetcfg_cache_entries, last.files.toInt()),
                last.newest.takeIf { it > 0 }?.let { stringResource(R.string.fleetcfg_cache_newest, FleetCacheReport.date(it).take(10)) },
                last.newest.takeIf { it > 0 }?.let { stringResource(R.string.fleetcfg_cache_age, FleetCacheReport.age(now, it)) },
            ).joinToString("  ·  ")
        }, c, mono = false)
        if (last != null) StateLine(r, c)
        if (st != null) {
            if (st.what.isNotBlank()) Text(st.what, color = c.inkDim, fontSize = 11.sp)
            Text(
                listOfNotNull(
                    r.spec.path,
                    st.refetchCost.takeIf { it.isNotBlank() }?.let { stringResource(R.string.fleetcfg_cache_refetch, it) },
                    st.invalidation.takeIf { it.isNotBlank() }?.let { stringResource(R.string.fleetcfg_cache_invalidation, it) },
                    stringResource(if (st.survivesUpdate) R.string.fleetcfg_cache_survives_yes else R.string.fleetcfg_cache_survives_no),
                ).joinToString("  ·  "),
                color = c.inkDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace,
            )
            if (FleetStoreRefresh.has(st.id)) ActionButton(stringResource(R.string.fleetcfg_cache_store_refresh), c, FleetCacheTags.storeRefresh(st.id)) { onRefresh(st) }
            else Text(stringResource(R.string.fleetcfg_cache_store_refresh_none), color = c.inkDim, fontSize = 10.sp)
            StoreLastAndClear(st, result, fillers, c, asking, { asking = it }, onClear)
        }
        last?.children.orEmpty().take(MAX_CHILDREN).forEach { k -> Line(k.name, figures(k.bytes, k.files, k.newest), c, indent = true) }
        val more = (last?.children?.size ?: 0) - MAX_CHILDREN
        if (more > 0) Text(stringResource(R.string.fleetcfg_cache_more, more), Modifier.padding(start = 12.dp), color = c.inkDim, fontSize = 10.sp)
    }
}

/** #2030 Every folder over 1 MB that no store declares, marked "undeclared" (the CI guard fails such a folder too). */
@Composable
private fun UndeclaredRows(list: List<UndeclaredFolder>, c: ThemeColors) {
    if (list.isEmpty()) return
    Text(stringResource(R.string.fleetcfg_cache_undeclared_title), Modifier.padding(top = 4.dp), color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    list.forEach { u ->
        Line(
            u.path, stringResource(R.string.fleetcfg_cache_undeclared) + "  ·  " + figures(u.bytes, u.files, u.newest), c,
            Modifier.testTag(FleetCacheTags.undeclared(u.path)),
        )
    }
}

/**
 * #2039 under a declared store: its last refresh result from the BackgroundNet ledger (what, when, how many bytes, by which job;
 * "none recorded" when a declared job fills it and has not yet), and Clear with a confirmation that says what is lost.
 */
@Composable
private fun StoreLastAndClear(
    st: CacheStoreDecl, result: FleetDataUse.StoreResult?, fillers: List<BgNetJobDecl>, c: ThemeColors,
    asking: Boolean, setAsking: (Boolean) -> Unit, onClear: (CacheStoreDecl) -> Unit,
) {
    if (result != null) {
        val what = stringResource(
            when (result.result) {
                "ok" -> R.string.fleetcfg_cache_store_result_ok
                "refused" -> R.string.fleetcfg_cache_store_result_refused
                else -> R.string.fleetcfg_cache_store_result_failed
            },
        )
        Text(
            stringResource(R.string.fleetcfg_cache_store_last, what, FleetCacheReport.date(result.at), FleetCacheReport.human(result.bytes), result.job) +
                if (result.detail.isNotBlank()) "  ·  " + result.detail else "",
            Modifier.testTag(FleetCacheTags.storeLast(st.id)), color = if (result.result == "ok") c.inkDim else c.accent, fontSize = 11.sp,
        )
    } else if (fillers.isNotEmpty()) {
        Text(
            stringResource(R.string.fleetcfg_cache_store_last_none, fillers.joinToString(", ") { it.id }),
            Modifier.testTag(FleetCacheTags.storeLast(st.id)), color = c.inkDim, fontSize = 11.sp,
        )
    }
    val why = FleetStoreClear.notOffered(st)
    if (why != null) {
        Text(
            stringResource(
                when (why) {
                    FleetStoreClear.NOT_OFFERED_OPEN -> R.string.fleetcfg_cache_store_not_offered_open
                    FleetStoreClear.NOT_OFFERED_WEBVIEW -> R.string.fleetcfg_cache_store_not_offered_webview
                    else -> R.string.fleetcfg_cache_store_not_offered_top
                },
            ),
            color = c.inkDim, fontSize = 10.sp,
        )
        return
    }
    if (!asking) {
        ActionButton(stringResource(R.string.fleetcfg_cache_store_clear), c, FleetCacheTags.storeClear(st.id)) { setAsking(true) }
        return
    }
    Text(stringResource(R.string.fleetcfg_cache_store_clear_note, st.label, st.path, st.refetchCost.ifBlank { "-" }), color = c.inkDim, fontSize = 11.sp)
    if (FleetStoreClear.irreplaceable(st)) Text(stringResource(R.string.fleetcfg_cache_store_clear_warn), color = c.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ActionButton(stringResource(R.string.fleetcfg_cache_store_clear_confirm, st.label), c, FleetCacheTags.storeClearConfirm(st.id)) { setAsking(false); onClear(st) }
        ActionButton(stringResource(R.string.fleetcfg_cache_cancel), c, FleetCacheTags.CANCEL) { setAsking(false) }
    }
}

/** The label of a job's rule, as the person reads it (never, only when started by the user, a day budget, allowed) plus its bounds. */
@Composable
private fun ruleText(j: BgNetJobDecl): String {
    val parts = ArrayList<String>()
    parts += when (j.metered) {
        "user_only" -> stringResource(R.string.fleetcfg_cache_rule_user_only)
        "budget" -> stringResource(R.string.fleetcfg_cache_rule_budget, j.budgetMbPerDay.toInt())
        "allowed" -> stringResource(R.string.fleetcfg_cache_rule_allowed)
        else -> stringResource(R.string.fleetcfg_cache_rule_never)
    }
    if (j.runMb > 0) parts += stringResource(R.string.fleetcfg_cache_rule_run, j.runMb.toInt())
    if (j.maxAttempts > 0) parts += stringResource(R.string.fleetcfg_cache_rule_attempts, j.maxAttempts)
    if (j.store.isNotBlank()) parts += stringResource(R.string.fleetcfg_cache_rule_store, j.store)
    parts += j.origin
    return parts.joinToString("  ·  ")
}

@Composable
private fun split(u: FleetDataUse.Use): String = stringResource(R.string.fleetcfg_cache_data_use_split, FleetCacheReport.human(u.unmetered), FleetCacheReport.human(u.metered))

/**
 * #2039 Data use: every declared background job (libs:core BackgroundNet) with its rule, why, today's and this month's bytes on
 * unmetered and metered networks, runs, refusals and the last refusal reason; ids the ledger holds that this build no longer declares
 * are listed too. Real values only: a job that never moved a byte shows 0 B.
 */
@Composable
private fun DataUseCard(use: FleetCacheAndroid.DataUseReading, c: ThemeColors) {
    val today = FleetDataUse.total(use.jobs, month = false)
    val month = FleetDataUse.total(use.jobs, month = true)
    val state = if (use.at == 0L) "" else stringResource(R.string.fleetcfg_cache_data_use_today, FleetCacheReport.human(today.total)) + "  ·  " +
        stringResource(R.string.fleetcfg_cache_data_use_month, FleetCacheReport.human(month.total))
    SectionCard(stringResource(R.string.fleetcfg_cache_data_use), Icons.Filled.Storage, c, Modifier.testTag(FleetCacheTags.DATA_USE), state = state) {
        Text(stringResource(R.string.fleetcfg_cache_data_use_note), color = c.inkDim, fontSize = 10.sp)
        // #2030 the app's own uid as Android counts it: every request, not only the declared background jobs
        val rx = remember(use.at) { TrafficStats.getUidRxBytes(Process.myUid()) }
        val tx = remember(use.at) { TrafficStats.getUidTxBytes(Process.myUid()) }
        if (rx >= 0 && tx >= 0) Text(stringResource(R.string.fleetcfg_cache_data_use_uid, FleetCacheReport.human(rx), FleetCacheReport.human(tx)),
            Modifier.testTag(FleetCacheTags.DATA_USE_UID), color = c.ink, fontSize = 11.sp)
        if (use.at == 0L) { Text(stringResource(R.string.fleetcfg_cache_reading), color = c.inkDim, fontSize = 11.sp); return@SectionCard }
        if (use.jobs.isEmpty()) { Text(stringResource(R.string.fleetcfg_cache_data_use_none), color = c.inkDim, fontSize = 11.sp); return@SectionCard }
        Line(stringResource(R.string.fleetcfg_cache_data_use_all), stringResource(R.string.fleetcfg_cache_data_use_today, split(today)) + "  ·  " +
            stringResource(R.string.fleetcfg_cache_data_use_month, split(month)), c, mono = false)
        use.jobs.forEach { j ->
            Column(Modifier.fillMaxWidth().padding(top = 3.dp).testTag(FleetCacheTags.dataUseJob(j.id))) {
                Line(j.id, stringResource(R.string.fleetcfg_cache_data_use_today, split(j.today)) + "  ·  " +
                    stringResource(R.string.fleetcfg_cache_data_use_month, split(j.month)), c)
                val d = j.job
                Text(
                    listOfNotNull(
                        if (d != null) ruleText(d) else stringResource(R.string.fleetcfg_cache_data_use_undeclared),
                        stringResource(R.string.fleetcfg_cache_data_use_runs, j.month.runs, j.month.refused),
                        j.lastAt.takeIf { it > 0 }?.let { stringResource(R.string.fleetcfg_cache_last, FleetCacheReport.date(it)) },
                    ).joinToString("  ·  "),
                    color = c.inkDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                )
                if (d != null && d.why.isNotBlank()) Text(d.why, color = c.inkDim, fontSize = 10.sp)
                if (j.lastRefusal.isNotBlank()) Text(stringResource(R.string.fleetcfg_cache_data_use_last_refusal, j.lastRefusal), color = c.accent, fontSize = 10.sp)
            }
        }
    }
}
