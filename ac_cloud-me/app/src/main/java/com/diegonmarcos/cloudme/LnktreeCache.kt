package com.diegonmarcos.cloudme

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.Properties
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Lnktree page cache (#1323): the pure part. Nothing here touches Android, so every rule is a JVM test.
 *
 * Approach: an APP-OWNED disk cache behind WebViewClient.shouldInterceptRequest, keyed by URL (HTML plus same-origin
 * subresources), instead of the WebView's own HTTP cache with LOAD_CACHE_ELSE_NETWORK. Why: the WebView cache obeys
 * the server's headers (GitHub Pages says max-age=600), has no age we can set, cannot be emptied for ONE page and
 * cannot be listed, so neither "valid for 7 days", nor "hard refresh deletes that page's files", nor "download
 * every page at start-up" could be stated, let alone tested. Files we own can.
 *
 * Stale policy: STALE-WHILE-REVALIDATE. An entry older than the TTL is still served at once (switching stays
 * instant, and it works offline) and is refetched in the background; a failed refetch keeps the old entry.
 *
 * Every number (TTL, concurrency, size cap, scope of the hard refresh ...) is build.json::ui.lnktree_cache.
 */

/** build.json::ui.lnktree_cache. An absent or empty declaration is "off": no default is invented here. */
data class LnktreeCacheConfig(
    val enabled: Boolean,
    /** The ui.sections id whose web pages are cached. */
    val section: String,
    val ttlMs: Long,
    val prefetchEnabled: Boolean,
    val prefetchConcurrency: Int,
    /** "unmetered" or "connected". */
    val prefetchNetwork: String,
    val prefetchMaxPages: Int,
    val maxSubresourcesPerPage: Int,
    val maxBytes: Long,
    val holderMaxWebViews: Int,
    /** "page" = the current page's files; "all" = every Lnktree cache file. */
    val hardRefreshScope: String,
    val excludePages: Set<String>,
    /** #1901 every ui.sections id whose web pages are cached (the embedded sites are spread over Pers, Prof and Proj); empty = [section] alone. */
    val sections: List<String> = emptyList(),
    /** #1938 the section pager's background queue (`queue` block): every subpage of the shown section fetched one at a time, at most [queueMaxRetained] kept (least recently viewed released first). */
    val queueEnabled: Boolean = false,
    val queueMaxRetained: Int = 0,
    /** #1947 "network_first" (the live page is shown; the cache is the offline fallback) or "stale_while_revalidate" (the cache is shown at once and refreshed in the background). */
    val strategy: String = STALE_WHILE_REVALIDATE,
    /** #1951 the longest a request is held on the app's own network fetch (network_first); 0 = the fetch's default. cache_then_live never holds a request on the network. */
    val interceptTimeoutMs: Int = 0,
    /** #1951 the periodic prefetch (WorkManager); 0 = at app start only. */
    val prefetchRefreshHours: Int = 0,
    /** #1951 the app-start prefetch waits this long, so the first page opened paints before the downloads compete with it. */
    val prefetchStartDelaySeconds: Int = 0,
    /** #1957 cross-origin subresources (CDN images, media, scripts) are planned and stored too, not only the page's own origin. */
    val crossOrigin: Boolean = false,
    /** #1957 the absolute media/asset URLs named inside the page's scripts and data files (data-*.json.js) are planned too. */
    val scriptUrls: Boolean = false,
    /** #1957 subresources fetched in parallel per page (1 = one at a time). */
    val subresourceConcurrency: Int = 1,
    /** #1957 videos: the largest single file stored and the most all videos together may take (0 = no cap); images are always stored. */
    val videoMaxFileBytes: Long = 0,
    val videoMaxTotalBytes: Long = 0,
    /** #1957 a different value than the one stored with the cache wipes every copy once (copies taken before a site fix). */
    val cacheVersion: String = "",
    /** #1957 the offscreen WebView pass per page that records every URL the page loads at run time (scripts, lazy images); 0 = off. */
    val harvestTimeoutSeconds: Int = 0,
    /** #1957 the most media files (images, videos) one page's data-file scan may plan; the rest are known-missing (reason plan-cap). 0 = no cap. */
    val maxScriptMediaPerPage: Int = 0,
    /** #1957 the longest one download may take, whole body included (a trickling or endless response is dropped); 0 = no deadline. */
    val fetchDeadlineMs: Long = 0,
    /** #1957 the largest body any one download may read into memory (a video with no Content-Length is cut off here, never read whole); 0 = no cap. */
    val maxFileBytes: Long = 0,
    /** #2023 `embed_query.rules`: a declared https page whose URL starts with a rule's prefix is loaded (and cached) with that query parameter, see [EmbedUrl]. */
    val embedQuery: List<EmbedUrl.Rule> = emptyList(),
    /** #2028 `background` block: the one switch of every download the app starts by itself (start-up job, pager, the refresh of an open page). Absent = off. */
    val backgroundEnabled: Boolean = false,
    /** #2028 "unmetered" (NET_CAPABILITY_NOT_METERED must be present; a metered Wi-Fi or hotspot does not count) or "connected". */
    val backgroundNetwork: String = UNMETERED,
    /** #2028 `background.min_free_mb`: background downloads pause while the device has less free storage than this (0 = no guard). It only stops NEW downloads; nothing stored is deleted for it. */
    val backgroundMinFreeBytes: Long = 0,
    /** #2028 `background.harvest`: whether a background fill also runs the offscreen WebView pass (prefetch.harvest_timeout_s). That pass loads the whole page through the WebView's own network, outside the one fetch path (uncounted bytes, WebView site storage), so it is off unless declared. */
    val backgroundHarvest: Boolean = false,
    /** #2028 `evict_by_size`: whether max_cache_mb deletes stored files (the oldest first). Declared false in Cloud Me: a stored page stays until its ttl_days pass, its declaration changes or the user clears it. Absent = true (the behaviour before #2028). */
    val evictBySize: Boolean = true,
    /** #2028 background attempts one page gets per day (0 = unlimited): a page that cannot be completed is not downloaded again on every start. */
    val attemptsPerPagePerDay: Int = 0,
    /** #2028 whether a background fill also stores files of another origin than the page (CDN media); the top-level `cross_origin` still decides what a stored copy may answer. */
    val backgroundCrossOrigin: Boolean = false,
    /** #2028 `assets.permanent`: every file that is not a page DOCUMENT (images, videos, CSS, JS, fonts, the media a data file names) is downloaded once and kept: no ttl, never downloaded again, never deleted for size, kept by a refresh of its page. Only documents age (ttl_days). Absent = false (every file ages with its page, as before #2028). */
    val assetsPermanent: Boolean = false,
    /** #2028 `assets.documents`: what a page DOCUMENT is, by mime fragment and by path suffix (the HTML and the data files); everything else is an asset. */
    val documentMimes: List<String> = emptyList(),
    val documentSuffixes: List<String> = emptyList(),
    /** #2028 `cache_version_wipes`: whether a new cache_version deletes every copy (true = as before #2028). Declared false in Cloud Me: an update wipes nothing; `invalidate.rules` refreshes the documents of the pages it names instead. */
    val cacheVersionWipes: Boolean = true,
    /** #2028 `invalidate.rules`: a page whose URL starts with a rule's prefix carries that rule's version; a copy taken under another version has its DOCUMENTS downloaded again (unmetered, staged), its assets kept. */
    val invalidate: List<Pair<String, String>> = emptyList(),
    /** #2028 `background.retry_failed_after_days`: a file marked fetch-failed (it failed twice in one run) is asked for again after this long (0 = never). */
    val retryFailedAfterMs: Long = 0,
    /** #2028 `prefetch.stream_to_disk`: a downloaded body goes straight to a file next to the store, one buffer in memory per download, never the whole body. */
    val streamToDisk: Boolean = false,
    /** #2028 `prefetch.max_scan_mb`: the largest HTML/CSS/JS/data body read into memory to look for the files it names (0 = no cap); a larger one is stored and not scanned. */
    val scanMaxBytes: Long = 0,
    /** #2028 `site_storage.max_mb_per_origin`: the WebView site storage (IndexedDB, Cache Storage, local storage) one origin may keep; an origin over it is cleared at app start (0 = no cap). Site storage counts as cache. */
    val siteStorageMaxBytes: Long = 0,
    /** #2038 `manager.scan_timeout_s`: how long Configs > Cache & Data waits for ONE disk read (a page's files, a folder, Android's storage numbers) before it says so and moves on; the read itself goes on and fills in when it answers. */
    val scanTimeoutMs: Long = 10_000,
    /** #2038 E `webview_http_cache.max_mb`: the WebView's own HTTP cache (cache/WebView) may hold this much; over it, it is cleared at app start (0 = no cap). */
    val webHttpCacheMaxBytes: Long = 0,
) {
    /** #2028 a page document (HTML, data file) or an asset, by the declaration. */
    fun isDocument(url: String, mime: String): Boolean {
        val path = runCatching { URI(url).path.orEmpty().lowercase() }.getOrDefault("")
        return documentMimes.any { mime.contains(it, true) } || documentSuffixes.any { path.endsWith(it) }
    }
    /** #2028 an asset that, once stored, is never downloaded again. */
    fun permanent(url: String, mime: String): Boolean = assetsPermanent && !isDocument(url, mime)
    /** #2028 the declared version of the page at [url] (`invalidate.rules`); "" = none. */
    fun versionOf(url: String): String = invalidate.firstOrNull { url.startsWith(it.first) }?.second.orEmpty()
    /** #2028 the reasons of known-missing marks that no longer hold under this declaration (a cap that is not declared any more): such a mark reads as "not stored", so the file is downloaded. */
    fun liftedMarks(): Set<String> = buildSet {
        if (videoMaxTotalBytes == 0L) add("video-total-cap"); if (videoMaxFileBytes == 0L) add("video-file-cap")
        if (!evictBySize || maxBytes == 0L) add("cache-cap"); if (maxScriptMediaPerPage == 0) add("plan-cap")
    }
    val backgroundUnmeteredOnly: Boolean get() = backgroundNetwork != CONNECTED
    /** #2028 the declaration a background fill runs under: the page's own origin only unless `background.cross_origin` says otherwise. */
    fun forBackground(): LnktreeCacheConfig = if (crossOrigin && !backgroundCrossOrigin) copy(crossOrigin = false) else this
    val networkFirst: Boolean get() = strategy == NETWORK_FIRST
    /** #1951 a complete cached copy paints at once and the live page is fetched in parallel (swapped in when its hash differs); a page with no complete copy loads straight through the WebView's own network. */
    val cacheThenLive: Boolean get() = strategy == CACHE_THEN_LIVE
    /** #1957 cache_ttl (the Cloud Me default): a cached copy is shown at once and never compared live while it is younger than ttl_days; the startup job refetches a copy older than that and swaps it in atomically once the new copy is complete. */
    val cacheTtl: Boolean get() = strategy == CACHE_TTL
    /** #1947 the pager's release of a page past max_retained_pages drops its cached copy only when the cache is the PRIMARY source; under network_first the copy is the offline fallback and stays (max_cache_mb bounds it). */
    val releaseDropsCache: Boolean get() = !networkFirst && !cacheThenLive && !cacheTtl

    fun caches(pageId: String): Boolean = enabled && pageId !in excludePages

    /** The sections whose pages are cached: the declared `sections`, else the one `section`. */
    fun cachedSections(): List<String> = sections.ifEmpty { listOf(section) }

    companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
        const val NETWORK_FIRST = "network_first"
        const val CACHE_THEN_LIVE = "cache_then_live"
        const val CACHE_TTL = "cache_ttl"
        const val STALE_WHILE_REVALIDATE = "stale_while_revalidate"
        const val UNMETERED = "unmetered"
        const val CONNECTED = "connected"
        private const val MB = 1024L * 1024

        val OFF = LnktreeCacheConfig(false, "", 0, false, 1, "connected", 0, 0, 0, 1, "page", emptySet())

        fun parse(o: JSONObject?): LnktreeCacheConfig {
            if (o == null || o.length() == 0) return OFF
            val p = o.optJSONObject("prefetch") ?: JSONObject()
            val ex = o.optJSONArray("exclude_pages")
            return LnktreeCacheConfig(
                enabled = o.optBoolean("enabled", false),
                section = o.optString("section"),
                sections = o.optJSONArray("sections")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                ttlMs = (o.optDouble("ttl_days", 0.0) * DAY_MS).toLong(),
                prefetchEnabled = p.optBoolean("enabled", false),
                prefetchConcurrency = p.optInt("concurrency", 1).coerceAtLeast(1),
                prefetchNetwork = p.optString("network", "connected"),
                prefetchMaxPages = p.optInt("max_pages", 0),
                maxSubresourcesPerPage = p.optInt("max_subresources_per_page", 0),
                maxBytes = (o.optDouble("max_cache_mb", 0.0) * MB).toLong(),
                holderMaxWebViews = o.optInt("holder_max_webviews", 1).coerceAtLeast(1),
                hardRefreshScope = o.optString("hard_refresh_scope", "page"),
                interceptTimeoutMs = o.optInt("intercept_timeout_ms", 0).coerceAtLeast(0),
                prefetchRefreshHours = p.optInt("refresh_hours", 0).coerceAtLeast(0),
                prefetchStartDelaySeconds = p.optInt("start_delay_s", 0).coerceAtLeast(0),
                strategy = o.optString("strategy", STALE_WHILE_REVALIDATE).ifEmpty { STALE_WHILE_REVALIDATE },
                queueEnabled = o.optJSONObject("queue")?.optBoolean("enabled", false) ?: false,
                queueMaxRetained = o.optJSONObject("queue")?.optInt("max_retained_pages", 0)?.coerceAtLeast(1) ?: 0,
                crossOrigin = o.optBoolean("cross_origin", false),
                scriptUrls = p.optBoolean("script_urls", false),
                subresourceConcurrency = p.optInt("subresource_concurrency", 1).coerceAtLeast(1),
                videoMaxFileBytes = ((o.optJSONObject("video")?.optDouble("max_file_mb", 0.0) ?: 0.0) * MB).toLong(),
                videoMaxTotalBytes = ((o.optJSONObject("video")?.optDouble("max_total_mb", 0.0) ?: 0.0) * MB).toLong(),
                cacheVersion = o.optString("cache_version"),
                harvestTimeoutSeconds = p.optInt("harvest_timeout_s", 0).coerceAtLeast(0),
                maxScriptMediaPerPage = p.optInt("max_script_media_per_page", 0).coerceAtLeast(0),
                fetchDeadlineMs = (p.optDouble("fetch_deadline_s", 0.0) * 1000).toLong().coerceAtLeast(0),
                maxFileBytes = (p.optDouble("max_file_mb", 0.0) * MB).toLong().coerceAtLeast(0),
                excludePages = if (ex == null) emptySet() else (0 until ex.length()).map { ex.getString(it) }.toSet(),
                embedQuery = EmbedUrl.parse(o.optJSONObject("embed_query")),
                backgroundEnabled = o.optJSONObject("background")?.optBoolean("enabled", false) ?: false,
                backgroundNetwork = o.optJSONObject("background")?.optString("network", UNMETERED)?.ifEmpty { UNMETERED } ?: UNMETERED,
                backgroundMinFreeBytes = ((o.optJSONObject("background")?.optDouble("min_free_mb", 0.0) ?: 0.0) * MB).toLong().coerceAtLeast(0),
                backgroundHarvest = o.optJSONObject("background")?.optBoolean("harvest", false) ?: false,
                evictBySize = o.optBoolean("evict_by_size", true),
                attemptsPerPagePerDay = o.optJSONObject("background")?.optInt("attempts_per_page_per_day", 0)?.coerceAtLeast(0) ?: 0,
                backgroundCrossOrigin = o.optJSONObject("background")?.optBoolean("cross_origin", false) ?: false,
                assetsPermanent = o.optJSONObject("assets")?.optBoolean("permanent", false) ?: false,
                documentMimes = o.optJSONObject("assets")?.optJSONObject("documents")?.optJSONArray("mime_contains")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                documentSuffixes = o.optJSONObject("assets")?.optJSONObject("documents")?.optJSONArray("path_suffixes")?.let { a -> (0 until a.length()).map { a.getString(it).lowercase() } }.orEmpty(),
                cacheVersionWipes = o.optBoolean("cache_version_wipes", true),
                invalidate = o.optJSONObject("invalidate")?.optJSONArray("rules")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { it.optString("prefix") to it.optString("version") }.filter { it.first.startsWith("https://") } }.orEmpty(),
                retryFailedAfterMs = ((o.optJSONObject("background")?.optDouble("retry_failed_after_days", 0.0) ?: 0.0) * DAY_MS).toLong().coerceAtLeast(0),
                streamToDisk = p.optBoolean("stream_to_disk", false),
                scanMaxBytes = (p.optDouble("max_scan_mb", 0.0) * MB).toLong().coerceAtLeast(0),
                siteStorageMaxBytes = ((o.optJSONObject("site_storage")?.optDouble("max_mb_per_origin", 0.0) ?: 0.0) * MB).toLong().coerceAtLeast(0),
                scanTimeoutMs = ((o.optJSONObject("manager")?.optInt("scan_timeout_s", 10) ?: 10).coerceAtLeast(1)) * 1000L,
                webHttpCacheMaxBytes = ((o.optJSONObject("webview_http_cache")?.optDouble("max_mb", 0.0) ?: 0.0) * MB).toLong().coerceAtLeast(0),
            )
        }

        /** The baked declaration (BuildConfig.UI_LNKTREE_CACHE_B64); fail-soft to "cache off". */
        val baked: LnktreeCacheConfig by lazy {
            runCatching {
                parse(JSONObject(String(android.util.Base64.decode(BuildConfig.UI_LNKTREE_CACHE_B64, android.util.Base64.DEFAULT))))
            }.getOrDefault(OFF)
        }
    }
}

