package com.diegonmarcos.superapp.launcher

import com.diegonmarcos.cloudlib.web.CloudChromeClient
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.cloudlib.webengine.ErrorPages
import com.diegonmarcos.cloudlib.webengine.NamedProfiles
import com.diegonmarcos.cloudlib.webengine.OfflineFallback
import com.diegonmarcos.cloudlib.webengine.ServiceWorkers
import com.diegonmarcos.cloudlib.webengine.WebAppPolicy
import com.diegonmarcos.cloudlib.webengine.WebAppsRuntime
import com.diegonmarcos.cloudlib.webengine.WebDownloads
import com.diegonmarcos.cloudlib.webengine.WebNotifications
import com.diegonmarcos.superapp.perms.PermsNeeds
import com.diegonmarcos.superapp.perms.PermsLink
import android.os.Bundle
import android.view.View
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.ui.LauncherPalette
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * THE embedded browser. Two ways in, one implementation:
 *
 *  • a section page that IS a web page — declare `url` on the page in
 *    build.json and [SectionPages.factoryFor] renders it here instead of
 *    needing a Kotlin screen (Cloud ▸ Linktree, Projects ▸ C3);
 *  • any plain http(s) target in the tile/action grammar — MySocials,
 *    PM Boards, an RSS item — routed here by ShellActivity.launchUri.
 *
 * Cloud ▸ Linktree is the reason it exists: the linktree is already a
 * maintained site, and porting it to tiles meant keeping two copies of the
 * same link list in step forever. One field in build.json is the whole
 * integration; the same fragment then costs nothing to reuse for every
 * other plain web URL, which is why launchUri opens it rather than
 * shipping the user out to a browser app.
 *
 * Deliberately chrome-less apart from Back: no address bar, no tabs. This
 * is a page of the app that happens to be rendered from the web — a real
 * browsing session is what ac_cloud-browser (extapp:cloud-browser) is for.
 *
 * Compose since #773: the WebView is hosted in an AndroidView (a WebView has no Compose equivalent) and the Back
 * control is a composable floating over it.
 */
class WebPageFragment : KitComposeFragment(), BackHandler {

    private var web: WebView? = null

