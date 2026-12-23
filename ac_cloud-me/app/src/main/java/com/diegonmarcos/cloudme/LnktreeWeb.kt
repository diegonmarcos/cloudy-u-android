package com.diegonmarcos.cloudme

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.foundation.lazy.LazyListState
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.diegonmarcos.superapp.core.BackgroundNet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Lnktree page cache (#1323): the Android side. The rules live in LnktreeCache.kt. */
object LnktreeCache {
    val config: LnktreeCacheConfig get() = LnktreeCacheConfig.baked

    @Volatile private var store: LnktreeCacheStore? = null
    /** #2038 E the store if this process opened it already (never opens it: opening sweeps the disk). */
    fun opened(): LnktreeCacheStore? = store
    fun store(ctx: Context): LnktreeCacheStore =
        store ?: synchronized(this) { store ?: LnktreeCacheStore(File(ctx.applicationContext.cacheDir, "lnktree-cache")).also { st -> st.onWipe = { w -> android.util.Log.i("CloudMeWeb", "CACHE_WIPE $w at ${Throwable().stackTrace.drop(2).take(7).joinToString(" < ") { it.className.substringAfterLast('.') + '.' + it.methodName }}") }
            // #1957 a copy taken under another cache_version (before a site fix) is never painted: wiped once, refilled by the startup job
            // #2028 under cache_version_wipes false an update wipes nothing: a page's validity is its own (ttl_days, its declared URL and invalidate.rules version)
            if (st.openFor(config)) android.util.Log.i("CloudMeWeb", "CACHE_VERSION wiped=yes version=${config.cacheVersion}")
            store = st } }

    /** #2085 the pages whose next main-frame request is the offline fallback of a failed network load (OfflineFallback). */
    val offline = OfflineFallback.Arm()
    /** #2085 called by the page when its main frame failed on the network: true = a stored copy can stand in, so reload; false = show the error. */
    fun armOffline(ctx: Context, pageId: String, pageUrl: String): Boolean =
        config.caches(pageId) && runCatching { store(ctx).get(pageId, pageUrl) }.getOrNull()?.let { MainCopy.servable(it.status, it.body.length()) } == true && offline.arm(pageId)

    /** #1947 page id -> when the offline copy now shown was fetched; absent = the page came from the network. */
    val offlineSince = ConcurrentHashMap<String, Long>()

    /** #1951 page id -> called (any thread) when the live page differs from the cached copy that was painted: the shown page swaps to it. */
    val swapListeners = ConcurrentHashMap<String, (Int) -> Unit>()
    /** #1951 page ids whose cached copy was painted and whose live check is still running: the blank probe waits for them. */
    val swapPending = ConcurrentHashMap.newKeySet<String>()

    /** #1951 the log lines the owner and the walk read: per page entries, bytes, complete=yes/no, then the total against max_cache_mb. */
    fun logReport(ctx: Context, pages: List<LnktreePage> = pages(ctx)) {
        val s = store(ctx); val reps = pages.map { s.report(it.id, it.url) }
        reps.forEach { android.util.Log.i("CloudMeWeb", it.line()) }
        android.util.Log.i("CloudMeWeb", "CACHE_TOTAL pages=${reps.size} complete=${reps.count { it.complete }} bytes=${s.totalBytes()} pages_bytes=${reps.sumOf { it.bytes }} shared_bytes=${s.shared?.totalBytes() ?: 0} max_bytes=${config.maxBytes}")   // #1957 bytes = on disk, each shared file once
    }

    private val refreshing = ConcurrentHashMap.newKeySet<String>()
    private val background by lazy { Executors.newFixedThreadPool(config.prefetchConcurrency) }
    private val userRefill by lazy { Executors.newSingleThreadExecutor() }

    /** The cacheable pages of the declared section, read from the same page files the app shows. */
    fun pages(ctx: Context, cfg: LnktreeCacheConfig = config): List<LnktreePage> {
        fun leaves(ps: List<Page>): List<Page> = ps.flatMap { if (it.pages.isEmpty()) listOf(it) else leaves(it.pages) }
        return cfg.cachedSections().mapNotNull { Sections.byId(it) }.flatMap { section ->
            leaves(section.pages).mapNotNull { LnktreePages.fromStack(it.id, Sections.stack(ctx, section.id, it.id), cfg) }
        }
    }

    /** One blocking GET with no HTTP caching of its own (the cache is ours). Null on any failure. */
    fun fetch(url: String): Fetched? = fetch(url, 10_000, 20_000)

    /** #1951 an intercept never waits longer than the declared ui.lnktree_cache.intercept_timeout_ms on the network. #2028 the GET itself is [HttpFetch]. */
    fun fetch(url: String, connectMs: Int, readMs: Int): Fetched? = HttpFetch.get(url, connectMs, readMs, config, null) { android.util.Log.w("CloudMeWeb", it) }

    /**
     * #2028 THE path of every download the app starts by itself ([AutoFetch]): unmetered network only (asked from ConnectivityManager before every
     * request), paused under the declared free-storage floor, each page a declared number of times a day, and no URL twice within ttl_days (the loop
     * detector). Its ledger lives next to the page store.
     */
    @Volatile private var auto: AutoFetch? = null
    fun auto(ctx: Context): AutoFetch = auto ?: synchronized(this) {
        auto ?: run {
            val app = ctx.applicationContext; val st = store(app)
            AutoFetch(config, FetchLedger(File(st.root, FetchLedger.FILE)), st, { NetState.unmetered(app) },
                { u, onChunk -> HttpFetch.get(u, 10_000, 20_000, config, onChunk, if (config.streamToDisk) st.spool else null) { android.util.Log.w("CloudMeWeb", it) } },
                { android.util.Log.i("CloudMeWeb", it) }, { FreeSpace.of(st.root) }, { NetState.kind(app) }).also { auto = it }
        }
    }

    /** shouldInterceptRequest for [pageId] (declared at [pageUrl]): same-origin GETs come from the cache; the rest is the WebView's own. */
    fun intercept(ctx: Context, pageId: String, pageUrl: String, req: WebResourceRequest): WebResourceResponse? {
        val cfg = config
        if (!cfg.caches(pageId) || req.method != "GET") return null
        val t0 = android.os.SystemClock.elapsedRealtime()
        val u = req.url.toString()
        val base = java.net.URI(pageUrl)
        val target = runCatching { java.net.URI(u) }.getOrNull() ?: return null
        // #1957 cross_origin: the page's CDN images and media come from its copy too
        if (target.scheme != "https" || (!cfg.crossOrigin && (!target.host.equals(base.host, true) || target.port != base.port))) return null
        val s = store(ctx); s.registerPage(pageId, pageUrl)   // #1957 its other-origin files go to the shared store
        val range = req.requestHeaders.entries.firstOrNull { it.key.equals("Range", true) }?.value
        if (range != null) return if (cfg.cacheTtl) rangeOf(s.get(pageId, u), range) else null   // #1957 a stored video plays from its copy (206), offline too
        if (CacheKey.normalize(u) == CacheKey.normalize(pageUrl)) s.keep.add(CacheKey.dirName(pageId))   // #1947 a page the user opened is trimmed last
        val isMain = CacheKey.normalize(u) == CacheKey.normalize(pageUrl)
        val t = cfg.interceptTimeoutMs
        // #2023 the line that names the cause when a page's stored copy is not a page (LnktreeResolver.serve drops it and the page loads from the network)
        if (isMain) s.get(pageId, u)?.let { e -> if (!MainCopy.servable(e.status, e.body.length())) android.util.Log.w("CloudMeWeb", "CACHE_BAD_MAIN page=$pageId status=${e.status} bytes=${e.body.length()} action=dropped") }
        // #2048 the line that names a stored mark of the page's script or stylesheet (LnktreeResolver.serve drops it, the file loads from the network)
        if (!isMain) s.get(pageId, u)?.let { e -> if (CriticalMark.blocks(e.status, u)) android.util.Log.w("CloudMeWeb", "CACHE_BAD_CRITICAL page=$pageId url=$u status=${e.status} action=dropped") }
        val fallback = isMain && offline.take(pageId)   // #2085 this load is the offline fallback of a main frame the network failed
        val served = LnktreeResolver.serve(pageId, u, cfg, s, { if (t > 0) fetch(it, t, t) else fetch(it) }, { stale ->
            if (cfg.cacheTtl) ttlBackground(ctx, s, pageId, stale, pageUrl)
            else {
                if (isMain && cfg.cacheThenLive && s.paintable(pageId, u)) swapPending.add(pageId)
                revalidate(ctx, s, pageId, stale, pageUrl)
            }
        }, pageUrl, fallback)
        // #2085 the hard rule: a complete, valid answer or none (null = the WebView's own network); never an answer that aborts the load
        val reply = InterceptGuard.reply(served, isMain)
        if (served != null && reply == null) android.util.Log.w("CloudMeWeb", "INTERCEPT_REJECTED page=$pageId url=$u status=${served.status} bytes=${served.body.length()} main=$isMain action=network")
        if (CacheKey.normalize(u) == CacheKey.normalize(pageUrl)) {
            // #1947 the walk reads this: where the main frame came from; the offline note reads offlineSince
            android.util.Log.i("CloudMeWeb", "MAINFRAME_SOURCE page=$pageId source=${if (reply == null) "webview-network" else served?.source} strategy=${cfg.strategy} lookup_ms=${android.os.SystemClock.elapsedRealtime() - t0}")   // #1951 lookup_ms: the cache's own time on this main frame
            if (reply != null && served?.source == "offline-cache") offlineSince[pageId] = served.fetchedAt else offlineSince.remove(pageId)
        }
        return reply?.let { WebResourceResponse(it.mime, it.encoding, it.status, it.reason, it.headers, it.body) }
    }

    /** #1957 a Range request (video) answered from a stored 200 body: 206 with the asked slice. Null = not stored, the network takes it. */
    fun rangeOf(e: CacheEntry?, range: String): WebResourceResponse? {
        if (e == null || e.status != 200) return null
        val len = e.body.length(); val m = Regex("bytes=(\\d*)-(\\d*)").find(range) ?: return null
        val a = m.groupValues[1].toLongOrNull() ?: 0L; val b = (m.groupValues[2].toLongOrNull() ?: (len - 1)).coerceAtMost(len - 1)
        if (a > b || a >= len) return null
        val inp = runCatching { e.body.inputStream().also { it.skip(a) } }.getOrNull() ?: return null   // #2085 a body removed since the lookup: the network takes it
        val body = object : java.io.FilterInputStream(inp) { var left = b - a + 1
            override fun read(): Int = if (left <= 0) -1 else super.read().also { if (it >= 0) left-- }
            override fun read(buf: ByteArray, off: Int, n: Int): Int = if (left <= 0) -1 else super.read(buf, off, minOf(n.toLong(), left).toInt()).also { if (it > 0) left -= it } }
        return WebResourceResponse(e.mime, null, 206, "Partial Content", mapOf("Content-Range" to "bytes $a-$b/$len", "Content-Length" to (b - a + 1).toString(), "Accept-Ranges" to "bytes", "Access-Control-Allow-Origin" to "*"), body)
    }

    /**
     * #1957 cache_ttl's background work for an open page: the main frame of a copy older than ttl_days (or with no copy) runs the page's
     * startup action (staged refetch, swapped in atomically; no swap of the shown page); a file the copy lacks is added to the page's
     * manifest and stored. Nothing here runs for a fresh, complete copy.
     */
    private fun ttlBackground(ctx: Context, s: LnktreeCacheStore, pageId: String, url: String, pageUrl: String, user: Boolean = false) {
        // #2238 a pull-down's refill has a key and a thread of its own: it has just deleted the page's documents, so it must not be dropped (or queued) behind the page's
        // still-running fill, which has already stored its main document and will not store it again (the offline copy stayed gone)
        val key = if (user) "user $pageId $url" else "$pageId $url"
        if (!refreshing.add(key)) return
        (if (user) userRefill else background).execute {
            try {
                PrefetchGate.waitIdle(15_000)   // #1951 the page on screen paints first: its background completion starts once it has loaded
                // #2028 everything here goes through the one fetch path: nothing on a metered network, each page a declared number of times a day,
                // no URL twice within ttl_days. Only the refill after an explicit pull-down ([user]) may run on a metered network.
                val a = auto(ctx)
                if (CacheKey.normalize(url) == CacheKey.normalize(pageUrl)) {
                    val p = LnktreePage(pageId, pageUrl)
                    val o = if (user) a.userPage(p) else a.page(p, "open")
                    android.util.Log.i("CloudMeWeb", o.line() + " trigger=${if (user) "user" else "open"} " + s.report(pageId, pageUrl).line())
                    s.trimFor(config)
                } else if (config.backgroundCrossOrigin || LnktreePrefetch.sameHost(url, pageUrl)) {
                    s.addRef(pageId, url)
                    LnktreePrefetch.fetchCapped(url, config, s) { a.fetch(it, pageId, "miss") }?.let { if (it.status == 200 || it.status == 404 || it.status == 410 || it.status == LnktreePrefetch.VIDEO_CAPPED) s.put(pageId, url, it, if (it.status == LnktreePrefetch.VIDEO_CAPPED) it.encoding else null) else it.discard() }
                    android.util.Log.i("CloudMeWeb", "CACHE_MISS page=$pageId url=$url stored=${s.get(pageId, url) != null}")
                }
            } finally { refreshing.remove(key) }
        }
    }

    /** #1951 the live compare of a page: the cache is updated when the live content differs, and the shown page (its listener) swaps to it. Also what the section pager's fetch runs for a page that already has a copy. */
    fun checkLive(s: LnktreeCacheStore, pageId: String, url: String, fetch: (String) -> Fetched? = ::fetch): Int {
        val changed = LiveSwap.refresh(LnktreePage(pageId, url), config, s, fetch)
        android.util.Log.i("CloudMeWeb", "LIVE_CHECK page=$pageId changed=$changed ${s.report(pageId, url).line()}")
        if (changed > 0 && config.cacheThenLive) swapListeners[pageId]?.invoke(changed)
        return changed
    }

    private fun revalidate(ctx: Context, s: LnktreeCacheStore, pageId: String, url: String, pageUrl: String, user: Boolean = false) {
        if (!refreshing.add("$pageId $url")) return
        background.execute {
            try {
                // #2028 the other strategies' background refresh goes through the one fetch path too (nothing on a metered network unless the user asked)
                val a = auto(ctx); val f: (String) -> Fetched? = { u -> if (user) a.userFetch(u, pageId) else a.fetch(u, pageId, "revalidate") }
                // #1947 the page itself: refetch it WITH its CSS/JS (completes an incomplete entry); a file: just that file
                if (CacheKey.normalize(url) == CacheKey.normalize(pageUrl)) {
                    checkLive(s, pageId, url, f)
                } else f(url)?.let { s.put(pageId, url, it) }
            }
            finally { refreshing.remove("$pageId $url"); if (CacheKey.normalize(url) == CacheKey.normalize(pageUrl)) swapPending.remove(pageId) }
        }
    }

    /** Hard refresh: deletes the cache files (scope from build.json), then empties the WebView's own cache. Call off the UI thread for the deletion. */
    fun hardRefresh(ctx: Context, pageId: String): Int = LnktreeResolver.hardRefresh(pageId, config, store(ctx))

    /** #1947 after a hard refresh the offline fallback is filled again in the background: the page and its CSS/JS are refetched from the network. */
    fun refill(ctx: Context, pageId: String, pageUrl: String) = if (config.cacheTtl) ttlBackground(ctx, store(ctx), pageId, pageUrl, pageUrl, user = true) else revalidate(ctx, store(ctx), pageId, pageUrl, pageUrl, user = true)
}

/** Background fill of the pages that have no valid entry; enqueued once per app start. */
class LnktreePrefetchWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    /**
     * #2039 one counted BackgroundNet run of lnktree-prefetch (or lnktree-refresh, the periodic re-check): both are declared never on
     * metered (build.json::background_network.jobs), so a run on a metered network moves nothing; the bytes the page-cache ledger
     * counts for the run are written to the BackgroundNet ledger (Configs > Cache & Data > Data use).
     */
    override suspend fun doWork(): Result {
        val job = if (LnktreePrefetchScheduler.JOB_REFRESH in tags) LnktreePrefetchScheduler.JOB_REFRESH else LnktreePrefetchScheduler.JOB_PREFETCH
        val s = BackgroundNet.open(applicationContext, job, userInitiated = false)
        var err: Throwable? = null
        val ledger = runCatching { LnktreeCache.auto(applicationContext).ledger }.getOrNull()
        val before = ledger?.spentToday() ?: 0L
        try {
            if (!s.admit.allowed) {
                android.util.Log.i("CloudMeWeb", "CACHE_PROGRESS done=0 job=$job skipped=bgnet:${s.admit.reason}")
                LnktreePrefetchScheduler.skipped()
                return Result.success()
            }
            return work()
        } catch (t: Throwable) {
            err = t
            throw t
        } finally {
            runCatching { s.count(((ledger?.spentToday() ?: 0L) - before).coerceAtLeast(0L), 0L); s.close(err) }
        }
    }

    private suspend fun work(): Result = withContext(Dispatchers.IO) {
        val cfg = LnktreeCache.config
        val store = LnktreeCache.store(applicationContext)
        val every = LnktreeCache.pages(applicationContext, cfg)
        // #2038 3a the load policy: a page set to Lazy load (or every page, under the app-wide Lazy load) is never filled in the background
        val all = LoadPolicy.current(applicationContext).background(every)
        // #2028 the job downloads through the one fetch path only: unmetered network, pages with no copy or past ttl_days, each page a declared number of times a day
        val auto = LnktreeCache.auto(applicationContext)
        val trigger = inputData.getString("trigger") ?: "start"
        auto.closedBy()?.let { why ->
            android.util.Log.i("CloudMeWeb", "CACHE_PROGRESS done=0 pages=${all.size} trigger=$trigger skipped=$why bytes_today=${auto.ledger.spentToday()}")
            LnktreePrefetchScheduler.skipped()
            return@withContext Result.success()
        }
        val before = auto.ledger.spentToday()
        if (cfg.cacheTtl) {
            // #1957 every page of every section: no copy -> fill, fresh and complete -> nothing, fresh and incomplete -> its missing files, older than ttl_days -> staged refetch
            val done = java.util.concurrent.atomic.AtomicInteger()
            android.util.Log.i("CloudMeWeb", "CACHE_PROGRESS done=0 pages=${all.size} trigger=$trigger")
            val out = auto.run(all, { p -> if (cfg.backgroundHarvest) RuntimeHarvest.urls(applicationContext, p, cfg.harvestTimeoutSeconds) else emptyList() }) { o ->
                android.util.Log.i("CloudMeWeb", o.line())
                if (o.action != TtlPrefetch.Action.SKIP && o.result != "gate-closed" && o.result != "attempted-today") auto.ledger.result(o.page, "${o.action.name.lowercase()} ${o.result} $trigger")
                android.util.Log.i("CloudMeWeb", "CACHE_PROGRESS done=${done.incrementAndGet()} pages=${all.size} ${store.report(o.page, all.first { it.id == o.page }.url).line()}")
            }
            LnktreeCache.logReport(applicationContext, every)
            android.util.Log.i("CloudMeWeb", "AUTO_FETCH_RUN trigger=$trigger bytes_run=${auto.ledger.spentToday() - before} bytes_today=${auto.ledger.spentToday()} fetches_today=${auto.ledger.fetchesToday()} loops_today=${auto.ledger.value("d.loops")} reused_today=${auto.ledger.value("d.reused")} stopped=${auto.closedBy() ?: "no"}")
            return@withContext if (out.none { it.result == "failed" || it.result == "partial" || it.result == "kept-old" } || runAttemptCount >= 2) Result.success() else Result.retry()
        }
        // #1951 every page of every section, and every run re-checks the pages already stored (changed files are replaced)
        val todo = PrefetchPlanner.plan(all, cfg, store, refreshAll = !cfg.backgroundEnabled)   // #2028 under a background declaration only missing and stale pages are planned
        val failed = LnktreePrefetch.run(todo, cfg.forBackground(), store) { auto.fetch(it, null, trigger) }
        LnktreeCache.logReport(applicationContext, every)
        if (failed.isEmpty() || runAttemptCount >= 2) Result.success() else Result.retry()
    }
}

