package com.diegonmarcos.cloudnav.tracker

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Tracker pages (#1156): pure mapping from the tracker provider's contract-v1 JSON (`tracker/segments`, `tracker/daily`,
 * `tracker/steps`, the SAME objects the fleet door serves, see [TrackerDebugApiProvider]) to the rows the pages draw. Nothing is
 * recomputed or copied here.
 */
data class TimelineRow(
    val type: String,        // STAY | MOVE
    val startMs: Long, val endMs: Long,
    val title: String,       // place name (STAY) or "from > to" (MOVE)
    val address: String,
    val lat: Double?, val lon: Double?,
    val mode: String,        // walk|car|... for MOVE, sleep|idle for STAY
    val distanceM: Long, val steps: Long,
    /** #1862 the city of the stay (a sleep's city sits under the strip); for a move, where it ended. */
    val city: String = "",
    /** #1862 the place has its own name (a named stay), not only a street or city. */
    val named: Boolean = false,
)

data class StepsRow(val date: String, val steps: Long)
data class SleepRow(val date: String, val hours: Double, val city: String)

object TrackerRows {
    private fun JsonObject.str(k: String) = optString(k, "").takeIf { it != "null" } ?: ""
    private fun JsonObject.dbl(k: String): Double? = optDouble(k).takeIf { !it.isNaN() }

    private fun placeTitle(p: JsonObject?): String = p?.let { it.str("name").ifBlank { it.str("street") }.ifBlank { it.str("city") } } ?: ""

    /** Every STAY / MOVE of `tracker/segments`, in order. */
    fun timeline(segments: JsonObject): List<TimelineRow> {
        val arr = segments.arr("segments") ?: return emptyList()
        return arr.map { it.jsonObject }.map { s ->
            if (s.optString("type") == "stay") {
                val loc = s.obj("location")
                TimelineRow("STAY", s.optLong("start"), s.optLong("end"),
                    placeTitle(loc).ifBlank { "Unnamed place" }, loc?.str("address") ?: "",
                    loc?.dbl("lat"), loc?.dbl("lon"), s.str("kind"), 0, 0, loc?.str("city") ?: "", (loc?.str("name") ?: "").isNotBlank())
            } else {
                val from = s.obj("from"); val to = s.obj("to")
                val title = listOf(placeTitle(from), placeTitle(to)).filter { it.isNotBlank() }.joinToString(" > ")
                TimelineRow("MOVE", s.optLong("start"), s.optLong("end"), title.ifBlank { "Move" }, to?.str("address") ?: "",
                    from?.dbl("lat"), from?.dbl("lon"), s.str("mode"), s.optLong("distance_m"), s.optLong("steps"), (to ?: from)?.str("city") ?: "")
            }
        }
    }

    /** `tracker/steps`: steps per day, newest first. */
    fun steps(j: JsonObject): List<StepsRow> {
        val arr = j.arr("days") ?: return emptyList()
        return arr.map { it.jsonObject }.map { StepsRow(it.optString("date"), it.optLong("steps")) }.sortedByDescending { it.date }
    }

    /** `tracker/daily`: sleep per day, newest first. */
    fun sleep(j: JsonObject): List<SleepRow> {
        val arr = j.arr("days") ?: return emptyList()
        return arr.map { it.jsonObject }.map { SleepRow(it.optString("date"), it.optDouble("sleep_h", 0.0), it.str("sleep_city")) }.sortedByDescending { it.date }
    }

    /** Bar heights 0..1 of [values] against their own maximum (all zero when there is no data). */
    fun bars(values: List<Double>): List<Float> {
        val max = values.maxOrNull() ?: return emptyList()
        return values.map { if (max <= 0.0) 0f else (it / max).toFloat().coerceIn(0f, 1f) }
    }
}
