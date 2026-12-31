package com.diegonmarcos.cloudme.health

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudme.MeColors
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.superapp.uiicons.UiIcons

/** What every page gets: the declared content, the user's data, a way to change it (persisted), and a way to open another page. */
class HealthEnv(
    val content: HealthContent,
    val user: HealthUserData,
    val update: ((HealthUserData) -> HealthUserData) -> Unit,
    val go: (String) -> Unit,
    val pageLabel: (String) -> String,
    /** A Tracked metric the Tracked page opens on (the hero tile's "+ log water"). */
    val openMetric: String? = null,
    /** Where lab results and logs are kept, as the pages say it. */
    val labNote: String = "on this phone and travel with the fleet backup",
    val logNote: String = "stays on this phone and travels with the fleet backup",
    /** Mass, height and body fat the device already knows (Health Connect on the phone), to prefill Anthropometrics. */
    val body: suspend () -> Triple<Double?, Double?, Double?> = { Triple(null, null, null) },
)

private fun today() = FleetDate.now().toString()
private fun fmtDate(t: Long) = FleetClock.ymdHms(t).take(10)
private fun nowMinutes() = minutesOfDay()
private fun String.dec(): Double? = toDoubleOrNull()
private fun dstr(v: Double?): String = v?.let { HealthFormulas.num(it) }.orEmpty()

@Composable
fun HomePage(e: HealthEnv) {
    val h = e.content.home
    HTitle(h.title, h.subtitle)
    SectionLabel("Trackers")
    TwoColumns(listOf("tracked" to "steps", "activities" to "active", "hr" to "heart", "sleep" to "sleep", "bodycomp" to "weight", "workout" to "calories")) { (page, color), mod ->
        HCard(mod.testTag("me:health:home:tracker:$page"), onClick = { e.go(page) }) { PlanHead(PlanColor.of(color), e.pageLabel(page)) }
    }
    SectionLabel("Plan")
    h.clusters.forEachIndexed { i, cl ->
        HCard(Modifier.testTag("me:health:home:cluster:$i")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(UiIcons.vector(cl.icon), null, tint = accent())
                Text(cl.label, color = ink(), fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp).weight(1f))
                Text("${cl.pages.size} pages", color = dim(), fontSize = 12.sp)
            }
            TwoColumns(cl.pages) { p, mod ->
                HCard(mod.testTag("me:health:home:page:$p"), onClick = { e.go(p) }) { HText(e.pageLabel(p), ink()) }
            }
        }
    }
}

@Composable
fun BioPage(e: HealthEnv) {
    val f = e.content.formulas
    val latest = e.user.latestMeasure()
    val hc by produceState(Triple<Double?, Double?, Double?>(null, null, null)) { value = e.body() }
    var mass by remember(latest, hc) { mutableStateOf(dstr(latest?.massKg ?: hc.first)) }
    var height by remember(latest, hc) { mutableStateOf(dstr(latest?.heightCm ?: hc.second)) }
    var bf by remember(latest, hc) { mutableStateOf(dstr(latest?.bfPct ?: hc.third)) }
    val activity = e.user.activity ?: f.defaultActivity
    HTitle("Anthropometrics", "Lean mass and energy from your own numbers. LBM = mass x (1 - body fat). BMR = ${HealthFormulas.num(f.bmrBase)} + ${HealthFormulas.num(f.bmrPerLbm)} x LBM. TDEE = BMR x activity.")
    HCard {
        HHead("Parameters")
        if (latest == null && hc.first != null) HText("Prefilled from Health Connect. Save to keep it in your history.")
        Row { NumField("Mass (kg)", mass, { mass = it }, Modifier.weight(1f).padding(end = 8.dp)); NumField("Height (cm)", height, { height = it }, Modifier.weight(1f)) }
        NumField("Body fat (%)", bf, { bf = it })
        HText("Activity")
        Choice(f.activity.map { it.id to "${it.label} x${it.multiplier}" }, activity) { id -> e.update { it.copy(activity = id) } }
    }
    val a = HealthFormulas.anthro(f, mass.dec(), height.dec(), bf.dec(), activity)
    HCard {
        HHead("Diagnostics")
        if (a == null) HText("Enter mass, height and body fat to see LBM, FFMI, BMR and TDEE.")
        else {
            HRow("LBM", "%.1f kg".fleetFormat(a.lbm))
            HRow("FFMI", "%.1f  (%s)".fleetFormat(a.ffmi, a.ffmiBand))
            HRow("BMR", "${a.bmr} kcal")
            HRow("TDEE", "${a.tdee} kcal")
            Pill("Save to history", true) {
                e.update { it.withMeasurement(Measurement(FleetClock.nowMs(), mass.dec(), height.dec(), bf.dec())) }
            }
        }
    }
    HCard {
        HHead("History")
        if (e.user.measurements.isEmpty()) HText("No saved measurements yet.")
        e.user.measurements.takeLast(8).reversed().forEach { m ->
            val r = HealthFormulas.anthro(f, m.massKg, m.heightCm, m.bfPct, activity)
            HRow(fmtDate(m.t), "${dstr(m.massKg)} kg, ${dstr(m.bfPct)} %" + (r?.let { "  LBM %.1f".fleetFormat(it.lbm) } ?: ""))
        }
    }
}

