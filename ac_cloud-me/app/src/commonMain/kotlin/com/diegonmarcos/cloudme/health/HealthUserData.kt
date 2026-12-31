package com.diegonmarcos.cloudme.health

import com.diegonmarcos.cloudme.list
import com.diegonmarcos.cloudme.objs
import com.diegonmarcos.cloudme.parseJson
import com.diegonmarcos.cloudme.str
import com.diegonmarcos.cloudme.text
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Everything the user types or ticks in Health, as one value. It is stored as ONE JSON string: on the phone in the
 * SharedPreferences file HealthUserStore.PREFS (declared in fleet-config.json as a migrating `config` store, so
 * the new-phone migration carries it), in the browser under the same name. Health Connect readings are never copied in here: trackers read them live.
 */
data class Measurement(val t: Long, val massKg: Double?, val heightCm: Double?, val bfPct: Double?)
data class LabResult(val marker: String, val value: Double, val t: Long)
data class WorkoutEntry(val date: String, val day: String, val exercise: String, val done: Boolean, val loadKg: Double?)

data class HealthUserData(
    val measurements: List<Measurement> = emptyList(),
    val labs: List<LabResult> = emptyList(),
    /** "yyyy-MM-dd:<event id>" for every plan event ticked off. */
    val done: Set<String> = emptySet(),
    /** Shopping list ids ticked as bought this week: "<week key>:<item id or extra text>". */
    val shopChecked: Set<String> = emptySet(),
    val shopExtra: List<String> = emptyList(),
    val workout: List<WorkoutEntry> = emptyList(),
    val activity: String? = null,
    val sleepTargetH: Double? = null,
    val dossierNotes: String = "",
    val dossierSections: Set<String>? = null,
    /** #2471 Performance > Gym: the bodyweight typed there (null = the declared default) and every saved working set. */
    val gymBodyweight: Double? = null,
    val gymLogs: List<GymLog> = emptyList(),
) {
    fun latestMeasure(): Measurement? = measurements.maxByOrNull { it.t }

    fun withMeasurement(m: Measurement) = copy(measurements = (measurements + m).sortedBy { it.t })
    fun withLab(l: LabResult) = copy(labs = (labs + l).sortedBy { it.t })
    fun labsFor(marker: String) = labs.filter { it.marker == marker }.sortedBy { it.t }
    fun toggled(set: Set<String>, key: String) = if (key in set) set - key else set + key
    fun withWorkout(e: WorkoutEntry) =
        copy(workout = workout.filterNot { it.date == e.date && it.day == e.day && it.exercise == e.exercise } + e)

    fun toJson(): String = buildJsonObject {
        putJsonArray("measurements") {
            measurements.forEach {
                addJsonObject { put("t", it.t); it.massKg?.let { v -> put("mass", v) }; it.heightCm?.let { v -> put("height", v) }; it.bfPct?.let { v -> put("bf", v) } }
            }
        }
        putJsonArray("labs") { labs.forEach { addJsonObject { put("marker", it.marker); put("value", it.value); put("t", it.t) } } }
        putJsonArray("done") { done.forEach { add(JsonPrimitive(it)) } }
        putJsonArray("shop_checked") { shopChecked.forEach { add(JsonPrimitive(it)) } }
        putJsonArray("shop_extra") { shopExtra.forEach { add(JsonPrimitive(it)) } }
        putJsonArray("workout") {
            workout.forEach {
                addJsonObject { put("date", it.date); put("day", it.day); put("exercise", it.exercise); put("done", it.done); it.loadKg?.let { v -> put("load", v) } }
            }
        }
        activity?.let { put("activity", it) }
        sleepTargetH?.let { put("sleep_target_h", it) }
        put("dossier_notes", dossierNotes)
        dossierSections?.let { s -> putJsonArray("dossier_sections") { s.forEach { add(JsonPrimitive(it)) } } }
        gymBodyweight?.let { put("gym_bodyweight", it) }
        putJsonArray("gym_logs") {
            gymLogs.forEach { addJsonObject { put("date", it.date); put("muscle", it.muscle); put("weight", it.weight); put("reps", it.reps); put("exercise", it.exercise); put("t", it.t) } }
        }
    }.toString()

    companion object {
        /** A required value: absent or JSON null throws, which makes the whole record read as empty (org.json's getString / getDouble). */
        private fun JsonObject.need(k: String): String = requireNotNull(this[k]?.takeIf { it !is JsonNull }) { "no '$k'" }.text
        private fun JsonObject.dbl(k: String): Double? = this[k]?.takeIf { it !is JsonNull }?.text?.toDouble()
        private fun JsonObject.strs(k: String): List<String> = list(k).map { it.text }

        /** Blank or malformed text is an empty record, never a crash. */
        fun fromJson(text: String?): HealthUserData {
            if (text.isNullOrBlank()) return HealthUserData()
            return runCatching {
                val o = parseJson(text) as JsonObject
                HealthUserData(
                    measurements = o.objs("measurements").map { Measurement(it.need("t").toLong(), it.dbl("mass"), it.dbl("height"), it.dbl("bf")) },
                    labs = o.objs("labs").map { LabResult(it.need("marker"), it.need("value").toDouble(), it.need("t").toLong()) },
                    done = o.strs("done").toSet(),
                    shopChecked = o.strs("shop_checked").toSet(),
                    shopExtra = o.strs("shop_extra"),
                    workout = o.objs("workout").map { WorkoutEntry(it.need("date"), it.need("day"), it.need("exercise"), it.str("done") == "true", it.dbl("load")) },
                    activity = o.str("activity").ifBlank { null },
                    sleepTargetH = o.dbl("sleep_target_h"),
                    dossierNotes = o.str("dossier_notes"),
                    dossierSections = (o["dossier_sections"] as? JsonArray)?.map { it.text }?.toSet(),
                    gymBodyweight = o.dbl("gym_bodyweight"),
                    gymLogs = o.objs("gym_logs").map {
                        GymLog(it.need("date"), it.need("muscle"), it.need("weight").toDouble(), it.need("reps").toInt(), it.str("exercise"), it.str("t").toLongOrNull() ?: 0L)
                    },
                )
            }.getOrDefault(HealthUserData())
        }
    }
}
