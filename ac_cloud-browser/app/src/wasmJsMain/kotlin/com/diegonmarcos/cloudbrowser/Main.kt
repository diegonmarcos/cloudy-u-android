@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudbrowser

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.window.ComposeViewport
import com.diegonmarcos.cloudbrowser.web.BrowserWebApp
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.WasmAppPlatform
import com.diegonmarcos.fleet.platform.WasmFleetResources
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.js.Promise
import kotlinx.coroutines.await

@JsFun("() => location.hash.slice(1)")
private external fun jsHash(): String

@JsFun("(h) => { location.hash = h; }")
private external fun jsSetHash(h: String)

@JsFun("(f) => { window.addEventListener('hashchange', () => f()); }")
private external fun jsOnHash(f: () -> Unit)

/** What is on screen, for the headless walk (the canvas has no DOM to query). */
@JsFun("(s) => { document.body.dataset.browserPage = s; }")
private external fun jsShown(s: String)

@JsFun("(u) => fetch(u).then(r => r.arrayBuffer()).then(b => { const d = new Uint8Array(b); let s = ''; for (let i = 0; i < d.length; i++) s += String.fromCharCode(d[i]); return btoa(s); })")
private external fun jsBytes(url: String): Promise<JsString>

private fun color(name: String) = Color(webColors.getValue(name))

/** The browser's MainActivity: `#<section>` or `#<section>/<page>` in the address opens that page. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalEncodingApi::class)
fun main() {
    WasmFleetResources.strings = webStrings
    WasmFleetResources.colors = webColors
    val platform = WasmAppPlatform(MapDocs(webDocs))
    FleetPlatform.install(platform)
    ComposeViewport("root") {
        CompositionLocalProvider(LocalAppPlatform provides platform) {
            var route by remember { mutableStateOf(jsHash()) }
            LaunchedEffect(Unit) { jsOnHash { route = jsHash() } }
            val palette = remember {
                KitPalette(
                    surface = color("browser_surface"), surfaceSelected = color("browser_selected"), textPrimary = color("browser_text"),
                    textSecondary = color("browser_text_dim"), accent = color("browser_accent"), hairline = color("browser_hairline"), tileInk = color("browser_ink"),
                )
            }
            // Android draws an emoji through the system fallback; a browser has none, so the bundled one is loaded before anything draws
            val resolver = LocalFontFamilyResolver.current
            var fonts by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                runCatching { resolver.preload(FontFamily(Font("fleet-emoji", Base64.decode(jsBytes("emoji.ttf").await<JsString>().toString())))) }
                fonts = true
            }
            if (fonts) {
                BrowserWebApp(platform, webStrings.getValue("app_name"), palette, route) { jsSetHash(it) }
                LaunchedEffect(route) { jsShown(route) }
            }
        }
    }
}