@Composable
fun CircadianPage(e: HealthEnv) {
    val f = e.content.formulas
    val plan = e.content.plan
    HTitle("24 h hormone kinetics", "The reference curve of the plan against your protocol. Orange lines are the plan's windows.")
    val now = nowMinutes()
    f.circadian.forEach { s ->
        val pts = (0..48).map { i -> (i * 30.0) to HealthFormulas.circadianAt(s.points, i * 30.0) }
        HCard {
            HHead("${s.label} (${s.unit})")
            LineChart(listOf(ChartSeries(pts, accent())), plan.timeline.map { it.minutes.toDouble() })
            Row(Modifier.fillMaxWidth()) { listOf("00:00", "06:00", "12:00", "18:00", "24:00").forEach { Text(it, color = dim(), fontSize = 11.sp, modifier = Modifier.weight(1f)) } }
            HRow("Now (%02d:%02d)".fleetFormat(now / 60, now % 60), "%.0f %s".fleetFormat(HealthFormulas.circadianAt(s.points, now.toDouble()), s.unit))
        }
    }
    HealthFormulas.nextEvent(plan, now)?.let { n -> HCard { HHead("Next in your protocol"); HRow(n.time, n.title) } }
}

@Composable
fun BiomarkersPage(e: HealthEnv) {
    HTitle("Target biomarkers", "Plan targets and your lab results. Results are stored ${e.labNote}.")
    e.content.plan.biomarkers.forEach { b ->
        val hist = e.user.labsFor(b.id)
        val last = hist.lastOrNull()
        var entry by remember(b.id, hist.size) { mutableStateOf("") }
        HCard {
            HHead(b.label)
            HText(b.note)
            HRow("Target", HealthFormulas.rangeText(b))
            if (last == null) HRow("Latest", "no result yet")
            else {
                val st = HealthFormulas.biomarkerStatus(b, last.value)
                val col = if (st == HealthFormulas.Status.InRange) Good else Bad
                HRow("Latest (${fmtDate(last.t)})", "${HealthFormulas.num(last.value)} ${b.unit}  ${st.name}", col)
                hist.getOrNull(hist.size - 2)?.let { HRow("Change since previous", "%+.1f".fleetFormat(last.value - it.value) + " ${b.unit}") }
            }
            NumField("New result (${b.unit})", entry, { entry = it })
            entry.dec()?.let { v -> Pill("Save result", true) { e.update { it.withLab(LabResult(b.id, v, FleetClock.nowMs())) } } }
            hist.takeLast(6).reversed().forEach { HRow(fmtDate(it.t), "${HealthFormulas.num(it.value)} ${b.unit}") }
        }
    }
}

