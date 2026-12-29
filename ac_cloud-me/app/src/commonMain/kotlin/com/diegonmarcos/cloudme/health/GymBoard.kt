package com.diegonmarcos.cloudme.health

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudme.MeColors

private val TIER_COLORS = listOf(Color(0xFFCBD5E1), Color(0xFF34D399), Color(0xFF22D3EE), Color(0xFFC084FC), Color(0xFFFBBF24))
private fun tierColor(i: Int) = TIER_COLORS.getOrElse(i) { MeColors.textDim }
private fun equipmentColor(name: String) = when (name) {
    "Free Weights" -> Color(0xFFFBBF24)
    "Benches" -> Color(0xFFA5B4FC)
    "Machines" -> Color(0xFF67E8F9)
    else -> MeColors.textDim
}

@Composable
private fun T(text: String, size: Int = 13, color: Color = MeColors.text, bold: Boolean = false, modifier: Modifier = Modifier) =
    Text(text, color = color, fontSize = size.sp, lineHeight = (size + 5).sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, modifier = modifier)

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.fillMaxWidth().padding(top = 10.dp).clip(shape).background(MeColors.surface).border(1.dp, MeColors.outline, shape).padding(14.dp)) { content() }
}

@Composable
private fun NumberField(label: String, value: String, tag: String, modifier: Modifier, onChange: (String) -> Unit) = OutlinedTextField(
    value, { s -> onChange(s.filter { it.isDigit() || it == '.' }.take(6)) }, modifier.testTag(tag), singleLine = true, label = { Text(label) },
    colors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = MeColors.text, unfocusedTextColor = MeColors.text, cursorColor = MeColors.primary,
        focusedBorderColor = MeColors.primary, unfocusedBorderColor = MeColors.outline, focusedLabelColor = MeColors.primary, unfocusedLabelColor = MeColors.textDim,
    ),
)

/**
 * The Gym page (IRONLEVEL): bodyweight, today's rating, tier key, muscle tabs, the log form and gauge, the exercise library and the
 * full reference matrix. Stateless about the user: [logs] is the whole history, the page works on [today]'s.
 */
