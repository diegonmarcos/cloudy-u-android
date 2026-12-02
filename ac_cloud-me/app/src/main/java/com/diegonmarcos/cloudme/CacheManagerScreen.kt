package com.diegonmarcos.cloudme

import android.content.Context
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.fleetconfigs.ConfigsCard
import com.diegonmarcos.superapp.fleetconfigs.ConfigsRow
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

private class CacheSnapshot(
    val rows: List<CacheManagerModel.PageRow>, val buckets: List<CacheManagerModel.Bucket>, val android: Triple<Long, Long, Long>?,
    val storeBytes: Long, val sharedBytes: Long, val ledger: Map<String, Long>, val sizes: PageSizes, val free: Long,
)

private fun snapshot(ctx: Context): CacheSnapshot {
    val cfg = LnktreeCache.config; val store = LnktreeCache.store(ctx); val ledger = LnktreeCache.auto(ctx).ledger
    val sizes = try { PageSizes.parse(ctx.assets.open(PageSizes.ASSET).bufferedReader().use { it.readText() }) } catch (e: java.io.IOException) { PageSizes.NONE }
    val rows = LnktreeCache.pages(ctx, cfg).map { CacheManagerModel.row(it, cfg, store, ledger, sizes) }
    val buckets = CacheManagerModel.buckets(ctx.dataDir, ctx.cacheDir, ctx.codeCacheDir, ctx.filesDir, ctx.getExternalFilesDir(null), ctx.externalCacheDir)
    val keys = listOf("d.bytes", "t.bytes", "d.user", "t.user", "d.fetches", "t.fetches", "d.loops", "t.loops", "d.reused", "t.reused") +
        CacheManagerModel.NETS.flatMap { listOf("d.bytes.$it", "t.bytes.$it") }
    return CacheSnapshot(rows, buckets, androidStats(ctx), store.totalBytes(), store.shared?.totalBytes() ?: 0L, keys.associateWith { ledger.value(it) }, sizes, store.root.usableSpace)
}

private fun date(ms: Long): String = if (ms <= 0) "–" else java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(ms))

@Composable
private fun Action(label: String, c: ThemeColors, tag: String, onClick: () -> Unit) {
    Text(label, Modifier.testTag(tag).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp), color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
}

/**
 * #2028 Configs > Cache & Data. Real values only: every size is read from the device when the page opens (and after every action), the declared
 * sizes come from the CI measurement, the counters from the fetch ledger. Nothing here downloads by itself; Refresh is the user's explicit refresh.
 */
