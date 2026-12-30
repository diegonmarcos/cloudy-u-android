package com.diegonmarcos.cloudnav.maps

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToLong

/** One forward-search / POI result. [type] is the OSM class/amenity tag
 *  when known (used for icon/colour selection by callers). [tags] carries
 *  the full raw OSM tag set for POI hits (website, phone, opening_hours,
 *  addr:*, …) so the detail sheet can surface everything the API returned. */
data class SearchHit(
    val title: String,
    val subtitle: String?,
    val lat: Double,
    val lon: Double,
    val type: String?,
    val tags: Map<String, String> = emptyMap(),
)

data class ReverseResult(
    val placeName: String?,
    val neighborhood: String?,
    val city: String?,
    val country: String?,
)

/** The place providers' wire formats (Nominatim, LocationIQ, Photon, Overpass) and the search cache's stored form. */
object PlaceParsing {
    private fun root(body: String): JsonObject = Json.parseToJsonElement(body).jsonObject
    private fun JsonObject.number(k: String): Double = getValue(k).jsonPrimitive.double

    /** A forward-search response as ranked [SearchHit]s; empty when it does not parse. Add a branch when wiring a new provider. */
    fun search(providerId: String, body: String): List<SearchHit> = runCatching {
        when (providerId) {
            "nominatim_public", "nominatim_self", "locationiq" ->
                // JSON array of {display_name, lat, lon, type, class, address}.
                Json.parseToJsonElement(body).jsonArray.mapNotNull { e ->
                    val o = e.jsonObject
                    val lat = o.text("lat")?.toDoubleOrNull() ?: return@mapNotNull null
                    val lon = o.text("lon")?.toDoubleOrNull() ?: return@mapNotNull null
                    val display = o.text("display_name") ?: "Result"
                    SearchHit(
                        title = display.substringBefore(",").trim().ifEmpty { display },
                        subtitle = display.substringAfter(",", "").trim().ifEmpty { null },
                        lat = lat, lon = lon,
                        type = o.text("type") ?: o.text("class"),
                    )
                }
            "photon_public", "photon_self" ->
                // GeoJSON FeatureCollection. geometry.coordinates = [lon,lat].
                root(body).list("features")?.mapNotNull { e ->
                    val f = e.jsonObject
                    val coords = f.child("geometry")?.list("coordinates") ?: return@mapNotNull null
                    if (coords.size < 2) return@mapNotNull null
                    val p = f.child("properties") ?: JsonObject(emptyMap())
                    SearchHit(
                        p.text("name") ?: p.text("street") ?: p.text("city") ?: "Result",
                        listOfNotNull(p.text("city"), p.text("state"), p.text("country")).joinToString(", ").ifEmpty { null },
                        coords[1].jsonPrimitive.double, coords[0].jsonPrimitive.double, p.text("osm_value"),
                    )
                } ?: emptyList()
            else -> emptyList()
        }
    }.getOrDefault(emptyList())

    /** An Overpass `out center` response as POI [SearchHit]s. */
    fun overpass(body: String): List<SearchHit> = runCatching {
        root(body).list("elements")?.mapNotNull { el ->
            val e = el.jsonObject
            val at = if (e.containsKey("lat") && e.containsKey("lon")) e else e.child("center") ?: return@mapNotNull null
            val tags = e.child("tags") ?: JsonObject(emptyMap())
            SearchHit(
                tags.text("name") ?: "(unnamed)",
                listOfNotNull(tags.text("cuisine"), tags.text("addr:street"), tags.text("opening_hours")).joinToString(" · ").ifEmpty { null },
                at.number("lat"), at.number("lon"),
                type = tags.text("amenity") ?: tags.text("shop") ?: tags.text("tourism") ?: tags.text("leisure"),
                tags = tags.strings(),
            )
        } ?: emptyList()
    }.getOrDefault(emptyList())

    /** A reverse-geocode answer; null when the provider's response holds no place. */
    fun reverse(providerId: String, body: String): ReverseResult? = runCatching {
        when (providerId) {
            "nominatim_public", "nominatim_self", "locationiq" -> {
                // {display_name, address: {neighbourhood, suburb, city, town, village, country, ...}}; LocationIQ mirrors it.
                val root = root(body)
                root.child("address")?.let { addr ->
                    ReverseResult(
                        placeName = root.text("display_name"),
                        neighborhood = addr.text("neighbourhood") ?: addr.text("suburb"),
                        city = addr.text("city") ?: addr.text("town") ?: if (providerId == "locationiq") null else addr.text("village"),
                        country = addr.text("country"),
                    )
                }
            }
            "photon_public", "photon_self" -> {
                // GeoJSON FeatureCollection, the first feature is the best match.
                (root(body).list("features")?.firstOrNull() as? JsonObject)?.child("properties")?.let { p ->
                    ReverseResult(placeName = p.text("name"), neighborhood = p.text("district") ?: p.text("locality"), city = p.text("city"), country = p.text("country"))
                }
            }
            else -> null
        }
    }.getOrNull()

    fun isNominatimFamily(id: String): Boolean = id.startsWith("nominatim") || id == "locationiq"

    fun cacheKeyForward(query: String, focusLat: Double, focusLon: Double, radiusKm: Double = 0.0): String =
        "fwd:" + query.trim().lowercase() + "@" + round(focusLat, 10) + "," + round(focusLon, 10) + "|r" + radiusKm.toInt()

    fun cacheKeyPoi(tag: String, s: Double, w: Double, n: Double, e: Double): String =
        "poi:" + tag.trim().lowercase() + "@" + round(s, 100) + "," + round(w, 100) + "," + round(n, 100) + "," + round(e, 100)

    /** Round to 1/[factor] precision, locale-independent (Double.toString uses '.'). */
    private fun round(v: Double, factor: Int): String = ((v * factor).roundToLong() / factor.toDouble()).toString()

    fun hitsToJson(hits: List<SearchHit>): String = buildJsonArray {
        for (h in hits) addJsonObject {
            put("t", h.title)
            h.subtitle?.let { put("s", it) }
            put("la", h.lat); put("lo", h.lon)
            h.type?.let { put("ty", it) }
            if (h.tags.isNotEmpty()) putJsonObject("tg") { h.tags.forEach { (k, v) -> put(k, v) } }
        }
    }.toString()

    fun hitsFromJson(json: String): List<SearchHit> = runCatching {
        Json.parseToJsonElement(json).jsonArray.map { e ->
            val o = e.jsonObject
            SearchHit(o.text("t") ?: "", o.text("s"), o.number("la"), o.number("lo"), o.text("ty"), o.child("tg")?.strings() ?: emptyMap())
        }
    }.getOrDefault(emptyList())

    /** An object of string values as a map (OSM tag sets). */
    private fun JsonObject.strings(): Map<String, String> =
        entries.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.let { k to it.content } }.toMap()
}
