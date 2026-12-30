package com.diegonmarcos.morpheus

import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse

/** The declared addresses the screen names (build.json::surfaces and the fleet's sign-in host). */
internal data class Surfaces(
    val daguUrl: String,
    val pacaUrl: String,
    val pacaDirect: String,
    val authHost: String,
    val superappPackage: String,
)

/** The APK's baked BuildConfig fields, the page's document bundle. */
internal expect fun platformSurfaces(): Surfaces

/** The probe registry dataset, or null while it has not been served. */
internal expect fun platformProbeRegistry(ctx: FleetContext): String?

/** Launches the SuperApp's fleet panel, or null where it cannot be opened. */
internal expect fun platformOpenFleetPanel(ctx: FleetContext): (() -> Unit)?

/** The web view for Dagu, Paca and the registry page, with the chrome's scroll hooks. */
internal expect fun platformMorpheusHost(ctx: FleetContext, state: MorpheusState, collapse: BottomNavCollapse, surfaceArgb: Int): WebHost
