package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.superapp.bottomnav.NavContext
import com.diegonmarcos.superapp.bottomnav.navContext

/** #2484 the view mode of Settings > UI: what the navigation is arranged for. */
public enum class FleetViewMode(public val id: String, public val label: String) {
    Phone("phone", "Phone"),
    Tablet("tablet", "Tablet"),
    Desktop("desktop", "Desktop"),
}

/** #2484 where the section bar sits. */
public enum class FleetNavPlacement(public val id: String, public val label: String) {
    Bottom("bottom", "Bottom"),
    Left("left", "Left side"),
    Top("top", "Top"),
}

/** Where an effective value comes from. */
public enum class FleetOrigin(public val label: String) {
    FleetDefault("Fleet default"),
    AppDeclared("App declaration"),
    ViewMode("View mode"),
    ThisApp("This app"),
}

public data class FleetValue<T>(val value: T, val origin: FleetOrigin)

/** THE fleet-wide defaults every app inherits until it keeps a value of its own. */
public object FleetDefaults {
    public val view: FleetViewMode = FleetViewMode.Phone
    public val theme: FleetTheme = FleetTheme.System
}

public fun resolveViewMode(chosen: String?): FleetValue<FleetViewMode> =
    FleetViewMode.entries.firstOrNull { it.id == chosen }?.let { FleetValue(it, FleetOrigin.ThisApp) }
        ?: FleetValue(FleetDefaults.view, FleetOrigin.FleetDefault)

/** A placement chosen here wins; else the view mode's (phone: bottom, tablet and desktop: left side). */
public fun resolvePlacement(chosen: String?, view: FleetValue<FleetViewMode>): FleetValue<FleetNavPlacement> =
    FleetNavPlacement.entries.firstOrNull { it.id == chosen }?.let { FleetValue(it, FleetOrigin.ThisApp) }
        ?: FleetValue(
            if (view.value == FleetViewMode.Phone) FleetNavPlacement.Bottom else FleetNavPlacement.Left,
            if (view.origin == FleetOrigin.ThisApp) FleetOrigin.ViewMode else FleetOrigin.FleetDefault,
        )

/** The keys of this app's own choices, in its `nav_ui` store; a key that is absent inherits. */
public object FleetPrefKeys {
    public const val VIEW: String = "view_mode"
    public const val PLACEMENT: String = "nav_placement"
    public const val THEME: String = "theme"
    public const val BUILD: String = "build"
    /** Source's last good reading of the release ([storeSeen]). */
    public const val SOURCE: String = "source_seen"
    /** #2497 the web build Source last launched, kept so it opens without a network. */
    public fun launched(kind: FleetBuildKind): String = "launched_" + kind.id
}

/** Bumped on every write, so what reads a choice redraws at once. */
internal object FleetPrefs {
    var version: Int by mutableIntStateOf(0)

    fun set(ctx: NavContext, key: String, value: String?) {
        platformSetUiPref(ctx, key, value)
        version++
    }
}

@Composable
internal fun fleetPref(key: String): String? {
    FleetPrefs.version
    return platformUiPref(navContext(), key)
}

@Composable
internal fun fleetViewMode(): FleetValue<FleetViewMode> = resolveViewMode(fleetPref(FleetPrefKeys.VIEW))

@Composable
internal fun fleetPlacement(): FleetValue<FleetNavPlacement> = resolvePlacement(fleetPref(FleetPrefKeys.PLACEMENT), fleetViewMode())

/** #2484 the web build this app is set to run instead of its native screens: kind, asset URL and publish stamp. */
public data class FleetWebChoice(val kind: FleetBuildKind, val url: String, val stamp: String) {
    public fun store(): String = listOf(kind.id, url, stamp).joinToString("|")

    public companion object {
        public fun of(text: String?): FleetWebChoice? {
            val p = text?.split('|') ?: return null
            val kind = FleetBuildKind.entries.firstOrNull { it.web && it.id == p[0] } ?: return null
            return if (p.size == 3 && p[1].startsWith("https://")) FleetWebChoice(kind, p[1], p[2]) else null
        }
    }
}
