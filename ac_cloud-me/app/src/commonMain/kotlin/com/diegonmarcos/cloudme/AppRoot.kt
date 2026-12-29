package com.diegonmarcos.cloudme

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetPage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * #2354 the root the web page (and the parity run) draws: one page of build.json::web.screens_on_web, from the same documents the APK
 * packs (build.json::web.docs), with the screens the APK draws.
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    val scheme = darkColorScheme(
        primary = MeColors.primary, onPrimary = MeColors.onPrimary, background = MeColors.bg, surface = MeColors.surface,
        onSurface = MeColors.text, onSurfaceVariant = MeColors.textDim, surfaceVariant = MeColors.surfaceHigh, outline = MeColors.outline,
    )
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        MaterialTheme(colorScheme = scheme) {
            Box(Modifier.fillMaxSize().background(MeColors.bg)) {
                when (start) {
                    "nav-value" -> Notes(platform.docs.require("nav-value.json"), Modifier.fleetPage("nav-value"))
                    "performance" -> Notes(platform.docs.require("performance.json"), Modifier.fleetPage("performance"))
                    else -> platform.docs.document("roadmap-tree.json").let { doc ->
                        if (doc != null) FolderTreeScreen(doc, Modifier.fleetPage("roadmaps")) else VaultStateScreen(VaultData.EMPTY, {}, Modifier.fleetPage("roadmaps"))
                    }
                }
            }
        }
    }
}

/** A page whose stack holds notes only (data/ui/<section>/<page>.json). */
@Composable
private fun Notes(stack: String, modifier: Modifier) {
    val notes = remember(stack) { (parseJson(stack) as JsonArray).filterIsInstance<JsonObject>().filter { it.str("kind") == "note" } }
    StackColumn(modifier.fillMaxSize().verticalScroll(remember(stack) { ScrollState(0) })) { notes.forEach { NoteCard(it.str("title"), it.str("body")) } }
}
