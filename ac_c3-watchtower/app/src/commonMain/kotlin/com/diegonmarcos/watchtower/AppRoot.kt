package com.diegonmarcos.watchtower

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.colorResource
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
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
        fun c(id: Int) = colorResource(id).toArgb()
        val palette = KitPalette.fromArgb(
            surface = c(R.color.kit_surface),
            surfaceSelected = c(R.color.kit_surface_selected),
            textPrimary = c(R.color.kit_text_primary),
            textSecondary = c(R.color.kit_text_secondary),
            accent = c(R.color.kit_accent),
            hairline = c(R.color.kit_hairline),
            tileInk = c(R.color.kit_tile_ink),
            bad = c(R.color.kit_bad),
        )
        CloudKitTheme(palette) { WatchtowerScreen() }
    }
}
