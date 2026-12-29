package com.diegonmarcos.cloudcalc

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.WasmAppPlatform
import com.diegonmarcos.fleet.platform.WasmFleetResources

/** The browser's MainActivity: the shared AppRoot on the Graph page, the one page the web draws so far. */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    WasmFleetResources.strings = webStrings
    WasmFleetResources.colors = webColors
    val platform = WasmAppPlatform(MapDocs(webDocs))
    FleetPlatform.install(platform)
    ComposeViewport("root") {
        CompositionLocalProvider(LocalAppPlatform provides platform) { AppRoot(platform, "graph") }
    }
}
