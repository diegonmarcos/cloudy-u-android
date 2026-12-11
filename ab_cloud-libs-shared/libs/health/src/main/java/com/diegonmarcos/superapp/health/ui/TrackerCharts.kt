package com.diegonmarcos.superapp.health.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * #2094 The tracker chart set shared by Cloud Me's Health pages and the SuperApp's Notify > Boards > Me: ONE implementation of the goal
 * rings, mini rings, sparkline, bars and segment bar, so the board draws exactly what Cloud Me draws. Cloud Me's own HealthCharts
 * delegates here; the colours come from [TrackerPalette] (default = Cloud Me's me_* palette), one colour per metric from [MetricColor].
 */
data class TrackerPalette(val ink: Color, val dim: Color, val track: Color, val grid: Color, val good: Color = Color(0xFF34D399),
                          val surface: Color = Color(0xFF16101F), val outline: Color = Color(0xFF322A44), val warn: Color = Color(0xFFF59E0B)) {
    companion object {
        /** Cloud Me's palette (res/values/colors.xml: me_text, me_text_dim, me_surface_high, me_outline). */
        val Me = TrackerPalette(Color(0xFFECE6F5), Color(0xFF9B93AB), Color(0xFF1F1830), Color(0xFF322A44))
    }
}

object MetricColor {
    val steps = Color(0xFF2DD4BF)
    val active = Color(0xFFA3E635)
    val calories = Color(0xFFFB923C)
    val distance = Color(0xFF38BDF8)
    val heart = Color(0xFFF43F5E)
    val sleep = Color(0xFF818CF8)
    val weight = Color(0xFFFBBF24)
    val water = Color(0xFF22D3EE)
    val bodyfat = Color(0xFFF472B6)
    val hrv = Color(0xFFA78BFA)

    fun of(id: String): Color = when (id) {
        "steps" -> steps; "active" -> active; "calories" -> calories; "distance" -> distance
        "heart", "resting_hr" -> heart; "sleep" -> sleep; "weight" -> weight; "water" -> water
        "bodyfat" -> bodyfat; "hrv" -> hrv; "workouts" -> active
        else -> Color(0xFFA78BFA)
    }

    /** Heart-rate zones, cool to hot. */
    val zones = listOf(Color(0xFF60A5FA), Color(0xFF34D399), Color(0xFFFACC15), Color(0xFFFB923C), Color(0xFFF43F5E))

    /** Sleep stages, deepest first. */
    val stages = linkedMapOf("deep" to Color(0xFF4338CA), "rem" to Color(0xFFC084FC), "light" to Color(0xFF818CF8), "awake" to Color(0xFFFBBF24))
    val stageLabels = mapOf("deep" to "Deep", "rem" to "REM", "light" to "Light", "awake" to "Awake")
}

/** The ring: 0..1 toward the goal; a metric with no goal has no ring (null); no value is no progress (null), never an empty ring. */
fun trackerProgress(value: Double?, goal: Double): Float? = if (goal <= 0.0 || value == null) null else (value / goal).coerceIn(0.0, 1.0).toFloat()

/** A number for a chart label: no decimals from 100 up, one below, thousands grouped. */
fun chartNum(v: Double): String = when {
    v >= 100 -> "%,.0f".format(Locale.US, v)
    v >= 10 -> "%.1f".format(Locale.US, v).removeSuffix(".0")
    else -> "%.1f".format(Locale.US, v)
}

data class RingSpec(val progress: Float, val color: Color)

/** Concentric goal rings, outermost first; a ring past its goal stays full. */
@Composable
fun GoalRings(rings: List<RingSpec>, size: Dp = 132.dp, stroke: Dp = 12.dp, palette: TrackerPalette = TrackerPalette.Me, center: @Composable () -> Unit = {}) {
    val bg = palette.track
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = stroke.toPx(); val gap = w * 0.35f
            rings.forEachIndexed { i, r ->
                val inset = w / 2 + i * (w + gap)
                val box = Size(this.size.width - 2 * inset, this.size.height - 2 * inset)
                if (box.width <= 0f) return@forEachIndexed
                drawArc(bg, -90f, 360f, false, Offset(inset, inset), box, style = Stroke(w))
                drawArc(r.color, -90f, 360f * r.progress.coerceIn(0f, 1f), false, Offset(inset, inset), box, style = Stroke(w, cap = StrokeCap.Round))
            }
        }
        center()
    }
}