@Composable
fun TimelinePage(e: HealthEnv) {
    val plan = e.content.plan
    val day = today()
    val doneCount = plan.timeline.count { "$day:${it.id}" in e.user.done }
    val next = HealthFormulas.nextEvent(plan, nowMinutes())
    HTitle("24-hour execution timeline", "$doneCount of ${plan.timeline.size} done today." + (next?.let { " Next: ${it.time} ${it.window}." } ?: ""))
    plan.timeline.forEach { ev ->
        val key = "$day:${ev.id}"
        val shape = RoundedCornerShape(14.dp)
        HCard(Modifier.then(if (ev.id == next?.id) Modifier.border(1.dp, accent(), shape) else Modifier)) {
            Row { Text(ev.time, color = accent(), fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(end = 12.dp)); HHead(ev.title) }
            HText(ev.body)
            (ev.items + ev.supplements).forEach { HRow(it.name, "${HealthFormulas.num(it.qty)} ${it.unit}") }
            Tick("Done today", key in e.user.done) { e.update { u -> u.copy(done = u.toggled(u.done, key)) } }
        }
    }
}

@Composable
fun ObjectivesPage(e: HealthEnv) {
    HTitle("The molecular rationale", "Why each window of the protocol is set the way it is.")
    val byId = e.content.plan.timeline.associateBy { it.id }
    e.content.plan.objectives.forEach { o ->
        var open by remember(o.id) { mutableStateOf<String?>(null) }
        HCard {
            HHead(o.title)
            HText(o.body)
            HText("Applies to")
            Row { o.applies.mapNotNull { byId[it] }.forEach { ev -> Pill("${ev.time} ${ev.window}", open == ev.id) { open = if (open == ev.id) null else ev.id } } }
            open?.let { id -> byId[id]?.let { ev -> HText("${ev.title}: ${ev.body}", ink()) } }
        }
    }
}

@Composable
fun MatrixPage(e: HealthEnv) {
    var q by remember { mutableStateOf("") }
    val now = nowMinutes()
    HTitle("Master clinical matrix", "Window, meal, pharmacology and rule, derived from the timeline.")
    OutlinedTextField(q, { q = it }, singleLine = true, label = { Text("Filter") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = ink(), unfocusedTextColor = ink(), cursorColor = accent(), focusedBorderColor = accent(), unfocusedBorderColor = MeColors.outline, focusedLabelColor = accent(), unfocusedLabelColor = dim()))
    val rows = e.content.plan.timeline.map { ev ->
        listOf("${ev.window} (${ev.time})", ev.items.joinToString(", ") { it.name }.ifBlank { "-" }, ev.supplements.joinToString(", ") { it.name }.ifBlank { "None" }, ev.rule)
    }.filter { r -> q.isBlank() || r.any { it.contains(q, ignoreCase = true) } }
    val current = e.content.plan.timeline.filter { it.minutes <= now }.maxByOrNull { it.minutes }
    HCard {
        Row { listOf("Window", "Meal", "Pharm", "Rule").forEach { Text(it, color = accent(), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)) } }
        if (rows.isEmpty()) HText("No row matches.")
        rows.forEach { r ->
            val isNow = current != null && r[0].startsWith(current.window)
            Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                r.forEach { Text(it, color = if (isNow) accent() else ink(), fontSize = 12.sp, modifier = Modifier.weight(1f).padding(end = 4.dp)) }
            }
        }
        if (current != null) HText("The highlighted row is the window you are in now.")
    }
}

@Composable
fun CulinaryPage(e: HealthEnv) {
    val all = e.content.plan.culinary
    var nutrient by remember { mutableStateOf<String?>(null) }
    HTitle("Culinary chemistry", "Cooking methods chosen to raise bioavailability.")
    Choice(listOf("" to "All") + all.map { it.nutrient }.distinct().map { it to it }, nutrient ?: "") { nutrient = it.ifBlank { null } }
    all.filter { nutrient == null || it.nutrient == nutrient }.forEach { c ->
        HCard { HHead(c.method); HRow("Nutrient", c.nutrient); HText(c.effect); HText("How: ${c.how}", ink()) }
    }
}