@Composable
fun GymBoard(
    decl: GymDecl, bodyweight: Double, logs: List<GymLog>, today: String, now: () -> Long,
    onBodyweight: (Double) -> Unit, onLogs: (List<GymLog>) -> Unit, modifier: Modifier = Modifier,
) {
    var muscleId by rememberSaveable { mutableStateOf(decl.muscles.first().id) }
    var filter by rememberSaveable { mutableStateOf(decl.filters.first().id) }
    var matrix by rememberSaveable { mutableStateOf(false) }
    val muscle = decl.muscles.firstOrNull { it.id == muscleId } ?: decl.muscles.first()
    val day = GymMath.day(logs, today)
    val logged = day[muscle.id]
    var weight by remember(muscle.id, logged) { mutableStateOf(logged?.let { GymMath.kg(it.weight) } ?: "") }
    var reps by remember(muscle.id, logged) { mutableStateOf(logged?.reps ?: decl.defaultReps) }
    var exerciseId by remember(muscle.id, logged) { mutableStateOf(logged?.exercise ?: muscle.exercises.first().id) }
    var bwText by remember(bodyweight) { mutableStateOf(GymMath.kg(bodyweight)) }
    val standing = GymMath.standing(muscle, weight.toDoubleOrNull() ?: 0.0, bodyweight)

    Column(modifier.fillMaxWidth().testTag("me:health:gym")) {
        Card {
            T(decl.eyebrow.uppercase(), 10, MeColors.textDim)
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(decl.title, 26, bold = true)
                T("  ${decl.badge}", 11, Color(0xFF22D3EE), true)
            }
            T(decl.subtitle, 12, MeColors.textDim)
            NumberField("Body (kg)", bwText, "me:health:gym:bodyweight", Modifier.width(130.dp).padding(top = 6.dp)) { s ->
                bwText = s
                s.toDoubleOrNull()?.takeIf { it >= decl.bodyweightMin && it <= decl.bodyweightMax }?.let(onBodyweight)
            }
            Row {
                Pill("Sample Day", modifier = Modifier.testTag("me:health:gym:sample")) {
                    onBodyweight(decl.defaultBodyweight)
                    onLogs(logs.filterNot { it.date == today } + decl.sample.map { it.copy(date = today, t = now()) })
                }
                Pill("Clear today", modifier = Modifier.testTag("me:health:gym:clear")) { onLogs(logs.filterNot { it.date == today }) }
            }
        }
        Rating(decl, day, bodyweight)
        Card {
            T("Standard Working Set Tiers (8–10 Reps)", 13, bold = true)
            T("Normal working weight, not 1RM", 11, MeColors.textDim)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                decl.legend.forEachIndexed { i, l ->
                    Column(Modifier.padding(top = 8.dp, end = 14.dp)) {
                        T(l.tier, 10, MeColors.textDim)
                        T(l.name, 13, tierColor(i), true)
                        T(l.range, 10, MeColors.textDim)
                    }
                }
            }
            T("Thresholds auto-recalculate with bodyweight.  Form > Ego Lifting", 11, MeColors.textDim, modifier = Modifier.padding(top = 8.dp))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            decl.muscles.forEach { m ->
                Pill(if (m.id in day) "${m.name} ✓" else m.name, m.id == muscle.id, modifier = Modifier.testTag("me:health:gym:muscle:${m.id}")) { muscleId = m.id }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            decl.filters.forEach { f -> Pill(f.label, f.id == filter, modifier = Modifier.testTag("me:health:gym:filter:${f.id}")) { filter = f.id } }
        }
        Card(Modifier.testTag("me:health:gym:gauge")) {
            T("Selected Muscle", 10, MeColors.textDim)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T(muscle.name, 20, bold = true, modifier = Modifier.weight(1f))
                T(standing.name.uppercase(), 11, tierColor(standing.tier), true, Modifier.testTag("me:health:gym:tier"))
            }
            T("Today's Best Working Set (8–10 reps)", 12, bold = true, modifier = Modifier.padding(top = 10.dp))
            T(muscle.standardNote, 11, MeColors.textDim)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("−", modifier = Modifier.testTag("me:health:gym:weight-minus")) { weight = GymMath.kg(((weight.toDoubleOrNull() ?: 0.0) - decl.weightStep).coerceAtLeast(0.0)) }
                NumberField("Weight (kg)", weight, "me:health:gym:weight", Modifier.width(130.dp).padding(end = 8.dp)) { weight = it }
                Pill("+", modifier = Modifier.testTag("me:health:gym:weight-plus")) { weight = GymMath.kg((weight.toDoubleOrNull() ?: 0.0) + decl.weightStep) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                T("Reps Performed", 12, MeColors.textDim, modifier = Modifier.padding(end = 10.dp))
                Pill("−", modifier = Modifier.testTag("me:health:gym:reps-minus")) { reps = (reps - 1).coerceAtLeast(1) }
                T("$reps", 18, bold = true, modifier = Modifier.padding(end = 10.dp, top = 8.dp).testTag("me:health:gym:reps"))
                Pill("+", modifier = Modifier.testTag("me:health:gym:reps-plus")) { reps++ }
            }
            T("Benchmark Exercise Ref", 11, MeColors.textDim, modifier = Modifier.padding(top = 8.dp))
            Box {
                var menu by remember { mutableStateOf(false) }
                val picked = muscle.exercises.firstOrNull { it.id == exerciseId } ?: muscle.exercises.first()
                Pill("${picked.name} (${picked.unitText}) ▾", modifier = Modifier.testTag("me:health:gym:exercise")) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    muscle.exercises.forEach { e -> DropdownMenuItem({ Text("${e.name} (${e.unitText})") }, { exerciseId = e.id; menu = false }) }
                }
            }
            Pill("Save & Compare Level", true, modifier = Modifier.testTag("me:health:gym:save")) {
                val kg = weight.toDoubleOrNull() ?: 0.0
                if (kg > 0) onLogs(logs.filterNot { it.date == today && it.muscle == muscle.id } + GymLog(today, muscle.id, kg, reps, exerciseId, now()))
            }
            T("Current Implied Multiplier: ${GymMath.two(standing.mult)}× BW", 12, modifier = Modifier.padding(top = 12.dp).testTag("me:health:gym:multiplier"))
            if (standing.tier >= muscle.tiers.lastIndex) T("Elite Tier Achieved!", 12, tierColor(4), true)
            else T("Target for ${standing.nextName}: ${GymMath.kg(standing.nextKg)} kg", 12, Color(0xFF22D3EE), true)
            Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).background(MeColors.surfaceHigh)) {
                Box(Modifier.fillMaxWidth((standing.percent / 100).toFloat()).fillMaxHeight().background(tierColor(standing.tier.coerceAtLeast(0))))
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                muscle.tiers.forEachIndexed { i, t ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        T(listOf("Beg", "Good", "Adv", "Max", "Elite").getOrElse(i) { t.name }, 10, tierColor(i))
                        T("${GymMath.kg(t.mult * bodyweight)} kg", 11, bold = true)
                        T(t.label, 10, MeColors.textDim)
                    }
                }
            }
            val kg = weight.toDoubleOrNull() ?: 0.0
            T(
                if (kg <= 0) "Log your working weight above to see how your current set stacks up against verified standards. Enter it for sets of 8–10 reps. Standard benchmark: ${muscle.benchmark}."
                else "At ${GymMath.kg(kg)} kg on ${GymMath.kg(bodyweight)}kg bodyweight, you are operating at ${GymMath.two(standing.mult)}× bodyweight (${standing.name}). Full strict range of motion ensures optimal hypertrophy.",
                12, MeColors.textDim, modifier = Modifier.padding(top = 10.dp),
            )
        }
        val equipment = decl.filters.firstOrNull { it.id == filter }?.equipment.orEmpty()
        val shown = muscle.exercises.filter { equipment.isBlank() || equipment in it.equipment }
        T("${muscle.name} Exercises · ${shown.size} exercises", 16, bold = true, modifier = Modifier.padding(top = 16.dp))
        T("Classified by Free Weights, Dedicated Benches, and Cable/Plate Machines", 11, MeColors.textDim)
        if (shown.isEmpty()) Card { T("No exercises found matching this equipment filter for ${muscle.name}.", 12, MeColors.textDim) }
        shown.forEach { e ->
            Card(Modifier.testTag("me:health:gym:card:${e.id}")) {
                ExerciseArt(e.art, Modifier.fillMaxWidth().height(120.dp))
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { e.equipment.forEach { T(it, 10, equipmentColor(it), true) } }
                T(e.name, 14, bold = true, modifier = Modifier.padding(top = 4.dp))
                T(e.tips, 12, MeColors.textDim)
                T(e.unitText, 11, MeColors.textDim, modifier = Modifier.padding(top = 4.dp))
                Pill("Use in Today Log", e.id == exerciseId, modifier = Modifier.testTag("me:health:gym:use:${e.id}")) { exerciseId = e.id }
            }
        }
        Card {
            T("Full Strength Matrix for ${GymMath.kg(bodyweight)} kg Male", 14, bold = true)
            T("View complete benchmark table for all ${decl.muscles.size} muscle groups simultaneously.", 12, MeColors.textDim)
            Pill(if (matrix) "Close Reference Matrix" else "Open Reference Matrix", matrix, modifier = Modifier.testTag("me:health:gym:matrix")) { matrix = !matrix }
            if (matrix) Matrix(decl, bodyweight)
        }
    }
}