object LnktreePrefetchScheduler {
    const val UNIQUE = "lnktree-prefetch"
    /** #2039 the BackgroundNet jobs (build.json::background_network.jobs): the start-up / update fill and the periodic re-check. */
    const val JOB_PREFETCH = "lnktree-prefetch"
    const val JOB_REFRESH = "lnktree-refresh"

    /** #2039 the stricter of the page-cache declaration's network and the job's BackgroundNet rule (never on metered = UNMETERED). */
    fun withBackgroundNet(net: NetworkType, jobId: String): NetworkType =
        if (net == NetworkType.UNMETERED || BackgroundNet.unmeteredOnly(jobId)) NetworkType.UNMETERED else net
    const val SITE_STORAGE_DELAY_MS = 20_000L

    /** #2038 3a the background job, one-off and periodic, is stopped (a running fill ends at its next request). */
    fun cancel(ctx: Context) { val wm = WorkManager.getInstance(ctx.applicationContext); wm.cancelUniqueWork(UNIQUE); wm.cancelUniqueWork(UNIQUE + "-periodic") }

    /**
     * #1951 the start-up job runs once per APP start (process), not once per activity creation: a deep link, a launcher shortcut or a configuration change
     * recreates MainActivity, and each recreation re-enqueued the finished job, which re-planned all 61 pages over the whole 1.3 GB store (and spent the
     * pages' attempts_per_page_per_day) while the page just opened was painting (walk 48999539495: warm opens 1.6-5.1 s).
     */
    private val startedInProcess = java.util.concurrent.atomic.AtomicBoolean(false)
    fun scheduleOnStart(ctx: Context) { if (startedInProcess.compareAndSet(false, true) || startSkipped.getAndSet(false)) schedule(ctx) }
    /** #1951 a start-up run the gate skipped (low storage, metered, BackgroundNet) did nothing: the next activity creation of the process enqueues it again. */
    private val startSkipped = java.util.concurrent.atomic.AtomicBoolean(false)
    fun skipped() = startSkipped.set(true)

