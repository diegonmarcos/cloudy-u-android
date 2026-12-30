package com.diegonmarcos.cloudnav.tracker

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToLong

/**
 * The wire shape of the fleet door's `tracker/segments` and `tracker/daily` (contract version [VERSION]). Fields are only ever
 * added within a version; a rename or removal bumps it. Boards ME, MyHealth and MyTrips parse exactly this.
 */
object DayJson {
    const val VERSION = 1

    fun place(p: Place?): JsonObject? = p?.let {
        buildJsonObject {
            if (it.lat != null && it.lon != null) { put("lat", it.lat); put("lon", it.lon) }
            put("name", it.name ?: ""); put("street", it.street ?: ""); put("postcode", it.postcode ?: "")
            put("neighborhood", it.neighborhood ?: ""); put("city", it.city ?: ""); put("state", it.state ?: ""); put("country", it.country ?: "")
            put("address", it.address); put("category", it.category ?: "")
        }
    }

    fun segment(s: DaySeg): JsonObject = buildJsonObject {
        when (s) {
            is DaySeg.Stay -> {
                put("type", "stay"); put("kind", s.kind.name.lowercase())
                put("start", s.startMs); put("end", s.endMs); put("confirmed", s.confirmed); put("missing", s.missing)
                put("location", place(s.place) ?: JsonNull)
            }
            is DaySeg.Move -> {
                put("type", "move"); put("start", s.startMs); put("end", s.endMs)
                put("distance_m", s.distanceM.roundToLong()); put("steps", s.steps); put("avg_speed_mps", (s.avgSpeedMps * 100).roundToLong() / 100.0)
                put("moving_ms", s.movingMs); put("mode", s.mode.name.lowercase())
                put("from", place(s.from) ?: JsonNull); put("to", place(s.to) ?: JsonNull)
            }
        }
    }

    fun segments(day: List<DaySeg>, fromMs: Long, toMs: Long): JsonObject = buildJsonObject {
        put("version", VERSION); put("from", fromMs); put("to", toMs)
        putJsonArray("segments") { day.forEach { add(segment(it)) } }
    }

    fun daily(stats: List<DayStats>): JsonObject = buildJsonObject {
        put("version", VERSION)
        putJsonArray("days") {
            for (d in stats) addJsonObject {
                put("date", d.date.toString()); put("sleep_ms", d.sleepMs)
                put("sleep_h", (d.sleepMs / 3_600_000.0 * 10).roundToLong() / 10.0); put("sleep_city", d.sleepCity ?: "")
                put("walk_m", d.walkM.roundToLong()); put("run_m", d.runM.roundToLong())
                putJsonObject("vehicle_m") { d.vehicleM.forEach { (m, v) -> put(m.name.lowercase(), v.roundToLong()) } }
                putJsonObject("by_mode") {
                    d.summary.byMode.forEach { (m, st) -> putJsonObject(m.name.lowercase()) { put("distance_m", st.distanceM.roundToLong()); put("moving_ms", st.movingMs) } }
                }
                put("visits", d.summary.visits)
            }
        }
    }
}
