package com.diegonmarcos.cloudbrowser.offline

import android.app.Activity
import android.content.Context
import android.webkit.WebResourceRequest
import com.diegonmarcos.cloudbrowser.BuildConfig
import com.diegonmarcos.cloudlib.web.MirrorScope
import com.diegonmarcos.cloudlib.web.PinnedSites
import com.diegonmarcos.cloudlib.web.SiteCache
import com.diegonmarcos.cloudlib.web.SiteMirrorRunner
import com.diegonmarcos.cloudlib.web.SiteMirrorStore
import com.diegonmarcos.cloudlib.web.SiteMirrorBackgroundNet
import com.diegonmarcos.superapp.core.BackgroundNet
import com.diegonmarcos.superapp.browser.BrowserHostHooks

/**
 * #1518 Cloud-Browser's own offline copy (the web-core SiteCache, the same one Galaxy uses): a pinned site is served
 * cache-first and never expires, only Refresh refetches; the sites pinned from the start are build.json::pin_offline.
 * The page menu pins (pin_site) and downloads the whole site (download_site); the rules are web-core's, JVM-tested.
 */
object SiteOffline {
    private val declared: List<String> by lazy { BuildConfig.PIN_OFFLINE.split(',').filter { it.isNotBlank() } }
    @Volatile private var memo: List<String>? = null

    fun pinned(ctx: Context): List<String> = memo ?: SiteMirrorStore.pinned(ctx, declared).also { memo = it }

    fun setPinned(ctx: Context, list: List<String>) { memo = list; SiteMirrorStore.setPinned(ctx, list) }

    /** Wires the shared host to the offline copy: serving, the two menu actions and the fact behind the pin toggle. */
    fun install(ctx: Context) {
        val app = ctx.applicationContext
        // #2039 the pinned copy's recorder and the whole-site download go through libs:core BackgroundNet (admit + bytes ledger)
        SiteMirrorStore.backgroundNet = BrowserSiteMirrorNet
        // #2039 on a metered network the copy answers only what it holds and records nothing (no second fetch of a live page)
        BrowserHostHooks.intercept = { req -> if (handToCopy(app, req)) SiteMirrorStore.intercept(app, pinned(app), req) else null }
        BrowserHostHooks.fact = { id, url -> id == "site_pinned" && PinnedSites.isPinned(pinned(app), PinnedSites.keyOf(url)) }
        BrowserHostHooks.action = { id, url ->
            val key = PinnedSites.keyOf(url)
            val start = MirrorScope.origin(url)?.let { "$it/" } ?: url
            when (id) {
                "pin_site" ->
                    if (PinnedSites.isPinned(pinned(app), key)) {
                        setPinned(app, PinnedSites.unpin(pinned(app), key)); "Unpinned $key (the copy stays until deleted)"
                    } else {
                        setPinned(app, PinnedSites.pin(pinned(app), key))
                        // unattended: waits for the charger and Wi-Fi, no polling
                        SiteMirrorRunner.of(app).download(start, userTap = false)
                        "Pinned $key: served from its offline copy; the full copy downloads on the charger and Wi-Fi"
                    }
                "download_site" -> {
                    setPinned(app, PinnedSites.pin(pinned(app), key))
                    SiteMirrorRunner.of(app).download(start, userTap = true)
                    "Downloading $key (progress: Domains > Files Cached)"
                }
                else -> null
            }
        }
    }

    /** #2039 [PinNetRule]: unmetered = every request of a pinned site goes to the copy; metered = only an address the copy holds. */
    private fun handToCopy(app: Context, req: WebResourceRequest): Boolean {
        if (!PinNetRule.metered(app)) return true
        val u = req.url
        val host = MirrorScope.hostKey(u.host.orEmpty())
        if (!PinnedSites.isPinned(pinned(app), host)) return true   // not a pinned site: the copy does nothing with it anyway
        val stored = runCatching { SiteMirrorStore.cache(app).lookup(host, SiteCache.normalise(u.toString())) != null }.getOrDefault(false)
        return PinNetRule.handToCopy(metered = true, stored = stored)
    }

    /** The default pins that hold no copy yet get their full download queued, unattended (charger and Wi-Fi). */
    fun seedDeclared(ctx: Context) {
        val app = ctx.applicationContext
        val cache = SiteMirrorStore.cache(app)
        Thread {
            declared.map { PinnedSites.keyOf(it) }.firstOrNull { cache.stats(it).files == 0 && PinnedSites.isPinned(pinned(app), it) }
                ?.let { SiteMirrorRunner.of(app).download("https://$it/", userTap = false) }
        }.start()
    }
}

/**
 * #2039 Cloud Browser's install of web-core's [SiteMirrorBackgroundNet] seam: [admit] is libs:core BackgroundNet.admit (the job's
 * declaration in libs/core/bgnet-jobs.json on the active network; a refusal is a ledger row), [count] writes the bytes through a
 * count-only BackgroundNet engine per job (attributed to the network they moved on).
 */
object BrowserSiteMirrorNet : SiteMirrorBackgroundNet {
    private class Meter(val engine: com.diegonmarcos.superapp.core.BackgroundNetEngine) {
        val total = java.util.concurrent.atomic.AtomicLong(0)
        val flushedAt = java.util.concurrent.atomic.AtomicLong(0)
        init { engine.report(0, 0) }
    }
    private val meters = java.util.concurrent.ConcurrentHashMap<String, Meter>()

    override fun admit(ctx: Context, jobId: String, userInitiated: Boolean): Boolean =
        BackgroundNet.admit(ctx, jobId, userInitiated).allowed

    override fun count(ctx: Context, jobId: String, bytes: Long) {
        if (bytes <= 0) return
        val m = meters.getOrPut(jobId) { Meter(BackgroundNet.engine(ctx, jobId)) }
        val now = m.total.addAndGet(bytes)
        m.engine.report(now, 0)
        // the engine writes once a minute by itself; a crawl also writes every MB so a killed process loses little
        val last = m.flushedAt.get()
        if (now - last >= BackgroundNet.MB && m.flushedAt.compareAndSet(last, now)) m.engine.flush()
    }
}
