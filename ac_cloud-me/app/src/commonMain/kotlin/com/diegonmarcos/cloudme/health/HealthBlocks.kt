package com.diegonmarcos.cloudme.health

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudme.MeColors

/** Small me_*-palette building blocks of the Health pages. Pages are ONE vertical scroller (HealthPage); nothing here scrolls vertically. */
@Composable internal fun ink() = MeColors.text
@Composable internal fun dim() = MeColors.textDim
@Composable internal fun accent() = MeColors.primary

internal val Good = Color(0xFF34D399)
internal val Warn = Color(0xFFF59E0B)
internal val Bad = Color(0xFFF43F5E)

/** The card of the Health pages, with the measures of libs:health's TrackerCard (the Android trackers' card). */
@Composable
internal fun HCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.fillMaxWidth().padding(top = 12.dp).clip(shape).background(MeColors.surface).border(1.dp, MeColors.outline, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(14.dp),
    ) { content() }
}

@Composable internal fun HTitle(text: String, sub: String = "") {
    Text(text, color = ink(), fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
    if (sub.isNotBlank()) Text(sub, color = dim(), fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp))
}

@Composable internal fun HHead(text: String) =
    Text(text, color = ink(), fontSize = 15.sp, fontWeight = FontWeight.Bold)

@Composable internal fun HText(text: String, color: Color = dim(), size: Int = 13, modifier: Modifier = Modifier) =
    Text(text, color = color, fontSize = size.sp, lineHeight = (size + 6).sp, modifier = modifier.padding(top = 4.dp))

@Composable internal fun HRow(label: String, value: String, valueColor: Color = ink()) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(label, color = dim(), fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = valueColor, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable internal fun HEmpty(text: String) = HCard { HText(text) }

/** A single-choice strip: one horizontal row (the only scroll it owns is horizontal, so it never nests the page's vertical one). */
@Composable
internal fun Choice(options: List<Pair<String, String>>, selected: String?, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        options.forEach { (id, label) -> Pill(label, id == selected) { onPick(id) } }
    }
}

@Composable
internal fun NumField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value, onValueChange = { s -> onChange(s.filter { it.isDigit() || it == '.' }.take(7)) }, singleLine = true,
        label = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        colors = fieldColors(), modifier = modifier.padding(top = 8.dp),
    )
}

@Composable
internal fun TextBox(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, colors = fieldColors(),
        modifier = modifier.fillMaxWidth().padding(top = 8.dp), minLines = 3,
    )
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = ink(), unfocusedTextColor = ink(), cursorColor = accent(),
    focusedBorderColor = accent(), unfocusedBorderColor = MeColors.outline,
    focusedLabelColor = accent(), unfocusedLabelColor = dim(),
)

@Composable
internal fun Tick(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, { onChange(it) }, colors = CheckboxDefaults.colors(checkedColor = accent(), uncheckedColor = dim(), checkmarkColor = MeColors.onPrimary))
        Text(label, color = ink(), fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
internal fun Slide(value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit) {
    Slider(
        value = value, onValueChange = onChange, valueRange = range, steps = steps,
        colors = SliderDefaults.colors(thumbColor = accent(), activeTrackColor = accent(), inactiveTrackColor = MeColors.outline),
    )
}

/** One colour per metric, the same as libs:health's MetricColor (Android only; HealthPlan2490Test holds the two equal). */
internal object PlanColor {
    val steps = Color(0xFF2DD4BF)
    val active = Color(0xFFA3E635)
    val calories = Color(0xFFFB923C)
    val distance = Color(0xFF38BDF8)
    val heart = Color(0xFFF43F5E)
    val sleep = Color(0xFF818CF8)
    val weight = Color(0xFFFBBF24)
    val water = Color(0xFF22D3EE)
    val hrv = Color(0xFFA78BFA)

    fun of(id: String): Color = mapOf("steps" to steps, "active" to active, "calories" to calories, "distance" to distance, "heart" to heart, "sleep" to sleep, "weight" to weight)[id] ?: active
}

/** A metric heading: colour dot and name. */
@Composable
internal fun PlanHead(color: Color, label: String, trailing: String = "") {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, color = ink(), fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp).weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (trailing.isNotBlank()) Text(trailing, color = dim(), fontSize = 12.sp)
    }
}

@Composable
internal fun SectionLabel(text: String) =
    Text(text.uppercase(), color = MeColors.textDim, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 2.dp))

/** Two tiles per row, the odd one out keeping half width. */
@Composable
internal fun <T> TwoColumns(items: List<T>, gap: Dp = 10.dp, tile: @Composable (T, Modifier) -> Unit) {
    items.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth()) {
            tile(pair[0], Modifier.weight(1f))
            Box(Modifier.width(gap))
            if (pair.size == 2) tile(pair[1], Modifier.weight(1f)) else Box(Modifier.weight(1f))
        }
    }
}

/** Kept for the plan pages (Circadian, Hemodynamics): a free x/y line chart with vertical markers. */
data class ChartSeries(val points: List<Pair<Double, Double>>, val color: Color)

@Composable
internal fun LineChart(series: List<ChartSeries>, markers: List<Double> = emptyList(), height: Int = 160, yMin: Double? = null, yMax: Double? = null) {
    val g = MeColors.outline
    val all = series.flatMap { it.points }
    if (all.isEmpty()) return
    val x0 = all.minOf { it.first }; val x1 = all.maxOf { it.first }
    val lo = yMin ?: all.minOf { it.second }; val hi = (yMax ?: all.maxOf { it.second }).let { if (it <= lo) lo + 1 else it }
    Canvas(Modifier.fillMaxWidth().height(height.dp).padding(top = 8.dp)) {
        val w = size.width; val h = size.height
        fun px(x: Double) = if (x1 == x0) w / 2 else ((x - x0) / (x1 - x0) * w).toFloat()
        fun py(y: Double) = (h - ((y - lo) / (hi - lo) * h)).toFloat()
        planGrid(g, h)
        markers.filter { it in x0..x1 }.forEach { drawLine(Warn, Offset(px(it), 0f), Offset(px(it), h), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))) }
        series.forEach { s ->
            val pts = s.points.sortedBy { it.first }
            if (pts.size == 1) drawCircle(s.color, 5f, Offset(px(pts[0].first), py(pts[0].second)))
            else {
                val p = Path()
                pts.forEachIndexed { i, (x, y) -> if (i == 0) p.moveTo(px(x), py(y)) else p.lineTo(px(x), py(y)) }
                drawPath(p, s.color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }
}


private fun DrawScope.planGrid(color: Color, plotH: Float) {
    for (i in 0..3) { val y = plotH * i / 3f; drawLine(color.copy(alpha = 0.5f), Offset(0f, y), Offset(size.width, y), 1f) }
}