@Composable
fun ClashPage(e: HealthEnv) {
    val d = e.content.plan.clash
    var p by remember { mutableStateOf(d.proteins.first().id) }
    var c by remember { mutableStateOf(d.cofactors.first().id) }
    HTitle("Absorption clash simulator", "Protein source against a co-factor: do they compete for the same gut transporter?")
    HCard {
        HHead("Protein source"); Choice(d.proteins.map { it.id to it.label }, p) { p = it }
        HHead("Co-factor / addition"); Choice(d.cofactors.map { it.id to it.label }, c) { c = it }
    }
    val v = HealthFormulas.clash(d, d.proteins.first { it.id == p }.tags, d.cofactors.first { it.id == c }.tags)
    if (v != null) VerdictCard(v)
    HHead("Your plan, window by window")
    e.content.plan.timeline.forEach { ev ->
        HealthFormulas.clashForWindow(d, ev)?.let { w -> HCard { HRow("${ev.time} ${ev.window}", w.title, levelColor(w.level)); HText(w.text) } }
    }
}

private fun levelColor(level: String) = when (level) { "antagonism" -> Bad; "suboptimal" -> Warn; else -> Good }

@Composable
private fun VerdictCard(v: HealthFormulas.Verdict) = HCard { HHead(v.title.uppercase()); HText(v.text, levelColor(v.level)) }

@Composable
fun ThermalPage(e: HealthEnv) {
    val f = e.content.formulas
    var min by remember { mutableFloatStateOf(20f) }
    var pre by remember { mutableStateOf("") }
    var post by remember { mutableStateOf("") }
    val s = HealthFormulas.sauna(f, min.toInt())
    HTitle("Sauna osmolarity engine", "Sodium to replace after a sauna session.")
    HCard {
        HHead("Sauna duration: ${min.toInt()} min")
        Slide(min, f.saunaMin.toFloat()..f.saunaMax.toFloat(), (f.saunaMax - f.saunaMin) / f.saunaStep - 1) { min = it }
        HRow("Sodium chloride lost", "~${s.naclMg} mg")
        HRow("Of which sodium", "~${s.sodiumMg} mg")
        HRow("Table salt to replace", "%.2f teaspoon".fleetFormat(s.saltTeaspoons))
    }
    HCard {
        HHead("Fluid to replace")
        HText("Weigh yourself before and after. Fluid to drink is ${HealthFormulas.num(f.fluidReplaceRatio * 100)} % of the mass lost.")
        Row { NumField("Before (kg)", pre, { pre = it }, Modifier.weight(1f).padding(end = 8.dp)); NumField("After (kg)", post, { post = it }, Modifier.weight(1f)) }
        val ml = HealthFormulas.fluidToReplaceMl(f, pre.dec(), post.dec())
        HText(if (ml != null) "Drink about $ml mL." else "Enter both weights (after lower than before).", ink())
    }
}

@Composable
fun HemoPage(e: HealthEnv) {
    val f = e.content.formulas
    var x by remember { mutableFloatStateOf(50f) }
    HTitle("GI clearance dynamics", "Blood is diverted from the gut as exertion rises, so what is still in the stomach stalls.")
    HCard {
        HHead("Exertion: ${x.toInt()} % of VO2max")
        Slide(x, 0f..100f, 19) { x = it }
        HRow("Gut blood flow", "%.0f %% of resting".fleetFormat(HealthFormulas.gutFlowPercent(f, x.toDouble())))
        LineChart(listOf(ChartSeries(f.hemoCurve, accent())), listOf(x.toDouble()), yMin = 0.0, yMax = 100.0)
    }
    HHead("Meal to training gaps in your plan")
    val gaps = HealthFormulas.mealGaps(f, e.content.plan)
    if (gaps.isEmpty()) HEmpty("The plan has no meal before a training window.")
    gaps.forEach { g ->
        HCard {
            HRow("${g.meal.time} ${g.meal.window}", "${g.minutes} min before ${g.trainingTitle}", if (g.ok) Good else Warn)
            HText(if (g.ok) "Clears the ${g.needed} min the declared rule asks for." else "Under the ${g.needed} min the declared rule asks for.")
        }
    }
}

