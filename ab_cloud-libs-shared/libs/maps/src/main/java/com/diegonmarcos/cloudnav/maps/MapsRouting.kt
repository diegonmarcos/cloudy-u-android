package com.diegonmarcos.cloudnav.maps

import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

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
    fun route(mode: RouteMode, stops: List<DoubleArray>): RouteResult? {
        if (stops.size < 2) return null
        if (mode.engine == "geodesic") return RouteEngine.geodesic(mode, stops)
        val body = httpGet(RouteEngine.valhallaUrl(BuildConfig.UI_ROUTING_ENDPOINT, mode, stops)) ?: return null
        return RouteEngine.valhalla(mode, stops, body)
    }

    private fun httpGet(url: String): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 30000
            setRequestProperty("User-Agent", "CloudNav/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally { conn.disconnect() }
    }.getOrNull()

    /** Decode a Google/Valhalla encoded polyline at precision 6 → [lat,lon]. */
    fun decodePolyline6(encoded: String): List<DoubleArray> = RouteEngine.decodePolyline6(encoded)

    // ── formatters (shared by the Routes UI) ─────────────────────────
    fun fmtDistance(km: Double): String =
        if (km < 1.0) "${(km * 1000).roundToInt()} m" else "%.1f km".format(km)

    fun fmtDuration(sec: Double): String {
        val total = (sec / 60).roundToInt()      // minutes
        val h = total / 60; val m = total % 60
        return if (h > 0) "${h} h ${m} min" else "${m} min"
    }
}
