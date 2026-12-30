package com.diegonmarcos.cloudsearch.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.diegonmarcos.cloudlib.web.CloudChromeClient
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.cloudlib.webengine.ErrorPages
import com.diegonmarcos.cloudlib.webengine.NamedProfiles
import com.diegonmarcos.cloudlib.webengine.OfflineFallback
import com.diegonmarcos.cloudlib.webengine.ServiceWorkers
import com.diegonmarcos.cloudlib.webengine.WebAppPolicy
import com.diegonmarcos.cloudsearch.BuildConfig
import com.diegonmarcos.cloudsearch.R
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse

/** The page and profile build.json::web_search declares. */
object WebSearchDecl {
    val url: String = BuildConfig.WEB_SEARCH_URL
    val profile: String = BuildConfig.WEB_SEARCH_PROFILE
    val host: String get() = Uri.parse(url).host.orEmpty()

    /** True for a web address on another host: it leaves the tab and opens in Cloud Browser. */
    fun leaves(target: String): Boolean {
        val u = Uri.parse(target)
        return (u.scheme == "http" || u.scheme == "https") && !u.host.equals(host, ignoreCase = true)
    }
}

/** The Search tab's browser the shell's state keeps (SearchServices.newWebPane). */
val SearchState.webSearch: WebSearchModel get() = webPane as WebSearchModel

/**
 * The Search tab's one WebView, held by the shell's state so scroll and history survive a tab switch. Network failures follow
 * libs:webengine's #2148 fallback: retry with backoff, then the last good copy from the cache with a banner, else the error page.
 */
class WebSearchModel {
    var web: WebView? = null
        private set
    var canGoBack by mutableStateOf(false)
        private set
    var progress by mutableIntStateOf(100)
        private set
    /** True while the page shown is the cached copy or the error page. */
    var offline by mutableStateOf(false)
        private set

    private var lastUrl = WebSearchDecl.url
    private var failedLoad = false
    private var cacheTried: String? = null
    private var offlineSince = 0L
    private var netRetry = 0

    fun view(ctx: Context, collapse: BottomNavCollapse?): WebView = web
        ?: CloudWeb.create(ctx, WebProfile.APP_PAGE, prepare = { NamedProfiles.bind(it, WebSearchDecl.profile) }).also { w ->
            ServiceWorkers.configure(WebSearchDecl.profile)
            w.webViewClient = client(collapse)
            // the hosting Activity (full-screen video needs it); the factory's context may wrap it
            val activity = generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
            w.webChromeClient = object : CloudChromeClient(activity) {
                override fun onProgressChanged(view: WebView?, newProgress: Int) { progress = newProgress }
            }
            ChromeWebScroll.attach(w, collapse)
            web = w
            load(w, lastUrl)
        }

    fun client(collapse: BottomNavCollapse? = null): CloudWebClient = object : CloudWebClient(WebProfile.APP_PAGE) {
        override fun onRecovered(dead: WebView, fresh: WebView?) {
            web = fresh
            if (fresh != null) {
                NamedProfiles.bind(fresh, WebSearchDecl.profile)
                ChromeWebScroll.attach(fresh, collapse)
            }
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) { failedLoad = false }

        override fun onPageFinished(view: WebView, url: String?) {
            progress = 100
            canGoBack = view.canGoBack()
            ChromeWebScroll.inject(view)
            if (failedLoad || url?.startsWith("http") != true) return
            if (view.settings.cacheMode == WebSettings.LOAD_CACHE_ELSE_NETWORK) {
                // the cached copy is on screen: say so, and retry the network in the background
                val t = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(offlineSince))
                view.evaluateJavascript(OfflineFallback.bannerScript(t), null)
                view.postDelayed({ if (offline && web === view) load(view, lastUrl) }, OfflineFallback.RETRY_MS)
            } else {
                offline = false
                offlineSince = 0L
            }
        }