@Composable
fun CacheManagerScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current.applicationContext
    val c = com.diegonmarcos.superapp.themebg.ThemeBackground.colors(true)
    val scope = rememberCoroutineScope()
    var snap by remember { mutableStateOf<CacheSnapshot?>(null) }
    var origins by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var tick by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val cfg = LnktreeCache.config
    LaunchedEffect(tick) {
        snap = withContext(Dispatchers.IO) { snapshot(ctx) }
        SiteStorage.usage { origins = it }
    }
    fun io(msg: String, block: () -> Unit) { scope.launch { withContext(Dispatchers.IO) { block() }; note = msg; confirm = ""; tick++ } }
    val s = snap
    LazyColumn(modifier.fillMaxWidth().testTag("cache-manager").padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (s == null) { item { Text("Measuring the device…", Modifier.padding(16.dp), color = c.inkDim, fontSize = 13.sp) }; return@LazyColumn }
        item {
            ConfigsCard("Totals", c) {
                if (note.isNotEmpty()) ConfigsSubheading(note, c)
                val stored = s.rows.sumOf { it.stored.docBytes }
                ConfigsRow("Pages", "${s.rows.size} declared · ${s.rows.count { it.state == "complete" }} complete · ${s.rows.count { it.state == "incomplete" }} incomplete · ${s.rows.count { it.state == "no copy" }} with no copy", c)
                ConfigsRow("Declared size of all pages", if (s.sizes.size == 0) "not measured" else "${CacheManagerModel.human(s.sizes.uniqueBytes)} in ${s.sizes.uniqueFiles} files, each counted once (${s.sizes.unmeasurableFiles} could not be measured); measured ${s.sizes.measuredAt}", c)
                ConfigsRow("Page cache on this device", "${CacheManagerModel.human(s.storeBytes)} (documents ${CacheManagerModel.human(stored)}; files shared between pages ${CacheManagerModel.human(s.sharedBytes)})", c)
                ConfigsRow("Free storage", CacheManagerModel.human(s.free), c)
                ConfigsRow("Downloaded today", CacheManagerModel.nets(CacheManagerModel.NETS.associateWith { s.ledger["d.bytes.$it"] ?: 0L }) + " · ${s.ledger["d.fetches"]} requests", c)
                ConfigsRow("Downloaded in total", CacheManagerModel.nets(CacheManagerModel.NETS.associateWith { s.ledger["t.bytes.$it"] ?: 0L }) + " · ${s.ledger["t.fetches"]} requests", c)
                ConfigsRow("Of which your own refreshes", "today ${CacheManagerModel.human(s.ledger["d.user"] ?: 0L)} · total ${CacheManagerModel.human(s.ledger["t.user"] ?: 0L)}", c)
                ConfigsRow("Loop detector", "today ${s.ledger["d.loops"]} · total ${s.ledger["t.loops"]} repeated requests refused (0 bytes each); stored copies reused across pages: ${s.ledger["t.reused"]}", c)
                Row {
                    Action("Re-measure", c, "cache-remeasure") { note = ""; tick++ }
                    if (confirm == "all") { Action("Confirm: clear the whole page cache", c, "cache-clear-all-confirm") { io("Page cache cleared") { LnktreeCache.store(ctx).clearAll() } }; Action("Cancel", c, "cache-cancel") { confirm = "" } }
                    else Action("Clear all", c, "cache-clear-all") { confirm = "all" }
                }
            }
        }
        item {
            ConfigsCard("Data and Cache on this device", c) {
                s.android?.let { (app, data, cache) ->
                    ConfigsSubheading("As Android's storage screen counts it", c)
                    ConfigsRow("App", CacheManagerModel.human(app), c); ConfigsRow("Data", CacheManagerModel.human(data - cache), c); ConfigsRow("Cache", CacheManagerModel.human(cache), c)
                }
                for (kind in listOf("cache", "data")) {
                    val b = s.buckets.filter { it.kind == kind }
                    ConfigsSubheading((if (kind == "cache") "Cache" else "Data") + " by folder: " + CacheManagerModel.human(b.sumOf { it.folder.bytes }), c)
                    ConfigsTable(listOf("Folder", "Size", "Files", "Newest"), b.sortedByDescending { it.folder.bytes }.map { listOf(it.label, CacheManagerModel.human(it.folder.bytes), it.folder.files.toString(), date(it.folder.newest).take(10)) }, c)
                }
            }
        }
        item {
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
        item { ConfigsCard("Policy (declared, read-only)", c) { CacheManagerModel.policy(cfg).forEach { (k, v) -> ConfigsRow(k, v, c) } } }
        items(s.rows.sortedByDescending { it.stored.bytes }, key = { it.id }) { r ->
            ConfigsCard(r.id, c) {
                ConfigsRow("URL", r.url, c)
                ConfigsRow("Declared size", CacheManagerModel.declared(r.declared), c)
                ConfigsRow("On device: documents", "${CacheManagerModel.human(r.stored.docBytes)} in ${r.stored.docFiles} files", c)
                ConfigsRow("On device: assets", "${CacheManagerModel.human(r.stored.assetBytes)} in ${r.stored.assetFiles} files" + (if (r.stored.marks > 0) " · ${r.stored.marks} known-missing" else ""), c)
                ConfigsRow("Cached", r.cachedAt?.let { date(it) + " · " + LnktreeResolver.age(it, System.currentTimeMillis()) + " ago" } ?: "–", c)
                ConfigsRow("State", r.state + (if (r.missing > 0) " (${r.missing} files to fetch)" else ""), c)
                ConfigsRow("Last refresh", r.lastResult?.let { it.second + " · " + date(it.first) } ?: "–", c)
                ConfigsRow("Downloaded today", CacheManagerModel.nets(r.today), c)
                ConfigsRow("Downloaded in total", CacheManagerModel.nets(r.total), c)
                ConfigsRow("Loop detector", "${r.loops} repeated requests refused", c)
                Row {
                    Action("Refresh", c, "cache-refresh-${r.id}") { io("Refreshing ${r.id}") { LnktreeCache.hardRefresh(ctx, r.id); LnktreeCache.refill(ctx, r.id, r.url) } }
                    if (confirm == r.id) { Action("Confirm: clear ${r.id}", c, "cache-clear-confirm-${r.id}") { io("${r.id} cleared") { LnktreeCache.store(ctx).clearPageExclusive(r.id, s.rows.map { it.id }) } }; Action("Cancel", c, "cache-cancel-${r.id}") { confirm = "" } }
                    else Action("Clear", c, "cache-clear-${r.id}") { confirm = r.id }
                }
            }
        }
    }
}
