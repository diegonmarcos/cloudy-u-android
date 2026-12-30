@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class, androidx.compose.ui.text.ExperimentalTextApi::class)

package com.diegonmarcos.fleet.emoji

import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.sp
import kotlin.io.encoding.Base64
import kotlin.js.Promise
import kotlinx.coroutines.await
import kotlinx.coroutines.withTimeoutOrNull

/** The fleet's one emoji font (web-host/fonts, SIL OFL): fetched when a page runs and kept in the Cache API, part of no app's dist. */
private const val FONT_URL = "https://raw.githubusercontent.com/diegonmarcos/cloudy-u-android/main/ab_cloud-libs-shared/web-host/fonts/NotoEmoji.ttf"

@JsFun("() => location.hash.slice(1)")
private external fun jsHash(): String

@JsFun("(s) => { document.body.dataset.fleetReady = s; }")
private external fun jsProbeReady(s: String)

/** The font's bytes as base64, from the cache when it is there; empty when it cannot be had. */
@JsFun("(u) => { const body = r => { if (!r.ok) throw new Error(r.status); return r.arrayBuffer(); }; const read = typeof caches === 'undefined' ? fetch(u).then(body) : caches.open('fleet-fonts').then(c => c.match(u).then(hit => hit ? hit.arrayBuffer() : fetch(u).then(r => { const keep = r.clone(); return body(r).then(b => c.put(u, keep).then(() => b)); }))); return read.then(b => { const d = new Uint8Array(b); let s = ''; for (let i = 0; i < d.length; i += 32768) s += String.fromCharCode.apply(null, d.subarray(i, i + 32768)); return btoa(s); }).catch(() => ''); }")
private external fun jsFont(url: String): Promise<JsString>

/**
 * Android draws an emoji through its system fallback; a browser canvas has none. This registers the fleet's emoji font as a fallback
 * and then draws [content]: text laid out before the font is in keeps its missing-glyph boxes. Without the font (offline) the page draws.
 *
 * `#__emoji` and `#__box` are the walk's glyph probe (web-walk.mjs): an emoji the UI fonts lack, and a code point no font has.
 */
@Composable
fun EmojiFallback(content: @Composable () -> Unit) {
    val resolver = LocalFontFamilyResolver.current
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withTimeoutOrNull(10_000) {
            runCatching {
                val bytes = Base64.decode(jsFont(FONT_URL).await<JsString>().toString())
                // a TrueType file and nothing else: a test server answers an unknown URL with text
                if (bytes.size > 4 && bytes[0] == 0.toByte() && bytes[1] == 1.toByte()) {
                    resolver.preload(FontFamily(Font("fleet-emoji", bytes)))
                }
            }
        }
        done = true
    }
    if (!done) return
    val probe = remember { jsHash() }
    if (probe == "__emoji" || probe == "__box") {
        // on its own black ground: the page's canvas is white until the app's theme draws, where white glyphs are invisible
        BasicText(
            if (probe == "__emoji") "\uD83D\uDE86" else "\uE000",
            modifier = Modifier.background(Color.Black),
            style = TextStyle(color = Color.White, fontSize = 160.sp),
        )
        LaunchedEffect(Unit) { jsProbeReady(probe) }
    } else {
        content()
    }
}
