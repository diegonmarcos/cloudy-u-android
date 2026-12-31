@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package com.diegonmarcos.cloudinbox

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlin.io.encoding.Base64
import kotlin.js.Promise
import kotlinx.coroutines.await
import org.jetbrains.skia.Image

@JsFun(
    "(u, t) => fetch(u, t ? {headers: {Authorization: 'Bearer ' + t}} : {}).then(r => r.ok ? r.arrayBuffer() : new ArrayBuffer(0))" +
        ".then(b => { const d = new Uint8Array(b); let s = ''; for (let i = 0; i < d.length; i++) s += String.fromCharCode(d[i]); return btoa(s); }).catch(() => '')",
)
private external fun jsBytes(url: String, token: String): Promise<JsString>

internal actual fun decodeImage(bytes: ByteArray): ImageBitmap? = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

internal actual suspend fun loadImage(url: String, token: String?): ImageBitmap? {
    val bytes = Base64.decode(jsBytes(url, token.orEmpty()).await<JsString>().toString())
    return if (bytes.isEmpty()) null else runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
}