enum class CacheState { MISSING, FRESH, STALE }

object CacheTtl {
    /** Missing = no entry; Fresh = at most [ttlMs] old; older (or stamped in the future, a clock that moved) = Stale. */
    fun decide(fetchedAt: Long?, now: Long, ttlMs: Long): CacheState = when {
        fetchedAt == null -> CacheState.MISSING
        now - fetchedAt in 0..ttlMs -> CacheState.FRESH
        else -> CacheState.STALE
    }
}

object CacheKey {
    /** URL identity: scheme and host lower-cased, default port and fragment dropped; path and query kept as they are. */
    fun normalize(url: String): String {
        val u = URI(url.trim())
        val scheme = (u.scheme ?: "").lowercase()
        val port = u.port.takeIf { it != -1 && !(scheme == "https" && it == 443) && !(scheme == "http" && it == 80) }
        val path = u.rawPath.orEmpty().ifEmpty { "/" }
        return buildString {
            append(scheme).append("://").append((u.host ?: "").lowercase())
            if (port != null) append(':').append(port)
            append(path)
            u.rawQuery?.let { append('?').append(it) }
        }
    }

    /** The file stem of a URL: sha-256 of the normalized URL, 32 hex chars. */
    fun of(url: String): String =
        MessageDigest.getInstance("SHA-256").digest(normalize(url).toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)

    /** A page id as a directory name. */
    fun dirName(pageId: String): String = pageId.replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "_" }
}

data class CacheEntry(val url: String, val mime: String, val encoding: String?, val status: Int, val fetchedAt: Long, val body: File, val reason: String? = null)

/**
 * root/<page dir>/<key>.body + <key>.meta. The meta file is written LAST, so an entry exists only when both are whole.
 * Everything is scoped by page id: a hard refresh of one page can never touch another page's files.
 */
class LnktreeCacheStore(val root: File, private val clock: () -> Long = System::currentTimeMillis, private val parent: LnktreeCacheStore? = null, private val isShared: Boolean = false, private val staged: Boolean = false) {
    fun pageDir(pageId: String) = File(root, CacheKey.dirName(pageId))

    /**
     * #1957 the SHARED store (root/.shared): a file of another origin than its page (CDN images, media, libraries) is stored ONCE, keyed by
     * URL, whichever pages name it; a page's [get] falls back to it, its manifest lists it, size caps and the trim count it once. A fresh
     * shared file is reused by every page (the fill skips it), never downloaded again per page. Staging uses the live store's shared files.
     */
    val shared: LnktreeCacheStore? by lazy { if (isShared) null else if (staged) LnktreeCacheStore(File(root, SHARED_DIR), clock, this, true) else parent?.shared ?: LnktreeCacheStore(File(root, SHARED_DIR), clock, this, true) }
    private val hosts = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** The page's own host: files of any other host go to the shared store. */
    fun registerPage(pageId: String, url: String) { runCatching { URI(url).host?.lowercase() }.getOrNull()?.let { hosts[CacheKey.dirName(pageId)] = it } }
    fun sharedFor(pageId: String, url: String): Boolean = shared != null && hosts[CacheKey.dirName(pageId)]?.let { h -> runCatching { URI(url).host?.lowercase() }.getOrNull()?.let { it != h } } == true

    /** #1957 bytes on disk (shared files once, staging included) and video bytes: the in-job caps read these while the job runs. */
    class Budget(val used: java.util.concurrent.atomic.AtomicLong, val video: java.util.concurrent.atomic.AtomicLong)
    val budget: Budget by lazy { parent?.budget ?: Budget(java.util.concurrent.atomic.AtomicLong(totalBytes(true)), java.util.concurrent.atomic.AtomicLong(countVideo())) }
    /** Every entry's bytes under root, each shared file once; [withStaging] adds a refetch's staged copy. */
    fun totalBytes(withStaging: Boolean = false): Long = root.walkTopDown().onEnter { it == root || !it.name.startsWith(".") || it.name == SHARED_DIR || (withStaging && it.name == ".staging") }
        .filter { it.isFile && (it.name.endsWith(".meta") || it.name.endsWith(".body")) }.sumOf { it.length() }
    private fun countVideo(): Long = root.walkTopDown().filter { it.isFile && it.name.endsWith(".meta") }.sumOf { m ->
        runCatching { val pr = Properties().apply { m.inputStream().use { load(it) } }; if (RefScan.isVideo(pr.getProperty("url", ""), pr.getProperty("mime", ""))) File(m.parentFile, m.nameWithoutExtension + ".body").length() else 0L }.getOrDefault(0L)
    }
    /** After deletions the used-bytes counter is read from disk again. */
    fun recount() { val b = budget; var main = this; while (main.parent != null) main = main.parent!!; b.used.set(main.totalBytes(true)) }   // always the top store (a staged shared store's parent is its staging)
    fun bodyFile(pageId: String, url: String) = File(pageDir(pageId), CacheKey.of(url) + ".body")
    fun metaFile(pageId: String, url: String) = File(pageDir(pageId), CacheKey.of(url) + ".meta")

    fun get(pageId: String, url: String): CacheEntry? {
        val own = getOwn(pageId, url)
        if (own != null && own.status == 200) return own
        // #1957 the shared copy (a page-local known-missing mark never hides a stored shared file)
        return shared?.getOwn(SHARED_ID, url)?.takeIf { it.status == 200 }
            ?: (if (staged) parent?.shared?.getOwn(SHARED_ID, url)?.takeIf { it.status == 200 } else null)   // a refetch reuses the live shared copy
            ?: own
    }

    /** #1957 why a file is a known-missing mark: video-file-cap, video-total-cap, cache-cap, plan-cap (null = stored or a 4xx). */
    fun reason(pageId: String, url: String): String? = runCatching { Properties().apply { metaFile(pageId, url).inputStream().use { load(it) } }.getProperty("reason") }.getOrNull()

    /**
     * #2038 one READ pass over many pages (Configs > Cache & Data): the same stored file is named by many pages (a shared media file by every page
     * of its site), and each lookup opened and parsed its .meta again: 65 pages name 31,807 files of which 2,422 are distinct. Inside [withMemo] a
     * meta file is read ONCE for the whole pass, on the calling thread only: every other caller (the fill job, the page WebViews) reads the disk as before.
     */
    class ScanMemo { internal val entries = java.util.concurrent.ConcurrentHashMap<String, Any>(); internal val metas = java.util.concurrent.ConcurrentHashMap<String, Any>() }
    fun <T> withMemo(memo: ScanMemo, block: () -> T): T { val old = MEMO.get(); MEMO.set(memo); try { return block() } finally { MEMO.set(old) } }
    private fun metaProps(m: File): Properties? {
        fun read(): Properties? = try { Properties().apply { m.inputStream().use { load(it) } } } catch (e: java.io.IOException) { null }
        val memo = MEMO.get() ?: return read()
        return memo.metas.getOrPut(m.path) { read() ?: ABSENT } as? Properties
    }

    fun getOwn(pageId: String, url: String): CacheEntry? {
        val memo = MEMO.get() ?: return readOwn(pageId, url)
        return memo.entries.getOrPut(metaFile(pageId, url).path) { readOwn(pageId, url) ?: ABSENT } as? CacheEntry
    }

    private fun readOwn(pageId: String, url: String): CacheEntry? = runCatching {
        val body = bodyFile(pageId, url).takeIf { it.isFile } ?: return null
        // #1951 the in-memory index: a meta file unchanged on disk (same inode, mtime, size) is not opened and parsed again
        MetaIndex.entry(metaFile(pageId, url), body)
            ?.takeUnless { e -> policy?.let { c -> e.status != 200 && e.reason != null && (e.reason in c.liftedMarks() || (e.reason == "fetch-failed" && c.retryFailedAfterMs > 0 && clock() - e.fetchedAt > c.retryFailedAfterMs)) } == true }   // #2028 a mark whose cap is gone, or a failure old enough to try again
    }.getOrNull()

    /** #2028 the declaration the store reads marks and permanence by ([AutoFetch] and the app set it); null = the rules before #2028. A staging or shared store reads its parent's. */
    @Volatile var ownPolicy: LnktreeCacheConfig? = null
    val policy: LnktreeCacheConfig? get() = ownPolicy ?: parent?.policy
    fun applyPolicy(cfg: LnktreeCacheConfig) { ownPolicy = cfg }

    /**
     * #2028 what the app does with the store when the process starts (an app update is just another start): under `cache_version_wipes` false NOTHING is
     * deleted, whatever cache_version says; the declaration is applied and the spool of a process that died is swept. Returns true when the version wiped.
     */
    fun openFor(cfg: LnktreeCacheConfig): Boolean {
        val wiped = cfg.cacheVersionWipes && ensureVersion(cfg.cacheVersion)
        applyPolicy(cfg); sweepSpool(); lastSweep = sweepLeftovers()
        return wiped
    }

    /** #2038 E what [sweepLeftovers] removed: files and bytes, by kind (staging, old, tmp, orphan). */
    data class Sweep(val files: Int, val bytes: Long, val byKind: Map<String, Long>) { fun line() = "CACHE_SWEEP files=$files bytes=$bytes " + byKind.entries.joinToString(" ") { "${it.key}=${it.value}" } }
    /** The sweep of this process start (null = this store was not opened). */
    @Volatile var lastSweep: Sweep? = null

    /**
     * #2038 E what a process that died mid-work leaves in the page cache, counted by Android as Cache but by no page: the staging of a refetch
     * (`.staging`), a page directory moved aside by a swap (`.old`), a half-written file of a store (`*.tmp`, `*.mtmp`) and a body whose meta was never
     * written (an orphan `.body`, which [get] cannot see). Called once when the store opens, before anything is in flight. Nothing a page holds is touched.
     */
    fun sweepLeftovers(): Sweep {
        val by = LinkedHashMap<String, Long>(); var n = 0
        fun gone(kind: String, f: File) { val b = f.length(); if (f.delete()) { n++; by[kind] = (by[kind] ?: 0L) + b } }
        for (d in listOf(".staging", ".old")) File(root, d).takeIf { it.isDirectory }?.let { top ->
            top.walkBottomUp().forEach { f -> if (f.isFile) gone(d.removePrefix("."), f) else if (f != top) f.delete() }
        }
        val dirs = (root.listFiles() ?: emptyArray()).filter { it.isDirectory && (!it.name.startsWith(".") || it.name == SHARED_DIR) }
            .flatMap { if (it.name == SHARED_DIR) (it.listFiles() ?: emptyArray()).filter { d -> d.isDirectory } else listOf(it) }
        for (d in dirs) for (f in d.listFiles() ?: emptyArray()) {
            if (!f.isFile) continue
            if (f.name.endsWith(".tmp") || f.name.endsWith(".mtmp")) gone("tmp", f)
            else if (f.name.endsWith(".body") && !File(d, f.name.removeSuffix(".body") + ".meta").isFile) gone("orphan", f)
        }
        return Sweep(n, by.values.sum(), by)
    }

    /** #2028 where a download is spooled while it arrives (same volume as the store, so storing it is a rename). Not part of any page. */
    val spool: File get() = File((generateSequence(this) { it.parent }.last()).root, SPOOL_DIR)
    /** #2028 spool files left by a process that died mid-download (called once at app start, before anything is in flight). */
    fun sweepSpool(): Int = (spool.listFiles() ?: emptyArray()).count { it.delete() }

    /** #2028 the page's declaration stamp: the URL and declared version its copy was taken under. Absent (a copy from before #2028) = any URL, version "". */
    private fun declFile(pageId: String) = File(pageDir(pageId), "_decl.txt")
    fun writeDecl(pageId: String, url: String, version: String) { runCatching { pageDir(pageId).mkdirs(); declFile(pageId).writeText(CacheKey.normalize(url) + "\n" + version) } }
    fun declChanged(pageId: String, url: String, version: String): Boolean {
        val l = runCatching { declFile(pageId).readLines() }.getOrNull()
        return (l != null && l.firstOrNull() != CacheKey.normalize(url)) || (l?.getOrNull(1) ?: "") != version
    }

    /**
     * #2028 the DOCUMENTS of a page (HTML, data files) and its cap or failure marks are deleted; every stored asset stays (own files and shared ones).
     * This is the pull-down refresh and a changed declaration under `assets.permanent`: the page is fetched fresh and reuses its assets.
     */
    fun clearDocuments(pageId: String, cfg: LnktreeCacheConfig): Int {
        onWipe?.invoke("clearDocuments $pageId")
        var n = 0
        fun drop(m: File) { val pr = runCatching { Properties().apply { m.inputStream().use { load(it) } } }.getOrNull()
            val st = pr?.getProperty("status", "200")
            // a definite "not there" (404/410) stays known; a cap or failure mark goes, so the file is asked for again
            if (pr == null || st == LnktreePrefetch.VIDEO_CAPPED.toString() || (st == "200" && cfg.isDocument(pr.getProperty("url", ""), pr.getProperty("mime", "")))) { if (File(m.parentFile, m.nameWithoutExtension + ".body").delete()) n++; if (m.delete()) n++ } }
        (pageDir(pageId).listFiles() ?: emptyArray()).filter { it.name.endsWith(".meta") }.forEach(::drop)
        shared?.let { sh -> refs(pageId).map { sh.metaFile(SHARED_ID, it) }.filter { it.isFile }.forEach(::drop) }
        declFile(pageId).delete(); recount()
        return n
    }

