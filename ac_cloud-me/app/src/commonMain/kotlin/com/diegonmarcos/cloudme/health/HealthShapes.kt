package com.diegonmarcos.cloudme.health

// The declared shapes of Cloud Me > Health; HealthContent.kt parses the data files into them.

data class Cluster(val id: String, val label: String, val icon: String, val pages: List<String>)
data class HomeDecl(val title: String, val subtitle: String, val clusters: List<Cluster>)

data class Level(val id: String, val label: String, val multiplier: Double)
data class Band(val max: Double, val label: String)
data class Formulas(
    val bmrBase: Double, val bmrPerLbm: Double,
    val defaultActivity: String, val activity: List<Level>, val ffmiBands: List<Band>,
    val naclMgPerMin: Double, val naFractionOfNacl: Double, val saltGPerTeaspoon: Double, val fluidReplaceRatio: Double,
    val saunaMin: Int, val saunaMax: Int, val saunaStep: Int,
    val hemoCurve: List<Pair<Double, Double>>, val hemoMinGapMin: Int, val hemoFatGapMin: Int,
    val circadian: List<CurveSeries>,
)
data class CurveSeries(val id: String, val label: String, val unit: String, val points: List<Pair<Double, Double>>)

data class Pack(val size: Double, val unit: String, val label: String)
data class PlanItem(
    val id: String, val name: String, val qty: Double, val unit: String, val role: String,
    val tags: Set<String>, val category: String, val pack: Pack,
)
data class PlanEvent(
    val id: String, val time: String, val kind: String, val window: String, val title: String, val body: String,
    val rule: String, val fat: Boolean, val items: List<PlanItem>, val supplements: List<PlanItem>,
) {
    /** Minutes after midnight. */
    val minutes: Int get() = time.substringBefore(':').toInt() * 60 + time.substringAfter(':').toInt()
}
data class Objective(val id: String, val title: String, val body: String, val applies: List<String>)
data class Biomarker(val id: String, val label: String, val unit: String, val min: Double?, val max: Double?, val note: String)
data class Culinary(val id: String, val method: String, val nutrient: String, val effect: String, val how: String)
data class ClashSource(val id: String, val label: String, val tags: Set<String>)
data class ClashRule(val level: String, val title: String, val text: String, val proteinHasAny: Set<String>, val cofactorHasAny: Set<String>)
data class ClashDecl(val proteins: List<ClashSource>, val cofactors: List<ClashSource>, val rules: List<ClashRule>)
data class Plan(
    val daysPerWeek: Int, val timeline: List<PlanEvent>, val objectives: List<Objective>,
    val biomarkers: List<Biomarker>, val culinary: List<Culinary>, val clash: ClashDecl,
)
data class Exercise(val id: String, val name: String, val scheme: String, val note: String, val load: Boolean)
data class WorkoutDay(val id: String, val label: String, val exercises: List<Exercise>)
