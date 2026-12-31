package com.diegonmarcos.cloudnav.maps

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * One basemap of build.json::ui.map_styles as MapLibre GL JS takes it: [style] is a style URL, or an inline style document
 * when [inline]; a hybrid draws the lines and labels of [overlayUrl] over its raster base.
 */
data class WebStyle(val key: String, val style: String, val inline: Boolean, val overlayUrl: String, val attribution: String)

/** The declared styles read for the browser's map, resolved as the phone resolves them (libs:maps' MapsBasemapPrefs). */
class WebStyles(json: String) {
    private val root: JsonObject = Json.parseToJsonElement(json) as JsonObject

    val order: List<String> = (root["order"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    val defaultFamilyVector: Boolean = root.text("default_family", "vector") == "vector"
    private val defaultStyle: String = root.text("default_style", "")

    /** A screen's own [screen] style against the choice: a pinned style wins, then the declared default, then the family. */
    fun resolve(screen: String, pinned: String?, preferVector: Boolean): String {
        pinned?.takeIf { it in order }?.let { return it }
        defaultStyle.takeIf { it in order }?.let { return it }
        return if (preferVector) entry(screen).text("vector_equivalent", screen) else screen
    }

    /** The style after [current] in the declared order, wrapping. */
    fun next(current: String): String = if (order.isEmpty()) current else order[(order.indexOf(current) + 1) % order.size]

    fun style(key: String): WebStyle {
        val o = entry(key)
        val attribution = o.text("attribution", "© OpenStreetMap contributors")
        val vector = o.text("vector_style_url", "")
        if (vector.isNotEmpty()) return WebStyle(key, vector, inline = false, overlayUrl = "", attribution = attribution)
        val hybrid = (o["hybrid"] as? JsonPrimitive)?.booleanOrNull == true
        val base = if (hybrid) entry(o.text("base_style", "satellite")) else o
        return WebStyle(key, raster(base), inline = true, overlayUrl = if (hybrid) o.text("vector_overlay_url", "") else "", attribution = attribution)
    }

    private fun raster(o: JsonObject): String = buildJsonObject {
        put("version", 8)
        put("glyphs", root.text("glyphs", "https://demotiles.maplibre.org/font/{fontstack}/{range}.pbf"))
        putJsonObject("sources") {
            putJsonObject("raster") {
                put("type", "raster")
                putJsonArray("tiles") { add(o.text("tiles", "https://tile.openstreetmap.org/{z}/{x}/{y}.png")) }
                put("tileSize", 256)
                put("maxzoom", (o["maxzoom"] as? JsonPrimitive)?.intOrNull ?: 19)
            }
        }
        putJsonArray("layers") {
            addJsonObject {
                put("id", "background")
                put("type", "background")
                putJsonObject("paint") { put("background-color", o.text("background", "#e8eef4")) }
            }
            addJsonObject {
                put("id", "raster")
                put("type", "raster")
                put("source", "raster")
            }
        }
    }.toString()

    private fun entry(key: String): JsonObject = root[key] as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.text(k: String, fallback: String): String = (this[k] as? JsonPrimitive)?.contentOrNull?.ifBlank { null } ?: fallback
}