@Composable
private fun Rating(decl: GymDecl, day: Map<String, GymLog>, bodyweight: Double) {
    val standings = decl.muscles.mapNotNull { m -> day[m.id]?.let { m to GymMath.standing(m, it.weight, bodyweight) } }
    val avg = if (standings.isEmpty()) 0.0 else standings.sumOf { it.second.mult } / standings.size
    val rating = if (standings.isEmpty()) null else decl.ratings.firstOrNull { avg < it.below } ?: decl.ratings.last()
    val top = standings.filter { it.second.tier >= 0 }.maxByOrNull { it.second.tier }
    Card(Modifier.testTag("me:health:gym:rating")) {
        Row(Modifier.fillMaxWidth()) {
            T("Today's Athletic Rating", 11, MeColors.textDim, modifier = Modifier.weight(1f))
            T((rating?.tier ?: "Awaiting Logs").uppercase(), 11, tierColor(decl.ratings.indexOf(rating)), true)
        }
        T(rating?.name ?: "No Sets Logged", 20, bold = true)
        T("avg ~${GymMath.two(avg)}× BW", 12, MeColors.textDim)
        T("Based on working sets of 8–10 reps entered for your target muscles today.", 11, MeColors.textDim)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(Modifier.weight(1f)) {
                T("Muscles Logged", 10, MeColors.textDim)
                T("${standings.size} / ${decl.muscles.size}", 16, bold = true, modifier = Modifier.testTag("me:health:gym:logged"))
            }
            Column(Modifier.weight(1f)) {
                T("Top Performance", 10, MeColors.textDim)
                T(top?.let { "${it.first.name} (${it.second.name})" } ?: "—", 13, bold = true)
            }
        }
        T("Standardized mode: Single DB (\"Per Hand\") & Total Bar", 11, MeColors.textDim, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Matrix(decl: GymDecl, bodyweight: Double) {
    Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("me:health:gym:table")) {
        T("Complete Working Set Multipliers (8–10 Reps) · standardized for ${GymMath.kg(bodyweight)} kg", 11, MeColors.textDim, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.padding(top = 6.dp)) {
            T("Muscle & Move", 11, MeColors.textDim, true, Modifier.width(190.dp))
            decl.muscles.first().tiers.forEachIndexed { i, t -> T(t.name, 11, tierColor(i), true, Modifier.width(72.dp)) }
        }
        decl.muscles.forEach { m ->
            Row(Modifier.padding(top = 8.dp)) {
                Column(Modifier.width(190.dp)) {
                    T(m.name, 13, bold = true)
                    T("${m.benchmark} (${m.standardNote})", 10, MeColors.textDim)
                }
                m.tiers.forEachIndexed { i, t ->
                    Column(Modifier.width(72.dp)) {
                        T("${GymMath.kg(t.mult * bodyweight)} kg", 12, tierColor(i), true)
                        T(t.label, 10, MeColors.textDim)
                    }
                }
            }
        }
    }
}

/** The page's looping exercise drawings, on its 200 x 120 canvas; a move it does not draw gets the plain station. */
@Composable
private fun ExerciseArt(art: String, modifier: Modifier) {
    val move by rememberInfiniteTransition(label = "gym").animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Reverse), label = "move")
    val body = Color(0xFF94A3B8)
    val frame = Color(0xFF334155)
    val pad = Color(0xFF64748B)
    val line = Color(0xFF38BDF8)
    val bell = Color(0xFFF59E0B)
    Canvas(modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF090D16))) {
        val k = minOf(size.width / 200f, size.height / 120f)
        translate((size.width - 200f * k) / 2, 0f) {
            scale(k, k, Offset.Zero) {
                fun rect(x: Float, y: Float, w: Float, h: Float, c: Color) = drawRoundRect(c, Offset(x, y), Size(w, h), CornerRadius(3f))
                fun dot(x: Float, y: Float, r: Float, c: Color) = drawCircle(c, r, Offset(x, y))
                fun bar(x1: Float, y1: Float, x2: Float, y2: Float, w: Float, c: Color) = drawLine(c, Offset(x1, y1), Offset(x2, y2), w, StrokeCap.Round)
                fun bench() {
                    rect(40f, 75f, 120f, 10f, frame); rect(60f, 85f, 8f, 25f, frame); rect(132f, 85f, 8f, 25f, frame); rect(55f, 65f, 90f, 10f, pad)
                }
                val glow = 0.5f + move * 0.5f
                when (art) {
                    "bench" -> {
                        bench(); dot(145f, 69f, 6f, body); dot(100f, 68f, 8f, line.copy(alpha = glow))
                        translate(0f, move * 18f) { rect(94f, 32f, 12f, 4f, body); dot(94f, 34f, 7f, bell); dot(106f, 34f, 7f, bell); bar(100f, 36f, 100f, 46f, 2f, line) }
                    }
                    "barbell-bench" -> {
                        bench(); dot(100f, 68f, 8f, line.copy(alpha = glow))
                        translate(0f, move * 18f) { bar(30f, 34f, 170f, 34f, 4f, body); rect(36f, 22f, 6f, 24f, Color(0xFFEF4444)); rect(158f, 22f, 6f, 24f, Color(0xFFEF4444)) }
                    }
                    "curl" -> {
                        bar(90f, 35f, 90f, 85f, 8f, pad); dot(90f, 24f, 8f, body); dot(97f, 55f, 7f, Color(0xFFA855F7).copy(alpha = glow))
                        rotate(-move * 70f, Offset(95f, 60f)) { bar(95f, 60f, 130f, 60f, 5f, line); rect(126f, 52f, 14f, 16f, bell) }
                    }
                    "press" -> {
                        rect(75f, 60f, 10f, 45f, frame); dot(100f, 35f, 9f, body); rect(92f, 46f, 16f, 40f, pad)
                        dot(85f, 52f, 6f, line.copy(alpha = glow)); dot(115f, 52f, 6f, line.copy(alpha = glow))
                        translate(0f, -move * 20f) { rect(68f, 42f, 14f, 10f, bell); rect(118f, 42f, 14f, 10f, bell); bar(75f, 47f, 85f, 52f, 3f, line); bar(125f, 47f, 115f, 52f, 3f, line) }
                    }
                    "lat-pulldown" -> {
                        rect(97f, 10f, 6f, 30f, frame); dot(100f, 65f, 8f, body); rect(92f, 74f, 16f, 30f, pad); dot(100f, 80f, 9f, Color(0xFF10B981).copy(alpha = glow))
                        translate(0f, move * 22f) { bar(50f, 28f, 150f, 28f, 4f, bell); bar(70f, 28f, 90f, 50f, 2f, line); bar(130f, 28f, 110f, 50f, 2f, line) }
                    }
                    "squat" -> {
                        translate(0f, move * 16f) {
                            dot(100f, 30f, 8f, body); bar(100f, 38f, 100f, 72f, 8f, pad); bar(45f, 42f, 155f, 42f, 4f, body)
                            rect(52f, 32f, 6f, 20f, Color(0xFF3B82F6)); rect(142f, 32f, 6f, 20f, Color(0xFF3B82F6)); dot(100f, 74f, 8f, Color(0xFF10B981))
                        }
                        bar(40f, 108f, 160f, 108f, 3f, frame)
                    }
                    else -> { rect(80f, 35f, 40f, 50f, frame); dot(100f, 60f, 14f, Color(0xFF06B6D4).copy(alpha = 0.3f + move * 0.5f)) }
                }
            }
        }
    }
}
