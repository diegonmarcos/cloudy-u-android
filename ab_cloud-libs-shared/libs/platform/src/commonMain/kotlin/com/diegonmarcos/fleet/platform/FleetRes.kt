package com.diegonmarcos.fleet.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette

/**
 * #2361 the app's res/values strings and colours by NAME, so a commonMain screen needs no R and no Context. One source on both targets: Android reads
 * the merged resources, the browser the table the generated web root builds from the same res/ files. Twin: platformFleetResources().
 */
interface FleetResources {
    fun string(name: String): String?
    fun color(name: String): Color?
}

@Composable
fun fleetResources(): FleetResources = platformFleetResources()

/** A missing name is an error on both targets, never a blank label. */
@Composable
fun fleetString(name: String): String = requireNotNull(fleetResources().string(name)) { "res: no string $name" }

@Composable
fun fleetColor(name: String): Color = requireNotNull(fleetResources().color(name)) { "res: no color $name" }

/** The fleet theme: libs:ui-kit's CloudKitTheme over the app's res/values colours app_surface, app_surface_raised, app_text, app_text_secondary, app_accent, app_outline and app_on_accent. */
@Composable
fun FleetTheme(content: @Composable () -> Unit) {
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

@Composable
internal expect fun platformFleetResources(): FleetResources
