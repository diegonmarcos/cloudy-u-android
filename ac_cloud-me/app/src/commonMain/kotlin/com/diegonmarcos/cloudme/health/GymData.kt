package com.diegonmarcos.cloudme.health

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** #2471 Health > Performance > Gym: the declared strength standards (data/health/health_gym.json) and the arithmetic on them. */
data class GymTier(val name: String, val mult: Double, val label: String)
data class GymExercise(
    val id: String, val name: String, val category: String, val equipment: List<String>,
    val standardType: String, val unitText: String, val tips: String, val art: String,
)
data class GymMuscle(
    val id: String, val name: String, val standard: String, val standardNote: String, val benchmark: String,
    val tiers: List<GymTier>, val exercises: List<GymExercise>,
)
data class GymLegend(val tier: String, val name: String, val range: String)
data class GymRating(val below: Double, val tier: String, val name: String)
data class GymFilter(val id: String, val label: String, val equipment: String)

/** The best working set of one muscle on [date] (yyyy-MM-dd); the history stays, the page shows today's. */
data class GymLog(val date: String, val muscle: String, val weight: Double, val reps: Int, val exercise: String, val t: Long)

data class GymDecl(
    val title: String, val badge: String, val eyebrow: String, val subtitle: String,
    val defaultBodyweight: Double, val bodyweightMin: Double, val bodyweightMax: Double, val weightStep: Double, val defaultReps: Int,
    val legend: List<GymLegend>, val ratings: List<GymRating>, val filters: List<GymFilter>,
    val sample: List<GymLog>, val muscles: List<GymMuscle>,
) {
    companion object {
        const val FILE = "health_gym.json"

        fun parse(text: String): GymDecl {
            val o = Json.parseToJsonElement(text).jsonObject
            fun JsonObject.s(k: String) = getValue(k).jsonPrimitive.content
            fun JsonObject.d(k: String) = getValue(k).jsonPrimitive.double
            fun JsonObject.i(k: String) = getValue(k).jsonPrimitive.int
            fun JsonObject.objs(k: String) = getValue(k).jsonArray.map { it.jsonObject }
            return GymDecl(
                o.s("title"), o.s("badge"), o.s("eyebrow"), o.s("subtitle"),
                o.d("default_bodyweight"), o.d("bodyweight_min"), o.d("bodyweight_max"), o.d("weight_step"), o.i("default_reps"),
                o.objs("legend").map { GymLegend(it.s("tier"), it.s("name"), it.s("range")) },
                o.objs("ratings").map { GymRating(it.d("below"), it.s("tier"), it.s("name")) },
                o.objs("filters").map { GymFilter(it.s("id"), it.s("label"), it.s("equipment")) },
                o.objs("sample").map { GymLog("", it.s("muscle"), it.d("weight"), it.i("reps"), it.s("exercise"), 0) },
                o.objs("muscles").map { m ->
                    GymMuscle(
                        m.s("id"), m.s("name"), m.s("standard"), m.s("standardNote"), m.s("benchmarkExercise"),
                        m.objs("tiers").map { GymTier(it.s("name"), it.d("mult"), it.s("label")) },
                        m.objs("exercises").map { e ->
                            GymExercise(e.s("id"), e.s("name"), e.s("category"), e.getValue("equipment").jsonArray.map { it.jsonPrimitive.content }, e.s("standardType"), e.s("unitText"), e.s("tips"), e.s("art"))
                        },
                    )
                },
            )
        }
    }
}

/** Where a working weight stands: [tier] is the index reached (-1 below the first), [percent] the 0..100 fill of the five-tier track. */
data class GymStanding(val tier: Int, val name: String, val mult: Double, val nextName: String, val nextKg: Double, val percent: Double)

object GymMath {
    fun standing(m: GymMuscle, weight: Double, bodyweight: Double): GymStanding {
        val tiers = m.tiers
        if (weight <= 0 || bodyweight <= 0) return GymStanding(-1, "Not Logged", 0.0, tiers[0].name, tiers[0].mult * bodyweight, 0.0)
        val mult = weight / bodyweight
        val i = tiers.indexOfLast { mult >= it.mult }
        if (i < 0) return GymStanding(-1, "Entry / Below Tier 1", mult, tiers[0].name, tiers[0].mult * bodyweight, (mult / tiers[0].mult * 20).coerceIn(5.0, 100.0))
        if (i == tiers.lastIndex) return GymStanding(i, tiers[i].name, mult, "Elite Maxed", tiers[i].mult * bodyweight, 100.0)
        val next = tiers[i + 1]
        val inTier = (mult - tiers[i].mult) / (next.mult - tiers[i].mult)
        return GymStanding(i, tiers[i].name, mult, next.name, next.mult * bodyweight, (i * 20 + inTier * 20).coerceIn(0.0, 100.0))
    }

    /** The latest log of each muscle on [date]. */
    fun day(logs: List<GymLog>, date: String): Map<String, GymLog> = logs.filter { it.date == date && it.weight > 0 }.sortedBy { it.t }.associateBy { it.muscle }

    /** One decimal, without a trailing ".0". */
    fun kg(v: Double): String = (kotlin.math.round(v * 10) / 10).toString().removeSuffix(".0")

    fun two(v: Double): String {
        val c = kotlin.math.round(v * 100).toLong()
        return "${c / 100}.${(c % 100).toString().padStart(2, '0')}"
    }
}