    /** Disabled until the WebView actually has history, so a back press on
     *  the first page falls through to the FragmentManager and pops this
     *  page like every other one — which IS "close the browser". Keeping it
     *  enabled with an internal close call would have to re-implement the
     *  pop the dispatcher already does. */
    private val backToPreviousPage = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            stepBack()
        }
    }

    /** The shell's page-level Back contract (BackHandler), so the top-right Back arrow and the system Back both walk the embedded
     *  page's own history first, for every WebView page (Cloud > WebApps, Linktree, any http(s) tile). At the start page it
     *  returns false and the shell does its normal pop / go-up. */
    override fun tryHandleBack(): Boolean = stepBack()

    /** One step back in the WebView's history; false when it is at its start page. */
    internal fun stepBack(): Boolean {
        val w = web ?: return false
        if (!w.canGoBack()) return false
        w.goBack()
        return true
    }

    override fun palette() = LauncherPalette.kit(requireContext())

    /** A WebView scrolls as a View and the shell's View driver already sees it; no Compose scroll wrapper around it. */
    override val reportsScroll: Boolean get() = false

    /** The page this fragment is for, and the last time a load was started (so a resume right after the first load is no second load). */
    private val declaredUrl: String get() = arguments?.getString(ARG_URL).orEmpty()
    internal var lastLoadAt = 0L
    /** The reader (not [loadFresh]) started a navigation away from the declared page; cleared whenever the declared page is loaded again. */
    internal var userNavigated = false
    /** The page that failed, so a pull or a re-entry reloads IT and not the error page that replaced it. */
    private var failed: String? = null

    /** #2148: the url whose cached copy was already tried after a network failure, and the time the offline copy was first served (0 = online). */
    private var cacheTried: String? = null
    internal var offlineSince = 0L
    private var netRetry = 0

    /** How the last entry loaded the page: "load" (loadUrl, document revalidated) or "reload" (reload()). Read by tests. */
    internal var lastEntry: String = ""

    /**
     * Load [target] fresh on every ENTRY into the page (first show, tab re-selected, back to it, the app coming back to it), so it
     * never shows a stale view, but revalidate ONLY THE MAIN DOCUMENT. Subresources (the linktree's ~80 icons and images) come from
     * the HTTP cache as usual.
     *
     * Never LOAD_NO_CACHE: that applies to every subresource too, so each entry refetched every icon. Together with the edge's per-IP
     * rate limit that 429'd random icons, which showed as broken "?" images (2026-10-17). Now:
     *  • the page already showing [target] → reload(), which revalidates the document (a 304 when unchanged) under LOAD_DEFAULT;
     *  • anything else → loadUrl with `Cache-Control: no-cache`, a header Chromium sends on the main-frame request only.
     */
    private fun loadFresh(w: WebView, target: String) {
        lastLoadAt = android.os.SystemClock.elapsedRealtime()
        userNavigated = false
        cacheTried = null
        netRetry = 0
        report("probe loadFresh target=$target w.url=${w.url} canGoBack=${w.canGoBack()} progress=${w.progress}")
        w.settings.cacheMode = WebSettings.LOAD_DEFAULT
        if (w.url == target) {
            lastEntry = "reload"
            w.reload()
        } else {
            lastEntry = "load"
            w.loadUrl(target, REVALIDATE_DOCUMENT)
        }
    }

    override fun onResume() {
        super.onResume()
        // Re-entry: the WebView is already there (the page was left and is back). The first show loads from the factory below, and
        // a resume that lands right behind it must not load twice.
        val w = web ?: return
        if (android.os.SystemClock.elapsedRealtime() - lastLoadAt < REENTRY_DEBOUNCE_MS) return
        // The reader went deeper into the site (an app page, then a dialog or another app took focus): coming back must not
        // throw that position away and reload the start page under them; Back still walks the history.
        if (w.canGoBack()) return
        // The reader tapped a link and a dialog paused the page before it committed: reloading the declared URL now would override
        // it. Keyed on the navigation being the reader's own, NOT on load progress, so a stalled first load still recovers here.
        report("probe onResume w.url=${w.url} canGoBack=${w.canGoBack()} progress=${w.progress} userNavigated=$userNavigated")
        if (userNavigated) return
        loadFresh(w, failed ?: declaredUrl.ifBlank { return })
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backToPreviousPage)
    }

    @Composable
    override fun Content() {
        val url = arguments?.getString(ARG_URL).orEmpty()
        val p = LocalKitPalette.current
        // A page declared with `embed=1` is a site that knows it is drawn INSIDE the SuperApp (the cloud-mobile replica): it
        // is told so by the query AND by a user-agent marker, and it is a tab pane, so it carries no floating Back control
        // (the system Back steps through its history) and fills exactly the pane it is given.
        val embed = isEmbed(url)
        var refreshing by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxSize()) {
            PullDownToRefresh(modifier = Modifier.fillMaxSize(), refreshing = refreshing, onRefresh = {
                refreshing = true
                val w = web
                val retry = failed
                failed = null
                if (w == null) refreshing = false
                else loadFresh(w, retry ?: w.url?.takeIf { it.startsWith("http") } ?: declaredUrl)
            }) {
            AndroidView(
                modifier = Modifier.fillMaxSize().testTag(TAG_WEB),
                factory = { ctx ->
                    // #2359 a fleet web app lives in the SuperApp's own `webapps` profile (bound before anything loads).
                    val profile = WebAppPolicy.profileFor(url)
                    CloudWeb.create(ctx, WebProfile.APP_PAGE, prepare = { NamedProfiles.bind(it, profile) }).apply {
                        ServiceWorkers.configure(profile)
                        WebDownloads.attach(this, profile)
                        // #2457 a web app's Notification API (Cloud Chat), for the page's own https origin
                        val page = android.net.Uri.parse(url)
                        if (page.scheme == "https") WebNotifications.attach(this, setOf("https://${page.authority}")) {
                            activity?.let { PermsLink.open(it, "notifications", PermsNeeds.idsFor(it, listOf(android.Manifest.permission.POST_NOTIFICATIONS))) }
                        }
                        // MATCH_PARENT, not the WRAP_CONTENT AndroidView hands its child: a WebView whose height is WRAP_CONTENT
                        // forces a ZERO layout height in the renderer (so content can size the view). The page then sees
                        // 100%/100vh/100dvh = 0 px; cloud-mobile's shell is height:100dvh;overflow:hidden, so Cloud ▸ WebApps
                        // painted nothing at all (Android 16 emulator: innerHeight 362, <html> 0 px). WebPagesRenderTest guards it.
                        layoutParams = android.view.ViewGroup.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                        if (embed) CloudWeb.appendUserAgent(this, UA_MARKER)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        // Every console line of the page reaches logcat (tag WebPage) and [probe]: a page that renders blank on a
                        // phone is a JS error nobody can see without this.
                        webChromeClient = object : CloudChromeClient(activity) {
                            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                                report("console ${m.messageLevel()} ${m.sourceId()}:${m.lineNumber()} ${m.message()}")
                                return super.onConsoleMessage(m)
                            }
                        }
                        webViewClient = object : CloudWebClient(WebProfile.APP_PAGE) {
                            override fun onRecovered(dead: WebView, fresh: WebView?) { web = fresh }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                report("probe onPageStarted url=$url declared=$declaredUrl canGoBack=${view?.canGoBack()}")
                                if (!url.isNullOrBlank() && url != declaredUrl && url != failed) userNavigated = true
                            }

                            /** Test seam: serves fixture pages for gating emulator tests (null in production). */
                            override fun shouldInterceptRequest(view: WebView?, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? =
                                interceptor?.invoke(request) ?: super.shouldInterceptRequest(view, request)

                            override fun onPageFinished(view: WebView?, url: String?) {
                                backToPreviousPage.isEnabled = view?.canGoBack() == true
                                refreshing = false
                                // #2454 a web app just loaded: measure what it holds now
                                view?.let { WebAppsRuntime.pageLoaded(it.context, url) }
                                if (offlineSince > 0 && view != null && url?.startsWith("http") == true) {
                                    if (view.settings.cacheMode == WebSettings.LOAD_CACHE_ELSE_NETWORK) {
                                        // The cached copy is on screen: say so, and retry the network in the background.
                                        val t = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(offlineSince))
                                        view.evaluateJavascript(OfflineFallback.bannerScript(t), null)
                                        view.postDelayed({
                                            if (offlineSince > 0 && web === view) loadFresh(view, declaredUrl.ifBlank { url })
                                        }, OfflineFallback.RETRY_MS)
                                    } else offlineSince = 0L // a live load finished: back online, banner gone with the reloaded page
                                }
                            }

                            /** Also fires for in-page (history.pushState / hash) navigation, which onPageFinished does not. */
                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                backToPreviousPage.isEnabled = view?.canGoBack() == true
                            }

                            /** Same site stays in the page; any other http(s) link goes through the app's link rules
                             *  (fleet hosts open in the embedded browser, the rest in the system's), never inside this
                             *  pane where the user could not tell they had left the site. */
                            override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                                val target = request.url
                                report("probe shouldOverride target=$target main=${request.isForMainFrame} current=${view.url} canGoBack=${view.canGoBack()}")
                                if (!request.isForMainFrame) return false
                                // #2359 a link leaving a fleet web app goes to Cloud Browser, never another phone browser; without
                                // Cloud Browser it stays in this app.
                                if (WebAppPolicy.route(view.url ?: url, target.toString()) == WebAppPolicy.Route.CLOUD_BROWSER &&
                                    (target.scheme == "http" || target.scheme == "https")) {
                                    if (!WebAppPolicy.openInCloudBrowser(view.context, target.toString()))
                                        (activity as? com.diegonmarcos.superapp.ShellActivity)?.launchUri(target.toString())
                                    return true
                                }
                                if (!embed) return false
                                val scheme = target.scheme.orEmpty()
                                if (scheme != "http" && scheme != "https") return true
                                if (sameSite(url, target.toString())) { if (target.toString() != declaredUrl) userNavigated = true; return false }
                                (activity as? com.diegonmarcos.superapp.ShellActivity)?.launchUri(target.toString())
                                    ?: WebAppPolicy.openInCloudBrowser(view.context, target.toString())
                                return true
                            }

                            /**
                             * SAY SO when the page does not load. Every site embedded here
                             * is ours, and the ones that matter — Paca among them — are
                             * mesh-only: paca.diegonmarcos.com serves no certificate at the
                             * public edge and simply does not answer off the WireGuard
                             * mesh. The platform's reaction to that is a blank white view,
                             * which is indistinguishable from a feature that was never
                             * built, and this page IS the whole board.
                             *
                             * Main frame only: a failed favicon or analytics sub-request
                             * must not blank a page that rendered.
                             */
                            override fun onReceivedHttpError(
                                view: WebView, request: android.webkit.WebResourceRequest,
                                response: android.webkit.WebResourceResponse,
                            ) {
                                report("httpError ${response.statusCode} main=${request.isForMainFrame} ${request.url}")
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: android.webkit.WebResourceRequest,
                                error: android.webkit.WebResourceError,
                            ) {
                                report("error ${error.errorCode} ${error.description} main=${request.isForMainFrame} ${request.url}")
                                if (!request.isForMainFrame) return
                                refreshing = false
                                val target = request.url.toString()
                                OfflineFallback.retryDelayMs(error.errorCode, target, netRetry, cacheTried)?.let { delay ->
                                    // One missed lookup must not be a hard error: retry the network with backoff before any fallback.
                                    netRetry++
                                    view.postDelayed({
                                        if (web === view && cacheTried == null) {
                                            view.settings.cacheMode = WebSettings.LOAD_DEFAULT
                                            view.loadUrl(target, REVALIDATE_DOCUMENT)
                                        }
                                    }, delay)
                                    return
                                }
                                if (OfflineFallback.shouldServeCache(error.errorCode, target, cacheTried)) {
                                    // Network path failed (phone online elsewhere, DNS/tunnel not): serve the last good copy from the
                                    // WebView cache instead of the error page; onPageFinished adds the banner and schedules the retry.
                                    cacheTried = target
                                    if (offlineSince == 0L) offlineSince = System.currentTimeMillis()
                                    view.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                                    view.post { view.loadUrl(target) }
                                    return
                                }
                                offlineSince = 0L
                                view.settings.cacheMode = WebSettings.LOAD_DEFAULT
                                failed = request.url.toString()
                                val host = runCatching { java.net.URI(url).host }.getOrNull() ?: url
                                view.loadDataWithBaseURL(null, errorHtml(host, error.description?.toString()),
                                    "text/html", "utf-8", null)
                            }
                        }
                        web = this
                        if (url.isNotBlank()) {
                            if (profile == null) loadFresh(this, url)
                            else WebAppsRuntime.migrate(ctx) { if (web === this) loadFresh(this, url) }
                        }
                    }
                },
                onRelease = { it.stopLoading(); it.destroy(); if (web === it) web = null },
            )
            }
            // The on-screen Back control. An embedded page reached from a tile has no toolbar affordance of its own
            // and the system gesture is a swipe most phones also give to the site itself, so without a visible
            // control a user who follows a link two pages deep has no way out that does not gamble on the gesture.
            // It floats over the content rather than taking a bar of its own: the embedded page IS the screen.
            if (!embed) Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.action_back),
                tint = p.textPrimary,
                modifier = Modifier.align(Alignment.BottomStart).padding(16.dp).size(44.dp)
                    .clip(CircleShape).background(p.surface.copy(alpha = 0.8f))
                    .clickable { goBackOrClose() }.padding(10.dp).testTag(TAG_BACK))
        }
    }

    /** One meaning of Back, shared by the control and the gesture: step back
     *  through the page's own history while it has one, otherwise leave the
     *  browser. The dispatcher does the leaving — [backToPreviousPage] is
     *  disabled in exactly that case, so this cannot recurse into itself. */
    private fun goBackOrClose() {
        if (stepBack()) return
        requireActivity().onBackPressedDispatcher.onBackPressed()
    }

    /** The blank-page replacement (libs:webengine ErrorPages). */
    internal fun errorHtml(host: String, detail: String?): String = ErrorPages.loadError(host, detail, isPublicHost(host))

    companion object {
        private const val ARG_URL = "url"
        const val TAG_WEB = "webpage:web"
        const val TAG_BACK = "webpage:back"

        /** Appended to the WebView's user agent on an `embed=1` page, so the site can tell the SuperApp is hosting it. */
        /** A resume this soon after a load started is the same entry, not a new one. */
        internal const val REENTRY_DEBOUNCE_MS = 1_500L

        const val UA_MARKER = " CloudSuperApp-Embed/1"

        /** Extra headers for an entry load: main-frame request only, so only the document is revalidated, never its icons. */
        internal val REVALIDATE_DOCUMENT = mapOf("Cache-Control" to "no-cache")

        fun isEmbed(url: String): Boolean = Regex("[?&]embed=1(&|#|$)").containsMatchIn(url)

        /** Public hosts answer off the mesh; the rest of the fleet's sites do not. */
        internal fun isPublicHost(host: String): Boolean = host.endsWith("github.io")

        /** Same origin as the page that was declared (scheme + host + port). */
        internal fun sameSite(declared: String, target: String): Boolean = runCatching {
            val a = java.net.URI(declared); val b = java.net.URI(target)
            a.scheme == b.scheme && a.host == b.host && a.port == b.port
        }.getOrDefault(false)

        /** Test seam: answers a request from a local fixture instead of the network; null (production) loads everything live. */
        @Volatile var interceptor: ((android.webkit.WebResourceRequest) -> android.webkit.WebResourceResponse?)? = null

        /** Diagnostics sink (console lines, load errors): logcat always, plus an instrumented test when one listens. */
        @Volatile var probe: ((String) -> Unit)? = null
        internal fun report(line: String) {
            android.util.Log.i("WebPage", line)
            probe?.invoke(line)
        }

        fun newInstance(url: String) = WebPageFragment().apply {
            arguments = Bundle().apply { putString(ARG_URL, url) }
        }
    }
}