    /** Never blocks start-up: enqueueing is all that happens here, the planning and the downloads run in the worker. */
    fun schedule(ctx: Context, trigger: String = "start") {
        val cfg = LnktreeCache.config
        if (!cfg.enabled || !cfg.prefetchEnabled) return
        LnktreeSw.install(ctx)
        // #2028 site storage counts as cache: an origin over its declared cap is cleared, a while after start so it never competes with the first page
        if (trigger == "start" && cfg.siteStorageMaxBytes > 0) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ SiteStorage.enforce(cfg) }, SITE_STORAGE_DELAY_MS)
        // #2038 E the WebView's own HTTP cache holds a second copy of what the page cache stores: over its declared cap it is cleared, after the first page too
        if (trigger == "start" && cfg.webHttpCacheMaxBytes > 0) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ WebHttpCache.enforce(ctx, cfg.webHttpCacheMaxBytes) }, SITE_STORAGE_DELAY_MS)
        if (!cfg.backgroundEnabled) return   // #2028 no background declaration = no background job
        // #2038 3a under Lazy load (no page set to Prefetch on Wi-Fi) there is no background job: one left from before is cancelled
        if (!LoadPolicy.current(ctx).anyBackground) { cancel(ctx); return }
        // #2028 the job waits for an unmetered network (WorkManager's own constraint); the fetch path asks ConnectivityManager again before every request
        val net = if (cfg.prefetchNetwork == "unmetered" || cfg.backgroundUnmeteredOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val req = OneTimeWorkRequestBuilder<LnktreePrefetchWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(withBackgroundNet(net, JOB_PREFETCH)).build())
            .setInputData(androidx.work.workDataOf("trigger" to trigger))
            .setInitialDelay(cfg.prefetchStartDelaySeconds.toLong(), java.util.concurrent.TimeUnit.SECONDS).build()
        // #1957 EVERY app start (and an app update) runs the job: a finished one is replaced, a running one is kept
        WorkManager.getInstance(ctx.applicationContext).enqueueUniqueWork(UNIQUE, if (trigger == "update") ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, req)
        // #1957 refresh_hours 0: no periodic re-check (the ttl_days rule at startup replaces it); one left from an earlier version is cancelled
        if (cfg.prefetchRefreshHours == 0) WorkManager.getInstance(ctx.applicationContext).cancelUniqueWork(UNIQUE + "-periodic")
        // #1951 and again every prefetch.refresh_hours, so a changed live page is stored before it is opened
        if (cfg.prefetchRefreshHours > 0) WorkManager.getInstance(ctx.applicationContext).enqueueUniquePeriodicWork(UNIQUE + "-periodic", androidx.work.ExistingPeriodicWorkPolicy.KEEP,
            androidx.work.PeriodicWorkRequestBuilder<LnktreePrefetchWorker>(cfg.prefetchRefreshHours.toLong(), java.util.concurrent.TimeUnit.HOURS)
                .addTag(JOB_REFRESH)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(withBackgroundNet(net, JOB_REFRESH)).build()).build())
    }
}

