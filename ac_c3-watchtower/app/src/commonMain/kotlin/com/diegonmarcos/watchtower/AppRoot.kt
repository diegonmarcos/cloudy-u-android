package com.diegonmarcos.watchtower

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toArgb
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetColor
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette

/**
 * #2294 THE root of WatchTower on both targets: MainActivity calls it with the Android platform, the generated web host with the browser's
 * (build.json::web.entry). One screen, so [start] (the build.json::ui page id) has only one value to name.
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        @Composable
        fun c(name: String) = fleetColor(name).toArgb()
        val palette = KitPalette.fromArgb(
            surface = c("kit_surface"),
            surfaceSelected = c("kit_surface_selected"),
            textPrimary = c("kit_text_primary"),
            textSecondary = c("kit_text_secondary"),
            accent = c("kit_accent"),
            hairline = c("kit_hairline"),
            tileInk = c("kit_tile_ink"),
            bad = c("kit_bad"),
        )
        CloudKitTheme(palette) { WatchtowerScreen() }
    }
}
