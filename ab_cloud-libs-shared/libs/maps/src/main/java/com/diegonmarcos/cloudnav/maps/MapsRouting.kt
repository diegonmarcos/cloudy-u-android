package com.diegonmarcos.cloudnav.maps

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.runBlocking

/**
 * Route geometry + per-mode distance/time. Data-driven travel modes
 * (build.json::ui.travel_modes, baked UI_TRAVEL_MODES_B64):
 *   • engine "valhalla" → real road route via the FOSSGIS Valhalla endpoint
 *     (UI_ROUTING_ENDPOINT), `costing` = auto/pedestrian/bicycle/bus. Returns
 *     true distance + time + the decoded polyline to draw.
 *   • engine "geodesic" → great-circle straight line ÷ avg_speed_kmh (boat /
 *     flight / swim — no router does these). `estimated` flags approximations.
 *
 * All calls MUST run off the main thread.
 */
object MapsRouting {

    fun modes(): List<RouteMode> = RouteEngine.modes(String(Base64.decode(BuildConfig.UI_TRAVEL_MODES_B64, Base64.DEFAULT)))

    fun defaultModeId(): String = BuildConfig.UI_DEFAULT_TRAVEL_MODE.ifBlank { modes().firstOrNull()?.id ?: "car" }

    /** Compute a route through [stops] ([lat,lon] each, ≥2) for [mode]. Returns
     *  null on failure / too few stops. */
    fun route(ctx: Context, mode: RouteMode, stops: List<DoubleArray>): RouteResult? =
        runBlocking { androidPlaces(ctx, UrlPlaceHttp("CloudNav/${BuildConfig.VERSION_NAME}", 12000, 30000)).route(mode, stops) }

    /** Decode a Google/Valhalla encoded polyline at precision 6 → [lat,lon]. */
    fun decodePolyline6(encoded: String): List<DoubleArray> = RouteEngine.decodePolyline6(encoded)
}