/** #1957 an app update starts the startup job at once (the new version's cache_version and pages apply before the app is opened). */
class LnktreeUpdateReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: android.content.Intent) {
        if (intent.action == android.content.Intent.ACTION_MY_PACKAGE_REPLACED) LnktreePrefetchScheduler.schedule(ctx, "update")
    }
}

/**
 * #2028 the network as ConnectivityManager reports it, never a guess: UNMETERED only when the active network carries NET_CAPABILITY_NOT_METERED
 * (a Wi-Fi marked metered, a phone hotspot and mobile data do not) and Android does not call it metered. No network, or any doubt, is metered.
 */
object NetState {
    fun unmetered(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        NetRule.unmetered(caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED), cm.isActiveNetworkMetered)
    }.getOrDefault(false)

    /** "wifi", "mobile" or "other": the transport the ledger counts a download under. */
    fun kind(ctx: Context): String = runCatching {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java) ?: return "other"
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return "other") ?: return "other"
        when {
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            else -> "other"
        }
    }.getOrDefault("other")
}

/** #1957 the site service workers inside Cloud Me (SwPolicy): blocked per WebView, answered from the app cache when one runs anyway. */
object LnktreeSw {
    @Volatile private var installed = false
    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        runCatching {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.SERVICE_WORKER_BASIC_USAGE) &&
                androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)) {
                androidx.webkit.ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : androidx.webkit.ServiceWorkerClientCompat() {
                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                        val r = SwPolicy.serve(request.url.toString(), request.method, LnktreeCache.config, LnktreeCache.store(app))
                        android.util.Log.i("CloudMeWeb", "SW_REQUEST url=${request.url} source=${r?.source ?: "sw-network"}")
                        return InterceptGuard.reply(r, false)?.let { WebResourceResponse(it.mime, it.encoding, it.status, it.reason, it.headers, it.body) }   // #2085
                    }
                })
            }
        }.onFailure { android.util.Log.w("CloudMeWeb", "SW_CLIENT unavailable ${it.message}") }
    }

    /** Adds the document-start block to [view] for [pageUrl]'s origin (once per WebView). */
    fun block(view: WebView, pageUrl: String) {
        install(view.context)
        runCatching {
            val o = java.net.URI(pageUrl).let { "${it.scheme}://${it.host}" + if (it.port != -1) ":${it.port}" else "" }
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(view, SwPolicy.BLOCK_JS, setOf(o))
            }
        }.onFailure { android.util.Log.w("CloudMeWeb", "SW_BLOCK unavailable ${it.message}") }
    }
}