@Composable
fun ShopPage(e: HealthEnv) {
    val plan = e.content.plan
    val needs = HealthFormulas.shopping(plan)
    val week = isoWeek(FleetDate.now()).let { "${it.first}-W${it.second}" }
    var extra by remember { mutableStateOf("") }
    val total = needs.size + e.user.shopExtra.size
    val bought = needs.count { "$week:${it.item.id}" in e.user.shopChecked } + e.user.shopExtra.count { "$week:+$it" in e.user.shopChecked }
    HTitle("Procurement matrix", "The week's list, derived from the plan: ${plan.daysPerWeek} days of every item, rounded up to whole packs. $bought of $total bought this week.")
    needs.groupBy { it.item.category }.forEach { (cat, list) ->
        HCard {
            HHead(cat)
            list.forEach { n ->
                val key = "$week:${n.item.id}"
                Tick("${n.packs} x ${n.item.pack.label} (${HealthFormulas.num(n.item.pack.size)} ${n.item.pack.unit})  ${n.item.name}", key in e.user.shopChecked) { e.update { u -> u.copy(shopChecked = u.toggled(u.shopChecked, key)) } }
                HText("Need ${HealthFormulas.num(n.perWeek)} ${n.item.unit} this week", dim())
            }
        }
    }
    HCard {
        HHead("Extra items")
        e.user.shopExtra.forEach { t ->
            val key = "$week:+$t"
            Tick(t, key in e.user.shopChecked) { e.update { u -> u.copy(shopChecked = u.toggled(u.shopChecked, key)) } }
        }
        OutlinedTextField(extra, { extra = it }, singleLine = true, label = { Text("Add an item") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = ink(), unfocusedTextColor = ink(), cursorColor = accent(), focusedBorderColor = accent(), unfocusedBorderColor = MeColors.outline, focusedLabelColor = accent(), unfocusedLabelColor = dim()))
        if (extra.isNotBlank()) Pill("Add", true) { e.update { u -> u.copy(shopExtra = u.shopExtra + extra.trim()) }; extra = "" }
        if (e.user.shopExtra.isNotEmpty()) Pill("Clear extra items") { e.update { u -> u.copy(shopExtra = emptyList()) } }
    }
}

