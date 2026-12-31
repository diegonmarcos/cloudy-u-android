package com.diegonmarcos.superapp.ops.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitOutlinedButton
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitState
import com.diegonmarcos.superapp.uikit.KitStatePill
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

/**
 * #2105 THE shared chart kit of the fleet's operations consoles (first user: Cloud C3 > Obsv > Analytics). Drawn once here, never
 * forked per app. Every colour is a [KitPalette] token read from [LocalKitPalette] (a series is a token at a declared alpha step),
 * every text is the kit type ramp ([KitDensity]) in the theme's family: no monospace and no colour literal anywhere in this file
 * (Cloud C3's AnalyticsStyleGuardTest scans it). Pure geometry lives in [OpsChartMath] so the JVM suite can test it without a canvas.
 */
object OpsChartMath {
    /** The top of a value axis: the largest value plus 10% headroom; 1 when nothing is positive. */
    fun top(vararg series: List<Double?>): Double =
        (series.flatMap { it.filterNotNull() }.maxOrNull() ?: 0.0).let { if (it <= 0.0) 1.0 else it * 1.1 }

    /** x of point [i] of [n] across [width] (one point sits in the middle). */
    fun x(i: Int, n: Int, width: Float): Float = if (n <= 1) width / 2f else width * i / (n - 1).toFloat()

    /** y of [v] on a [top]-high axis drawn [height] tall (0 at the bottom). */
    fun y(v: Double, top: Double, height: Float): Float = height - (v / top * height).toFloat().coerceIn(0f, height)

    /** The sweep of each slice of a donut, in degrees, in order; zero or negative parts take none. */
    fun sweeps(values: List<Double>): List<Float> {
        val total = values.filter { it > 0 }.sum()
        return values.map { if (total <= 0.0 || it <= 0) 0f else (it / total * 360.0).toFloat() }
    }

    /** The share in percent of [v] in [total]; 0 when the total is 0. */
    fun share(v: Double, total: Double): Double = if (total <= 0.0) 0.0 else v / total * 100.0
}

/** The categorical colours of a chart: palette tokens only, then the same tokens at a lighter alpha step. */
fun opsSeriesColors(p: KitPalette): List<Color> {
    val base = listOf(p.accent, p.ok, p.warn, p.bad, p.textPrimary, p.textSecondary)
    return base + base.map { it.copy(alpha = 0.55f) } + base.map { it.copy(alpha = 0.3f) }
}

/** One line of a [OpsLineChart]: its name, one value per label (null = no value), its colour and whether it is the comparison (dashed). */
data class OpsSeries(val name: String, val values: List<Double?>, val color: Color, val dashed: Boolean = false, val fill: Boolean = false)

/** One slice of a [OpsDonut]. */
data class OpsSlice(val name: String, val value: Double, val color: Color)

/** A sparkline: one line over [values] (nulls are gaps), with a soft area under it. */
@Composable
fun OpsSparkline(values: List<Double?>, modifier: Modifier = Modifier, color: Color = LocalKitPalette.current.accent, height: Dp = 28.dp) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val pts = values.mapIndexedNotNull { i, v -> v?.let { i to it } }
        if (pts.isEmpty()) return@Canvas
        val top = OpsChartMath.top(values)
        val line = Path(); val area = Path()
        pts.forEachIndexed { k, (i, v) ->
            val px = OpsChartMath.x(i, values.size, size.width); val py = OpsChartMath.y(v, top, size.height)
            if (k == 0) { line.moveTo(px, py); area.moveTo(px, size.height); area.lineTo(px, py) } else { line.lineTo(px, py); area.lineTo(px, py) }
        }
        area.lineTo(OpsChartMath.x(pts.last().first, values.size, size.width), size.height); area.close()
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0f))))
        drawPath(line, color, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** A time series chart: [series] over [labels], area under the first solid series, dashed comparison lines, light grid, edge labels and a legend. */
@Composable
fun OpsLineChart(labels: List<String>, series: List<OpsSeries>, modifier: Modifier = Modifier, height: Dp = 168.dp, tag: String = "ops_line_chart") {
    val p = LocalKitPalette.current
    Column(modifier.fillMaxWidth().testTag(tag)) {
        val top = OpsChartMath.top(*series.map { it.values }.toTypedArray())
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.height(height).padding(end = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(opsCompact(top / 1.1), color = p.textSecondary, fontSize = KitDensity.caption)
                Text(opsCompact(top / 2.2), color = p.textSecondary, fontSize = KitDensity.caption)
                Text("0", color = p.textSecondary, fontSize = KitDensity.caption)
            }
            Canvas(Modifier.weight(1f).height(height)) {
                val grid = p.hairline
                for (g in 0..4) { val gy = size.height * g / 4f; drawLine(grid, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f) }
                series.forEach { s ->
                    val n = s.values.size
                    val pts = s.values.mapIndexedNotNull { i, v -> v?.let { Offset(OpsChartMath.x(i, n, size.width), OpsChartMath.y(it, top, size.height)) } }
                    if (pts.isEmpty()) return@forEach
                    val path = Path().apply { moveTo(pts.first().x, pts.first().y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
                    if (s.fill && !s.dashed) {
                        val area = Path().apply { moveTo(pts.first().x, size.height); pts.forEach { lineTo(it.x, it.y) }; lineTo(pts.last().x, size.height); close() }
                        drawPath(area, Brush.verticalGradient(listOf(s.color.copy(alpha = 0.25f), s.color.copy(alpha = 0f))))
                    }
                    drawPath(path, s.color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round,
                        pathEffect = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) else null))
                    if (pts.size <= 31 && !s.dashed) pts.forEach { drawCircle(s.color, radius = 2.dp.toPx(), center = it) }
                }
            }
        }
        if (labels.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text(labels.first(), color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.weight(1f))
            if (labels.size > 2) Text(labels[labels.size / 2], color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.weight(1f))
            if (labels.size > 1) Text(labels.last(), color = p.textSecondary, fontSize = KitDensity.caption)
        }
        OpsLegend(series.map { it.name to it.color }, dashed = series.map { it.dashed })
    }
}

