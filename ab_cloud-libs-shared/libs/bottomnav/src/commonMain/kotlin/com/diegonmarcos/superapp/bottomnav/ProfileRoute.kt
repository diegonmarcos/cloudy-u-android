package com.diegonmarcos.superapp.bottomnav

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * #2326 Profile is a PAGE of the app, not a dialog over it. [rememberAccountLauncher] owns one route per window; the scaffold that is handed
 * the launcher ([AppTopBarScaffold]) draws the page between its top bar and the bottom nav. The open flag is saveable (rotation, process death).
 */
public class ProfileRoute internal constructor(private val state: MutableState<Boolean>) {
    public val isOpen: Boolean get() = state.value
    public fun open() { state.value = true }
    public fun close() { state.value = false }

    /** True while a scaffold draws this route; a launcher no scaffold hosts falls back to the dialog form (with Close). */
    internal var hosted: Boolean by mutableStateOf(false)
    internal var openAccount: () -> Unit = {}

    /** The window y of the bottom nav's top edge (NaN = no bar on screen): the page ends there, so the bar stays visible and usable. */
    public var barTop: Float by mutableFloatStateOf(Float.NaN)
}

/** The routes by the launcher lambda that opens each, so a host recognises the `onAccount` it was handed without a new parameter in any app. */
public object ProfileRoutes {
    private val routes = mutableStateMapOf<() -> Unit, ProfileRoute>()
    public fun of(onAccount: () -> Unit): ProfileRoute? = routes[onAccount]

    /** Any navigation (a bottom nav tap, a title dropdown pick, Configs) leaves the Profile page. */
    public fun closeAll() { routes.values.forEach { it.close() } }
    internal fun add(launcher: () -> Unit, route: ProfileRoute) { routes[launcher] = route }
    internal fun remove(launcher: () -> Unit) { routes.remove(launcher) }
}

/** Provided by the scaffold to its content: the bottom nav reports where it starts. */
public val LocalProfileRoute: ProvidableCompositionLocal<ProfileRoute?> = staticCompositionLocalOf { null }

/** What the app's release holds now: the build commit of the published APK ("" = unknown, [error] says why). */
public class AppRelease(public val commit: String, public val error: String)

/** Provided by the scaffold that knows the app's release declaration (libs:ui-nav-bars); null = no release can be read here. */
public val LocalAppRelease: ProvidableCompositionLocal<(suspend () -> AppRelease)?> = staticCompositionLocalOf { null }

/** The gradient of the Profile cover band; the top bar paints the same base so bar and page read as one surface. */
public object ProfileCover {
    public val Base: Color = Color(0xFF221A66)
    public val Top: Brush = Brush.horizontalGradient(listOf(Color(0xFF4A3BD6), Base, Color(0xFF0F6FBF)))
    public val Band: Brush = Brush.verticalGradient(listOf(Base, Color(0xFF0D1020)))
}