    /** #2028 what one page holds on disk, documents and assets apart: its own files plus the shared files its manifest names (a shared file shows in every page that uses it). */
    data class PageUsage(val docBytes: Long, val docFiles: Int, val assetBytes: Long, val assetFiles: Int, val marks: Int) { val bytes: Long get() = docBytes + assetBytes }
    fun usage(pageId: String, cfg: LnktreeCacheConfig): PageUsage {
        var db = 0L; var df = 0; var ab = 0L; var af = 0; var marks = 0
        val own = (pageDir(pageId).listFiles() ?: emptyArray()).filter { it.name.endsWith(".meta") }
        val sh = shared?.let { sh -> refs(pageId).map { sh.metaFile(SHARED_ID, it) }.filter { it.isFile } }.orEmpty()
        for (m in own + sh) {
            val pr = metaProps(m) ?: continue
            val n = m.length() + File(m.parentFile, m.nameWithoutExtension + ".body").length()
            if (pr.getProperty("status", "200") != "200") { marks++; continue }
            if (cfg.isDocument(pr.getProperty("url", ""), pr.getProperty("mime", ""))) { db += n; df++ } else { ab += n; af++ }
        }
        return PageUsage(db, df, ab, af, marks)
    }

    /** #2028 Configs > clear one page: its own files, and the shared files no other page of [others] names (a file another page still uses stays). */
    fun clearPageExclusive(pageId: String, others: Collection<String>): Int {
        val sh = shared ?: return clearPage(pageId)
        val kept = others.filter { CacheKey.dirName(it) != CacheKey.dirName(pageId) }.flatMap { refs(it) }.map { CacheKey.of(it) }.toHashSet()
        val n = refs(pageId).filter { CacheKey.of(it) !in kept }.sumOf { u -> listOf(sh.metaFile(SHARED_ID, u), sh.bodyFile(SHARED_ID, u)).count { it.delete() } }
        return n + clearPage(pageId)
    }

    /** #2028 a refetch's staging takes over an asset the live copy holds: a hard link (a copy where links are not possible), its meta as it is. No network. */
    fun adopt(pageId: String, url: String, e: CacheEntry): Boolean = runCatching {
        if (sharedFor(pageId, url)) return true   // the live shared copy answers the staging store as it is
        val dir = pageDir(pageId).also { it.mkdirs() }; val b = bodyFile(pageId, url); val m = metaFile(pageId, url)
        if (b.isFile && m.isFile) return true
        b.delete(); runCatching { java.nio.file.Files.createLink(b.toPath(), e.body.toPath()) }.getOrElse { e.body.copyTo(b, true) }
        File(e.body.parentFile, e.body.nameWithoutExtension + ".meta").copyTo(File(dir, m.name + ".a.tmp"), true).let { t -> replaceFile(t, m) }
        budget.used.addAndGet(b.length() + m.length()); true
    }.getOrDefault(false)

    companion object {
        const val SHARED_DIR = ".shared"; const val SHARED_ID = "all"; const val SPOOL_DIR = ".spool"
        /**
         * #2028 a stored file is replaced in ONE step (rename(2) over the old name), never deleted first: between a delete and the rename another page's
         * reader saw the file as absent and downloaded it again (DataSaver2028Test, 224 requests expected, 223 seen on x86_64 in run 46926801700; a re-stored
         * 404 tombstone read by the second page). Falls back to delete + rename only where the file system refuses an atomic move.
         */
        fun replaceFile(from: File, to: File): Boolean = runCatching {
            java.nio.file.Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING); true
        }.getOrElse { to.delete(); from.renameTo(to) }
        private val MEMO = ThreadLocal<ScanMemo?>()
        private val ABSENT = Any()
    }

    /**
     * #1947 a cached HTML page is COMPLETE only when every stylesheet and script it names is stored too (a 404 tombstone counts: the file
     * is known to be absent). HTML cached without its CSS/JS is what drew Personal unstyled on a slow network. Non-HTML entries are complete.
     */
    fun paintable(pageId: String, url: String): Boolean {
        val e = get(pageId, url) ?: return false
        if (!e.mime.contains("html", ignoreCase = true)) return true
        return MetaIndex.critical(e.body, url) { runCatching { String(e.body.readBytes(), Charsets.UTF_8) }.getOrDefault("") }.all { get(pageId, it) != null }
    }

    /**
     * #1957 COMPLETE = paintable (#1947: HTML + CSS/JS) AND every file the page's manifest names is stored: images, media, data files and
     * the cross-origin ones, those its scripts load at run time included. A video over the declared cap and a definite 404 are stored as
     * tombstones, so they count as known. Non-HTML entries are complete.
     */
    fun complete(pageId: String, url: String): Boolean = paintable(pageId, url) && missing(pageId, url).isEmpty()

    /** #1957 the manifest's files that are not stored yet (the reason a page is complete=no). */
    fun missing(pageId: String, url: String): List<String> = refs(pageId).filter { CacheKey.normalize(it) != CacheKey.normalize(url) && get(pageId, it) == null }

    /** #1957 the page's manifest: every URL the last fill planned (static refs, script-named URLs, the runtime pass, misses seen while open). */
    fun refsFile(pageId: String) = File(pageDir(pageId), "_refs.txt")
    fun refs(pageId: String): List<String> = runCatching { refsFile(pageId).readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList())
    @Synchronized fun writeRefs(pageId: String, urls: Collection<String>) {
        val f = refsFile(pageId); f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "_refs.${System.nanoTime()}.tmp"); tmp.writeText(urls.distinct().joinToString("\n")); f.delete(); tmp.renameTo(f)
    }
    /** #1957 a URL the open page asked for that the copy does not hold: added to the manifest, so the page is incomplete until the next fill stores it. */
    @Synchronized fun addRef(pageId: String, url: String) { val r = refs(pageId); if (r.none { CacheKey.normalize(it) == CacheKey.normalize(url) }) writeRefs(pageId, r + url) }

    /** #1957 any page's stored copy of [url] (the service worker's requests carry no page): the first page directory that holds it. */
    fun findAny(url: String): Pair<String, CacheEntry>? = (root.listFiles() ?: emptyArray()).filter { it.isDirectory && !it.name.startsWith(".") }.sortedBy { it.name }
        .firstNotNullOfOrNull { d -> get(d.name, url)?.let { d.name to it } } ?: shared?.getOwn(SHARED_ID, url)?.let { SHARED_DIR to it }

    /** #1957 the cache's declared version (build.json cache_version): a different one wipes every copy once. Returns true when it wiped. */
    fun ensureVersion(version: String): Boolean {
        if (version.isEmpty()) return false
        val f = File(root, ".version")
        if (runCatching { f.readText().trim() }.getOrNull() == version) return false
        val had = (root.listFiles() ?: emptyArray()).any { it.isDirectory }
        if (had) clearAll()
        root.mkdirs(); f.writeText(version)
        return had
    }

    /** #1957 the staging area a refetch fills: a store of its own; [commit] swaps a page's staged copy in place of the old one. */
    /** #1957 bytes of the videos stored (the total video cap), counted once from disk. */
    val videoBytes: java.util.concurrent.atomic.AtomicLong get() = budget.video

    /** #1957 one page's staging area: its own files AND the shared files it refetched; nothing reaches the live store before [commit]. */
    /** #1957 the live store's copy of [url] for this page when this is a staging store; null otherwise. */
    fun liveCopy(pageId: String, url: String): CacheEntry? = if (staged) parent?.get(pageId, url) else null
    fun parentReason(pageId: String, url: String): String? = parent?.reason(pageId, url)

    fun stagingFor(pageId: String): LnktreeCacheStore = LnktreeCacheStore(File(File(root, ".staging"), CacheKey.dirName(pageId)), clock, this, false, true)

    /** #1957 atomic replace: the staged shared files move into the live shared store, the old page directory moves aside, the staged one takes its name. */
    @Synchronized fun commit(pageId: String, st: LnktreeCacheStore = stagingFor(pageId)): Boolean {
        val staged = st.pageDir(pageId).takeIf { it.isDirectory } ?: return false
        val liveShared = shared?.pageDir(SHARED_ID)?.also { it.mkdirs() }
        st.shared?.pageDir(SHARED_ID)?.listFiles()?.filter { it.name.endsWith(".body") }?.forEach { b ->
            val m = File(b.parentFile, b.nameWithoutExtension + ".meta"); if (liveShared == null || !m.isFile) return@forEach
            replaceFile(b, File(liveShared, b.name)); replaceFile(m, File(liveShared, m.name))
        }
        val live = pageDir(pageId); val old = File(File(root, ".old").also { it.mkdirs() }, live.name + "." + System.nanoTime())
        if (live.exists() && !live.renameTo(old)) return false
        if (!staged.renameTo(live)) { old.renameTo(live); return false }
        old.deleteRecursively(); st.root.deleteRecursively(); recount()
        return true
    }

    /** #1951 what the page holds: entries, bytes and whether it is complete (the line the walk and the owner read). */
    data class PageReport(val pageId: String, val entries: Int, val bytes: Long, val complete: Boolean, val missing: List<String> = emptyList()) {
        fun line() = "CACHE_PAGE page=$pageId entries=$entries bytes=$bytes" + (if (missing.isEmpty()) "" else " missing=${missing.size} ${missing.take(3).joinToString(" ")}") + " complete=${if (complete) "yes" else "no"}"
    }
    fun report(pageId: String, url: String): PageReport {
        val metas = (pageDir(pageId).listFiles() ?: emptyArray()).filter { it.name.endsWith(".meta") }
        // #1957 the page's share: its own files plus the shared files its manifest names (a shared file shows in every page that uses it; CACHE_TOTAL counts it once)
        val sh = shared?.let { sh -> refs(pageId).mapNotNull { u -> sh.metaFile(SHARED_ID, u).takeIf { it.isFile } } }.orEmpty()
        val bytes = (metas + sh).sumOf { it.length() + File(it.parentFile, it.nameWithoutExtension + ".body").length() }
        return PageReport(pageId, metas.size + sh.size, bytes, complete(pageId, url), missing(pageId, url))
    }

    fun state(pageId: String, url: String, ttlMs: Long): CacheState =
        CacheTtl.decide(get(pageId, url)?.fetchedAt, clock(), ttlMs)

    /** #2028 what a download returned, stored: a body that was streamed to a file is moved into place (never read into memory); a borrowed one (another page's stored copy) is linked. */
    fun put(pageId: String, url: String, r: Fetched, reason: String? = null) {
        if (r.file == null || r.status != 200) { put(pageId, url, r.mime, if (r.status == 200) r.encoding else null, r.status, if (r.status == 200) r.body else ByteArray(0), reason); r.discard(); return }
        put(pageId, url, r.mime, r.encoding, r.status, ByteArray(0), reason, r.file, r.borrowed)
    }

    fun put(pageId: String, url: String, mime: String, encoding: String?, status: Int, bytes: ByteArray, reason: String? = null, from: File? = null, borrowed: Boolean = false) {
        val budget = budget   // read from disk BEFORE this write (a lazy first read after it counted the file twice)
        if (sharedFor(pageId, url) && status == 200) {
            shared!!.put(SHARED_ID, url, mime, encoding, status, bytes, null, from, borrowed)
            metaFile(pageId, url).delete(); bodyFile(pageId, url).delete()   // a page-local mark it replaces
            return
        }
        // #2028 nothing stored is replaced by a known-missing mark: a permanent asset stays whatever a later request answered
        if (status != 200 && policy?.assetsPermanent == true) getOwn(pageId, url)?.let { if (it.status == 200 && policy?.permanent(url, it.mime) == true) return }
        val dir = pageDir(pageId).also { it.mkdirs() }
        val before = bodyFile(pageId, url).length() + metaFile(pageId, url).length()
        val key = CacheKey.of(url)
        val uniq = "${Thread.currentThread().id}-${System.nanoTime()}"
        val tmp = File(dir, "$key.$uniq.tmp")
        val body = File(dir, "$key.body")
        if (from != null && from.absoluteFile == body.absoluteFile) return   // the stored copy itself (the loop detector answered with it)
        if (from == null) tmp.writeBytes(bytes)
        else if (borrowed) runCatching { java.nio.file.Files.createLink(tmp.toPath(), from.toPath()) }.getOrElse { from.copyTo(tmp, true) }
        else if (!from.renameTo(tmp)) { from.copyTo(tmp, true); from.delete() }
        check(replaceFile(tmp, body)) { "cannot move cache body into place" }
        val p = Properties().apply {
            setProperty("url", url); setProperty("mime", mime); setProperty("enc", encoding.orEmpty())
            setProperty("status", status.toString()); setProperty("fetchedAt", clock().toString())
            if (reason != null) setProperty("reason", reason)
        }
        val metaTmp = File(dir, "$key.$uniq.mtmp")
        metaTmp.outputStream().use { p.store(it, null) }
        val meta = File(dir, "$key.meta")
        check(replaceFile(metaTmp, meta)) { "cannot move cache meta into place" }
        budget.used.addAndGet(body.length() + meta.length() - before)
    }

    /** Hard refresh of one page: deletes every file under its directory. Returns the number of files removed. */
    /** #1947 diagnostics: told what was wiped and why (the Android side logs it with the call stack). */
    /** #1947 dir names of the pages opened this session: [trim] evicts them last. */
    val keep: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    @Volatile var onWipe: ((String) -> Unit)? = null
    fun clearPage(pageId: String): Int { onWipe?.invoke("clearPage $pageId"); return deleteTree(pageDir(pageId)).also { recount() } }

    /** #1957 the hard refresh of a page also drops the shared files its manifest names, so they are fetched fresh too. */
    fun clearPageWithShared(pageId: String): Int {
        val sh = shared ?: return clearPage(pageId)
        val n = refs(pageId).sumOf { u -> listOf(sh.metaFile(SHARED_ID, u), sh.bodyFile(SHARED_ID, u)).count { it.delete() } }
        return n + clearPage(pageId)
    }

    /** Hard refresh of the whole Lnktree cache. */
    fun clearAll(): Int { onWipe?.invoke("clearAll"); return (root.listFiles() ?: emptyArray()).filter { it.name != ".version" && !it.name.startsWith(FetchLedger.FILE) }.sumOf { deleteTree(it) }.also { recount() } }

    /**
     * Keeps the cache under [maxBytes] by deleting the oldest entries first. #1947 images, fonts and data go BEFORE any page HTML, stylesheet or script:
     * the offline copy of a page is its HTML + CSS/JS, so a section's worth of images must never evict the page that was opened (the Personal copy was empty after the pager fetched its siblings).
     */
    /** #2028 the ONE place a size cap may delete stored files: only under a declaration that says so (`evict_by_size`; Cloud Me declares false, so nothing is ever evicted by size). */
    fun trimFor(cfg: LnktreeCacheConfig) { if (cfg.evictBySize) trim(cfg.maxBytes) }

    @Synchronized fun trim(maxBytes: Long) {
        val files = (root.walkTopDown().onEnter { it == root || !it.name.startsWith(".") || it.name == SHARED_DIR }.filter { it.isFile && it.name.endsWith(".meta") }.toList())
        fun size(m: File) = m.length() + File(m.parentFile, m.nameWithoutExtension + ".body").length()
        // #1957 the eviction class: videos go first, then other files, then images (always cached), then page HTML/CSS/JS
        fun critical(m: File): Int = runCatching {
            val pr = Properties().apply { m.inputStream().use { load(it) } }
            val mime = pr.getProperty("mime", "").lowercase()
            when {
                mime.contains("html") || mime.contains("css") || mime.contains("javascript") || mime.contains("ecmascript") -> 3
                RefScan.isVideo(pr.getProperty("url", ""), mime) -> 0
                mime.startsWith("image/") -> 2
                else -> 1
            }
        }.getOrDefault(1)
        var total = files.sumOf(::size)
        // #1911 the mtimes are read ONCE: concurrent page loads touch the files while they sort, and a comparator reading lastModified() live broke TimSort's contract (crashed Proj > Cloudy)
        // pages the user opened this session (dir names) are evicted last of all: the cache over its cap (heavy pages x 12) used to wipe the page just opened, the OLDEST one
        for (m in files.map { Triple(it, (if (it.parentFile?.name in keep) 10 else 0) + critical(it), it.lastModified()) }.sortedWith(compareBy({ it.second }, { it.third })).map { it.first }) {
            if (total <= maxBytes) break
            total -= size(m)
            onWipe?.invoke("trim ${m.parentFile?.name} total=$total max=$maxBytes")
            File(m.parentFile, m.nameWithoutExtension + ".body").delete(); m.delete()
        }
        recount()
    }

    private fun deleteTree(f: File): Int {
        if (!f.exists()) return 0
        val n = f.walkBottomUp().count { it.isFile }
        f.deleteRecursively()
        return n
    }
}