/** A small single ring with a centred percentage and a caption below. */
@Composable
fun MiniRing(progress: Float?, color: Color, caption: String, value: String, modifier: Modifier = Modifier, palette: TrackerPalette = TrackerPalette.Me) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        GoalRings(listOf(RingSpec(progress ?: 0f, color)), 58.dp, 6.dp, palette) {
            Text(if (progress == null) "--" else "${(progress * 100).toInt().coerceAtMost(999)}%", color = palette.ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Text(caption, color = palette.dim, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
        Text(value, color = palette.ink, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A 7-ish point trend line with a soft fill and the last point marked; gaps (null) are skipped. */
@Composable
fun Sparkline(values: List<Double?>, color: Color, modifier: Modifier = Modifier.fillMaxWidth().height(30.dp)) {
    val pts = values.mapIndexedNotNull { i, v -> v?.let { i to it } }
    Canvas(modifier) {
        if (pts.isEmpty()) {
            drawLine(color.copy(alpha = 0.3f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            return@Canvas
        }
        val lo = pts.minOf { it.second }; val hi = pts.maxOf { it.second }.let { if (it - lo < 1e-9) lo + 1 else it }
        val n = (values.size - 1).coerceAtLeast(1)
        fun px(i: Int) = i * size.width / n
        fun py(v: Double) = (size.height - 3f - ((v - lo) / (hi - lo) * (size.height - 6f))).toFloat()
        val line = Path(); val area = Path()
        pts.forEachIndexed { k, (i, v) -> if (k == 0) { line.moveTo(px(i), py(v)); area.moveTo(px(i), size.height); area.lineTo(px(i), py(v)) } else { line.lineTo(px(i), py(v)); area.lineTo(px(i), py(v)) } }
        area.lineTo(px(pts.last().first), size.height); area.close()
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent)))
        drawPath(line, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(color, 3.dp.toPx(), Offset(px(pts.last().first), py(pts.last().second)))
    }
}

/** One horizontal bar split into proportional coloured parts (sleep stages, HR zones, spending by category). */
@Composable
fun SegmentBar(parts: List<Pair<Color, Double>>, height: Dp = 16.dp, palette: TrackerPalette = TrackerPalette.Me) {
    val total = parts.sumOf { it.second }
    val bg = palette.track
    Canvas(Modifier.fillMaxWidth().padding(top = 10.dp).height(height).clip(RoundedCornerShape(height / 2))) {
        drawRect(bg)
        if (total <= 0) return@Canvas
        var x = 0f
        parts.forEach { (c, v) -> val w = (v / total * size.width).toFloat(); drawRect(c, Offset(x, 0f), Size(w, size.height)); x += w }
    }
}

private const val AXIS_H = 18f

private fun DrawScope.axisLabels(tm: TextMeasurer, labels: List<String>, slot: Float, color: Color, plotH: Float) {
    if (labels.isEmpty()) return
    val every = when { labels.size <= 12 -> 1; labels.size <= 24 -> 6; else -> 5 }
    labels.forEachIndexed { i, l ->
        if (i % every != 0 && i != labels.lastIndex) return@forEachIndexed
        if (i != labels.lastIndex && labels.size > 12 && labels.lastIndex - i < every / 2 + 1) return@forEachIndexed
        val t = tm.measure(l, TextStyle(color = color, fontSize = 10.sp))
        val x = (i * slot + slot / 2 - t.size.width / 2).coerceIn(0f, (size.width - t.size.width).coerceAtLeast(0f))
        drawText(t, topLeft = Offset(x, plotH + 4.dp.toPx()))
    }
}

private fun DrawScope.goalLine(tm: TextMeasurer, y: Float, label: String, color: Color) {
    drawLine(color, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
    val t = tm.measure(label, TextStyle(color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold))
    val tl = Offset(size.width - t.size.width, (y - t.size.height - 2f).coerceAtLeast(0f))
    drawRoundRect(Color.Black.copy(alpha = 0.55f), Offset(tl.x - 4f, tl.y), Size(t.size.width + 8f, t.size.height.toFloat()), CornerRadius(6f, 6f))
    drawText(t, topLeft = tl)
}

private fun DrawScope.gridLines(color: Color, plotH: Float) {
    for (i in 0..3) { val y = plotH * i / 3f; drawLine(color.copy(alpha = 0.5f), Offset(0f, y), Offset(size.width, y), 1f) }
}

/** The y-axis top: the data max or the goal, whichever is higher, with headroom. */
private fun top(values: List<Double?>, goal: Double?): Double = (listOfNotNull(values.filterNotNull().maxOrNull(), goal).maxOrNull() ?: 1.0).let { if (it <= 0) 1.0 else it * 1.12 }

/** Bars, one per bucket, rounded tops, the last bucket highlighted, a dashed goal line and the axis labels. Null buckets draw nothing. */
@Composable
fun BarsChart(values: List<Double?>, labels: List<String>, color: Color, goal: Double? = null, height: Dp = 180.dp, modifier: Modifier = Modifier, palette: TrackerPalette = TrackerPalette.Me) {
    val tm = rememberTextMeasurer(); val g = palette.grid; val lab = palette.dim; val good = palette.good
    val hi = top(values, goal)
    Column(modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text(chartNum(hi / 1.12), color = palette.dim, fontSize = 10.sp)
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val plotH = size.height - AXIS_H.dp.toPx()
            gridLines(g, plotH)
            if (values.isEmpty()) return@Canvas
            val slot = size.width / values.size
            val bw = (slot * 0.62f).coerceAtMost(28.dp.toPx())
            values.forEachIndexed { i, v ->
                if (v == null || v <= 0) return@forEachIndexed
                val bh = (v / hi * plotH).toFloat().coerceAtLeast(2f)
                val c = if (i == values.lastIndex) color else color.copy(alpha = 0.55f)
                drawRoundRect(c, Offset(i * slot + (slot - bw) / 2, plotH - bh), Size(bw, bh), CornerRadius(bw / 3, bw / 3))
            }
            goal?.takeIf { it > 0 }?.let { goalLine(tm, (plotH - it / hi * plotH).toFloat(), "Goal ${chartNum(it)}", good) }
            axisLabels(tm, labels, slot, lab, plotH)
        }
    }
}

/** A mini map: the route of [points] (lat, lon) as a polyline scaled to the box, start dot and the newest point marked; no tiles (offline, nothing leaves the phone). */
@Composable
fun MiniMap(points: List<Pair<Double, Double>>, color: Color, modifier: Modifier = Modifier.fillMaxWidth().height(110.dp), palette: TrackerPalette = TrackerPalette.Me) {
    Canvas(modifier.clip(RoundedCornerShape(10.dp))) {
        drawRect(palette.track)
        for (i in 1..3) { val y = size.height * i / 4f; drawLine(palette.grid.copy(alpha = 0.6f), Offset(0f, y), Offset(size.width, y), 1f) }
        for (i in 1..5) { val x = size.width * i / 6f; drawLine(palette.grid.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, size.height), 1f) }
        if (points.isEmpty()) return@Canvas
        val lat0 = points.minOf { it.first }; val lat1 = points.maxOf { it.first }
        val lon0 = points.minOf { it.second }; val lon1 = points.maxOf { it.second }
        val pad = 10.dp.toPx()
        // one degree of longitude is shorter than one of latitude: scale by cos(lat) so the route keeps its shape
        val kx = Math.cos(Math.toRadians((lat0 + lat1) / 2)).coerceAtLeast(0.2)
        val w = ((lon1 - lon0) * kx).coerceAtLeast(1e-6); val h = (lat1 - lat0).coerceAtLeast(1e-6)
        val s = minOf((size.width - 2 * pad) / w, (size.height - 2 * pad) / h).toFloat()
        val ox = (size.width - (w * s).toFloat()) / 2f; val oy = (size.height - (h * s).toFloat()) / 2f
        fun p(pt: Pair<Double, Double>) = Offset(ox + (((pt.second - lon0) * kx) * s).toFloat(), oy + (((lat1 - pt.first)) * s).toFloat())
        val path = Path()
        points.forEachIndexed { i, pt -> val o = p(pt); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
        drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(palette.dim, 3.dp.toPx(), p(points.first()))
        drawCircle(color, 5.dp.toPx(), p(points.last()))
    }
}

/** Cloud Me's card (HCard): 18 dp corners, the me_surface fill, a 1 dp me_outline border, 14 dp padding, 12 dp above. */
@Composable
fun TrackerCard(modifier: Modifier = Modifier, palette: TrackerPalette = TrackerPalette.Me, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.fillMaxWidth().padding(top = 12.dp).clip(shape).background(palette.surface)
            .border(1.dp, palette.outline, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(14.dp),
    ) { content() }
}

/** A metric heading: colour dot and name, with an optional trailing note. */
@Composable
fun MetricHead(color: Color, label: String, trailing: String = "", palette: TrackerPalette = TrackerPalette.Me) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, color = palette.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp).weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (trailing.isNotBlank()) Text(trailing, color = palette.dim, fontSize = 12.sp)
    }
}

/** A big number with its unit and a caption above. */
@Composable
fun BigNumber(caption: String, value: String, unit: String, color: Color, palette: TrackerPalette = TrackerPalette.Me) {
    Text(caption.uppercase(), color = palette.dim, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, color = color, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        if (unit.isNotBlank()) Text(" $unit", color = palette.dim, fontSize = 14.sp, modifier = Modifier.padding(bottom = 5.dp))
    }
}

/** The "mock data" badge (Inventory's convention). */
@Composable
fun MockBadge(text: String, modifier: Modifier = Modifier, palette: TrackerPalette = TrackerPalette.Me) {
    val shape = RoundedCornerShape(50)
    Text(
        text, color = palette.warn, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = modifier.clip(shape).border(1.dp, palette.warn, shape).background(palette.warn.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}
