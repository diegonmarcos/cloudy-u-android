package com.diegonmarcos.cgomniverse.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.js.JsString
import kotlin.js.Promise
import kotlinx.coroutines.await
import org.jetbrains.skia.Image

// an iframe reports its src absolute: a relative one would differ on every update and reload the page
@JsFun("(u) => new URL(u, document.baseURI).href")
internal external fun jsAbsolute(url: String): String

@JsFun("(u) => fetch(u, { credentials: 'omit' }).then(r => r.ok ? r.arrayBuffer() : new ArrayBuffer(0)).then(b => { const d = new Uint8Array(b); let s = ''; for (let i = 0; i < d.length; i++) s += String.fromCharCode(d[i]); return btoa(s); }).catch(() => '')")
private external fun jsBytes(url: String): Promise<JsString>

/** The picture at [url] (a file of the page, or a public address that allows it); null while loading or when it cannot be read. */
@OptIn(ExperimentalEncodingApi::class)
@Composable
internal fun webImage(url: String?): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, url) {
        value = url?.let { u ->
            runCatching { Image.makeFromEncoded(Base64.decode(jsBytes(u).await<JsString>().toString())).toComposeImageBitmap() }.getOrNull()
        }
    }
    return image
}
