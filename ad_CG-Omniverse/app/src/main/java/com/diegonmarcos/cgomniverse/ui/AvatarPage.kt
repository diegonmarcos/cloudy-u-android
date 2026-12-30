package com.diegonmarcos.cgomniverse.ui

import android.app.backup.BackupManager
import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.diegonmarcos.cgomniverse.Avatar
import com.diegonmarcos.cgomniverse.AvatarSpec
import com.diegonmarcos.cgomniverse.OmniXray
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.superapp.cgc.AiAnswer
import com.diegonmarcos.superapp.cgc.OpenRouterAvatar
import com.diegonmarcos.superapp.cgc.UrlConnectionHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStream

/**
 * The bridge cgc.js talks to (window.CgcHost): its events, and exports streamed in base64 chunks into Downloads. The scene
 * config is pushed to the page (window.cgcBoot from onPageFinished), never pulled by a synchronous call (#1373 launch freeze).
 * JavaScript calls arrive on a WebView thread; every state change is posted to the main thread.
 */
private class CgcBridge(private val ctx: Context, private val onEvent: (JSONObject) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var out: OutputStream? = null
    private var name = ""

    @JavascriptInterface fun event(json: String) {
        android.util.Log.i("CgcHost", json.take(400)) // scene events only (ready, loaded, quality, error): no user data
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        OmniXray.cgcEvent(o)   // #1631 ready / loaded / size / error reach the X-Ray App even when the Avatar page is closed
        main.post { onEvent(o) }
    }

    @JavascriptInterface fun saveBegin(fileName: String, mime: String) {
        name = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "avatar.bin" }
        out = runCatching { open(name, mime) }.getOrNull()
    }

    @JavascriptInterface fun saveChunk(b64: String) {
        runCatching { out?.write(Base64.decode(b64, Base64.DEFAULT)) }
    }

    @JavascriptInterface fun saveEnd() {
        val ok = out != null
        runCatching { out?.close() }
        out = null
        main.post { onEvent(JSONObject().put("type", if (ok) "stored" else "store_failed").put("name", name)) }
    }

    /** Downloads/CG-Omniverse on Android 10+ (MediaStore, no permission); the app's own Downloads folder before. */
    private fun open(fileName: String, mime: String): OutputStream {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CG-Omniverse")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("no uri")
            return ctx.contentResolver.openOutputStream(uri) ?: error("no stream")
        }
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir
        return java.io.File(dir, fileName).outputStream()
    }
}

private fun sceneOf(web: WebView) = object : AvatarScene {
    override fun run(js: String) { web.evaluateJavascript(js, null) }
    override fun stats(onResult: (String?) -> Unit) { web.evaluateJavascript("window.cgc?window.cgc.stats():null") { onResult(it) } }
}

/** The scene page (assets/avatar) in a WEB_WORLD view, with its host bridge and render probe. */
@Composable
internal fun AvatarSceneView(spec: AvatarSpec, bottomCss: () -> Int, onScene: (AvatarScene?) -> Unit, onEvent: (String) -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    var web by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(Unit) { onDispose { onScene(null); web?.destroy(); web = null } }
    val bridge = remember { CgcBridge(ctx) { e -> onEvent(e.toString()) } }
    AndroidView(
        factory = { c ->
                CloudWeb.create(c, WebProfile.WEB_WORLD).also { wv ->
                    wv.addJavascriptInterface(bridge, "CgcHost")
                    wv.addJavascriptInterface(OmniXrayBridge(), "OmniDiag")   // #1631 the page's render probe reports here (Configs > X-Ray App)
                    wv.webViewClient = object : CloudWebClient(WebProfile.WEB_WORLD, CloudWeb.assetLoader(c)) {
                        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            OmniXray.avatarStarted(url)
                        }
                        override fun onReceivedError(view: WebView, request: android.webkit.WebResourceRequest, err: android.webkit.WebResourceError) {
                            super.onReceivedError(view, request, err)
                            OmniXray.avatarError(request.url.toString(), request.isForMainFrame, err.errorCode, err.description?.toString().orEmpty())
                        }
                        override fun onReceivedHttpError(view: WebView, request: android.webkit.WebResourceRequest, response: android.webkit.WebResourceResponse) {
                            super.onReceivedHttpError(view, request, response)
                            OmniXray.avatarHttp(request.url.toString(), request.isForMainFrame, response.statusCode)
                        }
                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                            OmniXray.avatarRenderGone(detail.didCrash())
                            return super.onRenderProcessGone(view, detail)
                        }
                        override fun onPageFinished(view: WebView, url: String?) {
                            super.onPageFinished(view, url)
                            OmniXray.avatarFinished(url.orEmpty())
                            val conf = Avatar.sceneConfig(spec, 0, bottomCss())
                            view.evaluateJavascript("window.cgcBoot&&window.cgcBoot(" + JSONObject.quote(conf) + ")", null)
                        }
                        override fun onRecovered(dead: WebView, fresh: WebView?) {
                            fresh?.addJavascriptInterface(bridge, "CgcHost")
                            fresh?.addJavascriptInterface(OmniXrayBridge(), "OmniDiag")
                            web = fresh
                            if (fresh != null) onScene(sceneOf(fresh))
                            onEvent("{\"type\":\"reset\"}")
                        }
                    }
                    wv.loadUrl(Web.AVATAR_URL)
                    web = wv
                    onScene(sceneOf(wv))
                }
        },
        modifier = modifier,
    )
}

@Composable
internal fun deviceAvatarServices(): AvatarServices {
    val ctx = LocalContext.current
    return remember(ctx) {
        val keys = AvatarKeys(ctx)
        object : AvatarServices {
            override val aiNeedsPhone: String? = null
            override fun changed() { BackupManager(ctx).dataChanged() }
            override fun hasKey(slot: String) = keys.has(slot)
            override fun saveKey(slot: String, raw: String) = keys.save(slot, raw)
            override fun clearKey(slot: String) = keys.clear(slot)

            // #2217 A5: the Decisions Engine relay first (use ai.relay_use, the gateway before OpenRouter), the own key after its refusal.
            override suspend fun ask(spec: AvatarSpec, cfg: Map<String, String>, text: String): AiAnswer = withContext(Dispatchers.IO) {
                OpenRouterAvatar(keys, UrlConnectionHttp()).ask(spec, cfg, text, Avatar.engine(spec), AvatarRelayLink.port(ctx))
            }
        }
    }
}

private val thumbs = HashMap<String, ImageBitmap?>()

@Composable
internal fun assetThumb(path: String?): ImageBitmap? {
    if (path == null) return null
    val ctx = LocalContext.current
    // decoded on IO (#1373): a sheet of cards must not decode PNGs on the main thread while the page is starting
    val img by produceState(thumbs[path], path) {
        if (value == null && !thumbs.containsKey(path)) {
            value = withContext(Dispatchers.IO) {
                runCatching { ctx.assets.open("avatar/$path").use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
            }
            synchronized(thumbs) { thumbs[path] = value }
        }
    }
    return img
}
