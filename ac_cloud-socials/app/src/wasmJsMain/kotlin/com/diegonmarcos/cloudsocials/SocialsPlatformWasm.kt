@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package com.diegonmarcos.cloudsocials

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.bottomnav.NavDecl
import kotlin.io.encoding.Base64
import kotlin.js.JsString
import kotlin.js.Promise
import kotlinx.coroutines.await
import org.jetbrains.skia.Image

internal actual fun platformNavDecl(): NavDecl = FleetPlatform.current.docs.let { docs ->
    NavDecl.parse(docs.require("ui.sections"), docs.require("ui.bottom_nav"), docs.require("ui.default_section"))
}

/** A page has no Configs activity; false = the shell draws the same Configs screen in place. */
internal actual fun platformOpenFleetConfigs(ctx: FleetContext): Boolean = false

/** A page cannot open a second cookie jar: an iframe uses the browser's own sign-in. */
internal actual fun storesAreSeparate(): Boolean = true

internal actual fun accountWebHost(store: String, url: String): WebHost = object : WebHost {
    override val url = url
    override fun create(context: Any): Any = error("a browser draws an iframe")
}

internal actual fun signedIn(store: String, url: String, cookie: String): Boolean? = null

@JsFun(
    "(u) => fetch(u).then(r => r.ok ? r.arrayBuffer() : new ArrayBuffer(0))" +
        ".then(b => { const d = new Uint8Array(b); let s = ''; for (let i = 0; i < d.length; i++) s += String.fromCharCode(d[i]); return btoa(s); }).catch(() => '')",
)
private external fun jsBytes(url: String): Promise<JsString>

internal actual suspend fun loadImage(url: String): ImageBitmap? {
    val bytes = Base64.decode(jsBytes(url).await<JsString>().toString())
    return if (bytes.isEmpty()) null else runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
}

@Composable
internal actual fun aiLauncher(): (() -> Unit)? = null

/** A page has no system Back to take over. */
@Composable
internal actual fun SocialsBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
