@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudwiki

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.diegonmarcos.fleet.emoji.EmojiFallback
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.KitUnavailable
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.WasmAppPlatform
import com.diegonmarcos.fleet.platform.WasmFleetResources

@JsFun("() => location.hash.slice(1)")
private external fun jsHash(): String

@JsFun("(f) => { window.addEventListener('hashchange', () => f()); }")
private external fun jsOnHash(f: () -> Unit)

/** What is on screen, for the headless walk (the canvas has no DOM to query). */
@JsFun("(s) => { document.body.dataset.wikiPage = s; }")
private external fun jsShown(s: String)

/** The browser's MainActivity: the shared AppRoot. `#<page>` in the address opens that page. */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    WasmFleetResources.strings = webStrings
    WasmFleetResources.colors = webColors
    val platform = WasmAppPlatform(MapDocs(webDocs))
    FleetPlatform.install(platform)
    ComposeViewport("root") {
        CompositionLocalProvider(LocalAppPlatform provides platform) {
            var page by remember { mutableStateOf(jsHash()) }
            LaunchedEffect(Unit) { jsOnHash { page = jsHash() } }
            EmojiFallback {
                AppRoot(platform, webStrings.getValue("app_name"), page, onOpen = { page = it }) { id ->
                    KitUnavailable(id, if (id == "settings") "The settings and permissions are the installed app's" else "This page is drawn from the repository clone the phone keeps; a browser has none")
                }
                LaunchedEffect(page) { jsShown(page) }
            }
        }
    }
}
