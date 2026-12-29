package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.diegonmarcos.cloudc3.UiSource
import com.diegonmarcos.cloudc3.UiSourceDecl
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import java.io.ByteArrayInputStream
import java.security.MessageDigest

/** #2472 the chosen UI source, remembered (fleet manifest store `c3_ui_source`). */
object UiSourceStore {
    private const val STORE = "c3_ui_source"
    private const val KEY = "source"
    fun load(ctx: Context): UiSource = UiSource.of(ctx.getSharedPreferences(STORE, Context.MODE_PRIVATE).getString(KEY, null))
    fun save(ctx: Context, source: UiSource) = ctx.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().putString(KEY, source.id).apply()
}

/**
 * #2472 the asset loader of the html-js page. The page gets JavaScript and nothing else: no file, content or storage access, one
 * asset served (the declared file), every other request refused, no navigation away, no bridge into the app.
 */
object UiSourceWeb {
    const val TAG = "source:web"
    private const val DIR = "c3src"

    /** No remote code and no connection: the page's own inline script and style, nothing fetched. */
    const val CSP = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'"

    fun decl(ctx: Context): UiSourceDecl = UiSourceDecl.parse(ctx.assets.open("$DIR/source.json").bufferedReader().use { it.readText() })

    fun assetSha(ctx: Context, decl: UiSourceDecl): String? = runCatching {
        ctx.assets.open("$DIR/${decl.file}").use { MessageDigest.getInstance("SHA-256").digest(it.readBytes()) }.joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun pageUrl(decl: UiSourceDecl, route: String): String = CloudWeb.assetUrl("$DIR/${decl.file}") + "#/" + route

    class Client(ctx: Context, private val decl: UiSourceDecl, private val onUrl: (String) -> Unit) :
        CloudWebClient(WebProfile.UNTRUSTED_HTML) {
        private val app = ctx.applicationContext
        private val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/$DIR/") { path ->
            if (path != decl.file) null
            else WebResourceResponse("text/html", "utf-8", app.assets.open("$DIR/$path")).apply { responseHeaders = mapOf("Content-Security-Policy" to CSP) }
        }.build()

        private fun onOrigin(u: Uri): Boolean = u.scheme == "https" && u.host == CloudWeb.ASSET_HOST

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
            if (!onOrigin(request.url)) return refused(403, "Forbidden")
            return loader.shouldInterceptRequest(request.url) ?: refused(404, "Not Found")
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            !(onOrigin(request.url) && request.url.path == "/assets/$DIR/${decl.file}")

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) { url?.let(onUrl) }

        override fun onRecovered(dead: WebView, fresh: WebView?) { if (fresh != null) CloudWeb.sandboxedJs(fresh, true) }

        private fun refused(code: Int, why: String) = WebResourceResponse("text/plain", "utf-8", code, why, emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }

    fun webView(ctx: Context, decl: UiSourceDecl, route: String, onUrl: (String) -> Unit): WebView {
        val wv = CloudWeb.create(ctx, WebProfile.UNTRUSTED_HTML)
        CloudWeb.sandboxedJs(wv, true)
        wv.webViewClient = Client(ctx, decl, onUrl)
        wv.loadUrl(pageUrl(decl, route))
        return wv
    }

    @Composable
    fun Page(decl: UiSourceDecl, route: String, onUrl: (String) -> Unit, modifier: Modifier) {
        AndroidView(factory = { webView(it, decl, route, onUrl) }, onRelease = { it.destroy() }, modifier = modifier.testTag(TAG))
    }
}
