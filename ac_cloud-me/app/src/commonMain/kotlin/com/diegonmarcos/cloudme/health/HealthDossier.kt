package com.diegonmarcos.cloudme.health

import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.fleetFormat

data class DossierSection(val id: String, val title: String, val lines: List<String>)

/** The physician dossier: a plain-text report assembled from the declared plan, the user's own entries and the tracker lines the page was handed. */
object HealthDossier {
    val ALL_SECTIONS = listOf("profile", "labs", "plan", "trackers", "notes")
    val TITLES = mapOf("profile" to "Anthropometrics", "labs" to "Biomarkers", "plan" to "Protocol", "trackers" to "Tracker summary", "notes" to "Notes for the physician")

    fun build(c: HealthContent, u: HealthUserData, include: Set<String>, trackerLines: List<String>): List<DossierSection> {
        val out = mutableListOf<DossierSection>()
        if ("profile" in include) {
            val m = u.latestMeasure()
            val a = m?.let { HealthFormulas.anthro(c.formulas, it.massKg, it.heightCm, it.bfPct, u.activity) }
            out += DossierSection("profile", TITLES.getValue("profile"), when {
                m == null -> listOf("No measurement entered.")
                a == null -> listOf("Latest entry is incomplete: mass, height and body fat are all needed.")
                else -> listOf(
                    "Mass ${HealthFormulas.num(m.massKg ?: 0.0)} kg, height ${HealthFormulas.num(m.heightCm ?: 0.0)} cm, body fat ${HealthFormulas.num(m.bfPct ?: 0.0)} %",
                    "Lean body mass %.1f kg, FFMI %.1f (%s)".fleetFormat(a.lbm, a.ffmi, a.ffmiBand),
                    "BMR ${a.bmr} kcal, TDEE ${a.tdee} kcal",
                )
            })
        }
        if ("labs" in include) {
            out += DossierSection("labs", TITLES.getValue("labs"), c.plan.biomarkers.map { b ->
                val l = u.labsFor(b.id).lastOrNull()
                if (l == null) "${b.label}: no result entered (target ${HealthFormulas.rangeText(b)})"
                else "${b.label}: ${HealthFormulas.num(l.value)} ${b.unit} on ${date(l.t)}, ${HealthFormulas.biomarkerStatus(b, l.value).name} (target ${HealthFormulas.rangeText(b)})"
            })
        }
        if ("plan" in include) {
            out += DossierSection("plan", TITLES.getValue("plan"), c.plan.timeline.map { e ->
                val what = (e.items + e.supplements).joinToString(", ") { "${it.name} ${HealthFormulas.num(it.qty)} ${it.unit}" }
                "${e.time} ${e.window}: ${e.rule}" + if (what.isNotBlank()) " - $what" else ""
            })
        }
        if ("trackers" in include) {
            out += DossierSection("trackers", TITLES.getValue("trackers"), trackerLines.ifEmpty { listOf("No Health Connect data was available when this report was made.") })
        }
        if ("notes" in include && u.dossierNotes.isNotBlank()) out += DossierSection("notes", TITLES.getValue("notes"), u.dossierNotes.lines())
        return out
    }

    private fun date(t: Long) = FleetClock.ymdHms(t).take(10)

    /** Greedy word wrap to [maxChars]. */
    fun wrap(line: String, maxChars: Int): List<String> {
        if (line.length <= maxChars) return listOf(line)
        val out = mutableListOf<String>()
        var cur = StringBuilder()
        for (w in line.split(' ')) {
            if (cur.isNotEmpty() && cur.length + 1 + w.length > maxChars) { out += cur.toString(); cur = StringBuilder() }
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(w)
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }
}