/** One declared, cacheable Lnktree page: an https site embedded as a web page. */
data class LnktreePage(val id: String, val url: String)

/**
 * #2023 the embed convention of the sites the app shows in a WebView, declared ONCE (build.json::ui.lnktree_cache.embed_query.rules) instead of typed into
 * every page file: a page URL that starts with a rule's `prefix` gets `param=value` in its query (mySocials hides its floating site nav for `embed=1`; the
 * WebView user agent is only that site's fallback signal). The page files keep the plain public URL; [apply] is the single place the loaded URL is built,
 * used by the page WebView (WebPage) and by the cache's page list ([LnktreePages.fromStack]), so the shown page and its cached copy share one URL.
 */
object EmbedUrl {
    data class Rule(val prefix: String, val param: String, val value: String)

    fun parse(o: JSONObject?): List<Rule> = o?.optJSONArray("rules")?.let { a ->
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { Rule(it.optString("prefix"), it.optString("param"), it.optString("value")) }
            .filter { it.prefix.startsWith("https://") && it.param.isNotEmpty() }
    }.orEmpty()

    /** [url] with the first matching rule's parameter; unchanged when no rule matches or the query already names the parameter (whatever its value). The fragment stays last. */
    fun apply(url: String, rules: List<Rule>): String {
        val r = rules.firstOrNull { url.startsWith(it.prefix) } ?: return url
        val hash = url.indexOf('#').let { if (it < 0) url.length else it }
        val head = url.substring(0, hash); val frag = url.substring(hash)
        val q = head.indexOf('?')
        if (q >= 0 && head.substring(q + 1).split('&').any { it == r.param || it.startsWith(r.param + "=") }) return url
        return head + (if (q < 0) "?" else if (head.endsWith("?") || head.endsWith("&")) "" else "&") + r.param + "=" + r.value + frag
    }
}

object LnktreePages {
    /** The page's stack is a single `{"kind":"fragment","id":"web","url":"https://..."}` block. */
    fun fromStack(id: String, stack: JSONArray, cfg: LnktreeCacheConfig): LnktreePage? {
        if (stack.length() != 1 || !cfg.caches(id)) return null
        val b = stack.optJSONObject(0) ?: return null
        val url = b.optString("url")
        return if (b.optString("kind") == "fragment" && b.optString("id") == "web" && b.optString("inject").isEmpty() &&
            url.startsWith("https://")) LnktreePage(id, EmbedUrl.apply(url, cfg.embedQuery)) else null   // #2023 the same URL the page WebView loads
    }
}

object PrefetchPlanner {
    /** Pages with no valid entry: missing first, then stale (refresh), at most [LnktreeCacheConfig.prefetchMaxPages]. Fresh pages are left alone. */
    fun plan(pages: List<LnktreePage>, cfg: LnktreeCacheConfig, store: LnktreeCacheStore, refreshAll: Boolean = false): List<LnktreePage> {
        if (!cfg.enabled || !cfg.prefetchEnabled) return emptyList()
        val byState = pages.filter { cfg.caches(it.id) }.associateWith { store.state(it.id, it.url, cfg.ttlMs) }
        // #1947 a fresh page whose CSS/JS never arrived is not valid: it is planned again
        val incomplete = byState.filter { (p, st) -> st == CacheState.FRESH && !store.complete(p.id, p.url) }.keys
        val missing = byState.filterValues { it == CacheState.MISSING }.keys + incomplete
        val stale = byState.filterValues { it == CacheState.STALE }.keys
        // #1951 every page is covered: max_pages 0 = all; refreshAll (app start, the periodic run) re-checks the fresh pages too (their changed files are replaced)
        val rest = if (refreshAll) byState.filterValues { it == CacheState.FRESH }.keys - incomplete else emptySet()
        val all = (missing + stale + rest).toList()
        return if (cfg.prefetchMaxPages > 0) all.take(cfg.prefetchMaxPages) else all
    }
}

object RefScan {
    private val tag = Regex("<(script|link|img|source)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val attr = Regex("\\b(src|href|srcset)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE)
    private val rel = Regex("\\brel\\s*=\\s*[\"']?([^\"'>]*)", RegexOption.IGNORE_CASE)
    private val cssUrl = Regex("url\\(\\s*['\"]?([^'\")]+)['\"]?\\s*\\)|@import\\s+['\"]([^'\"]+)['\"]", RegexOption.IGNORE_CASE)

    /** The CSS, JS and images an HTML page references, same-origin as [base], absolute, de-duplicated, in document order. */
    fun html(html: String, base: String, crossOrigin: Boolean = false): List<String> {
        val raw = ArrayList<String>()
        for (t in tag.findAll(html)) {
            val text = t.value
            val name = t.groupValues[1].lowercase()
            if (name == "link" && rel.find(text)?.groupValues?.get(1)?.lowercase()
                    ?.split(' ')?.none { it in setOf("stylesheet", "icon", "preload", "modulepreload") } != false) continue
            for (a in attr.findAll(text)) {
                val v = a.groupValues[2].ifEmpty { a.groupValues[3] }
                if (a.groupValues[1].lowercase() == "srcset") v.split(',').forEach { raw += it.trim().substringBefore(' ') } else raw += v
            }
        }
        return resolve(raw, base, crossOrigin)
    }

    private val metaTag = Regex("<meta\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val refreshUrl = Regex("content\\s*=\\s*[\"'][^\"']*?url\\s*=\\s*['\"]?([^\"';\\s>]+)", RegexOption.IGNORE_CASE)

    /** #1957 the target of a `<meta http-equiv="refresh" content="0; url=X">` page (Pers > Media > DMs is one): the page the WebView lands on is part of the page's copy. */
    fun metaRefresh(html: String, base: String, crossOrigin: Boolean = false): List<String> =
        resolve(metaTag.findAll(html).map { it.value }.filter { Regex("http-equiv\\s*=\\s*[\"']?refresh", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            .mapNotNull { refreshUrl.find(it)?.groupValues?.get(1) }.toList(), base, crossOrigin)

    /** #1947 the render-critical subset of [html]: stylesheets and scripts (what the page cannot be drawn or run without). */
    fun critical(html: String, base: String): List<String> = html(html, base).filter {
        val path = runCatching { URI(it).path.orEmpty().lowercase() }.getOrDefault("")
        path.endsWith(".css") || path.endsWith(".js") || path.endsWith(".mjs")
    }

    /** The files a stylesheet pulls in (`url(...)`, `@import`), same-origin as [cssUrl]. */
    fun css(css: String, cssUrl: String, crossOrigin: Boolean = false): List<String> =
        resolve(this.cssUrl.findAll(css).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList(), cssUrl, crossOrigin)

    private val absUrl = Regex("""https?:(?:\\?/){2}(?:[^\s"'`<>()\\]|\\/)+?\.(?:jpe?g|png|webp|gif|svg|avif|ico|mp4|webm|m4v|mov|mp3|ogg|woff2?|ttf|css|m?js)(?:\?(?:[^\s"'`<>()\\]|\\/)*)?(?=[\s"'`<>()\\,;]|$)""", RegexOption.IGNORE_CASE)

    /** #1957 the absolute asset URLs (images, media, fonts, scripts, styles) named inside a script or data file: what the page's own code loads at run time. */
    fun scriptUrls(text: String, base: String): List<String> =
        resolve(absUrl.findAll(text).map { it.value.replace("\\/", "/") }.toList(), base, true)

    /** #1957 an image or a video by its path (what the data-file scan cap counts). */
    fun isMedia(url: String): Boolean = isVideo(url) ||
        runCatching { URI(url).path.orEmpty().lowercase() }.getOrDefault("").let { p -> listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".svg", ".avif").any { p.endsWith(it) } }

    /** #1957 a video by its path (the per-file and total caps of build.json apply to these only). */
    fun isVideo(url: String, mime: String = ""): Boolean = mime.startsWith("video/", true) ||
        runCatching { URI(url).path.orEmpty().lowercase() }.getOrDefault("").let { p -> listOf(".mp4", ".webm", ".m4v", ".mov").any { p.endsWith(it) } }

    private fun resolve(raw: List<String>, base: String, crossOrigin: Boolean = false): List<String> {
        val b = runCatching { URI(base) }.getOrNull() ?: return emptyList()
        return raw.asSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("data:") && !it.startsWith("#") && !it.startsWith("javascript:") }
            .mapNotNull { runCatching { b.resolve(it.replace(" ", "%20")) }.getOrNull() }
            .filter { (it.scheme == "https" || it.scheme == "http") && it.host != null && (crossOrigin || (it.host.equals(b.host, true) && it.port == b.port)) }
            .map { URI(it.scheme, it.authority, it.path, it.query, null).toString() }
            .distinct().toList()
    }
}

/**
 * #1957 a body read with a byte cap and a wall-clock deadline. Unbounded readBytes() let one video served without Content-Length
 * (chunked) be read whole into memory or trickle for ever, which stalls the page, or the job, for good.
 */
object BoundedRead {
    sealed class Result { class Ok(val bytes: ByteArray) : Result(); object TooLarge : Result(); object Timeout : Result(); object Stopped : Result() }
    /** #2028 [onChunk] is told every chunk's size as it arrives (the daily byte budget counts it); false from it ends the read ([Result.Stopped]). */
    fun read(input: java.io.InputStream, maxBytes: Long, deadlineMs: Long, onChunk: ((Int) -> Boolean)? = null, now: () -> Long = System::currentTimeMillis): Result {
        val end = if (deadlineMs > 0) now() + deadlineMs else Long.MAX_VALUE
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
        while (true) {
            if (now() > end) return Result.Timeout
            val n = input.read(buf); if (n < 0) return Result.Ok(out.toByteArray())
            out.write(buf, 0, n)
            if (onChunk != null && n > 0 && !onChunk(n)) return Result.Stopped
            if (maxBytes > 0 && out.size() > maxBytes) return Result.TooLarge
        }
    }

    /** #2028 the one buffer a streamed download holds in memory, whatever the size of its body. */
    const val BUFFER = 64 * 1024

    /**
     * #2028 the same bounded read, STREAMED: the body goes to [out] chunk by chunk through one [BUFFER]-sized array, so a download holds 64 kB in
     * memory whether the file is 1 kB or 30 MB. (Whole bodies held in memory by up to 24 parallel downloads exhausted the 256 MB heap at start-up.)
     * Returns [Result.Ok] with no bytes (they are in [out]) and the count through [copied].
     */
    fun copy(input: java.io.InputStream, out: java.io.OutputStream, maxBytes: Long, deadlineMs: Long, onChunk: ((Int) -> Boolean)? = null, copied: java.util.concurrent.atomic.AtomicLong? = null, now: () -> Long = System::currentTimeMillis): Result {
        val end = if (deadlineMs > 0) now() + deadlineMs else Long.MAX_VALUE
        val buf = ByteArray(BUFFER); var total = 0L
        while (true) {
            if (now() > end) return Result.Timeout
            val n = input.read(buf); if (n < 0) { copied?.set(total); return Result.Ok(EMPTY) }
            out.write(buf, 0, n); total += n
            if (onChunk != null && n > 0 && !onChunk(n)) return Result.Stopped
            if (maxBytes > 0 && total > maxBytes) return Result.TooLarge
        }
    }
    val EMPTY = ByteArray(0)
}

/**
 * #1951/#1957 the page on screen comes first: while a page is loading, the background job pauses between batches (at most [maxWaitMs] per
 * pause, so it never stops for good), and its threads run at the lowest priority. Warm opens measured 3.8-6.9 s while the job ran.
 */
object PrefetchGate {
    @Volatile var busyUntil: Long = 0L
    fun hold(now: Long, forMs: Long) { busyUntil = maxOf(busyUntil, now + forMs) }
    fun release() { busyUntil = 0L }
    fun busy(now: Long): Boolean = now < busyUntil
    /** Waits while a page is loading; returns how long it waited. */
    fun waitIdle(maxWaitMs: Long, now: () -> Long = System::currentTimeMillis, sleep: (Long) -> Unit = { Thread.sleep(it) }): Long {
        val t0 = now(); while (busy(now()) && now() - t0 < maxWaitMs) sleep(50); return now() - t0
    }
    /** Background threads at the lowest priority (Android maps it to the lowest nice level). */
    val lowPriority = java.util.concurrent.ThreadFactory { r -> Thread(r).apply { priority = Thread.MIN_PRIORITY; isDaemon = true } }
}

/** What one network fetch returned; null from the fetcher = the network said no. */
class Fetched(val mime: String, val encoding: String?, val status: Int, val body: ByteArray,
    /** #2028 the body when it was streamed to disk ([body] is then empty): a spool file the store moves into place, or with [borrowed] a stored copy that must stay where it is. */
    val file: File? = null, val borrowed: Boolean = false) {
    val size: Long get() = file?.length() ?: body.size.toLong()
    /** The body in memory, for a scan or a compare; a streamed body larger than [max] (> 0) reads as empty (stored, not scanned). */
    fun bytes(max: Long = 0): ByteArray {
        val f = file ?: return body
        if (max > 0 && f.length() > max) return BoundedRead.EMPTY
        return try { f.readBytes() } catch (e: java.io.IOException) { BoundedRead.EMPTY }
    }
    /** A spool file nobody stored is removed. */
    fun discard() { val f = file; if (f != null && !borrowed) f.delete() }
}

/** Fills the cache for pages: the HTML first, then the CSS/JS/images it names (and what those stylesheets name). */
object LnktreePrefetch {
    /** Bounded: at most [LnktreeCacheConfig.prefetchConcurrency] pages are in flight. Returns the ids that could not be fetched. */
    fun run(pages: List<LnktreePage>, cfg: LnktreeCacheConfig, store: LnktreeCacheStore, fetch: (String) -> Fetched?): List<String> {
        if (pages.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(cfg.prefetchConcurrency)
        try {
            val jobs = pages.map { p -> p to pool.submit(Callable { page(p, cfg, store, fetch) }) }
            return jobs.filter { (_, f) -> !runCatching { f.get() }.getOrDefault(false) }.map { it.first.id }
        } finally {
            pool.shutdown()
            store.trimFor(cfg)
        }
    }

    private fun page(p: LnktreePage, cfg: LnktreeCacheConfig, store: LnktreeCacheStore, fetch: (String) -> Fetched?): Boolean = fill(p, cfg, store, fetch, null) != null

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).toList()
    private fun criticalMime(m: String) = m.contains("html", true) || m.contains("css", true) || m.contains("javascript", true) || m.contains("ecmascript", true)