@Composable
fun WorkoutBoard(e: HealthEnv) {
    val today = FleetDate.now()
    val day = today.toString()
    val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val loggedThisWeek = e.user.workout.filter { it.done && runCatching { !FleetDate.parse(it.date).isBefore(monday) }.getOrDefault(false) }.map { it.date }.distinct().size
    val planDays = e.content.workout.size.coerceAtLeast(1)
    HTitle("Workout plan", "Tick what you did today and log the load. Your log ${e.logNote}.")
    HCard(Modifier.testTag("me:health:workout:week")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                Ring(loggedThisWeek.toFloat() / planDays, PlanColor.active, Modifier.fillMaxSize())
                Text("$loggedThisWeek/$planDays", color = ink(), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.padding(start = 16.dp)) {
                Text("THIS WEEK", color = dim(), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("$loggedThisWeek of $planDays plan days logged", color = ink(), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                val total = e.user.workout.filter { it.done }.map { it.date }.distinct().size
                Text("$total sessions logged in total", color = dim(), fontSize = 12.sp)
            }
        }
    }
    e.content.workout.forEachIndexed { i, d ->
        val doneToday = d.exercises.count { ex -> e.user.workout.any { it.date == day && it.day == d.id && it.exercise == ex.id && it.done } }
        val color = listOf(PlanColor.active, PlanColor.distance, PlanColor.calories, PlanColor.hrv, PlanColor.heart)[i % 5]
        HCard(Modifier.testTag("me:health:workout:day:${d.id}")) {
            PlanHead(color, d.label, "$doneToday/${d.exercises.size} today")
            PlanBar(doneToday.toFloat() / d.exercises.size.coerceAtLeast(1), color)
            d.exercises.forEach { ex ->
                val entry = e.user.workout.firstOrNull { it.date == day && it.day == d.id && it.exercise == ex.id }
                val last = e.user.workout.filter { it.day == d.id && it.exercise == ex.id && it.loadKg != null && it.date != day }.maxByOrNull { it.date }
                Tick("${ex.name}: ${ex.scheme}" + if (ex.note.isNotBlank()) " (${ex.note})" else "", entry?.done == true) { on ->
                    e.update { it.withWorkout(WorkoutEntry(day, d.id, ex.id, on, entry?.loadKg)) }
                }
                if (ex.load) {
                    var kg by remember(entry?.loadKg) { mutableStateOf(entry?.loadKg?.let { HealthFormulas.num(it) }.orEmpty()) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NumField("Load (kg)", kg, { kg = it }, Modifier.weight(1f).padding(end = 8.dp))
                        Pill("Save", kg.toDoubleOrNull() != null, color) { kg.toDoubleOrNull()?.let { v -> e.update { it.withWorkout(WorkoutEntry(day, d.id, ex.id, entry?.done == true, v)) } } }
                    }
                    last?.let { HText("Last logged ${it.date}: ${HealthFormulas.num(it.loadKg ?: 0.0)} kg") }
                }
            }
        }
    }
}

@Composable
fun DossierBoard(e: HealthEnv, tracker: List<String>, intro: String, exportLabel: String, exportNote: String, error: String, onExport: (List<DossierSection>) -> Unit) {
    val include = e.user.dossierSections ?: HealthDossier.ALL_SECTIONS.toSet()
    var notes by remember(e.user.dossierNotes) { mutableStateOf(e.user.dossierNotes) }
    val sections = HealthDossier.build(e.content, e.user, include, tracker)
    HTitle("Physician dossier", intro)
    HCard {
        HHead("Include")
        HealthDossier.ALL_SECTIONS.forEach { id ->
            Tick(HealthDossier.TITLES.getValue(id), id in include) { on -> e.update { it.copy(dossierSections = if (on) include + id else include - id) } }
        }
        TextBox("Notes for the physician", notes, { notes = it })
        Pill("Save notes", notes != e.user.dossierNotes) { e.update { it.copy(dossierNotes = notes) } }
    }
    sections.forEach { s -> HCard { HHead(s.title); s.lines.forEach { HText(it, ink()) } } }
    HCard {
        Pill(exportLabel, true) { onExport(HealthDossier.build(e.content, e.user, include, tracker)) }
        if (error.isNotBlank()) HText(error, Bad)
        HText(exportNote)
    }
}

/** Minutes since midnight in the zone the platform installed in [FleetClock]. */
internal fun minutesOfDay(): Int = FleetClock.hm(FleetClock.nowMs()).let { it.substringBefore(':').toInt() * 60 + it.substringAfter(':').toInt() }

/** ISO week-based year and week number: the week belongs to the year of its Thursday. */
internal fun isoWeek(d: FleetDate): Pair<Int, Int> = d.plusDays((4 - d.dayOfWeek.value).toLong()).let { it.year to (it.dayOfYear - 1) / 7 + 1 }

/** A single progress ring on its track. */
@Composable
internal fun Ring(fraction: Float, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = 10.dp.toPx()
        val side = size.minDimension - stroke
        val topLeft = Offset((size.width - side) / 2, (size.height - side) / 2)
        drawArc(MeColors.surfaceHigh, 0f, 360f, false, topLeft, Size(side, side), style = Stroke(stroke))
        drawArc(color, -90f, 360f * fraction.coerceIn(0f, 1f), false, topLeft, Size(side, side), style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** The share of a day's exercises done, as one thin bar. */
@Composable
internal fun PlanBar(fraction: Float, color: Color) {
    Box(Modifier.fillMaxWidth().padding(top = 10.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(MeColors.surfaceHigh)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).background(color))
    }
}
