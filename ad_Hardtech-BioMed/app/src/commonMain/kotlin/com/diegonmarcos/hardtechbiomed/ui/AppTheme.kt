package com.diegonmarcos.hardtechbiomed.ui

import androidx.compose.runtime.Composable
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.fleet.platform.fleetColor

/** Dark is the fleet default (#336): libs:ui-kit's CloudKitTheme over the palette of res/values/colors.xml, the one place it is spelled. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val palette = KitPalette(
        surface = fleetColor("app_surface"),
        surfaceSelected = fleetColor("app_surface_raised"),
        textPrimary = fleetColor("app_text"),
        textSecondary = fleetColor("app_text_secondary"),
        accent = fleetColor("app_accent"),
        hairline = fleetColor("app_outline"),
        tileInk = fleetColor("app_on_accent"),
    )
    CloudKitTheme(palette, content)
}