    /**
     * Stores the page and its subresources (all of them when max_subresources_per_page is 0). Cached images that are still fresh are not downloaded again; the HTML, CSS and JS always are.
     * Returns null when the page itself could not be fetched, else how many ALREADY stored HTML/CSS/JS files came back different (a live change). [main] = the page body when the caller fetched it.
     */
    fun fill(p: LnktreePage, cfg: LnktreeCacheConfig, store: LnktreeCacheStore, fetch: (String) -> Fetched?, main: Fetched?, extra: Collection<String> = emptyList(), go: () -> Boolean = { true }, refresh: Boolean = false, markFailed: Boolean = false): Int? {
        store.registerPage(p.id, p.url)
        // #2028 a fill declared same-origin (the background one) plans no file of another host, whoever names it (a script, a data file, the runtime pass)
        fun inScope(u: String) = cfg.crossOrigin || sameHost(u, p.url)
        // #2023 a 200 with nothing in it is not the page: stored, it was painted from the cache as a blank dark page for ttl_days (cache_ttl never compares a fresh copy)
        val m0 = main ?: fetch(p.url)
        val mainBytes = m0?.bytes() ?: ByteArray(0)   // the page document itself is read whole (it is scanned and compared); every other body may stay on disk
        val m = m0?.takeIf { MainCopy.storable(it.status, mainBytes) } ?: run { m0?.discard(); return null }
        var changed = 0
        var scriptMedia = 0
        fun save(u: String, r: Fetched, text: ByteArray? = null) {
            val old = store.get(p.id, u)
            if (old != null && old.status == 200 && r.status == 200 && criticalMime(r.mime) && !sha(old.body.readBytes()).equals(sha(text ?: r.bytes()))) changed++
            store.put(p.id, u, r)
        }
        // #2028 under assets.permanent a page whose declared URL changed drops the documents of the old one first (its assets stay)
        if (cfg.assetsPermanent && store.declChanged(p.id, p.url, cfg.versionOf(p.url)) && store.refs(p.id).isNotEmpty() && store.get(p.id, p.url) == null) store.clearDocuments(p.id, cfg)
        save(p.url, m, mainBytes)
        var budget = if (cfg.maxSubresourcesPerPage > 0) cfg.maxSubresourcesPerPage else Int.MAX_VALUE
        val seen = HashSet<String>().apply { add(CacheKey.normalize(p.url)) }
        // #1957 the manifest: every URL planned for the page (what completeness is judged against)
        val planned = LinkedHashSet<String>()
        val queue = ArrayDeque(RefScan.html(String(mainBytes, Charsets.UTF_8), p.url, cfg.crossOrigin) + RefScan.metaRefresh(String(mainBytes, Charsets.UTF_8), p.url, cfg.crossOrigin) + extra.filter(::inScope))
        // #2028 what a stored or fetched HTML/CSS/JS/data body names is planned the same way, whether the body was downloaded now or reused from the store
        fun scan(u: String, mime: String, body: () -> ByteArray) {
            val html = mime.contains("html", true); val css = mime.contains("css")
            val script = cfg.scriptUrls && (mime.contains("javascript", true) || mime.contains("ecmascript", true) || mime.contains("json", true))
            if (!html && !css && !script) return
            val text = String(body(), Charsets.UTF_8)
            if (html) queue.addAll(RefScan.html(text, u, cfg.crossOrigin))   // #1957 a redirect target's own CSS, JS and images
            if (css) queue.addAll(RefScan.css(text, u, cfg.crossOrigin))
            // #1957 the URLs a script or data file names (data-*.json.js media, a CDN library) are what the page loads at run time
            if (script)
                        for (x in RefScan.scriptUrls(text, u)) {
                            if (CacheKey.normalize(x) in seen || !inScope(x)) continue
                            // #1957 the data-file scan plans at most max_script_media_per_page media files; the rest are known-missing with their reason
                            if (RefScan.isMedia(x) && cfg.maxScriptMediaPerPage > 0 && ++scriptMedia > cfg.maxScriptMediaPerPage) {
                                seen += CacheKey.normalize(x); planned += x
                                if (store.get(p.id, x) == null) store.put(p.id, x, "application/octet-stream", null, VIDEO_CAPPED, ByteArray(0), "plan-cap")
                                continue
                            }
                            queue.add(x)
                        }
        }
        // #2028 the manifest is written as soon as the plan grows, not only when the fill ends: a process that dies mid-fill leaves a page that is
        // known to be incomplete (its next run fetches the rest), never one that looks complete with half its files
        var written = -1
        fun manifest() { val all = LinkedHashSet(planned).apply { addAll(queue.filter { CacheKey.normalize(it) !in seen }) }; if (all.size != written) { written = all.size; store.writeRefs(p.id, all) } }
        val pool = if (cfg.subresourceConcurrency > 1) Executors.newFixedThreadPool(cfg.subresourceConcurrency, PrefetchGate.lowPriority) else null
        try {
            while (queue.isNotEmpty() && budget > 0) {
                PrefetchGate.waitIdle(15_000)   // #1951 a page loading on screen goes first
                if (!go()) break   // #2028 the gate closed (metered network, daily budget, cache cap): nothing more is asked for; what is left stays in the manifest
                if (cfg.assetsPermanent) manifest()
                // #1957 one batch of up to subresource_concurrency files is fetched in parallel; the results are stored in order
                val batch = ArrayList<String>()
                while (queue.isNotEmpty() && batch.size < cfg.subresourceConcurrency.coerceAtMost(budget)) {
                    val u = queue.removeFirst()
                    if (!seen.add(CacheKey.normalize(u))) continue
                    planned += u
                    // #2028 a stored asset is never asked for again, whatever its age; a refetch's staging takes the live copy's assets over (a link, no network)
                    val have0 = store.get(p.id, u)
                    val live = if (cfg.assetsPermanent && have0 == null) store.liveCopy(p.id, u)?.takeIf { it.status == 200 && cfg.permanent(u, it.mime) } else null
                    val have = if (live != null && store.adopt(p.id, u, live)) store.get(p.id, u) else have0
                    if (cfg.assetsPermanent) {
                        val h = have
                        if (h != null && h.status == 200 && (cfg.permanent(u, h.mime) || (!refresh && store.state(p.id, u, cfg.ttlMs) == CacheState.FRESH))) {
                            // an asset for ever; a document while it is fresh and its page is not being refreshed
                            scan(u, h.mime) { if (cfg.scanMaxBytes > 0 && h.body.length() > cfg.scanMaxBytes) BoundedRead.EMPTY else h.body.readBytes() }; continue }
                        if (h != null && h.status != 200 && !refresh) continue   // a known-missing mark of this copy stays known
                    }
                    if (have != null && (have.status == 200 || have.status == VIDEO_CAPPED) && (!criticalMime(have.mime) || store.sharedFor(p.id, u)) && store.state(p.id, u, cfg.ttlMs) == CacheState.FRESH) continue   // #1957 a fresh shared file (a CDN library too) is reused, never downloaded again per page
                    batch += u
                }
                if (batch.isEmpty()) continue
                val got: List<Fetched?> = if (pool == null) batch.map { fetchCapped(it, cfg, store, fetch) }
                    else batch.map { u -> pool.submit(Callable { fetchCapped(u, cfg, store, fetch) }) }.map { f -> runCatching { f.get() }.getOrNull() }
                for ((u, r0) in batch.zip(got)) {
                    // #2028 a refetch or a completion must not be held back for ever by one file that cannot be had: it is tried once more, then marked (fetch-failed, asked again after retry_failed_after_days); never a document, never a file the live copy holds
                    val markable = markFailed && cfg.assetsPermanent && r0 == null && go() && !cfg.isDocument(u, "") && store.liveCopy(p.id, u) == null
                    val r = r0 ?: if (markable) fetchCapped(u, cfg, store, fetch) else null
                    if (r == null && markable && go()) { store.put(p.id, u, "application/octet-stream", null, VIDEO_CAPPED, ByteArray(0), "fetch-failed"); continue }
                    // #1957 a first failure leaves the file missing (the page is incomplete and its COMPLETE pass tries again); in a refetch, a file the live copy
                    // already holds as known-missing stays known-missing, while one the live copy HAS keeps the staged copy incomplete (kept-old)
                    if (r == null) { store.liveCopy(p.id, u)?.takeIf { it.status != 200 }?.let { store.put(p.id, u, it.mime, null, it.status, ByteArray(0), store.parentReason(p.id, u) ?: "fetch-failed") }; continue }
                    budget--
                    if (r.status == VIDEO_CAPPED) { store.put(p.id, u, r.mime, r.encoding, r.status, ByteArray(0), r.encoding ?: "video-file-cap"); r.discard(); continue }   // #1957 a video over the declared cap: a known skip, not a missing file
                    if (r.status != 200) { if (Tombstone1980.definite(r.status)) store.put(p.id, u, r.mime, r.encoding, r.status, r.body); r.discard(); continue }   // #1947 a definite 404 is stored as a tombstone, so one dead reference does not make the page incomplete for ever
                    if (RefScan.isVideo(u, r.mime)) {
                        // #1957 the total video cap is judged here, in order (the batch was fetched in parallel)
                        if (cfg.videoMaxTotalBytes > 0 && store.videoBytes.get() + r.size > cfg.videoMaxTotalBytes) { store.put(p.id, u, r.mime, null, VIDEO_CAPPED, ByteArray(0), "video-total-cap"); r.discard(); continue }
                        // #1957 max_cache_mb holds WHILE the job runs: at the cap, videos (optional media) stop; HTML, CSS, JS, data and images still finish. #2028 only where the cap may evict (evict_by_size)
                        if (cfg.evictBySize) if (cfg.maxBytes > 0 && store.budget.used.get() + r.size > cfg.maxBytes) { store.put(p.id, u, r.mime, null, VIDEO_CAPPED, ByteArray(0), "cache-cap"); r.discard(); continue }
                        store.videoBytes.addAndGet(r.size)
                    }
                    // one text body at a time is read into memory here (the batch is stored in order), at most max_scan_mb of it; media never is
                    val text = if (criticalMime(r.mime) || r.mime.contains("json", true)) r.bytes(cfg.scanMaxBytes) else null
                    save(u, r, text)
                    if (text != null) scan(u, r.mime) { text }
                }
            }
        } finally { pool?.shutdown() }
        planned.addAll(queue.filter { CacheKey.normalize(it) !in seen })   // over the per-page cap: still referenced, so the page stays incomplete
        store.writeRefs(p.id, planned)
        if (cfg.assetsPermanent) store.writeDecl(p.id, p.url, cfg.versionOf(p.url))
        return changed
    }

    /** #2028 same host (the scope of a same-origin fill). */
    fun sameHost(a: String, b: String): Boolean = runCatching { URI(a).host.equals(URI(b).host, true) }.getOrDefault(false)

    /** #1957 the stored status of a video skipped by the per-file or total cap of build.json ui.lnktree_cache.video. */
    const val VIDEO_CAPPED = 413

    /** #1957 a video over the per-file cap, or one that would pass the total cap, is not downloaded (images are always stored). */
    fun fetchCapped(u: String, cfg: LnktreeCacheConfig, store: LnktreeCacheStore, fetch: (String) -> Fetched?): Fetched? {
        val video = RefScan.isVideo(u)
        if (video && cfg.videoMaxTotalBytes > 0 && store.videoBytes.get() >= cfg.videoMaxTotalBytes) return Fetched("video/mp4", "video-total-cap", VIDEO_CAPPED, ByteArray(0))
        if (video && cfg.evictBySize && cfg.maxBytes > 0 && store.budget.used.get() >= cfg.maxBytes) return Fetched("video/mp4", "cache-cap", VIDEO_CAPPED, ByteArray(0))   // #2028 a cap that evicts nothing stops nothing either
        val r = fetch(u) ?: return null
        if (RefScan.isVideo(u, r.mime) && r.status == 200 && ((cfg.videoMaxFileBytes > 0 && r.size > cfg.videoMaxFileBytes) ||
                (cfg.videoMaxTotalBytes > 0 && store.videoBytes.get() + r.size > cfg.videoMaxTotalBytes))) { r.discard(); return Fetched(r.mime, "video-file-cap", VIDEO_CAPPED, ByteArray(0)) }
        return r
    }
}

/**
 * #1957 the startup job of cache_ttl (owner policy): for every page of every section,
 *  - no copy                       -> FILL (downloaded into the cache)
 *  - copy younger than ttl_days, complete   -> SKIP (nothing is downloaded)
 *  - copy younger than ttl_days, incomplete -> COMPLETE (only the files it lacks)
 *  - copy older than ttl_days      -> REFETCH: the whole page is downloaded into staging and swapped in ATOMICALLY only once the new copy
 *                                     is complete; a failed or partial refetch leaves the old copy as it was.
 */
object TtlPrefetch {
    enum class Action { SKIP, FILL, COMPLETE, REFETCH }
    data class Outcome(val page: String, val action: Action, val result: String) {
        fun line() = "CACHE_FETCH page=$page action=${action.name.lowercase()} result=$result"
    }

    fun decide(p: LnktreePage, cfg: LnktreeCacheConfig, store: LnktreeCacheStore): Action = when (store.state(p.id, p.url, cfg.ttlMs)) {
        CacheState.MISSING -> Action.FILL
        CacheState.STALE -> Action.REFETCH
        CacheState.FRESH -> if (cfg.assetsPermanent && store.declChanged(p.id, p.url, cfg.versionOf(p.url))) Action.REFETCH else   // #2028 the page's declared version changed: its documents are fetched again, its assets kept
            if (store.complete(p.id, p.url)) Action.SKIP else Action.COMPLETE
    }

