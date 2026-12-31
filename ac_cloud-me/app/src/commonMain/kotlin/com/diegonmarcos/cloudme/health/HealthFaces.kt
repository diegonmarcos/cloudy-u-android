package com.diegonmarcos.cloudme.health

import com.diegonmarcos.fleet.platform.FleetDate

/** A figure that does not exist yet. */
internal const val NONE = "—"

/** A tile's headline: the big figure, its unit and one line under it. */
internal data class Face(val big: String, val unit: String = "", val sub: String = "")

/** The Performance tile's headline: how many muscles have a working set logged today. */
internal fun gymFace(u: HealthUserData): Face = GymMath.day(u.gymLogs, FleetDate.now().toString()).size.let { Face("$it", "muscles", if (it == 0) "no set logged today" else "logged today") }

/** The Plan tiles' headlines, from the plan files and the user's own store. [pages] is how many sections the chapter holds. */
internal fun planFace(id: String, c: HealthContent, u: HealthUserData, pages: Int): Face {
    val plan = c.plan
    val now = minutesOfDay()
    val day = FleetDate.now()
    return when (id) {
        "home" -> Face("$pages plans", sub = "${c.home.clusters.size} clusters · ${plan.timeline.count { "$day:${it.id}" in u.done }} of ${plan.timeline.size} done today")
        "bio" -> u.latestMeasure()?.let { m ->
            Face(m.massKg?.let { "${HealthFormulas.num(it)} kg" } ?: NONE, sub = listOfNotNull(m.heightCm?.let { "${HealthFormulas.num(it)} cm" }, m.bfPct?.let { "${HealthFormulas.num(it)} % fat" }).joinToString(" · "))
        } ?: Face(NONE, sub = "no measurement saved")
        "circadian" -> HealthFormulas.nextEvent(plan, now)?.let { Face(it.time, sub = "next · ${it.window}") } ?: Face(NONE, sub = "the plan has no window")
        "biomarkers" -> {
            val last = plan.biomarkers.mapNotNull { b -> u.labsFor(b.id).lastOrNull()?.let { b to it.value } }
            val out = last.count { (b, v) -> HealthFormulas.biomarkerStatus(b, v) != HealthFormulas.Status.InRange }
            Face("${plan.biomarkers.size}", sub = if (last.isEmpty()) "labs · no result entered" else "labs · $out out of range")
        }
        "timeline" -> Face("${plan.timeline.count { "$day:${it.id}" in u.done }}/${plan.timeline.size}", sub = "done today")
        "objectives" -> Face("${plan.objectives.size}", sub = "goals")
        "matrix" -> Face("${plan.timeline.size}", sub = "windows mapped")
        "culinary" -> Face("${plan.culinary.size}", sub = "methods")
        "clash" -> Face("${plan.timeline.count { HealthFormulas.clashForWindow(plan.clash, it)?.level in setOf("antagonism", "suboptimal") }}", sub = "timing conflicts")
        "thermal" -> Face("sauna", sub = "sodium · fluid")
        "hemo" -> HealthFormulas.mealGaps(c.formulas, plan).let { g -> if (g.isEmpty()) Face(NONE, sub = "no meal before training") else Face("${g.count { it.ok }}/${g.size}", sub = "meal gaps clear") }
        "shop" -> Face("${HealthFormulas.shopping(plan).size + u.shopExtra.size}", sub = "items")
        "dossier" -> Face("PDF", sub = "full health report")
        "workout" -> {
            val monday = day.minusDays((day.dayOfWeek.value - 1).toLong())
            val logged = u.workout.filter { it.done && runCatching { !FleetDate.parse(it.date).isBefore(monday) }.getOrDefault(false) }.map { it.date }.distinct().size
            Face("Wk ${isoWeek(day).second}", sub = "$logged of ${c.workout.size} plan days logged")
        }
        else -> Face(NONE, sub = "no figure for this section")
    }
}
