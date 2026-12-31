package com.diegonmarcos.cgomniverse.ui

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.diegonmarcos.cgomniverse.RenderProbe
import com.diegonmarcos.cgomniverse.WorldStore
import com.diegonmarcos.cgomniverse.WorldSync
import com.diegonmarcos.cloudlib.web.PinLog
import com.diegonmarcos.cloudlib.web.PinPolicy
import com.diegonmarcos.superapp.core.BackgroundNet
import java.io.File

/**
 * Pin offline: a pinned world's same-origin GETs the copy holds are served cache-first from [SiteCache] (never expiring, server
 * cache headers ignored); what it does not hold is loaded by the WebView itself and stored in the background, so the whole site
 * accrues as it loads and runs (lazy chunks included). Only an explicit refresh ([refresh] true) refetches; a failed refetch
 * keeps the old copy. The default pins are declared in build.json::pin_offline (floor796); the per-world toggle is remembered on
 * the device.
 *
 * #1662 a document (main frame, or any request that accepts text/html) is network-first: the live copy is shown and stored,
 * and the pinned copy is served only when the network fails. A never-expiring document named a JS bundle the site had since
 * replaced (front.<hash>.js), so its 4 fetches failed (static / cdn / cdn3 / origin) and the scene never started: flat #444,
 * 0 images, 0 videos. Hashed assets stay cache-first. Every URL the intercept answered is recorded, so diagnostics can say
 * whether a failed request was served by the pinned copy.
 *
 * #1711 the pinned copy never stands between the live page and the network (web-core [PinPolicy]). Until then every request
 * the copy could not answer, and every document, was fetched by the app inside the WebView's request with a second HTTP
 * client; floor796's first data request (data/matrix.json?r=<random>) is a new address on every load, so it could never be in
 * the copy and the scene waited on that client: no answer = the top bar over a flat #101010 page, 0 canvases, 0 failed
 * requests. Such a request now goes straight to the WebView's own network stack. When the live document does not arrive
 * (offline, or the site not answering within [PinPolicy.LIVE_WAIT_MS]) Galaxy shows the world from its pinned copy: the stored
 * document, and for an address whose query was never stored the newest stored answer of that path. The same when the live
 * document arrived but the page started no scene within [SCENE_WAIT_MS] ([sceneOverdue]): a data request the network leaves
 * unanswered looks exactly like that.
 */
object Pinned {
    /** #2510 the app's one offline store ([WorldStore]). */
    fun root(ctx: Context): File = File(ctx.applicationContext.filesDir, "worlds")

    fun store(ctx: Context): WorldStore {
        val app = ctx.applicationContext
        return WorldStore(
            root(app),
            cookiesOf = { runCatching { CookieManager.getInstance().getCookie(it) }.getOrNull() },
            setCookie = { url, v -> runCatching { CookieManager.getInstance().setCookie(url, v) } },
            mayRefresh = { BackgroundNet.admit(app, WorldSync.JOB_REFRESH, false).allowed },
        )
    }

    fun online(ctx: Context): Boolean = BackgroundNet.network(ctx) != BackgroundNet.Net.NONE

    /**
     * #2510 every request of a world goes through the store: answered from it first and refreshed behind, or fetched once and
     * stored. null = the WebView's own network stack takes it. [fromCopy] = this load is shown from the stored copy (the live
     * site did not answer), so nothing waits on the network for what the copy holds under any query.
     */
    fun intercept(ctx: Context, worldId: String, req: WebResourceRequest, refresh: Boolean, fromCopy: Boolean = false): WebResourceResponse? {
        val url = req.url.toString()
        val a = runCatching {
            store(ctx).answer(worldId, WorldStore.Request(url, req.method, req.requestHeaders.orEmpty(), req.isForMainFrame),
                online = source(fromCopy) == PinPolicy.Source.LIVE && online(ctx), refresh = refresh)
        }.getOrNull() ?: return null
        if (a.fromStore) served(url)
        // a WebResourceResponse needs a reason phrase; the status is never a redirect (the store follows them)
        return WebResourceResponse(a.mime, a.encoding, a.status, if (a.status == 206) "Partial Content" else if (a.status < 400) "OK" else "Error", a.headers, a.body)
    }