    /** One page by its action. [extra] = the URLs the runtime pass saw (null = not harvested). */
    fun page(p: LnktreePage, cfg: LnktreeCacheConfig, store: LnktreeCacheStore, fetch: (String) -> Fetched?, action: Action = decide(p, cfg, store), extra: Collection<String> = emptyList(), go: () -> Boolean = { true }): Outcome = when (action) {
        Action.SKIP -> Outcome(p.id, action, "fresh")
        Action.FILL -> Outcome(p.id, action, when { LnktreePrefetch.fill(p, cfg, store, fetch, null, extra, go) == null -> "failed"; store.complete(p.id, p.url) -> "complete"; else -> "partial" })
        Action.COMPLETE -> if (cfg.assetsPermanent && store.get(p.id, p.url)?.status == 200) {
            // #2028 under assets.permanent a completion is the page's fill run over its stored copy: everything stored is kept and read from disk (no network), what a stored
            // or newly fetched stylesheet, script or data file names is planned (a data file fetched late still brings its media), and only what is missing is downloaded
            val e = store.get(p.id, p.url)!!
            LnktreePrefetch.fill(p, cfg, store, fetch, Fetched(e.mime, e.encoding, 200, BoundedRead.EMPTY, e.body, borrowed = true), extra, go, markFailed = true)
            Outcome(p.id, action, if (store.complete(p.id, p.url)) "complete" else "partial")
        } else {
            // the copy is fresh: its stored files stay as they are (no network for them); only the files it lacks are fetched
            store.registerPage(p.id, p.url)
            // #2028 a same-origin (background) pass asks for no file of another host, and for at most max_subresources_per_page files
            val want = (store.missing(p.id, p.url) + extra.filter { store.get(p.id, it) == null }).distinctBy { CacheKey.normalize(it) }
                .filter { cfg.crossOrigin || LnktreePrefetch.sameHost(it, p.url) }.let { if (cfg.maxSubresourcesPerPage > 0) it.take(cfg.maxSubresourcesPerPage) else it }
            val pool = Executors.newFixedThreadPool(cfg.subresourceConcurrency, PrefetchGate.lowPriority)
            try {
                want.map { u -> u to pool.submit(Callable { if (go()) LnktreePrefetch.fetchCapped(u, cfg, store, fetch) else null }) }.forEach { (u, f) ->
                    // #2028 a file not fetched because the gate closed is NOT known-missing: it stays missing and is asked for when the gate opens again
                    val r = runCatching { f.get() }.getOrNull() ?: if (!go()) return@forEach else Fetched("application/octet-stream", "fetch-failed", LnktreePrefetch.VIDEO_CAPPED, ByteArray(0))
                    if (r.status == 200 || Tombstone1980.definite(r.status) || r.status == LnktreePrefetch.VIDEO_CAPPED /* #1957 a cap or twice-failed mark, with its reason; #1980 keeps CDN refusals out */) store.put(p.id, u, r, if (r.status == LnktreePrefetch.VIDEO_CAPPED) r.encoding else null) else r.discard()
                }
            } finally { pool.shutdown() }
            store.writeRefs(p.id, store.refs(p.id) + want)
            Outcome(p.id, action, if (store.complete(p.id, p.url)) "complete" else "partial")
        }
        Action.REFETCH -> {
            val st = store.stagingFor(p.id); st.root.deleteRecursively()
            // #2038 E a refetch that throws leaves no staging behind (it used to stay until the next refetch of the same page)
            val ok = try { LnktreePrefetch.fill(p, cfg, st, fetch, null, extra, go, refresh = true, markFailed = true) != null && st.complete(p.id, p.url) }
                catch (e: Throwable) { st.root.deleteRecursively(); store.recount(); throw e }
            if (ok && store.commit(p.id, st)) Outcome(p.id, action, "replaced") else { st.root.deleteRecursively(); store.recount(); Outcome(p.id, action, "kept-old") }   // nothing of a failed refetch, shared files included, reaches the live copy
        }
    }

    /**
     * Bounded by prefetch.concurrency pages at once; every page's outcome is returned (and logged by the caller).
     * #2028 [gate] is the background policy ([AutoFetch]): a page is started only while the gate is open and only [RunGate.begin] times a day, its
     * files are asked for through [RunGate.fetcher] (the one fetch path), the fill stops the moment the gate closes, and under a declaration with
     * `evict_by_size` false NOTHING is deleted by the run. Before this the run trimmed to max_cache_mb while it was still downloading, so with more
     * to download than the cap it deleted what it had just fetched and every later run downloaded it again.
     */
    fun run(pages: List<LnktreePage>, cfg: LnktreeCacheConfig, store: LnktreeCacheStore, fetch: (String) -> Fetched?, extra: (LnktreePage) -> Collection<String> = { emptyList() }, gate: RunGate = RunGate.OPEN, onPage: (Outcome) -> Unit = {}): List<Outcome> {
        if (!cfg.enabled || !cfg.prefetchEnabled) return emptyList()
        val todo = pages.filter { cfg.caches(it.id) }.let { if (cfg.prefetchMaxPages > 0) it.take(cfg.prefetchMaxPages) else it }
        val pool = Executors.newFixedThreadPool(cfg.prefetchConcurrency, PrefetchGate.lowPriority)
        val begun = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        try {
            val first = todo.map { p -> pool.submit(Callable {
                val a = decide(p, cfg, store)
                (when {
                    a == Action.SKIP -> Outcome(p.id, a, "fresh")
                    !gate.open() -> Outcome(p.id, a, "gate-closed")
                    !gate.begin(p.id) -> Outcome(p.id, a, "attempted-today")
                    else -> { begun += p.id
                        gate.refreshing(p.id, a == Action.REFETCH)
                        runCatching { page(p, cfg, store, gate.fetcher(p.id, fetch), a, extra(p), gate::open) }.getOrElse { Outcome(p.id, a, "error ${it.javaClass.simpleName}") }
                            .also { gate.refreshing(p.id, false); if (!gate.open()) gate.cancel(p.id) } }   // stopped by the gate, not by the page: the attempt is not used up
                }).also { if (cfg.evictBySize && cfg.maxBytes > 0 && store.budget.used.get() > cfg.maxBytes) store.trim(cfg.maxBytes) }.also(onPage)   // #1957 the cap held during the job; #2028 only under evict_by_size
            }) }.map { it.get() }
            // #1957 second pass in the same job: a page left incomplete tries its missing files once more; what fails twice is known-missing (fetch-failed)
            val again = todo.filter { decide(it, cfg, store) == Action.COMPLETE }.filter { it.id in begun && gate.open() }
            val second = again.map { p -> pool.submit(Callable { runCatching { page(p, cfg, store, gate.fetcher(p.id, fetch), Action.COMPLETE, emptyList(), gate::open) }.getOrElse { Outcome(p.id, Action.COMPLETE, "error ${it.javaClass.simpleName}") }.also(onPage) }) }.map { it.get() }
            return first.map { o -> second.firstOrNull { it.page == o.page } ?: o }
        } finally { pool.shutdown(); store.trimFor(cfg) }
    }
}

/** #2028 the rule behind [NetState.unmetered]: both the capability and Android's own verdict must say "not metered". */
object NetRule {
    fun unmetered(notMeteredCapability: Boolean, activeNetworkMetered: Boolean): Boolean = notMeteredCapability && !activeNetworkMetered
}

/** #2028 what a background run asks before it starts a page and while it fills one. */
interface RunGate {
    /** Background downloads are allowed right now. */
    fun open(): Boolean
    /** Uses one of the page's attempts of the day; false = none left. */
    fun begin(pageId: String): Boolean
    /** Gives the attempt back (the run was stopped by the gate, not by the page). */
    fun cancel(pageId: String)
    /** The fetch a page's fill uses; [base] is the caller's own (a gate with a fetch path of its own answers with that). */
    fun fetcher(pageId: String, base: (String) -> Fetched?): (String) -> Fetched? = base
    /** #2028 the page's DOCUMENTS are due (a refetch past ttl_days or after a changed declaration): the one case a stored URL may be downloaded again. */
    fun refreshing(pageId: String, on: Boolean) {}
    companion object { val OPEN = object : RunGate { override fun open() = true; override fun begin(pageId: String) = true; override fun cancel(pageId: String) {} } }
}

/**
 * #2028 the ledger of the app's own downloads, ON DISK next to the page store, so it holds across process deaths and app starts:
 *  - counters of the day (UTC; keys `d.*`, started again on a new day) and for ever (`t.*`): bytes and requests, per network kind and per page,
 *    the loops refused and the copies reused; and the background attempts each page had today;
 *  - the URL stamps ([FILE].urls, append-only): when each URL was last downloaded by the app. The loop detector of [AutoFetch] reads them.
 */
class FetchLedger(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val p = Properties().apply { runCatching { file.inputStream().use { load(it) } } }
    private val urlsFile = File(file.parentFile, file.name + ".urls")
    private val stamps = HashMap<String, Long>().apply {
        runCatching { urlsFile.forEachLine { l -> val i = l.indexOf(' '); if (i > 0) l.substring(i + 1).trim().toLongOrNull()?.let { t -> if (t > 0) put(l.substring(0, i), t) else remove(l.substring(0, i)) } } }
    }
    private fun roll() {
        val d = (clock() / LnktreeCacheConfig.DAY_MS).toString()
        if (p.getProperty("day") != d) { p.stringPropertyNames().filter { it.startsWith("d.") }.forEach { p.remove(it) }; p.setProperty("day", d) }
    }
    private fun num(k: String) = p.getProperty(k)?.toLongOrNull() ?: 0L
    private fun inc(k: String, by: Long = 1) { p.setProperty(k, (num(k) + by).toString()) }
    /** A counter by its key: `d.bytes`, `t.bytes`, `d.bytes.<net>`, `t.bytes.<net>`, `d.page.<dir>.<net>`, `t.page.<dir>.<net>`, `d.fetches`, `t.fetches`, `d.loops`, `t.loops`, `d.reused`, `t.reused`, `d.user`, `t.user`. */
    @Synchronized fun value(key: String): Long { roll(); return num(key) }
    @Synchronized fun spentToday(): Long { roll(); return num("d.bytes") }
    @Synchronized fun fetchesToday(): Long { roll(); return num("d.fetches") }
    /** [bytes] arrived over [net] ("wifi", "mobile", "other") for [pageId]; [user] = an explicit user refresh, not a background download. */
    @Synchronized fun add(bytes: Long, net: String = "other", pageId: String? = null, user: Boolean = false) {
        roll()
        for (s in listOf("d", "t")) {
            inc("$s.bytes", bytes); inc("$s.bytes.$net", bytes)
            if (user) inc("$s.user", bytes)
            if (pageId != null) inc("$s.page.${CacheKey.dirName(pageId)}.$net", bytes)
        }
    }
    @Synchronized fun count() { roll(); inc("d.fetches"); inc("t.fetches") }
    @Synchronized fun loop(pageId: String? = null) { roll(); inc("d.loops"); inc("t.loops"); if (pageId != null) { inc("d.loops.page." + CacheKey.dirName(pageId)); inc("t.loops.page." + CacheKey.dirName(pageId)) }; flush() }
    /** #2028 the loop-detector hits of one page (shown per page in Configs). */
    @Synchronized fun loops(pageId: String, total: Boolean = true): Long { roll(); return num((if (total) "t" else "d") + ".loops.page." + CacheKey.dirName(pageId)) }
    @Synchronized fun reused() { roll(); inc("d.reused"); inc("t.reused") }
    @Synchronized fun attempts(pageId: String): Long { roll(); return num("d.attempt." + CacheKey.dirName(pageId)) }
    @Synchronized fun begin(pageId: String, max: Int): Boolean {
        roll(); val k = "d.attempt." + CacheKey.dirName(pageId)
        if (max > 0 && num(k) >= max) return false
        inc(k); flush(); return true
    }
    @Synchronized fun cancel(pageId: String) { roll(); val k = "d.attempt." + CacheKey.dirName(pageId); if (num(k) > 0) inc(k, -1); flush() }
    /** The last result of a page's fill (shown in Configs): `result`, when, and by which caller. */
    @Synchronized fun result(pageId: String, text: String) { p.setProperty("r." + CacheKey.dirName(pageId), "${clock()} $text"); flush() }
    @Synchronized fun lastResult(pageId: String): Pair<Long, String>? = p.getProperty("r." + CacheKey.dirName(pageId))?.let { v -> v.substringBefore(' ').toLongOrNull()?.let { it to v.substringAfter(' ') } }
    /** [url] was downloaded just now. */
    @Synchronized fun stamp(url: String) { val k = CacheKey.of(url); val t = clock(); stamps[k] = t; runCatching { urlsFile.parentFile?.mkdirs(); urlsFile.appendText("$k $t\n") } }
    @Synchronized fun stampedAt(url: String): Long? = stamps[CacheKey.of(url)]
    @Synchronized fun flush() {
        runCatching { file.parentFile?.mkdirs(); val t = File(file.parentFile, file.name + ".tmp"); t.outputStream().use { p.store(it, null) }; file.delete(); t.renameTo(file) }
    }
    companion object { const val FILE = ".ledger" }
}

/**
 * #2028 THE path of every download the app starts by itself (the start-up job, the section pager, the completion of an open page) and of the
 * refill after an explicit user refresh. Declared in build.json::ui.lnktree_cache.background and enforced here, before every request and while a body arrives:
 *  - `enabled` false: nothing is downloaded;
 *  - `network` unmetered: nothing while [unmetered] says no (asked again before EVERY request and for every chunk of a body, so a run stops the moment the network changes);
 *  - `min_free_mb`: nothing while the device has less free storage than that (a pause for NEW downloads; nothing stored is deleted);
 *  - `attempts_per_page_per_day`: [begin] (a page that cannot be completed, or always answers empty or non-200, is not asked for again on every start);
 *  - THE LOOP DETECTOR ([answerFromStore]): under `assets.permanent` a stored asset is never downloaded again and a stored document only when it is due;
 *    without it, a URL this path downloaded within ttl_days that is still stored is never downloaded again. A second request for it gets the stored
 *    copy from disk (0 network bytes), is logged (AUTO_FETCH_LOOP with the caller when the asking page already holds it, AUTO_FETCH_REUSE when another page
 *    of the same site does) and counted in the ledger. No daily byte cap: on an unmetered network every page with no copy is downloaded in full, once.
 * The page the user opens is loaded by the WebView itself and is not this path. [raw] is the one network call; it reports each chunk.
 */
class AutoFetch(
    private val cfg: LnktreeCacheConfig, val ledger: FetchLedger, private val store: LnktreeCacheStore, private val unmetered: () -> Boolean,
    private val raw: (String, (Int) -> Boolean) -> Fetched?, private val log: (String) -> Unit = {},
    private val freeBytes: () -> Long = { Long.MAX_VALUE }, private val network: () -> String = { "other" }, private val clock: () -> Long = System::currentTimeMillis,
) : RunGate {
    @Volatile private var said: String? = null
    private val inFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val due = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)
    init { store.applyPolicy(cfg) }
    override fun refreshing(pageId: String, on: Boolean) { if (on) due += pageId else due -= pageId }

    /** Why nothing may be downloaded in the background right now; null = allowed. */
    fun closedBy(): String? = when {
        !cfg.enabled || !cfg.backgroundEnabled -> "off"
        cfg.backgroundUnmeteredOnly && !unmetered() -> "metered"
        cfg.backgroundMinFreeBytes > 0 && freeBytes() < cfg.backgroundMinFreeBytes -> "low-storage"
        else -> null
    }
    /** [closedBy], and one log line per change of reason (not one per refused request). */
    @Synchronized private fun refused(caller: String): String? {   // #2172 two pages asked at once logged the stop twice (DataSaver2028Test flaked)
        val why = closedBy()
        if (why == null) said = null
        else if (said != why) { said = why; log("AUTO_FETCH_STOPPED reason=$why caller=$caller bytes_today=${ledger.spentToday()} fetches_today=${ledger.fetchesToday()}") }
        return why
    }
    override fun open(): Boolean = refused("gate") == null
    override fun begin(pageId: String): Boolean = ledger.begin(pageId, cfg.attemptsPerPagePerDay)

    /** The background job: every page with no copy, an incomplete copy or a copy past ttl_days, under the background declaration and this gate. */
    fun run(pages: List<LnktreePage>, extra: (LnktreePage) -> Collection<String> = { emptyList() }, onPage: (TtlPrefetch.Outcome) -> Unit = {}): List<TtlPrefetch.Outcome> {
        // #2028 one run at a time in the process (an app start, an update and a retry can all enqueue the job): a second one does nothing
        if (!running.compareAndSet(false, true)) { log("AUTO_FETCH_RUN skipped=already-running"); return emptyList() }
        pages.forEach { store.registerPage(it.id, it.url); mainOf[it.id] = it.url }
        try { return TtlPrefetch.run(pages, cfg.forBackground(), store, { null }, extra, this, onPage) } finally { running.set(false) }
    }
    override fun cancel(pageId: String) = ledger.cancel(pageId)
    override fun fetcher(pageId: String, base: (String) -> Fetched?): (String) -> Fetched? = { u -> fetch(u, pageId, "job") }

    /** The stored copy of [url] the asking page holds (own or shared), else any other page's. */
    private fun stored(url: String, pageId: String?): Pair<Boolean, CacheEntry>? =
        pageId?.let { store.get(it, url) }?.let { true to it } ?: store.findAny(url)?.let { (pageId == null) to it.second }

