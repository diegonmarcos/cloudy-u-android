package com.diegonmarcos.hardtechbiomed.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.webkit.WebViewAssetLoader
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.hardtechbiomed.ViewerHealth
import com.diegonmarcos.superapp.cad.ModelCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

private val VIEWER_URL = CloudWeb.assetUrl("cad/viewer.html")
private const val MODELS_PATH = "/models/"
private const val SCREEN_STRIP_DP = 28
private const val SCREEN_INSET_DP = 4

internal actual fun platformDataUrl(base: String): String = base

internal actual fun platformBioEngine(): BioEngine = AndroidBioEngine()

private fun activityOf(c: Context): Activity? {
    var x = c
    while (x is ContextWrapper) { if (x is Activity) return x; x = x.baseContext }
    return null
}

/** The viewer page in a WebView, the model in the app's cache (libs:cad-core's ModelCache), served to the page under [MODELS_PATH]. */
private class AndroidBioEngine : BioEngine {
    private var web: WebView? = null
    private var app: Context? = null
    override var onEvent: (String) -> Unit = {}
    override var onRecovered: () -> Unit = {}

    private val bridge = object {
        @JavascriptInterface
        fun post(json: String) {
            android.util.Log.i("BioHost", json)
            onEvent(json)
        }
    }

    private fun dir(c: Context) = File(c.cacheDir, "biomed-models")

    @SuppressLint("SetJavaScriptEnabled")
    override fun create(context: Any): Any {
        val c = context as Context
        app = c.applicationContext
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(c))
            .addPathHandler(MODELS_PATH, WebViewAssetLoader.InternalStoragePathHandler(c, dir(c).apply { mkdirs() }))
            .build()
        return CloudWeb.create(c, WebProfile.WEB_WORLD).also { wv ->
            wv.addJavascriptInterface(bridge, "CadHost")
            wv.webViewClient = object : CloudWebClient(WebProfile.WEB_WORLD, loader) {
                override fun onRecovered(dead: WebView, fresh: WebView?) {
                    fresh?.addJavascriptInterface(bridge, "CadHost"); web = fresh; this@AndroidBioEngine.onRecovered()
                }
            }
            wv.loadUrl(VIEWER_URL)
            web = wv
        }
    }

    override fun evaluate(js: String, done: ((String?) -> Unit)?) {
        val w = web ?: return
        w.post { w.evaluateJavascript(js, done?.let { d -> android.webkit.ValueCallback<String> { d(it) } }) }
    }

    override suspend fun fetchModel(base: String, path: String, sha256: String): String {
        val c = requireNotNull(app) { "the viewer has no web view" }
        return MODELS_PATH + withContext(Dispatchers.IO) { ModelCache.fetch(base, dir(c), path, "glb", sha256) }.name
    }

    /** A PixelCopy of the window over the viewer's rectangle. */
    override suspend fun screenPct(): Double {
        val wv = web ?: return -1.0
        val window = activityOf(wv.context)?.window ?: return -1.0
        val vis = Rect()
        if (!wv.isShown || !ViewerHealth.sized(wv.width, wv.height) || !wv.getGlobalVisibleRect(vis) || vis.width() != wv.width || vis.height() != wv.height) return -1.0
        val loc = IntArray(2).also { wv.getLocationInWindow(it) }
        val d = wv.resources.displayMetrics.density
        val inset = (SCREEN_INSET_DP * d).toInt()
        val src = Rect(loc[0] + inset, loc[1] + inset, loc[0] + wv.width - inset, loc[1] + wv.height - (SCREEN_STRIP_DP * d).toInt())
        if (!ViewerHealth.sized(src.width() / 4, src.height() / 4)) return -1.0
        val bmp = Bitmap.createBitmap(src.width() / 4, src.height() / 4, Bitmap.Config.ARGB_8888)
        return suspendCancellableCoroutine { k ->
            runCatching {
                PixelCopy.request(window, src, bmp, { r ->
                    val pct = if (r == PixelCopy.SUCCESS) ViewerHealth.coverage(IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }) else -1.0
                    bmp.recycle()
                    if (k.isActive) k.resume(Math.round(pct * 10) / 10.0)
                }, Handler(Looper.getMainLooper()))
            }.onFailure { if (k.isActive) k.resume(-1.0) }
        }
    }

    override fun writeSnapshot(name: String, dataUrl: String) {
        val c = app ?: return
        runCatching {
            val b64 = dataUrl.substringAfter("base64,", "")
            if (b64.isNotEmpty()) File(c.cacheDir, name).writeBytes(android.util.Base64.decode(b64, android.util.Base64.DEFAULT))
        }
    }

    override fun decodeFrame(bytes: ByteArray): ImageBitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

    override fun dispose() { web?.destroy(); web = null }
}
