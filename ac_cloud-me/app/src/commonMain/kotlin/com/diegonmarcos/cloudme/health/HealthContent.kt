package com.diegonmarcos.cloudme.health

import com.diegonmarcos.cloudme.objs
import com.diegonmarcos.cloudme.parseJson
import com.diegonmarcos.cloudme.str
import com.diegonmarcos.cloudme.text
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * The declared content of Cloud Me > Health, parsed from the data files under ac_cloud-me/data/health
 * (shipped as assets): the home clusters, the formulas, the plan and the workout programme. Nothing here is
 * written in Kotlin; the Kotlin only gives the declared shapes a type. User entries are NOT content: they live
 * in [HealthUserData].
 */
data class HealthContent(val home: HomeDecl, val formulas: Formulas, val plan: Plan, val workout: List<WorkoutDay>) {
    companion object {
        const val HOME = "health_home.json"
        const val FORMULAS = "health_formulas.json"
        const val PLAN = "health_plan.json"
        const val WORKOUT = "health_workout.json"

        fun parse(home: String, formulas: String, plan: String, workout: String): HealthContent =
            HealthContent(parseHome(obj(home)), parseFormulas(obj(formulas)), parsePlan(obj(plan)), parseWorkout(obj(workout)))

        private fun obj(text: String) = parseJson(text) as JsonObject
        private fun JsonObject.obj(k: String) = this[k] as JsonObject
        private fun JsonObject.arr(k: String) = this[k] as JsonArray
        private fun JsonObject.need(k: String): String = requireNotNull(this[k]) { "no '$k' in $this" }.text
        private fun JsonObject.num(k: String): Double = need(k).toDouble()
        private fun JsonObject.int(k: String): Int = num(k).toInt()
        private fun JsonObject.flag(k: String): Boolean = str(k) == "true"
        private fun JsonObject.strs(k: String): List<String> = (this[k] as? JsonArray).orEmpty().map { it.text }
        private fun JsonArray.objects(): List<JsonObject> = filterIsInstance<JsonObject>()
        private fun JsonArray.pair(): Pair<Double, Double> = get(0).text.toDouble() to get(1).text.toDouble()
        private fun JsonArray.pairs(): List<Pair<Double, Double>> = filterIsInstance<JsonArray>().map { it.pair() }
        private fun JsonObject.numOrNull(k: String): Double? = str(k).ifEmpty { null }?.toDouble()

        private fun parseHome(o: JsonObject) = HomeDecl(
            o.str("title"), o.str("subtitle"),
            o.objs("clusters").map { Cluster(it.need("id"), it.need("label"), it.str("icon"), it.strs("pages")) },
        )

        private fun parseFormulas(o: JsonObject): Formulas {
            val a = o.obj("anthropometrics")
            val bmr = a.obj("bmr")
            val t = o.obj("thermal")
            val h = o.obj("hemodynamics")
            return Formulas(
                bmr.num("base"), bmr.num("per_lbm"), a.need("default_activity"),
                a.arr("activity").objects().map { Level(it.need("id"), it.need("label"), it.num("multiplier")) },
                a.arr("ffmi_bands").objects().map { Band(it.num("max"), it.need("label")) },
                t.num("nacl_mg_per_min"), t.num("na_fraction_of_nacl"), t.num("salt_g_per_teaspoon"), t.num("fluid_replace_ratio"),
                t.int("min_minutes"), t.int("max_minutes"), t.int("step_minutes"),
                h.arr("curve").pairs(), h.int("min_gap_min"), h.int("fat_gap_min"),
                o.obj("circadian").arr("series").objects().map {
                    CurveSeries(it.need("id"), it.need("label"), it.str("unit"), it.arr("points").pairs())
                },
            )
        }

        private fun parseItem(o: JsonObject): PlanItem {
            val p = o.obj("pack")
            return PlanItem(
                o.need("id"), o.need("name"), o.num("qty"), o.need("unit"), o.str("role").ifEmpty { "side" },
                o.strs("tags").toSet(), o.str("category"), Pack(p.num("size"), p.need("unit"), p.need("label")),
            )
        }

        private fun parsePlan(o: JsonObject): Plan {
            val c = o.obj("clash")
            fun src(a: JsonArray) = a.objects().map { ClashSource(it.need("id"), it.need("label"), it.strs("tags").toSet()) }
            return Plan(
                o.int("days_per_week"),
                o.arr("timeline").objects().map {
                    PlanEvent(
                        it.need("id"), it.need("time"), it.need("kind"), it.need("window"), it.need("title"),
                        it.str("body"), it.str("rule"), it.flag("fat"),
                        it.objs("items").map(::parseItem), it.objs("supplements").map(::parseItem),
                    )
                },
                o.arr("objectives").objects().map { Objective(it.need("id"), it.need("title"), it.str("body"), it.strs("applies")) },
                o.arr("biomarkers").objects().map {
                    Biomarker(it.need("id"), it.need("label"), it.str("unit"), it.numOrNull("min"), it.numOrNull("max"), it.str("note"))
                },
                o.arr("culinary").objects().map { Culinary(it.need("id"), it.need("method"), it.str("nutrient"), it.str("effect"), it.str("how")) },
                ClashDecl(
                    src(c.arr("proteins")), src(c.arr("cofactors")),
                    c.arr("rules").objects().map {
                        ClashRule(it.need("level"), it.need("title"), it.str("text"), it.strs("protein_has_any").toSet(), it.strs("cofactor_has_any").toSet())
                    },
                ),
            )
        }

        private fun parseWorkout(o: JsonObject): List<WorkoutDay> = o.arr("days").objects().map { d ->
            WorkoutDay(d.need("id"), d.need("label"), d.arr("exercises").objects().map {
                Exercise(it.need("id"), it.need("name"), it.str("scheme"), it.str("note"), it.flag("load"))
            })
        }
    }
}