        /** Also fires for in-page (history.pushState / hash) navigation. */
        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            canGoBack = view.canGoBack()
            if (url?.startsWith("http") == true && !WebSearchDecl.leaves(url)) lastUrl = url
        }

        /** A link leaving the search host goes to Cloud Browser, never another phone browser; without it, it stays here. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val target = request.url.toString()
            if (request.url.scheme != "http" && request.url.scheme != "https") return true
            return WebSearchDecl.leaves(target) && WebAppPolicy.openInCloudBrowser(view.context, target)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) failed(view, request.url.toString(), error.errorCode, error.description?.toString())
        }
    }

    /** A main-frame load of [target] failed with [code]. */
    fun failed(view: WebView, target: String, code: Int, detail: String?) {
        failedLoad = true
        progress = 100
        OfflineFallback.retryDelayMs(code, target, netRetry, cacheTried)?.let { delay ->
            netRetry++
            view.postDelayed({ if (web === view && cacheTried == null) view.loadUrl(target) }, delay)
            return
        }
        offline = true
        if (OfflineFallback.shouldServeCache(code, target, cacheTried)) {
            cacheTried = target
            if (offlineSince == 0L) offlineSince = System.currentTimeMillis()
            view.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
            view.post { view.loadUrl(target) }
            return
        }
        offlineSince = 0L
        view.settings.cacheMode = WebSettings.LOAD_DEFAULT
        view.loadDataWithBaseURL(null, ErrorPages.loadError(WebSearchDecl.host, detail, publicHost = true), "text/html", "utf-8", null)
    }

    private fun load(view: WebView, target: String) {
        cacheTried = null
        netRetry = 0
        view.settings.cacheMode = WebSettings.LOAD_DEFAULT
        view.loadUrl(target)
    }

    /** Reload from the network: the current page, or the one that failed. */
    fun reload() { web?.let { load(it, lastUrl) } }

    /** One step of the page's own history; false when there is none. */
    fun back(): Boolean {
        val w = web?.takeIf { it.canGoBack() } ?: return false
        w.goBack()
        return true
    }

    fun openOutside(ctx: Context): Boolean = WebAppPolicy.openInCloudBrowser(ctx, lastUrl)

    fun destroy() {
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
    }
}

object WebSearchTags {
    const val PAGE = "search_web_page"
    const val BACK = "search_web_back"
    const val RELOAD = "search_web_reload"
    const val OPEN = "search_web_open"
    const val BADGE = "search_web_badge"
}

/** The top bar (Back, Reload, Open in Cloud Browser), the address strip with its live / offline badge, the progress line and the page. */
@Composable
fun WebSearchPage(state: SearchState) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    val collapse = LocalNavChromeCollapse.current
    val model = state.webSearch
    val noBrowser = stringResource(R.string.web_no_browser)
    BackHandler(enabled = model.canGoBack) { model.back() }
    Column(Modifier.fillMaxSize().testTag(WebSearchTags.PAGE)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Metrics.gutter), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.app_name), color = g.text, style = Type.style(Type.menuItem, FontWeight.SemiBold), maxLines = 1)
                Text(
                    "${NAV.section(WEB_SEARCH)?.label.orEmpty()} › ${WebSearchDecl.host}",
                    color = g.text2, style = Type.style(Type.label), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            // #2400 Back: the page's own history first, then the tab the Search tab was opened from
            BarButton(R.drawable.ph_arrow_left, stringResource(R.string.web_back), WebSearchTags.BACK) {
                if (!model.back()) state.openSection(state.beforeWebSearch)
            }
            BarButton(R.drawable.ph_arrow_clockwise, stringResource(R.string.web_reload), WebSearchTags.RELOAD) { model.reload() }
            BarButton(R.drawable.ph_arrow_square_out, stringResource(R.string.web_open), WebSearchTags.OPEN) {
                if (!model.openOutside(ctx)) Toast.makeText(ctx, noBrowser, Toast.LENGTH_SHORT).show()
            }
        }
        val status = colorResource(if (model.offline) R.color.web_offline else R.color.web_live)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Metrics.gutter, vertical = Metrics.small).clip(CircleShape).background(g.field)
                .padding(horizontal = Metrics.cardPad, vertical = Metrics.chipGap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Metrics.gap),
        ) {
            Ph(R.drawable.ph_lock_simple, Metrics.iconXs, status)
            Text(WebSearchDecl.host, Modifier.weight(1f), color = g.text, style = Type.style(Type.small), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "● " + stringResource(if (model.offline) R.string.web_offline else R.string.web_live),
                Modifier.testTag(WebSearchTags.BADGE), color = status, style = Type.style(Type.tiny),
            )
        }
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (model.progress < 100) Box(Modifier.fillMaxWidth(model.progress / 100f).height(2.dp).background(g.accent))
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            // the kept WebView moves into this composition's holder
            factory = { c -> model.view(c, collapse).also { (it.parent as? ViewGroup)?.removeView(it) } },
            update = { ChromeWebScroll.attach(it, collapse) },
        )
    }
}

@Composable
private fun BarButton(icon: Int, label: String, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Ph(icon, Metrics.icon, LocalGlass.current.text, description = label) }
}
