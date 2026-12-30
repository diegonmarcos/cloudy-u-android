package com.diegonmarcos.cloudnav.places

import com.diegonmarcos.cloudnav.PoiField
import com.diegonmarcos.cloudnav.maps.SearchHit
import com.diegonmarcos.cloudnav.tracker.fixed
import com.diegonmarcos.cloudnav.tracker.radians
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One data-driven row of the detail card: the field that matched and its value. */
data class PlaceDetailRow(val field: PoiField, val key: String, val value: String)

/** What the detail card shows for a hit; pure, so it is tested without a screen. */
class PlaceDetail(val meta: String, val rows: List<PlaceDetailRow>, val extra: Map<String, String>)

object PlaceDetailLogic {
    /** [originLat]/[originLon] = the user's current location for the distance readout (NaN when unknown, so the distance is omitted). */
    fun build(hit: SearchHit, originLat: Double, originLon: Double, fields: List<PoiField>): PlaceDetail {
        val meta = buildList {
            hit.type?.let { add(prettify(it)) }
            if (!originLat.isNaN() && !originLon.isNaN()) {
                val km = haversineKm(originLat, originLon, hit.lat, hit.lon)
                add(if (km < 1.0) "${(km * 1000).roundToInt()} m away" else "${fixed(km, 1)} km away")
            }
        }.joinToString("  ·  ")
        val shown = HashSet<String>()
        val rows = ArrayList<PlaceDetailRow>()
        fields.forEach { field ->
            val (key, value) = resolve(hit.tags, field) ?: return@forEach
            shown += key
            rows += PlaceDetailRow(field, key, value)
        }
        // Everything the API returned that no row showed; nothing hidden.
        return PlaceDetail(meta, rows, hit.tags.filterKeys { it !in shown && it != "name" })
    }

    /** First present of tag|alt -> (matchedKey, value). Null when none set. */
    fun resolve(tags: Map<String, String>, field: PoiField): Pair<String, String>? {
        (listOf(field.tag) + field.alt).forEach { k ->
            val v = tags[k]
            if (!v.isNullOrBlank()) return k to v
        }
        return null
    }

    /** What a tap on the row opens, with the value to open; null for a plain text row. */
    fun actionOf(row: PlaceDetailRow): Pair<PlaceAction, String>? = when (row.field.kind) {
        "url" -> PlaceAction.URL to urlOf(row.value)
        "phone" -> PlaceAction.PHONE to row.value
        "email" -> PlaceAction.EMAIL to row.value
        else -> null
    }

    fun prettify(s: String) = s.replace('_', ' ').replaceFirstChar { it.uppercase() }

    fun urlOf(raw: String) = if (raw.startsWith("http")) raw else "https://$raw"

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = radians(lat2 - lat1); val dLon = radians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(radians(lat1)) * cos(radians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return r * 2 * atan2(sqrt(a), sqrt(1 - a))
    }
}