/** A legend: a dot (or a dash for a comparison) and a name per entry, wrapped. */
@Composable
fun OpsLegend(entries: List<Pair<String, Color>>, modifier: Modifier = Modifier, dashed: List<Boolean> = emptyList(), values: List<String> = emptyList()) {
    val p = LocalKitPalette.current
    Column(modifier.fillMaxWidth().padding(top = 4.dp)) {
        entries.chunked(2).forEachIndexed { row, pair ->
            Row(Modifier.fillMaxWidth()) {
                pair.forEachIndexed { k, (name, c) ->
                    val i = row * 2 + k
                    Row(Modifier.weight(1f).padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (dashed.getOrNull(i) == true) Box(Modifier.width(10.dp).height(2.dp).background(c))
                        else Box(Modifier.size(KitDensity.dot).clip(CircleShape).background(c))
                        Text(name, color = p.textPrimary, fontSize = KitDensity.caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 4.dp).weight(1f, fill = false))
                        values.getOrNull(i)?.let { Text("  $it", color = p.textSecondary, fontSize = KitDensity.caption, maxLines = 1) }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** A donut of [slices] with [centerValue] / [centerLabel] in its hole and a legend with each slice's share. */
@Composable
fun OpsDonut(slices: List<OpsSlice>, centerValue: String, centerLabel: String, modifier: Modifier = Modifier, size: Dp = 112.dp, tag: String = "ops_donut") {
    val p = LocalKitPalette.current
    val total = slices.sumOf { it.value.coerceAtLeast(0.0) }
    Row(modifier.fillMaxWidth().testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(size)) {
                val stroke = 14.dp.toPx()
                val d = this.size.minDimension - stroke
                val tl = Offset((this.size.width - d) / 2f, (this.size.height - d) / 2f)
                drawArc(p.hairline, 0f, 360f, false, tl, Size(d, d), style = Stroke(stroke))
                var start = -90f
                OpsChartMath.sweeps(slices.map { it.value }).forEachIndexed { i, sw ->
                    if (sw > 0f) drawArc(slices[i].color, start, (sw - 1f).coerceAtLeast(0.5f), false, tl, Size(d, d), style = Stroke(stroke))
                    start += sw
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(centerValue, color = p.textPrimary, fontSize = KitDensity.title, fontWeight = FontWeight.SemiBold)
                Text(centerLabel, color = p.textSecondary, fontSize = KitDensity.caption)
            }
        }
        OpsLegend(slices.map { it.name to it.color }, Modifier.padding(start = KitDensity.medium).weight(1f),
            values = slices.map { opsFixed(OpsChartMath.share(it.value, total)) + "%" })
    }
}

/** A KPI card: label, the value on the display scale, the change against the previous period and a sparkline. */
@Composable
fun OpsKpiCard(label: String, value: String, deltaPct: Double?, spark: List<Double?>, modifier: Modifier = Modifier, lowerIsBetter: Boolean = false,
               previous: String? = null, tag: String = "ops_kpi_$label") {
    val p = LocalKitPalette.current
    Column(modifier.clip(RoundedCornerShape(KitDensity.corner)).background(p.surfaceSelected).border(KitDensity.rule, p.hairline, RoundedCornerShape(KitDensity.corner))
        .padding(KitDensity.medium).testTag(tag)) {
        Text(label, color = p.textSecondary, fontSize = KitDensity.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = p.textPrimary, fontSize = KitDensity.head, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (deltaPct != null) {
                val good = if (lowerIsBetter) deltaPct <= 0 else deltaPct >= 0
                Text((if (deltaPct >= 0) "▲ " else "▼ ") + opsFixed(abs(deltaPct)) + "%", color = if (good) p.ok else p.bad, fontSize = KitDensity.caption,
                    fontWeight = FontWeight.SemiBold)
            } else Text("–", color = p.textSecondary, fontSize = KitDensity.caption)
            if (previous != null) Text("  $previous", color = p.textSecondary, fontSize = KitDensity.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        OpsSparkline(spark, Modifier.padding(top = 4.dp))
    }
}

/** One horizontal bar of a [OpsBarList]: the name, an optional leading glyph (a flag), its value text and its share of the list. */
data class OpsBar(val name: String, val value: String, val share: Double, val lead: String = "")

/** A ranked bar list: each row a share-of-total bar behind its name, then the value and the share. */
@Composable
fun OpsBarList(rows: List<OpsBar>, modifier: Modifier = Modifier, color: Color = LocalKitPalette.current.accent, onRow: ((OpsBar) -> Unit)? = null, tag: String = "ops_bars") {
    val p = LocalKitPalette.current
    Column(modifier.fillMaxWidth().testTag(tag)) {
        val top = rows.maxOfOrNull { it.share }?.takeIf { it > 0 } ?: 1.0
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).let { if (onRow != null) it.clickable { onRow(r) } else it }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(22.dp).clip(RoundedCornerShape(4.dp))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((r.share / top).toFloat().coerceIn(0.01f, 1f)).background(color.copy(alpha = 0.22f)))
                    Text((if (r.lead.isNotBlank()) r.lead + "  " else "") + r.name, color = p.textPrimary, fontSize = KitDensity.body, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 6.dp))
                }
                Text(r.value, color = p.textPrimary, fontSize = KitDensity.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(64.dp).padding(start = 6.dp), maxLines = 1)
                Text(opsFixed(r.share) + "%", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.width(46.dp), maxLines = 1)
            }
        }
    }
}

