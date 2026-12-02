package com.diegonmarcos.cloudstore

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse
import org.json.JSONArray
import org.json.JSONObject

/**
 * Search > Games (#1895). The Games tab of Cloud Media Center moved here: the same page (assets/games/index.html, games.js,
 * games.css: a catalogue of well-known Android games by category with Install and Open, fetched at runtime from
 * data/fleet/games-catalogue.json) in the fleet web view (libs:web-core, profile APP_PAGE: JavaScript and local storage), every
 * request answered from the APK over WebViewAssetLoader at https://appassets.androidplatform.net/assets/games/.
 *
 * What Media Center's Tauri webview gave the page is a web message bridge, `CloudGames` (main frame of the asset origin only):
 *  - `installed_packages` {pkgs}: of the package names, the ones that are launchable on this phone (was the Rust command of the
 *    same name over PackageManager.getLaunchIntentForPackage);
 *  - `open_url` {url}: hands an https or intent: URL to the system (was tauri-plugin-opener's openUrl); the reply is an error
 *    when nothing handles it, so the page tries the next URL exactly as before.
 * [handle] is the whole bridge, pure over a Context so a test drives it.
 */
object GamesPage {
    const val URL = "https://${CloudWeb.ASSET_HOST}/assets/games/index.html"
    const val BRIDGE = "CloudGames"
    const val TAG = "store-games:web"

    /** The reply to one request {id, op, args}: {id, result} or {id, error}. Never throws. */
    fun handle(ctx: Context, data: String): String {
        val req = runCatching { JSONObject(data) }.getOrNull() ?: return JSONObject().put("id", JSONObject.NULL).put("error", "bad request").toString()
        val id = req.opt("id")
        val out = JSONObject().put("id", id)
        runCatching {
            val args = req.optJSONObject("args") ?: JSONObject()
            when (req.optString("op")) {
                "installed_packages" -> out.put("result", installed(ctx, args.optJSONArray("pkgs") ?: JSONArray()))
                "open_url" -> { open(ctx, args.optString("url")); out.put("result", JSONObject.NULL) }
                else -> out.put("error", "unknown op")
            }
        }.onFailure { out.put("error", it.message ?: it.javaClass.simpleName) }
        return out.toString()
    }

    /** The launchable subset of [pkgs]; a package name the page sends that is not a name is skipped. */
    fun installed(ctx: Context, pkgs: JSONArray): JSONArray {
        val pm = ctx.packageManager
        val found = JSONArray()
        for (i in 0 until pkgs.length()) {
            val p = pkgs.optString(i)
            if (p.isNotEmpty() && runCatching { pm.getLaunchIntentForPackage(p) }.getOrNull() != null) found.put(p)
        }
        return found
    }

    /** https and intent: URLs only; an intent: URL loses any component or selector it names (it may only address by action and package). */
    fun intentFor(url: String): Intent {
        val i = when {
            url.startsWith("intent:") -> Intent.parseUri(url, Intent.URI_INTENT_SCHEME).also { it.component = null; it.selector = null }
            url.startsWith("https://") -> Intent(Intent.ACTION_VIEW, Uri.parse(url))
            else -> throw IllegalArgumentException("not an https or intent URL")
        }
        return i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun open(ctx: Context, url: String) { ctx.startActivity(intentFor(url)) }

    private class Client(private val app: Context, private val collapse: BottomNavCollapse?) : CloudWebClient(WebProfile.APP_PAGE, CloudWeb.assetLoader(app)) {
        /** The page never navigates away: a link off the asset origin goes to the system. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.url.host == CloudWeb.ASSET_HOST) return false
            runCatching { open(app, request.url.toString()) }
            return true
        }
        override fun onRecovered(dead: WebView, fresh: WebView?) { if (fresh != null) { ChromeWebScroll.attach(fresh, collapse); bridge(fresh) } }

        /** #2045 the nav chrome's scroll reporter goes into the loaded page (an inner scroller never moves the WebView's own scrollY). */
        override fun onPageFinished(view: WebView, url: String?) {
            super.onPageFinished(view, url)
            ChromeWebScroll.inject(view)
        }
    }

    @SuppressLint("RequiresFeature")
    private fun bridge(wv: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        val app = wv.context.applicationContext
        // #2045 a WebView that reports the feature yet refuses the listener (UnsupportedOperationException: a Robolectric shadow, a
        // half-updated provider) leaves the page without the bridge instead of taking the Games pane down, as when the feature is absent
        runCatching {
            WebViewCompat.addWebMessageListener(wv, BRIDGE, setOf("https://${CloudWeb.ASSET_HOST}")) { _, msg: WebMessageCompat, _, isMainFrame, proxy ->
                if (isMainFrame) msg.data?.let { proxy.postMessage(handle(app, it)) }
            }
        }
    }

    /**
     * #2045 [collapse] is the nav chrome's ONE scroll collapse: the page's scroll hides the bars reading down and brings them back reading
     * up (libs:bottomnav ChromeWebScroll), attached before the first load so its JavaScript reporter reaches the page. Never
     * setOnTouchListener / setOnScrollChangeListener on this WebView: the bridge holds both slots (cloud-android-webview-chrome-guard.py).
     */
    fun webView(c: Context, collapse: BottomNavCollapse? = null): WebView {
        val wv = CloudWeb.create(c, WebProfile.APP_PAGE)
        wv.webViewClient = Client(c.applicationContext, collapse)
        bridge(wv)
        ChromeWebScroll.attach(wv, collapse)
        wv.loadUrl(URL)
        return wv
    }

    /** The pane libs:appstore's Search > Games draws ([com.diegonmarcos.superapp.appstore.StorePages.gamesPane]). */
    @Composable
    fun Pane(modifier: Modifier) {
        val collapse = LocalNavChromeCollapse.current
        // the Games page opens with the chrome in full (the collapse is the shell's ONE state; a page left scrolled must not hand it on)
        LaunchedEffect(collapse) { collapse?.restore() }
        AndroidView(factory = { c -> webView(c, collapse) }, update = { ChromeWebScroll.attach(it, collapse) }, modifier = modifier.testTag(TAG))
    }
}
