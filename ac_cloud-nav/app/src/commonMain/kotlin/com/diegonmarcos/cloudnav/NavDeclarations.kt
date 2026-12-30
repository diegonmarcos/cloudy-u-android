package com.diegonmarcos.cloudnav

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// The shell declarations of build.json::ui.*, shared by the APK (NavConfig) and the web build.

data class SearchIsland(val id: String, val label: String, val icon: String, val action: String)
data class PlaceCategory(val id: String, val label: String, val icon: String, val query: String, val emoji: String)

data class SearchScope(val id: String, val label: String, val emoji: String, val radiusKm: Double)

/** Navigation-tab vehicle cockpit profile. Drives the instrument panel + map camera. */
data class CockpitMode(
    val id: String,
    val label: String,
    val emoji: String,
    val accent: Int,          // ARGB int
    val style: String,        // map_styles key
    val zoom: Double,
    val tilt: Double,
    val followBearing: Boolean,
    val speedUnit: String,    // kmh | kn | mph
    val altUnit: String,      // m | ft
    val gauges: List<String>, // ordered instrument ids
)

object NavDeclarations {
    fun islands(json: String): List<SearchIsland> = objects(json).map { o ->
        SearchIsland(o.need("id"), o.need("label"), o.text("icon", "star"), o.text("action", ""))
    }

    fun placeCategories(json: String): List<PlaceCategory> = objects(json).map { o ->
        PlaceCategory(o.need("id"), o.need("label"), o.text("icon", "place"), o.text("query", ""), o.text("emoji", ""))
    }

    fun poiDetailFields(json: String): List<PoiField> = objects(json).map { o ->
        PoiField(
            tag = o.need("tag"),
            alt = o.strings("alt"),
            label = o.text("label", o.need("tag")),
            emoji = o.text("emoji", ""),
            kind = o.text("kind", "text"),
        )
    }

    fun searchScopes(json: String): List<SearchScope> = objects(json).map { o ->
        SearchScope(o.need("id"), o.text("label", o.need("id")), o.text("emoji", ""), o.number("radius_km", 0.0))
    }

    fun cockpitModes(json: String): List<CockpitMode> = objects(json).map { o ->
        CockpitMode(
            id = o.need("id"),
            label = o.text("label", o.need("id")),
            emoji = o.text("emoji", ""),
            accent = color(o.text("accent", "#4DA3FF"), DEFAULT_ACCENT),
            style = o.text("style", "dark"),
            zoom = o.number("zoom", 17.0),
            tilt = o.number("tilt", 0.0),
            followBearing = (o["follow_bearing"]?.jsonPrimitive?.booleanOrNull) ?: true,
            speedUnit = o.text("speed_unit", "kmh"),
            altUnit = o.text("alt_unit", "m"),
            gauges = o.strings("gauges"),
        )
    }

    /** `#RRGGBB` (opaque) or `#AARRGGBB` as an ARGB int; [fallback] for anything else. */
    fun color(hex: String, fallback: Int): Int {
        if (!hex.startsWith("#") || (hex.length != 7 && hex.length != 9)) return fallback
        val v = hex.substring(1).toLongOrNull(16) ?: return fallback
        return (if (hex.length == 7) v or 0xFF000000L else v).toInt()
    }

    private val DEFAULT_ACCENT = 0xFF4DA3FF.toInt()

    private fun objects(json: String): List<JsonObject> = Json.parseToJsonElement(json).jsonArray.map { it.jsonObject }
    private fun JsonObject.need(k: String): String = getValue(k).jsonPrimitive.content
    private fun JsonObject.text(k: String, fallback: String): String = this[k]?.jsonPrimitive?.content ?: fallback
    private fun JsonObject.number(k: String, fallback: Double): Double = this[k]?.jsonPrimitive?.doubleOrNull ?: fallback
    private fun JsonObject.strings(k: String): List<String> =
        (this[k] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()
}