    /** #1711 where this load's answers come from: the live site (documents and anything not stored go to the network), or the pinned copy. */
    fun source(fromCopy: Boolean): PinPolicy.Source = if (fromCopy) PinPolicy.Source.COPY else PinPolicy.Source.LIVE

    /**
     * #1694 what the pinned copy may answer: only the pinned host itself (a CDN host such as static.floor796.com always goes to
     * the network), and never a media stream. A media element asks with Range (bytes=N-) and Accept-Encoding identity, aborts and
     * re-asks at new offsets as it seeks; the network answers those with 206 itself, so the intercept never stands in the way.
     */
    fun handles(reqHost: String?, host: String, range: String?, acceptEncoding: String?): Boolean =
        reqHost != null && reqHost == host && range == null && !acceptEncoding.orEmpty().trim().startsWith("identity", true)

    /** #1662 documents are network-first (the pinned copy only when the live page does not arrive); what the copy holds of everything else is cache-first. */
    fun networkFirst(mainFrame: Boolean, accept: String?): Boolean = PinPolicy.isDocument(mainFrame, accept)

    /**
     * #1711 the pinned copy holds the document Galaxy loads for [launchUrl], so the world can be shown from it when the live
     * page does not arrive. Reads the disk: call it off the main thread.
     */
    fun hasDocument(ctx: Context, worldId: String, launchUrl: String): Boolean =
        runCatching { store(ctx).holds(worldId, PinPolicy.documentKey(launchUrl)) }.getOrDefault(false)

    /**
     * #1711 the page the view holds ([current] = WebView.getUrl(): the page shown, or the one being loaded) is the world's own
     * document, so its pinned copy may take its place; nothing yet (null, blank) counts as the world's own. A page the user
     * went to through a link inside the world is left alone.
     */
    fun ownDocument(current: String?, launchUrl: String): Boolean =
        current.isNullOrBlank() || current == "about:blank" || PinPolicy.documentKey(current) == PinPolicy.documentKey(launchUrl)

    /** #1711 how long a pinned world's live page may stay without a scene after its document arrived before its pinned copy is shown instead. */
    const val SCENE_WAIT_MS = 45_000L

    /**
     * #1711 the live document arrived but the page never started its scene: what the phone showed for floor796 (its top bar
     * over a flat page, 0 canvases, 0 videos) while its first data request had no answer. The pinned copy is then shown instead
     * and answers that request itself. [sinceDocumentMs] = since the live document arrived; [rendered] = the screen has shown
     * the world in this load; [page] = what the page answered to the render check (null = it did not answer: nothing is
     * concluded). A scene is [RenderProbe.Page.hasScene]: a canvas or a video in the document, or a GPU canvas attached anywhere
     * (a closed shadow root). Contexts alone are not a scene: a page, and this app's own capability check, create them on
     * throwaway canvases long before there is one (measured on the emulator while floor796 waits: 1 WebGL and 4 2D contexts).
     */
    fun sceneOverdue(sinceDocumentMs: Long, rendered: Boolean, page: RenderProbe.Page?): Boolean =
        !rendered && page != null && !page.hasScene && sinceDocumentMs >= SCENE_WAIT_MS

    /** #1711 the diagnostics line under "Failed requests": what pin offline does for this load, in words. */
    fun status(pinned: Boolean, fromCopy: Boolean, why: String): String = when {
        !pinned -> "off"
        fromCopy -> "on, showing the pinned copy (" + why.ifEmpty { "the live site did not answer" } + "); Reload asks the live site again"
        else -> "on (served from this device first and refreshed in the background; what the copy does not hold is fetched once and stored)"
    }

    /** #1711 what the intercept did with this world's latest requests (web-core [PinLog]), oldest first. */
    fun log(host: String, last: Int = 40): List<String> = PinLog.of(host).takeLast(last).map { it.line() }

    /** `12 served from the copy, 3 left to the network, 3 stored` for this world's logged requests. */
    fun logSummary(host: String): String = PinLog.summary(PinLog.of(host))

    private val servedUrls = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    fun served(url: String) { if (servedUrls.size > 2000) servedUrls.clear(); servedUrls += url }
    fun wasServed(url: String): Boolean = url in servedUrls
}