    /** A background download of [url] for [pageId] (null = no page), asked by [caller] ("job", "pager", "open", "miss"). Null = not downloaded. */
    fun fetch(url: String, pageId: String? = null, caller: String = "job"): Fetched? {
        if (refused(caller) != null) return null
        // a loop = a page asking again for what it holds: a copy stored before this process started, or a second request by the same page in this one
        // (a file another page of the site stored a moment ago, asked for the first time, is a reuse)
        val again = pageId == null || !asked.add(CacheKey.dirName(pageId) + " " + CacheKey.of(url))
        answerFromStore(url, pageId, caller, pageId != null && pageId in due, again)?.let { return it }
        val key = CacheKey.of(url)
        // the same URL is being downloaded right now (another page of the site, or the open page's miss): never twice at once. The second asker waits for the
        // first and is then answered from the store
        var waited = 0L
        while (!inFlight.add(key)) { if (waited >= IN_FLIGHT_WAIT_MS || closedBy() != null) return null; Thread.sleep(20); waited += 20 }
        try {
            answerFromStore(url, pageId, caller, pageId != null && pageId in due, false)?.let { return it }   // it arrived while this request waited (or a moment before)
            val r = download(url, pageId, false) { closedBy() == null } ?: return null
            // a permanent asset is stored the moment it has arrived (it is the same file whichever page or pass asked), so whoever waited for it finds it; so is a
            // document of a page that is not being refetched (a data file several pages of one site name). Never the page's own main document: its fill judges that.
            val isMain = pageId != null && mainOf[pageId]?.let { CacheKey.normalize(it) == CacheKey.normalize(url) } != false
            if (cfg.assetsPermanent && pageId != null && !isMain && r.status == 200 && r.file != null && (cfg.permanent(url, r.mime) || pageId !in due) && cfg.videoMaxTotalBytes == 0L && cfg.videoMaxFileBytes == 0L) {
                store.put(pageId, url, r)
                store.get(pageId, url)?.takeIf { it.status == 200 }?.let { return Fetched(it.mime, it.encoding, 200, BoundedRead.EMPTY, it.body, borrowed = true) }
            }
            // a definite "not there" is known at once too, so another page naming the same dead file does not ask for it
            if (cfg.assetsPermanent && pageId != null && !isMain && pageId !in due && Tombstone1980.definite(r.status) && store.get(pageId, url) == null) store.put(pageId, url, r.mime, null, r.status, ByteArray(0))
            return r
        } finally { inFlight.remove(key) }
    }

    /**
     * THE LOOP DETECTOR. Under `assets.permanent`: a stored asset is never downloaded again, whatever its age and whoever asks; a stored document only
     * when it is due ([documentsDue]: its page is being refetched, or the user refreshed it). Without that declaration: a URL this path downloaded within
     * ttl_days that is still stored. The stored copy answers (0 network bytes; the file itself, never read into memory), the request is logged with its
     * caller and counted, per page too.
     */
    private fun answerFromStore(url: String, pageId: String?, caller: String, documentsDue: Boolean, again: Boolean = true): Fetched? {
        val (holds, e) = stored(url, pageId) ?: return null
        val own = holds && (!cfg.assetsPermanent || again || e.fetchedAt < startedAt)
        val at = ledger.stampedAt(url)
        val fresh = clock() - e.fetchedAt in 0..cfg.ttlMs
        val hit = if (cfg.assetsPermanent) (e.status == 200 && (cfg.permanent(url, e.mime) || (!documentsDue && fresh))) || (Tombstone1980.definite(e.status) && !documentsDue && fresh)
            else at != null && clock() - at in 0..cfg.ttlMs
        if (!hit) return null
        if (own) { ledger.loop(pageId); log("AUTO_FETCH_LOOP url=$url page=${pageId ?: "-"} caller=$caller age_ms=${clock() - (at ?: e.fetchedAt)} loops_today=${ledger.value("d.loops")} action=not-fetched") }
        else { ledger.reused(); log("AUTO_FETCH_REUSE url=$url page=${pageId ?: "-"} caller=$caller action=not-fetched") }
        return if (e.status == 200) Fetched(e.mime, e.encoding, 200, BoundedRead.EMPTY, e.body, borrowed = true) else Fetched(e.mime, e.encoding, e.status, BoundedRead.EMPTY)
    }

    /**
     * The refill after an explicit user refresh, counted in the ledger as `user` and stamped like any download. The page's documents are downloaded on any
     * network (the user asked). A stored asset is never downloaded again; an asset the copy lacks is downloaded only while the background gate is open
     * (unmetered), so a pull-down on mobile data costs the documents and what the page on screen itself loads, never the page's whole media archive.
     */
    fun userFetch(url: String, pageId: String?): Fetched? {
        if (cfg.assetsPermanent) {
            answerFromStore(url, pageId, "user", true, false)?.let { return it }
            if (!cfg.isDocument(url, "") && pageId != null && userMain[pageId]?.let { CacheKey.normalize(it) != CacheKey.normalize(url) } == true && closedBy() != null) return null
        }
        return download(url, pageId, true) { true }
    }
    private val userMain = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val mainOf = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val asked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val startedAt = clock()
    companion object { const val IN_FLIGHT_WAIT_MS = 150_000L }

    private fun download(url: String, pageId: String?, user: Boolean, go: () -> Boolean): Fetched? {
        ledger.count()
        val net = network()
        try {
            return raw(url) { n -> ledger.add(n.toLong(), net, pageId, user); go() }?.also { ledger.stamp(url) }
        } finally { ledger.flush() }
    }

    /**
     * One page's background action through this path (the pager, an opened page): nothing when the copy is fresh and complete, the gate is closed
     * or the page had its attempts of the day; else the page's startup action under the background declaration ([LnktreeCacheConfig.forBackground]).
     */
    fun page(p: LnktreePage, caller: String, extra: Collection<String> = emptyList()): TtlPrefetch.Outcome {
        store.registerPage(p.id, p.url); mainOf[p.id] = p.url
        val bg = cfg.forBackground()
        val a = TtlPrefetch.decide(p, bg, store)
        val o = when {
            a == TtlPrefetch.Action.SKIP -> TtlPrefetch.Outcome(p.id, a, "fresh")
            !open() -> TtlPrefetch.Outcome(p.id, a, "gate-closed")
            !begin(p.id) -> TtlPrefetch.Outcome(p.id, a, "attempted-today")
            else -> { refreshing(p.id, a == TtlPrefetch.Action.REFETCH)
                try { TtlPrefetch.page(p, bg, store, { u -> fetch(u, p.id, caller) }, a, extra, ::open).also { if (!open()) cancel(p.id) } } finally { refreshing(p.id, false) } }
        }
        if (a != TtlPrefetch.Action.SKIP && o.result != "gate-closed" && o.result != "attempted-today") ledger.result(p.id, "${a.name.lowercase()} ${o.result} $caller")
        return o
    }

    /** The page's refill after an explicit user refresh (any network; its own origin and the declared caps, like a background fill). */
    fun userPage(p: LnktreePage): TtlPrefetch.Outcome {
        userMain[p.id] = p.url; store.registerPage(p.id, p.url)
        return TtlPrefetch.page(p, cfg.forBackground(), store, { u -> userFetch(u, p.id) }).also { ledger.result(p.id, "${it.action.name.lowercase()} ${it.result} user") }
    }
}

/**
 * #2028 the app's one HTTP GET for the page cache, pure java.net (so the fixtures of the JVM tests answer it for real): no HTTP caching of its own
 * (the cache is the app's), redirects followed, the body read with the declared caps ([BoundedRead]); [onChunk] is told every chunk (false ends the read).
 * 200 = the body; a definite "not there" (404/410) = a tombstone; a video over its declared cap = [LnktreePrefetch.VIDEO_CAPPED]; everything else (304, 5xx, a cut-off body, a timeout) = null.
 */
object HttpFetch {
    fun get(url: String, connectMs: Int, readMs: Int, cfg: LnktreeCacheConfig, onChunk: ((Int) -> Boolean)? = null, spool: File? = null, log: (String) -> Unit = {}): Fetched? = runCatching {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        try {
            c.connectTimeout = connectMs; c.readTimeout = readMs; c.useCaches = false; c.instanceFollowRedirects = true
            c.setRequestProperty("Cache-Control", "no-cache")
            val ct = c.contentType.orEmpty()
            val mime = ct.substringBefore(';').trim().ifEmpty { "application/octet-stream" }
            val enc = Regex("charset=([^;\\s]+)", RegexOption.IGNORE_CASE).find(ct)?.groupValues?.get(1)
            val code = c.responseCode
            // #1957 a video larger than the declared per-file cap is not downloaded at all
            val cap = cfg.videoMaxFileBytes
            if (code == 200 && cap > 0 && RefScan.isVideo(url, mime) && c.contentLengthLong > cap) return@runCatching Fetched(mime, null, LnktreePrefetch.VIDEO_CAPPED, ByteArray(0))
            // #1957 bounded: a video stops at its per-file cap (known-missing, not read whole), any body at max_file_mb or the fetch deadline
            val lim = if (cap > 0 && RefScan.isVideo(url, mime)) cap else cfg.maxFileBytes
            // #2028 a body the server announces as larger than max_file_mb is not started at all, and is a known skip (reason file-cap), so it is not asked for on every run
            if (code == 200 && spool != null && cfg.maxFileBytes > 0 && c.contentLengthLong > cfg.maxFileBytes) return@runCatching Fetched(mime, "file-cap", LnktreePrefetch.VIDEO_CAPPED, ByteArray(0))
            // #2028 with a spool directory the body is streamed to a file there: one 64 kB buffer in memory per download, never the body
            val tmp = if (code == 200 && spool != null) File(spool.also { it.mkdirs() }, "${Thread.currentThread().id}-${System.nanoTime()}.part") else null
            val r = if (code != 200) null else if (tmp == null) c.inputStream.use { BoundedRead.read(it, lim, cfg.fetchDeadlineMs, onChunk = onChunk) }
                else try { c.inputStream.use { i -> tmp.outputStream().use { o -> BoundedRead.copy(i, o, lim, cfg.fetchDeadlineMs, onChunk) } } } catch (e: Exception) { tmp.delete(); throw e }
            if (r !is BoundedRead.Result.Ok) tmp?.delete()
            if (r is BoundedRead.Result.TooLarge) return@runCatching if (RefScan.isVideo(url, mime)) Fetched(mime, "video-file-cap", LnktreePrefetch.VIDEO_CAPPED, ByteArray(0)) else if (spool != null) Fetched(mime, "file-cap", LnktreePrefetch.VIDEO_CAPPED, ByteArray(0)) else null
            if (r is BoundedRead.Result.Timeout) { log("FETCH_DEADLINE url=$url"); return@runCatching null }
            if (r is BoundedRead.Result.Stopped) { log("FETCH_STOPPED url=$url"); return@runCatching null }   // #2028 the gate closed while the body arrived
            val body = (r as? BoundedRead.Result.Ok)?.bytes
            if (body != null && tmp != null) Fetched(mime, enc, 200, BoundedRead.EMPTY, tmp)
            else if (body != null) Fetched(mime, enc, 200, body)
            else if (Tombstone1980.definite(code)) Fetched(mime, enc, code, ByteArray(0))   // #1947 a definite "not there" (a tombstone); every other failure stays null
            else null
        } finally { c.disconnect() }
    }.getOrNull()
}

/** #1951 the live check of a page served from its cache: the live body is fetched, compared by hash, and the cache is updated when it differs. */
object LiveSwap {
    /** Number of stored HTML/CSS/JS files whose live content differs (> 0 = swap the shown page); 0 = same, or the live fetch failed (the cached copy stays). The first fill of a page is not a swap. */
    fun refresh(p: LnktreePage, cfg: LnktreeCacheConfig, store: LnktreeCacheStore, fetch: (String) -> Fetched?): Int =
        (LnktreePrefetch.fill(p, cfg, store, fetch, null) ?: 0).also { store.trimFor(cfg) }
}

/** A cached body ready to hand to the WebView. */
class Served(
    val mime: String, val encoding: String?, val status: Int, val body: File,
    /** #1947 "network" (fetched just now), "cache" (an entry served by the cache-first rule) or "offline-cache" (the network failed, the stored copy is the fallback). */
    val source: String = "cache",
    /** When the served copy was fetched (ms); the "offline copy from <age>" note reads it. */
    val fetchedAt: Long = 0L,
)

/**
 * #2023 what may stand for a page. A fetched body is stored as the page's copy only when it is a 200 holding something other than whitespace; a stored
 * main-frame entry is painted only when it is a 200 with bytes. Before this, cache_ttl stored an empty 200 (a half-up edge, a cut-off answer read as
 * complete) as the page and painted it for ttl_days: a blank dark page, since a fresh copy is never compared with the live site.
 */
object MainCopy {
    fun storable(status: Int, body: ByteArray): Boolean = status == 200 && body.any { it.toInt() > 0x20 || it.toInt() < 0 }
    fun servable(status: Int, bytes: Long): Boolean = status == 200 && bytes > 0
}

/**
 * #2048 a page's script or stylesheet is never answered with a stored known-missing mark (a 404/410 tombstone or a failure mark). Prof > Contact >
 * VCard Professional drew only its Back link: a fill that met a 404 for vcard-card.js once (a deploy window) stored the mark, cache_ttl served it to
 * the WebView as the script for ttl_days, and under assets.permanent neither the background job nor a pull-down asked for the file again, so the
 * card script never ran. Such a mark is dropped at the request and the WebView's own network loads the file (the cache is filled again). Images,
 * media and data files keep their marks (one dead image does not cost a request per open).
 */
object CriticalMark {
    fun critical(url: String): Boolean {
        val path = runCatching { URI(url).path.orEmpty().lowercase() }.getOrDefault("")
        return path.endsWith(".js") || path.endsWith(".mjs") || path.endsWith(".css")
    }
    fun blocks(status: Int?, url: String): Boolean = status != null && status != 200 && critical(url)
}

/**
 * #2085 THE hard rule of every answer the app's cache gives a WebView (LnktreeCache.intercept, rangeOf, the service-worker client): an answer is
 * either complete and valid or there is none (null: the WebView loads the URL from the network itself). Never a status a WebResourceResponse refuses
 * (outside 200..599, a 3xx: the constructor throws, the load fails with ERR_UNEXPECTED and the exception is re-thrown on the UI thread), never a body
 * with no content (204/205), never a stream that cannot be opened (a stored body removed by a commit, a trim or a hard refresh between the lookup and
 * the open), never an empty reason phrase, and for a main frame only a 200 with bytes (MainCopy.servable). Nothing here throws.
 */
object InterceptGuard {
    class Reply(val mime: String, val encoding: String?, val status: Int, val reason: String, val headers: Map<String, String>, val body: java.io.InputStream)

    fun reason(status: Int): String = when (status) { 200 -> "OK"; 206 -> "Partial Content"; else -> "Not Found" }

    /** The answer for [s], or null when it would not be a complete, valid response. [isMain]: the request is the page's main frame. */
    fun reply(s: Served?, isMain: Boolean, headers: Map<String, String> = mapOf("Access-Control-Allow-Origin" to "*")): Reply? = runCatching {
        if (s == null || s.status !in 200..599 || s.status in 300..399 || s.status == 204 || s.status == 205) return null
        if (isMain && (!MainCopy.servable(s.status, s.body.length()) || s.mime.isBlank())) return null
        if (!s.body.isFile) return null
        Reply(s.mime.ifBlank { "application/octet-stream" }, s.encoding, s.status, reason(s.status), headers, s.body.inputStream())
    }.getOrNull()
}