/**
 * #1957 the runtime pass: the page is loaded in an OFFSCREEN WebView (1080x2400, never attached), scrolled to its end so lazy images load,
 * and every URL it requested is returned (shouldInterceptRequest, plus performance entries, images and CSS backgrounds read by JS):
 * what the page's scripts load at run time and no static scan can see. Blocking, called off the main thread; [timeoutS] bounds it.
 */
object RuntimeHarvest {
    private const val COLLECT_JS = "(function(){var u={};function a(x){if(x&&/^https?:/.test(x))u[x]=1}" +
        "performance.getEntriesByType('resource').forEach(function(e){a(e.name)});" +
        "for(var i=0;i<document.images.length;i++){a(document.images[i].currentSrc||document.images[i].src)}" +
        "document.querySelectorAll('*').forEach(function(el){var b=getComputedStyle(el).backgroundImage;if(b&&b!='none'){(b.match(/url\\([\"']?([^\"')]+)/g)||[]).forEach(function(m){a(m.replace(/^url\\([\"']?/,''))})}});" +
        "document.querySelectorAll('video[poster],video source,video[src],source[srcset]').forEach(function(el){a(el.poster);a(el.src);a(el.getAttribute('srcset')&&el.getAttribute('srcset').split(' ')[0])});" +
        "return JSON.stringify(Object.keys(u))})()"
    private const val SCROLL_JS = "(function(){var y=0,h=function(){return document.documentElement.scrollHeight};var t=setInterval(function(){y+=900;window.scrollTo(0,y);if(y>h()){clearInterval(t);window.scrollTo(0,0)}},120)})()"