/**
 * Pull down at the top of the content to refresh. Written here, not M3's PullToRefreshBox: this page hosts a WebView, which has no
 * business under a layer-wrapping container, and all it needs is "the content is at its top and the finger keeps pulling".
 * The content's own nested scrolling (the WebView's) reports the pull it could not use; once it adds up to [PULL_DP] the refresh fires
 * and a spinner shows until the caller clears [refreshing].
 */
@Composable
internal fun PullDownToRefresh(
    modifier: Modifier, refreshing: Boolean, onRefresh: () -> Unit, content: @Composable () -> Unit,
) {
    val threshold = with(androidx.compose.ui.platform.LocalDensity.current) { PULL_DP.dp.toPx() }
    val onRefreshNow by androidx.compose.runtime.rememberUpdatedState(onRefresh)
    val busy by androidx.compose.runtime.rememberUpdatedState(refreshing)
    val connection = remember(threshold) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            var pulled = 0f
            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                if (available.y > 0f) {
                    pulled += available.y
                    if (pulled >= threshold && !busy) { pulled = 0f; onRefreshNow() }
                } else if (available.y < 0f || consumed.y != 0f) pulled = 0f
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                pulled = 0f
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    Box(modifier.nestedScroll(connection)) {
        content()
        if (refreshing) androidx.compose.material3.CircularProgressIndicator(
            Modifier.align(Alignment.TopCenter).padding(top = 12.dp).size(28.dp).testTag(TAG_REFRESHING), strokeWidth = 3.dp,
        )
    }
}

private const val PULL_DP = 72
internal const val TAG_REFRESHING = "webpage:refreshing"
