package com.diegonmarcos.cloudnav.maps

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max

/** One provider of build.json::ui.maps_providers. [endpoint] is the reverse / POI URL template, [searchEndpoint] the forward one. */
data class MapsProvider(
    val id: String,
    val label: String,
    val kinds: List<String>,
    val host: String,
    val freeTier: String,
    val requiresApiKey: Boolean,
    val endpoint: String,
    val searchEndpoint: String,
)

/** What is asked of the place providers, without the request: which provider, which URL, which body. */
object PlaceRequests {
    /** The declared providers; empty when the declaration does not parse. */
    fun providers(json: String): List<MapsProvider> = runCatching {
        Json.parseToJsonElement(json).jsonArray.map { e ->
            val o = e.jsonObject
            MapsProvider(
                id = o.text("id") ?: "",
                label = o.text("label") ?: "",
                kinds = o.list("kind")?.map { it.jsonPrimitive.content } ?: emptyList(),
                host = o.text("host") ?: "free-noauth",
                freeTier = o.text("free_tier") ?: "",
                requiresApiKey = o["requires_api_key"]?.jsonPrimitive?.booleanOrNull ?: false,
                endpoint = o.text("endpoint") ?: "",
                searchEndpoint = o.text("search_endpoint") ?: "",
            )
        }
    }.getOrDefault(emptyList())

    /** The chosen provider of a slot, else the first one that serves it. */
    fun searchProvider(all: List<MapsProvider>, chosen: String): MapsProvider? =
        all.firstOrNull { it.id == chosen && it.searchEndpoint.isNotEmpty() }
            ?: all.firstOrNull { "search" in it.kinds && it.searchEndpoint.isNotEmpty() }

    fun poiProvider(all: List<MapsProvider>, chosen: String): MapsProvider? =
        all.firstOrNull { it.id == chosen && it.endpoint.isNotEmpty() }
            ?: all.firstOrNull { "poi" in it.kinds && it.endpoint.isNotEmpty() }

    fun reverseUrl(p: MapsProvider, lat: Double, lon: Double, key: String): String =
        p.endpoint.replace("{lat}", lat.toString()).replace("{lon}", lon.toString()).replace("{key}", key)

    /** The forward search. A radius scope bounds a Nominatim-family search to a box around the focus; Photon only biases. */
    fun searchUrl(p: MapsProvider, query: String, focusLat: Double, focusLon: Double, radiusKm: Double, key: String): String {
        var url = p.searchEndpoint
            .replace("{q}", formEncode(query))
            .replace("{lat}", focusLat.toString())
            .replace("{lon}", focusLon.toString())
            .replace("{key}", key)
        if (radiusKm > 0 && (focusLat != 0.0 || focusLon != 0.0) && PlaceParsing.isNominatimFamily(p.id)) {
            val latDeg = radiusKm / 111.0
            val lonDeg = radiusKm / (111.0 * max(0.1, cos(focusLat * (PI / 180.0))))
            url += "&viewbox=${focusLon - lonDeg},${focusLat + latDeg},${focusLon + lonDeg},${focusLat - latDeg}&bounded=1"
        }
        return url
    }

    /** The Overpass form body for every `key=value` node, way and relation in the box; null when [tagQuery] is not one. */
    fun poiBody(tagQuery: String, south: Double, west: Double, north: Double, east: Double, limit: Int): String? {
        val parts = tagQuery.split("=")
        val k = parts.getOrElse(0) { "" }
        val v = parts.getOrElse(1) { "" }
        if (k.isBlank() || v.isBlank()) return null
        val bbox = "$south,$west,$north,$east"
        val ql = "[out:json][timeout:25];\n(\n  node[\"$k\"=\"$v\"]($bbox);\n  way[\"$k\"=\"$v\"]($bbox);\n" +
            "  relation[\"$k\"=\"$v\"]($bbox);\n);\nout center $limit;"
        return "data=" + formEncode(ql)
    }
}