/**
 * #2085 when the stored copy of a page stands in for a failed load. A main frame the cache hands to the WebView's own network (cache_ttl: no copy, or
 * a copy missing a file it names) has no fallback in shouldInterceptRequest: when that load fails on the network the WebView draws its "Web page not
 * available" page. [network] says the failure is the network's (not an HTTP answer, not a refused scheme); the page is then loaded once more with
 * [Arm] set, and LnktreeResolver.serve answers the main frame with the stored copy ("offline-cache", the offline note shows its age).
 */
object OfflineFallback {
    private val NET = Regex("net::ERR_(CONNECTION_[A-Z_]+|NAME_NOT_RESOLVED|NAME_RESOLUTION_FAILED|INTERNET_DISCONNECTED|NETWORK_[A-Z_]+|ADDRESS_UNREACHABLE|TIMED_OUT|EMPTY_RESPONSE|PROXY_CONNECTION_FAILED|SOCKET_NOT_CONNECTED|QUIC_PROTOCOL_ERROR|HTTP2_PROTOCOL_ERROR)\\b")
    /** WebViewClient.ERROR_HOST_LOOKUP, ERROR_CONNECT, ERROR_IO, ERROR_TIMEOUT: read only when the WebView gave no net:: description. */
    private val CODES = setOf(-2, -6, -7, -8)
    fun network(code: Int?, description: String?): Boolean =
        if (!description.isNullOrBlank() && description.contains("net::ERR_")) NET.containsMatchIn(description) else code in CODES

    /** One fallback per page within [windowMs]: a stored copy that fails to load too is never reloaded in a loop. */
    class Arm(private val clock: () -> Long = System::currentTimeMillis, private val windowMs: Long = 30_000) {
        private val armedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
        private val pending = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        @Synchronized fun arm(pageId: String): Boolean {
            val t = clock(); val last = armedAt[pageId]
            if (last != null && t - last < windowMs) return false
            armedAt[pageId] = t; pending += pageId; return true
        }
        /** True once after [arm]: the next main-frame request of the page is the fallback load. */
        fun take(pageId: String): Boolean = pending.remove(pageId)
    }
}

/** shouldInterceptRequest's decision, with the network and the background refresh injected. */
object LnktreeResolver {
    /**
     * Cache hit (fresh or stale) -> serve the file; stale also calls [revalidate] (the caller refetches in the background).
     * Miss -> [fetch], store, serve. Network failure on a miss -> null (the WebView tries the network itself).
     */
    fun serve(
        pageId: String, url: String, cfg: LnktreeCacheConfig, store: LnktreeCacheStore,
        fetch: (String) -> Fetched?, revalidate: (String) -> Unit, pageUrl: String? = null, offline: Boolean = false,
    ): Served? {
        // #2023 EVERY strategy: a stored main frame that is not a page (an empty body, or a non-200 mark) is never painted. The page's copy is dropped,
        // so the request falls to the miss path below (the WebView's own network, and the cache is filled again). Only network_first refused an empty copy before.
        if (pageUrl != null && CacheKey.normalize(url) == CacheKey.normalize(pageUrl)) {
            val bad = store.get(pageId, url)?.takeIf { !MainCopy.servable(it.status, it.body.length()) }
            if (bad != null) store.clearPage(pageId)
        } else if (CriticalMark.blocks(store.get(pageId, url)?.status, url)) {
            // #2048 a stored mark of the page's script or stylesheet: dropped, the WebView's network loads the file, the background refills the copy
            store.metaFile(pageId, url).delete(); store.bodyFile(pageId, url).delete(); store.recount()
            revalidate(url)
            return null
        }
        // #2085 [offline]: the WebView's own load of this main frame failed on the network (net::ERR_CONNECTION_ABORTED when Android dropped the
        // VPN's sockets): the stored page is the offline copy and is served whole, under every strategy, even when a file it names is not stored
        // (cache_ttl hands an incomplete copy's main frame to the WebView's network, and a failed load there left only the Chromium error page)
        if (offline && pageUrl != null && CacheKey.normalize(url) == CacheKey.normalize(pageUrl))
            store.get(pageId, url)?.takeIf { MainCopy.servable(it.status, it.body.length()) }?.let { return Served(it.mime, it.encoding, it.status, it.body, "offline-cache", it.fetchedAt) }
        // #1947 network_first: the live page (and its same-origin CSS/JS) comes from the network; a good answer refreshes the entry; the stored copy
        // is served ONLY when the network failed (offline, DNS, timeout, 5xx) and never an empty body
        // #1951 cache_then_live: a COMPLETE copy paints from the cache at once, the live page is compared in the background (revalidate); no complete copy = the WebView's own network, filled afterwards. Nothing here waits on the network.
        // #1957 cache_ttl: a stored copy is served at once and NOTHING is fetched for it while it is younger than ttl_days; an older main frame
        // asks for the background refetch (staged, swapped in atomically by the job, no live swap of the shown page). A miss (no copy, or a file
        // the copy lacks) goes to the WebView's own network and is reported through [revalidate] so the cache gets it afterwards.
        if (cfg.cacheTtl) {
            val e = store.get(pageId, url)
            val isMain = pageUrl == null || CacheKey.normalize(url) == CacheKey.normalize(pageUrl)
            if (e != null && e.status != LnktreePrefetch.VIDEO_CAPPED && store.paintable(pageId, url)) {
                if (isMain && store.state(pageId, url, cfg.ttlMs) == CacheState.STALE) revalidate(url)
                return Served(e.mime, e.encoding, e.status, e.body, "cache", e.fetchedAt)
            }
            if (e == null || isMain) revalidate(url)
            return null
        }
        if (cfg.cacheThenLive) {
            val e = store.get(pageId, url)
            val isMain = pageUrl != null && CacheKey.normalize(url) == CacheKey.normalize(pageUrl)
            if (e != null && store.paintable(pageId, url)) {
                if (isMain || store.state(pageId, url, cfg.ttlMs) == CacheState.STALE) revalidate(url)
                return Served(e.mime, e.encoding, e.status, e.body, "cache-live", e.fetchedAt)
            }
            revalidate(url)
            return null
        }
        if (cfg.networkFirst && networkFirstTarget(url, pageUrl)) {
            val r = fetch(url)?.takeIf { it.status == 200 && it.body.isNotEmpty() }
            if (r != null) {
                store.put(pageId, url, r.mime, r.encoding, r.status, r.body)
                store.trimFor(cfg)
                return store.get(pageId, url)?.let { Served(it.mime, it.encoding, it.status, it.body, "network", it.fetchedAt) }
            }
            return store.get(pageId, url)?.takeIf { it.status == 200 && it.body.length() > 0 }
                ?.let { Served(it.mime, it.encoding, it.status, it.body, "offline-cache", it.fetchedAt) }
        }
        store.get(pageId, url)?.let { e ->
            // #1947 cached HTML without its CSS/JS is incomplete: not served (the WebView's network loads the whole page); it is completed in the background
            if (!store.paintable(pageId, url)) { revalidate(url); return null }
            if (store.state(pageId, url, cfg.ttlMs) == CacheState.STALE) revalidate(url)
            return Served(e.mime, e.encoding, e.status, e.body, "cache", e.fetchedAt)
        }
        // #1947 a sub-resource miss never blocks the WebView (a 10 s connect + 20 s read wait, then the network again): it goes to the WebView's network at once and is filled in the background
        if (pageUrl != null && CacheKey.normalize(url) != CacheKey.normalize(pageUrl)) { revalidate(url); return null }
        val r = fetch(url)?.takeIf { it.status == 200 } ?: return null
        store.put(pageId, url, r.mime, r.encoding, r.status, r.body)
        store.trimFor(cfg)
        return store.get(pageId, url)?.let { Served(it.mime, it.encoding, it.status, it.body, "network", it.fetchedAt) }
    }

    /** #1947 the requests network_first applies to: the main frame and the page's stylesheets and scripts (images stay cache-first). */
    fun networkFirstTarget(url: String, pageUrl: String?): Boolean {
        if (pageUrl != null && CacheKey.normalize(url) == CacheKey.normalize(pageUrl)) return true
        val path = runCatching { URI(url).path.orEmpty().lowercase() }.getOrDefault("")
        return path.endsWith(".css") || path.endsWith(".js") || path.endsWith(".mjs")
    }

    /** #1947 "2 h", "3 d": the age the offline note shows. */
    fun age(fetchedAt: Long, now: Long): String {
        val m = ((now - fetchedAt).coerceAtLeast(0)) / 60_000
        return when { m < 60 -> "${m.coerceAtLeast(1)} min"; m < 48 * 60 -> "${m / 60} h"; else -> "${m / (24 * 60)} d" }
    }

    /** Hard refresh: what to delete for [pageId] under the declared scope. Returns files removed. */
    fun hardRefresh(pageId: String, cfg: LnktreeCacheConfig, store: LnktreeCacheStore): Int =
        if (cfg.assetsPermanent) store.clearDocuments(pageId, cfg)   // #2028 the page's documents are fetched fresh; every stored asset is reused, none is downloaded again
        else
        if (cfg.hardRefreshScope == "all") store.clearAll() else store.clearPageWithShared(pageId)
}

/**
 * #1957 the embedded sites' own service workers (mySocials is a PWA). Decision: they are BLOCKED inside Cloud Me's WebViews and any
 * registration left from an earlier version is removed, instead of routing them through the app cache. Why: a service worker answers the
 * page's requests from its own CacheStorage before any client hook runs, so with one installed the app cache could neither serve nor see
 * them (the walk logged source=none), and its CacheStorage kept pre-fix data files with dead media URLs that no app-side refresh could
 * replace. With it gone the app cache is the ONE copy, page-scoped and ttl-aged. The ServiceWorkerClient is still installed as the
 * backstop: a worker that runs anyway (the first load before the removal, a site that ignores the refusal) is answered from the app cache.
 */
object SwPolicy {
    /** Runs at document start in every cached page: refuses register(), unregisters what is there and empties CacheStorage; a page that was
     *  still controlled by an old worker reloads once, so its requests reach the app. */
    const val BLOCK_JS = "(function(){try{var n=navigator.serviceWorker;if(!n)return;" +
        "try{Object.defineProperty(n,'register',{configurable:true,value:function(){return Promise.reject(new DOMException('service workers are off in Cloud Me (#1957)','SecurityError'))}})}catch(e){}" +
        "var had=!!n.controller;n.getRegistrations().then(function(rs){return Promise.all(rs.map(function(r){return r.unregister()}))}).then(function(){" +
        "return self.caches?caches.keys().then(function(k){return Promise.all(k.map(function(x){return caches.delete(x)}))}):0}).then(function(){" +
        "if(had&&!sessionStorage.getItem('cm-sw-off')){sessionStorage.setItem('cm-sw-off','1');location.reload()}}).catch(function(){})}catch(e){}})();"

    /** A request a service worker made: served from whichever page's copy holds it; null = the worker's own network. */
    fun serve(url: String, method: String, cfg: LnktreeCacheConfig, store: LnktreeCacheStore): Served? {
        if (!cfg.enabled || method != "GET" || !url.startsWith("https://")) return null
        val (_, e) = store.findAny(url) ?: return null
        if (e.status != 200) return null
        return Served(e.mime, e.encoding, e.status, e.body, "sw-cache", e.fetchedAt)
    }
}

/**
 * #1951 the store's in-memory index (warm opens 1.6-5.1 s with the 1.3 GB copy, walk 48999539495): every lookup used to open and parse the page's
 * `.meta` file again, and every paintable check read the whole stored HTML and scanned it, for each request of an open page, each page the pager
 * and the startup job judged, and each file of a page's manifest. A parsed meta and a page's list of stylesheets and scripts are kept in memory,
 * keyed by path and valid while the file on disk is the same one (one stat: inode, modification time, size). Every store writes by
 * rename into place, so a replaced file is a new inode and is read again; a removed one is absent. Nothing is ever served from memory that the
 * disk no longer holds: the entry's body is still the file on disk.
 */
/**
 * #1951 the free storage of the volume holding [dir], measured on its nearest EXISTING ancestor: `File.usableSpace` is 0 for a path that does not exist,
 * and on a fresh install the store directory does not exist until the first file is written, so the background gate read 0 free bytes, closed as
 * low-storage and the start-up job skipped (walks 48999539495 / 49207229473: no store after a 45-min wait, the warm pass ran while pages were filled).
 */
object FreeSpace {
    fun of(dir: java.io.File): Long = generateSequence(dir.absoluteFile) { it.parentFile }.firstOrNull { it.exists() }?.usableSpace ?: 0L
}

object MetaIndex {
    private class Hit<T>(val stamp: List<Any?>, val value: T)
    private val metas = java.util.concurrent.ConcurrentHashMap<String, Hit<CacheEntry>>()
    private val crit = java.util.concurrent.ConcurrentHashMap<String, Hit<List<String>>>()
    const val MAX = 200_000

    /** (inode, mtime, size) of [f]; null = no such file. An inode the file system does not report makes the stamp never match (always read). */
    private fun stamp(f: File): List<Any?>? = runCatching {
        val a = java.nio.file.Files.readAttributes(f.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java)
        if (!a.isRegularFile) null else listOf(a.fileKey() ?: Any(), a.lastModifiedTime(), a.size())
    }.getOrNull()

    private fun <T> cached(map: java.util.concurrent.ConcurrentHashMap<String, Hit<T>>, f: File, key: String, read: () -> T): T? {
        val st = stamp(f) ?: run { map.remove(key); return null }
        map[key]?.let { if (it.stamp == st) return it.value }
        val v = read()
        if (map.size >= MAX) map.clear()
        map[key] = Hit(st, v)
        return v
    }

    /** The entry [meta] describes, its body at [body]; null = no meta file. */
    fun entry(meta: File, body: File): CacheEntry? = cached(metas, meta, meta.path) {
        val p = Properties().apply { meta.inputStream().use { load(it) } }
        CacheEntry(p.getProperty("url"), p.getProperty("mime", "application/octet-stream"),
            p.getProperty("enc")?.takeIf { it.isNotEmpty() }, p.getProperty("status", "200").toInt(),
            p.getProperty("fetchedAt").toLong(), body, p.getProperty("reason"))
    }

    /** The stylesheets and scripts the stored HTML [body] of [url] names ([RefScan.critical]); [text] reads it when it changed. */
    fun critical(body: File, url: String, text: () -> String): List<String> =
        cached(crit, body, body.path + " " + url) { RefScan.critical(text(), url) } ?: RefScan.critical(text(), url)

    fun clear() { metas.clear(); crit.clear() }
}

/** A bounded most-recently-used holder: the oldest entry is [onEvict]ed when [max] is exceeded. */
class LruHolder<T : Any>(private val max: Int, private val onEvict: (String, T) -> Unit) {
    private val map = LinkedHashMap<String, T>(16, 0.75f, true)
    val size: Int get() = map.size
    val keys: List<String> get() = map.keys.toList()

    fun get(key: String): T? = map[key]

    fun getOrPut(key: String, create: () -> T): T {
        map[key]?.let { return it }
        val v = create()
        map[key] = v
        while (map.size > max) {
            val eldest = map.entries.first { it.key != key }
            map.remove(eldest.key)
            onEvict(eldest.key, eldest.value)
        }
        return v
    }

    fun remove(key: String): T? = map.remove(key)
    fun clear() { map.entries.toList().forEach { onEvict(it.key, it.value) }; map.clear() }
}
