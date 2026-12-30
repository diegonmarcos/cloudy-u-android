package com.diegonmarcos.cloudnav.maps

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A travel mode declared in build.json::ui.travel_modes. */
data class RouteMode(
    val id: String, val label: String, val emoji: String,
    val engine: String, val costing: String, val avgSpeedKmh: Double, val estimated: Boolean,
)

/** distanceKm + durationSec + the route line as [lat,lon] points. */
data class RouteResult(
    val distanceKm: Double,
    val durationSec: Double,
    val geometry: List<DoubleArray>,
    val estimated: Boolean,
)

/** Routing without the request: the declared modes, the great-circle estimate, Valhalla's request URL and answer. */
object RouteEngine {
    private fun JsonObject.number(k: String): Double? = this[k]?.jsonPrimitive?.doubleOrNull

    fun modes(json: String): List<RouteMode> = runCatching {
        Json.parseToJsonElement(json).jsonArray.map { e ->
            val o = e.jsonObject
            val id = o.text("id") ?: ""
            RouteMode(id, o.text("label") ?: id, o.text("emoji") ?: "", o.text("engine") ?: "valhalla", o.text("costing") ?: "auto",
                o.number("avg_speed_kmh") ?: 50.0, o["estimated"]?.jsonPrimitive?.booleanOrNull ?: false)
        }
    }.getOrDefault(emptyList())

    fun geodesic(mode: RouteMode, stops: List<DoubleArray>): RouteResult {
        var km = 0.0
        for (i in 0 until stops.size - 1) km += haversineKm(stops[i][0], stops[i][1], stops[i + 1][0], stops[i + 1][1])
        val speed = if (mode.avgSpeedKmh > 0) mode.avgSpeedKmh else 1.0
        return RouteResult(km, km / speed * 3600.0, stops.map { doubleArrayOf(it[0], it[1]) }, true)
    }

    fun valhallaUrl(endpoint: String, mode: RouteMode, stops: List<DoubleArray>): String {
        val body = buildJsonObject {
            putJsonArray("locations") { stops.forEach { s -> addJsonObject { put("lat", s[0]); put("lon", s[1]) } } }
            put("costing", mode.costing)
            put("units", "kilometers")
        }.toString()
        return endpoint + "?json=" + formEncode(body)
    }

    /** Valhalla's answer; null when it holds no trip. */
    fun valhalla(mode: RouteMode, stops: List<DoubleArray>, response: String): RouteResult? = runCatching {
        val trip = Json.parseToJsonElement(response).jsonObject.child("trip") ?: return@runCatching null
        val summary = trip.child("summary") ?: return@runCatching null
        val geom = mutableListOf<DoubleArray>()
        trip.list("legs")?.forEach { leg -> leg.jsonObject.text("shape")?.let { geom += decodePolyline6(it) } }
        RouteResult(
            distanceKm = summary.number("length") ?: 0.0,
            durationSec = summary.number("time") ?: 0.0,
            geometry = if (geom.isNotEmpty()) geom else stops.map { doubleArrayOf(it[0], it[1]) },
            estimated = mode.estimated,
        )
    }.getOrNull()

    /** Decode a Google/Valhalla encoded polyline at precision 6 → [lat,lon]. */
    fun decodePolyline6(encoded: String): List<DoubleArray> {
        val out = mutableListOf<DoubleArray>()
        var index = 0; var lat = 0; var lon = 0
        val factor = 1e6
        while (index < encoded.length) {
            var shift = 0; var result = 0; var b: Int
            do { b = encoded[index++].code - 63; result = result or ((b and 0x1f) shl shift); shift += 5 } while (b >= 0x20)
            lat += if (result and 1 != 0) (result shr 1).inv() else result shr 1
            shift = 0; result = 0
            do { b = encoded[index++].code - 63; result = result or ((b and 0x1f) shl shift); shift += 5 } while (b >= 0x20)
            lon += if (result and 1 != 0) (result shr 1).inv() else result shr 1
            out.add(doubleArrayOf(lat / factor, lon / factor))
        }
        return out
    }

    private fun radians(deg: Double): Double = deg * (PI / 180.0)

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = radians(lat2 - lat1)
        val dLon = radians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(radians(lat1)) * cos(radians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return r * 2 * atan2(sqrt(a), sqrt(1 - a))
    }
}
