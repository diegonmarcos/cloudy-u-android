package com.diegonmarcos.capitalfinterm.ui

import androidx.compose.runtime.Composable
import com.diegonmarcos.capitalfinterm.platformReduceMotion
import com.diegonmarcos.capitalfinterm.ui.fin.FinTheme
import com.diegonmarcos.capitalfinterm.ui.fin.FinUi
import com.diegonmarcos.fleet.platform.fleetColor
import com.diegonmarcos.fleet.platform.fleetContext
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette

/** Dark is the fleet default (#336): libs:ui-kit's CloudKitTheme over the palette of res/values/colors.xml, the one place it is spelled. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val ctx = fleetContext()
    FinUi.load(ctx)
    // Reduce motion follows the system: no shimmer, no tape scroll, no flash.
    val still = platformReduceMotion(ctx)
    val palette = KitPalette(
        surface = fleetColor("app_surface"),
        surfaceSelected = fleetColor("app_surface_raised"),
        textPrimary = fleetColor("app_text"),
        textSecondary = fleetColor("app_text_secondary"),
        accent = fleetColor("app_accent"),
        hairline = fleetColor("app_outline"),
        tileInk = fleetColor("app_on_accent"),
    )
    CloudKitTheme(palette) { FinTheme(cvd = FinUi.cvd, reduceMotion = still, content = content) }
}
