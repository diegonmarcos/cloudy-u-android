package com.diegonmarcos.hardtechcad

import android.content.Context
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.webkit.WebSettings
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.hardtechcad.ui.AndroidCadEngine
import com.diegonmarcos.hardtechcad.ui.CadEngine
import com.diegonmarcos.hardtechcad.ui.OpenedModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The application context, set by [FleetApp] before anything draws: the assets are read through it. */
internal lateinit var appContext: Context

internal actual suspend fun platformAsset(path: String): ByteArray? =
    withContext(Dispatchers.IO) { appContext.assets.open(path).use { it.readBytes() } }

internal actual fun platformImage(bytes: ByteArray): ImageBitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

internal actual fun platformDataUrl(base: String): String = base

internal actual fun platformCadEngine(): CadEngine = AndroidCadEngine()

@Composable
internal actual fun platformOpenedOverlay(): Boolean {
    val opened = OpenedFile.pending.value ?: return false
    OpenedModel(opened) { OpenedFile.pending.value = null }
    return true
}

internal actual fun platformSetup() {}

internal actual fun platformSiteHost(url: String): WebHost = object : WebHost {
    override val url: String = url

    override fun create(context: Any): Any {
        val ctx = context as Context
        val offline = runCatching { (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetwork == null }.getOrDefault(false)
        return CloudWeb.create(ctx, WebProfile.WEB_WORLD).apply {
            if (offline) settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
            loadUrl(url)
        }
    }
}
