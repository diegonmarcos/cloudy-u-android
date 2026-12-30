package com.diegonmarcos.hardtechcad

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.diegonmarcos.hardtechcad.ui.CadEngine
import com.diegonmarcos.hardtechcad.ui.CadWebXrayPage
import com.diegonmarcos.hardtechcad.ui.WasmCadEngine
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import kotlinx.coroutines.await
import org.jetbrains.skia.Image
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.js.JsString
import kotlin.js.Promise

@JsFun("""(u) => fetch(u).then(async r => { if (!r.ok) return ''; const d = new Uint8Array(await r.arrayBuffer()); let s = '';
  for (let i = 0; i < d.length; i += 32768) s += String.fromCharCode.apply(null, d.subarray(i, i + 32768)); return btoa(s); }).catch(() => '')""")
private external fun jsAsset(url: String): Promise<JsString>

/** The APK's assets, served beside the page (build.json::web.static_assets). */
@OptIn(ExperimentalEncodingApi::class)
internal actual suspend fun platformAsset(path: String): ByteArray? =
    jsAsset("assets/$path").await<JsString>().toString().takeIf { it.isNotEmpty() }?.let { Base64.decode(it) }

internal actual fun platformImage(bytes: ByteArray): ImageBitmap? = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

/** github.com's /raw/ redirect carries no CORS header: a browser reads the same public file from the raw host. */
internal actual fun platformDataUrl(base: String): String =
    if (base.startsWith("https://github.com/")) base.replace("https://github.com/", "https://raw.githubusercontent.com/").replace("/raw/main/", "/main/") else base

internal actual fun platformCadEngine(): CadEngine = WasmCadEngine()

/** A browser has no "open with" from another app. */
@Composable
internal actual fun platformOpenedOverlay(): Boolean = false

internal actual fun platformSetup() {
    FleetConfigsExtensions.registerXrayPage { dark -> CadWebXrayPage(dark) }
}
