package com.diegonmarcos.hardtechcad.ui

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
import com.diegonmarcos.hardtechcad.ViewerHealth
import com.diegonmarcos.superapp.cad.ModelCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

private val VIEWER_URL = CloudWeb.assetUrl("cad/viewer.html")
private const val MODELS_PATH = "/models/"
private const val ASSETS_PATH = "/assets/"
/** #1658 the on-screen measurement leaves out the page's own status line (bottom) and the frame's border (edges). */
private const val SCREEN_STRIP_DP = 28
private const val SCREEN_INSET_DP = 4
/** #1695 the page's Parts button sits in the stage's top-right corner: its pixels are not the model, so the measurement starts below it (an empty stage must read ~0%, not 1.4%). */
private const val SCREEN_TOP_DP = 56

private fun activityOf(c: Context): Activity? {
    var x = c
    while (x is ContextWrapper) { if (x is Activity) return x; x = x.baseContext }
    return null
}

/** The viewer page in a WebView, the model in the app's cache (libs:cad-core's ModelCache), served to the page under [MODELS_PATH]. */
internal class AndroidCadEngine : CadEngine {
    private var web: WebView? = null
    private val main = Handler(Looper.getMainLooper())
    override var onEvent: (String) -> Unit = {}
    override var onRecovered: () -> Unit = {}
    override val url: String = VIEWER_URL

    // the bridge runs on the JavaBridge thread: every event is handed over on the main thread
    private val bridge = object {
        @JavascriptInterface
        fun post(json: String) {
            android.util.Log.i("CadHost", json)
            main.post { onEvent(json) }
        }
    }

    private fun dir(c: Context) = File(c.cacheDir, "cad-models")

    @SuppressLint("SetJavaScriptEnabled")
    override fun create(context: Any): Any {
        val c = context as Context
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler(ASSETS_PATH, WebViewAssetLoader.AssetsPathHandler(c))
            .addPathHandler(MODELS_PATH, WebViewAssetLoader.InternalStoragePathHandler(c, dir(c).apply { mkdirs() }))
            .build()
        return CloudWeb.create(c, WebProfile.WEB_WORLD).also { wv ->
            wv.addJavascriptInterface(bridge, "CadHost")
            wv.webViewClient = object : CloudWebClient(WebProfile.WEB_WORLD, loader) {
                override fun onRecovered(dead: WebView, fresh: WebView?) {
                    fresh?.addJavascriptInterface(bridge, "CadHost"); web = fresh; this@AndroidCadEngine.onRecovered()
                }
            }
            wv.loadUrl(VIEWER_URL)
            web = wv
        }
    }

    override fun evaluate(js: String, done: ((String?) -> Unit)?) {
        val w = web ?: return
        w.evaluateJavascript(js, done?.let { d -> android.webkit.ValueCallback<String> { d(it) } })
    }

    override suspend fun fetchModel(base: String, path: String, format: String, sha256: String): String {
        val c = com.diegonmarcos.hardtechcad.appContext
        return MODELS_PATH + withContext(Dispatchers.IO) { ModelCache.fetch(base, dir(c), path, format, sha256) }.name
    }

    override fun bundledUrl(asset: String): String = ASSETS_PATH + asset

    override fun surface(): CadSurface? = web?.let { CadSurface(it.width, it.height, it.isShown, it.isHardwareAccelerated) }

    /**
     * #1658 the share of the viewer's rectangle ON THE SCREEN that is not background: a PixelCopy of the window, which holds what the compositor
     * really presented (the WebView's GL layer included). -1 when it cannot be measured (no window, the viewer not fully visible, the copy failed).
     */
    override suspend fun screenPct(): Double {
        val wv = web ?: return -1.0
        val window = activityOf(wv.context)?.window ?: return -1.0
        val vis = Rect()
        if (!wv.isShown || !ViewerHealth.sized(wv.width, wv.height) || !wv.getGlobalVisibleRect(vis) || vis.width() != wv.width || vis.height() != wv.height) return -1.0
        val loc = IntArray(2).also { wv.getLocationInWindow(it) }
        val d = wv.resources.displayMetrics.density
        val inset = (SCREEN_INSET_DP * d).toInt()
        val src = Rect(loc[0] + inset, loc[1] + inset + (SCREEN_TOP_DP * d).toInt(), loc[0] + wv.width - inset, loc[1] + wv.height - (SCREEN_STRIP_DP * d).toInt())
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

    // The proof pulls this PNG (cache/cad-snapshot-<id>.png) with run-as: a WebView screenshot does not capture WebGL on an emulator.
    override fun writeSnapshot(name: String, dataUrl: String) {
        runCatching {
            val b64 = dataUrl.substringAfter("base64,", "")
            if (b64.isNotEmpty()) File(com.diegonmarcos.hardtechcad.appContext.cacheDir, name).writeBytes(android.util.Base64.decode(b64, android.util.Base64.DEFAULT))
        }
    }

    override fun decodeFrame(bytes: ByteArray): ImageBitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

    override fun dispose() { web?.destroy(); web = null }
}
