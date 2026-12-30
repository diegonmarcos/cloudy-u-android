package com.diegonmarcos.cgomniverse.ui

import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.cloudlib.web.CloudWebClient
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import android.webkit.WebView
import android.webkit.RenderProcessGoneDetail
import com.diegonmarcos.cgomniverse.modelConfig
import com.diegonmarcos.cgomniverse.modelFacts
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cgomniverse.ModelRef
import com.diegonmarcos.cgomniverse.World
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** #1701 The model viewer's page (assets/model/index.html, three.js over libs:cgc-3d's loader), served by CloudWeb.assetLoader so its ES modules load. */
object ModelWeb {
    val URL: String get() = CloudWeb.assetUrl("model/index.html")

    /** What the page's omniModel(cfg) takes (JSON, quoted for evaluateJavascript). */
    fun config(w: World, m: ModelRef): String = modelConfig(w, m)

    fun facts(m: ModelRef): String = modelFacts(m)
}

/** The model viewer page in a WEB_WORLD view; [onGone] when its renderer died (the view is destroyed here). */
@Composable
internal fun ModelStageView(w: World, m: ModelRef, modifier: Modifier, onGone: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(Unit) { onDispose { web?.destroy(); web = null } }
    AndroidView(factory = { c ->
        CloudWeb.create(c, WebProfile.WEB_WORLD).also { wv ->
            wv.webViewClient = object : CloudWebClient(WebProfile.WEB_WORLD, CloudWeb.assetLoader(c)) {
                override fun onPageFinished(view: WebView, url: String?) {
                    super.onPageFinished(view, url)
                    view.evaluateJavascript("window.omniModel&&window.omniModel(" + ModelWeb.config(w, m) + ")", null)
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (web === view) web = null
                    view.destroy(); onGone(); return true
                }
            }
            wv.loadUrl(ModelWeb.URL)
            web = wv
        }
    }, modifier = modifier)
}

@Composable
internal actual fun PlatformModelPhoto(m: ModelRef, modifier: Modifier) = ModelPhoto(m, modifier)

/**
 * A model's card photo: downloaded at runtime (https only) into the app's cache and decoded small; while it loads, or when it cannot
 * (offline), a quiet placeholder with the cube icon, never an error and never a baked image.
 */
@Composable
fun ModelPhoto(m: ModelRef, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val bmp by produceState<Bitmap?>(null, m.photo) { value = withContext(Dispatchers.IO) { ModelPhotos.load(File(ctx.cacheDir, "model-photos"), m.photo) } }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(p.surface), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize().testTag(Tags.MODEL_PHOTO), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.ViewInAr, null, tint = p.textSecondary, modifier = Modifier.size(36.dp))
    }
}

/** The photo loader: a disk cache by the address's SHA-256, a 4 MB / 10 s bound, https only; any failure answers null. */
object ModelPhotos {
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val TARGET_PX = 720

    fun cacheName(url: String): String = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) } + ".img"

    fun load(dir: File, url: String): Bitmap? = runCatching {
        if (!url.startsWith("https://")) return null
        dir.mkdirs()
        val f = File(dir, cacheName(url))
        if (!f.isFile || f.length() == 0L) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000; c.readTimeout = 10_000
            try {
                if (c.responseCode != 200) return null
                val tmp = File(dir, f.name + ".part")
                c.inputStream.use { i -> tmp.outputStream().use { o ->
                    val buf = ByteArray(16 * 1024); var n = 0; var r: Int
                    while (i.read(buf).also { r = it } > 0) { n += r; if (n > MAX_BYTES) { tmp.delete(); return null }; o.write(buf, 0, r) }
                } }
                if (!tmp.renameTo(f)) { tmp.delete(); return null }
            } finally { c.disconnect() }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var s = 1
        while (bounds.outWidth / (s * 2) >= TARGET_PX) s *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
    }.getOrNull()
}