    /** #1957 the pass needs URLs, not pixels: no WebGL in the hidden view (many 3D canvases in parallel offscreen WebViews crashed the emulator's GPU renderer and took the device down). */
    const val NO_WEBGL_JS = "(function(){var g=HTMLCanvasElement.prototype.getContext;HTMLCanvasElement.prototype.getContext=function(t){if(/webgl/i.test(String(t)))return null;return g.apply(this,arguments)}})();"
    private val one = Any()

    /** One page at a time (the job runs pages in parallel; only one hidden WebView exists at once). */
    fun urls(ctx: Context, p: LnktreePage, timeoutS: Int): Collection<String> = synchronized(one) { urlsOne(ctx, p, timeoutS) }

    private fun urlsOne(ctx: Context, p: LnktreePage, timeoutS: Int): Collection<String> {
        if (timeoutS <= 0) return emptyList()
        // #1957 isolation switch for the emulator walk (root only: the walk writes this file into the app's private files dir)
        if (java.io.File(ctx.filesDir, "walk-no-harvest").exists()) { android.util.Log.i("CloudMeWeb", "CACHE_HARVEST page=${p.id} urls=0 off=walk-switch"); return emptyList() }
        val seen = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val done = java.util.concurrent.CountDownLatch(1)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        var wv: WebView? = null
        main.post {
            runCatching {
                val w = com.diegonmarcos.cloudlib.web.CloudWeb.create(ctx.applicationContext, com.diegonmarcos.cloudlib.web.WebProfile.APP_PAGE); wv = w
                LnktreeSw.block(w, p.url)
                if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    androidx.webkit.WebViewCompat.addDocumentStartJavaScript(w, NO_WEBGL_JS, setOf("*"))
                }
                w.measure(android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY))
                w.layout(0, 0, 1080, 2400)
                w.webViewClient = object : android.webkit.WebViewClient() {
                    // #2035 nobody looks at this WebView: a link that is not a web page is dropped, and it never starts an app (ExternalLinks)
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = ExternalLinks.blockInBackground(request?.url?.toString())
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        if (request?.method == "GET") request.url?.toString()?.takeIf { it.startsWith("http") }?.let { seen += it }   // #1957 GET only: a beacon or POST is not a file of the page
                        return null
                    }
                    override fun onPageFinished(view: WebView?, url: String?) {
                        view?.evaluateJavascript(SCROLL_JS, null)
                        view?.postDelayed({ view.evaluateJavascript(COLLECT_JS) { r ->
                            runCatching { val a = org.json.JSONArray(org.json.JSONTokener(r).nextValue() as String); for (i in 0 until a.length()) seen += a.getString(i) }
                            done.countDown()
                        } }, (timeoutS * 1000L / 2).coerceAtLeast(3000))
                    }
                }
                w.loadUrl(p.url)
            }.onFailure { done.countDown() }
        }
        done.await(timeoutS.toLong(), java.util.concurrent.TimeUnit.SECONDS)
        main.post { wv?.let { it.stopLoading(); it.destroy() } }
        val out = seen.filter { it.startsWith("https://") && CacheKey.normalize(it) != CacheKey.normalize(p.url) && !it.contains("/script-service-worker.js") }
        android.util.Log.i("CloudMeWeb", "CACHE_HARVEST page=${p.id} urls=${out.size}")
        return out
    }
}

/** Activity-scoped: the WebViews of the pages seen so far (bounded LRU) and the scroll state of the native ones. */
class LnktreeHolder(max: Int) {
    private val webs = LruHolder<WebView>(max) { _, w -> w.stopLoading(); w.destroy() }
    private val lists = HashMap<String, LazyListState>()
    /** #2085 the kept WebViews (by URL) whose last main-frame load failed: shown again, they load the page again instead of keeping the error page. */
    val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun web(key: String, create: () -> WebView): WebView = webs.getOrPut(key, create)
    fun peek(key: String): WebView? = webs.get(key)
    /** Drops the entry WITHOUT destroying it (its AndroidView's onRelease does that). */
    fun forget(key: String) { webs.remove(key) }
    fun list(key: String): LazyListState = lists.getOrPut(key) { LazyListState() }
    fun destroy() { webs.clear(); lists.clear() }
}

val LocalLnktreeHolder = androidx.compose.runtime.staticCompositionLocalOf<LnktreeHolder?> { null }
