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
import androidx.compose.ui.window.ComposeViewport
import com.diegonmarcos.cloudbrowser.web.BrowserWebApp
import com.diegonmarcos.fleet.emoji.EmojiFallback
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.WasmAppPlatform
import com.diegonmarcos.fleet.platform.WasmFleetResources
import com.diegonmarcos.superapp.uikit.KitPalette

@JsFun("() => location.hash.slice(1)")
private external fun jsHash(): String

@JsFun("(h) => { location.hash = h; }")
private external fun jsSetHash(h: String)

@JsFun("(f) => { window.addEventListener('hashchange', () => f()); }")
private external fun jsOnHash(f: () -> Unit)

/** What is on screen, for the headless walk (the canvas has no DOM to query). */
@JsFun("(s) => { document.body.dataset.browserPage = s; }")
private external fun jsShown(s: String)

private fun color(name: String) = Color(webColors.getValue(name))

/** The browser's MainActivity: `#<section>` or `#<section>/<page>` in the address opens that page. */
@OptIn(ExperimentalComposeUiApi::class)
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
            EmojiFallback {
                BrowserWebApp(platform, webStrings.getValue("app_name"), palette, route) { jsSetHash(it) }
                LaunchedEffect(route) { jsShown(route) }
            }
        }
    }
}