/**
 * A console panel: a card with a title (and an optional subtitle and trailing chip), then either its [content] or, when [error] is
 * set, the error state: the real cause in words and a Retry button. A panel never draws blank: [empty] is said when there is no data.
 */
@Composable
fun OpsPanel(title: String, modifier: Modifier = Modifier, subtitle: String? = null, error: String? = null, retryLabel: String = "Retry", onRetry: (() -> Unit)? = null,
             trailing: (@Composable () -> Unit)? = null, tag: String = "ops_panel_$title", content: @Composable ColumnScope.() -> Unit) {
    val p = LocalKitPalette.current
    Column(modifier.fillMaxWidth().padding(horizontal = KitDensity.small, vertical = 4.dp).clip(RoundedCornerShape(KitDensity.corner)).background(p.surface)
        .border(KitDensity.rule, p.hairline, RoundedCornerShape(KitDensity.corner)).padding(KitDensity.medium).testTag(tag)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = p.textPrimary, fontSize = KitDensity.title, fontWeight = FontWeight.SemiBold)
                if (subtitle != null) Text(subtitle, color = p.textSecondary, fontSize = KitDensity.caption)
            }
            trailing?.invoke()
        }
        Spacer(Modifier.height(6.dp))
        if (error != null) {
            Row(Modifier.fillMaxWidth().testTag("$tag:error"), verticalAlignment = Alignment.CenterVertically) {
                KitStatePill(" ", KitState.BAD)
                Text(error, color = p.textSecondary, fontSize = KitDensity.body, modifier = Modifier.weight(1f).padding(start = 6.dp))
            }
            if (onRetry != null) KitOutlinedButton(onClick = onRetry, modifier = Modifier.padding(top = 6.dp).testTag("$tag:retry")) { Text(retryLabel) }
        } else content()
    }
}

/** 1234 -> "1,234"; 12345 -> "12.3k"; 1.2e6 -> "1.2M": the axis and card number. */
fun opsCompact(v: Double): String = when {
    v >= 1_000_000 -> opsFixed(v / 1_000_000) + "M"
    v >= 10_000 -> opsFixed(v / 1_000) + "k"
    v % 1.0 == 0.0 || v >= 100 -> opsGrouped(v.toLong())
    else -> opsFixed(v)
}

/** java's `%.[n]f` (US locale) without java: these files also compile for the browser. */
fun opsFixed(v: Double, n: Int = 1): String {
    val scale = 10.0.pow(n)
    val digits = floor(abs(v) * scale + 0.5).toLong().toString().padStart(n + 1, '0')
    val sign = if (v < 0 || (v == 0.0 && 1.0 / v < 0)) "-" else ""
    return sign + digits.dropLast(n) + if (n > 0) "." + digits.takeLast(n) else ""
}

/** java's `%,d`. */
private fun opsGrouped(v: Long): String =
    (if (v < 0) "-" else "") + abs(v).toString().reversed().chunked(3).joinToString(",").reversed()
