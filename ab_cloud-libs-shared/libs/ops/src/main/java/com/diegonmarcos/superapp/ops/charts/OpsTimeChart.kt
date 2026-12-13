package com.diegonmarcos.superapp.ops.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * #2106 THE shared time-series chart of the fleet (first user: Cloud SuperApp > Notify > Boards > Weather > Charts, a meteogram in the
 * look of yr.no's): one column per time step, a day-grouped hour axis on top, stacked panels that scroll horizontally together under
 * fixed value axes (left and right), lines and bars on either axis, glyphs placed along a curve (forecast symbols), point markers
 * (tide high / low), shaded spans (daylight), glyphs on the axis strip (sunrise / sunset), rows of direction arrows with an optional
 * label (wind, swell and period), and a legend. Same rules as [OpsLineChart]: every colour is a [com.diegonmarcos.superapp.uikit.KitPalette]
 * token (the caller hands series colours from [LocalKitPalette]; the chart's own ink, grid and plate are palette roles), text is the kit
 * type ramp, no colour literal and no monospace anywhere in this file (the Weather board's WeatherChartsStyleGuardTest scans it). The
 * plate is the palette's own surface, so the chart reads the same on a light theme and on the dark Notify board. Pure geometry lives in
 * [OpsTimeMath] so the JVM suite tests it without a canvas.
 */
object OpsTimeMath {
    /** A value axis: its bottom and top and the tick values between them (inclusive), on a "nice" step. */
    data class Scale(val min: Double, val max: Double, val ticks: List<Double>)

    /** The nice step (1, 2, 2.5 or 5 times a power of ten) at or above [raw]. */
    fun nice(raw: Double): Double {
        if (raw.isNaN() || raw <= 0.0) return 1.0
        val e = 10.0.pow(floor(log10(raw)))
        val f = raw / e
        return e * when { f <= 1.0 -> 1.0; f <= 2.0 -> 2.0; f <= 2.5 -> 2.5; f <= 5.0 -> 5.0; else -> 10.0 }
    }

    /**
     * The axis of [values] (nulls ignored): [zeroBased] keeps 0 in range (bars), [minSpan] is the least range drawn (a flat series still
     * has an axis), about [ticks] intervals. An empty series gets 0..[minSpan].
     */
    fun scale(values: List<Double?>, zeroBased: Boolean = false, minSpan: Double = 1.0, ticks: Int = 4): Scale {
        val v = values.filterNotNull().filter { !it.isNaN() }
        var lo = v.minOrNull() ?: 0.0
        var hi = v.maxOrNull() ?: minSpan
        if (zeroBased) { lo = minOf(0.0, lo); hi = maxOf(0.0, hi) }
        if (hi - lo < minSpan) {
            if (zeroBased && lo >= 0.0) hi = lo + minSpan
            else { val mid = (hi + lo) / 2; lo = mid - minSpan / 2; hi = mid + minSpan / 2 }
        }
        val step = nice((hi - lo) / ticks.coerceAtLeast(1))
        val start = floor(lo / step + 1e-9) * step
        val end = ceil(hi / step - 1e-9) * step
        val out = ArrayList<Double>()
        var i = 0
        while (true) { val t = start + i * step; if (t > end + step / 1000) break; out += t; i++ }
        return Scale(start, if (end > start) end else start + step, out)
    }

    /** y of [v] in a plot [height] tall on [s] (the top of the plot is 0). */
    fun y(v: Double, s: Scale, height: Float): Float =
        (height * (1.0 - (v - s.min) / (s.max - s.min).coerceAtLeast(1e-9))).toFloat()

    /** x of the centre of column [index] (fractional: 2.5 is half way between the centres of columns 2 and 3), columns [col] wide. */
    fun x(index: Float, col: Float): Float = (index + 0.5f) * col

    /** A tick as written on the axis: whole numbers without decimals, else one decimal. */
    fun tick(v: Double): String =
        if (abs(v - Math.rint(v)) < 1e-6) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)
}

/** Which value axis a series is drawn on. */
enum class OpsAxisSide { LEFT, RIGHT }

/** A curve: one value per column (null = gap). */
data class OpsTimeLine(val name: String, val values: List<Double?>, val color: Color, val side: OpsAxisSide = OpsAxisSide.LEFT,
                       val dashed: Boolean = false, val fill: Boolean = false, val width: Dp = 2.dp)

/** Bars: one value per column (null or 0 = no bar), drawn from the axis' zero. */
data class OpsTimeBars(val name: String, val values: List<Double?>, val color: Color, val side: OpsAxisSide = OpsAxisSide.RIGHT)

/** A glyph (an emoji or a symbol) at fractional column [index], placed just above [value] on the left axis. */
data class OpsTimeGlyph(val index: Float, val glyph: String, val value: Double)

/** A glyph on the axis strip under the plot (sunrise / sunset), with an optional caption beside it (its time). */
data class OpsTimeAxisGlyph(val index: Float, val glyph: String, val caption: String = "")

/** A point on a curve: a dot at ([index], [value]) and a label above it ([above]) or under it. */
data class OpsTimeMarker(val index: Float, val value: Double, val label: String, val color: Color, val above: Boolean)

/** A direction arrow in arrow row [row]: it points to [toDeg] (0 = north, up; clockwise), with an optional [label] under it. */
data class OpsTimeArrow(val index: Float, val toDeg: Double, val color: Color, val row: Int = 0, val label: String = "")

/** A shaded column span (daylight), from fractional column [from] to [to]. */
data class OpsTimeSpan(val from: Float, val to: Float, val color: Color)

/** A day of the hour axis: its label and the columns it covers ([from] .. [to], inclusive). */
data class OpsDayGroup(val label: String, val from: Int, val to: Int)

/** A legend entry: a line, a dashed line, a bar (square), a shaded span or a glyph. */
data class OpsTimeLegend(val name: String, val color: Color, val kind: Kind = Kind.LINE, val glyph: String = "") {
    enum class Kind { LINE, DASHED, BAR, SPAN, GLYPH }
}

/** One stacked panel: its plot height, the unit glyph or word over each axis, and everything drawn in it. */
data class OpsTimePanel(
    val id: String,
    val height: Dp = 150.dp,
    val leftUnit: String = "",
    val rightUnit: String? = null,
    val lines: List<OpsTimeLine> = emptyList(),
    val bars: List<OpsTimeBars> = emptyList(),
    val glyphs: List<OpsTimeGlyph> = emptyList(),
    val markers: List<OpsTimeMarker> = emptyList(),
    val spans: List<OpsTimeSpan> = emptyList(),
    val axisGlyphs: List<OpsTimeAxisGlyph> = emptyList(),
    val arrows: List<OpsTimeArrow> = emptyList(),
    val leftZeroBased: Boolean = false,
    val leftMinSpan: Double = 1.0,
    val rightZeroBased: Boolean = true,
    val rightMinSpan: Double = 1.0,
    /** What the panel says when it has nothing to draw (e.g. "no sea data here"); drawn over the plot. */
    val note: String? = null,
) {
    val leftScale: OpsTimeMath.Scale
        get() = OpsTimeMath.scale(lines.filter { it.side == OpsAxisSide.LEFT }.flatMap { it.values } +
            bars.filter { it.side == OpsAxisSide.LEFT }.flatMap { it.values } + markers.map { it.value }, leftZeroBased, leftMinSpan)
    val rightScale: OpsTimeMath.Scale
        get() = OpsTimeMath.scale(lines.filter { it.side == OpsAxisSide.RIGHT }.flatMap { it.values } +
            bars.filter { it.side == OpsAxisSide.RIGHT }.flatMap { it.values }, rightZeroBased, rightMinSpan)
    val arrowRows: Int get() = (arrows.maxOfOrNull { it.row } ?: -1) + 1
    val arrowLabels: Boolean get() = arrows.any { it.label.isNotEmpty() }
}

private val HEADER_DAY = 18.dp
private val HEADER_HOUR = 16.dp
private val AXIS_W = 30.dp
private val GLYPH_TOP = 26.dp
private val STRIP = 20.dp
private val ARROW_ROW = 18.dp
private val ARROW_LABEL = 12.dp
private val GLYPH_SP: TextUnit = 16.sp

private fun OpsTimePanel.plotTop(): Dp = if (glyphs.isNotEmpty() || markers.any { it.above }) GLYPH_TOP else 16.dp
private fun OpsTimePanel.stripH(): Dp = if (axisGlyphs.isNotEmpty()) STRIP else 0.dp
private fun OpsTimePanel.rowH(): Dp = ARROW_ROW + if (arrowLabels) ARROW_LABEL else 0.dp
private fun OpsTimePanel.total(): Dp = height + stripH() + rowH() * arrowRows

/**
 * The chart: [hourLabels] (one per column) under [days], then [panels] top to bottom, scrolling horizontally together between the
 * fixed left and right axes, then the [legend]. [col] is the width of one column (one time step).
 */
@Composable
fun OpsTimeChart(
    hourLabels: List<String>,
    days: List<OpsDayGroup>,
    panels: List<OpsTimePanel>,
    legend: List<OpsTimeLegend>,
    modifier: Modifier = Modifier,
    col: Dp = 28.dp,
    tag: String = "ops_time_chart",
) {
    val p = LocalKitPalette.current
    val tm = rememberTextMeasurer()
    val n = hourLabels.size.coerceAtLeast(1)
    val caption = TextStyle(color = p.textSecondary, fontSize = KitDensity.caption)
    val dayStyle = TextStyle(color = p.textPrimary, fontSize = KitDensity.body, fontWeight = FontWeight.SemiBold)
    val ink = PanelInk(p.hairline.copy(alpha = 0.6f), p.textSecondary.copy(alpha = 0.6f), p.textSecondary)
    Column(modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(p.surface)
        .padding(horizontal = 6.dp, vertical = 8.dp).testTag(tag)) {
        Row(Modifier.fillMaxWidth()) {
            // fixed left axis: the unit over each panel's ticks
            Column(Modifier.width(AXIS_W)) {
                Spacer(Modifier.height(HEADER_DAY + HEADER_HOUR))
                for (pn in panels) Canvas(Modifier.width(AXIS_W).height(pn.total()).testTag("$tag:axis-left:${pn.id}")) {
                    axisLabels(tm, pn.leftScale, pn.leftUnit, pn.plotTop().toPx(), pn.height.toPx(), caption, alignEnd = true)
                }
            }
            Box(Modifier.weight(1f).horizontalScroll(rememberScrollState()).testTag("$tag:scroll")) {
                Column(Modifier.width(col * n)) {
                    Canvas(Modifier.width(col * n).height(HEADER_DAY + HEADER_HOUR).testTag("$tag:hours")) {
                        val c = col.toPx()
                        for (d in days) {
                            val r = tm.measure(d.label, dayStyle)
                            drawText(r, topLeft = Offset(d.from * c + 2.dp.toPx(), 0f))
                        }
                        for ((i, h) in hourLabels.withIndex()) {
                            if (h.isEmpty()) continue
                            val r = tm.measure(h, caption)
                            drawText(r, topLeft = Offset(OpsTimeMath.x(i.toFloat(), c) - r.size.width / 2f, HEADER_DAY.toPx()))
                        }
                    }
                    for (pn in panels) Canvas(Modifier.width(col * n).height(pn.total()).testTag("$tag:panel:${pn.id}")) {
                        panel(tm, pn, n, col.toPx(), days, caption, ink)
                    }
                }
            }
            // fixed right axis (only a panel with a right unit has ticks there)
            Column(Modifier.width(AXIS_W)) {
                Spacer(Modifier.height(HEADER_DAY + HEADER_HOUR))
                for (pn in panels) Canvas(Modifier.width(AXIS_W).height(pn.total()).testTag("$tag:axis-right:${pn.id}")) {
                    if (pn.rightUnit != null) axisLabels(tm, pn.rightScale, pn.rightUnit, pn.plotTop().toPx(), pn.height.toPx(), caption, alignEnd = false)
                }
            }
        }
        OpsTimeLegendRow(legend, Modifier.testTag("$tag:legend"))
    }
}

private fun DrawScope.axisLabels(tm: TextMeasurer, s: OpsTimeMath.Scale, unit: String, top: Float, height: Float, style: TextStyle, alignEnd: Boolean) {
    val plotH = height - top - 4.dp.toPx()
    val pad = 3.dp.toPx()
    if (unit.isNotEmpty()) {
        val r = tm.measure(unit, style)
        drawText(r, topLeft = Offset(if (alignEnd) size.width - r.size.width - pad else pad, 0f))
    }
    for (t in s.ticks) {
        val r = tm.measure(OpsTimeMath.tick(t), style)
        val y = top + OpsTimeMath.y(t, s, plotH) - r.size.height / 2f
        drawText(r, topLeft = Offset(if (alignEnd) size.width - r.size.width - pad else pad, y.coerceIn(0f, height - r.size.height)))
    }
}

private fun DrawScope.panel(tm: TextMeasurer, pn: OpsTimePanel, n: Int, c: Float, days: List<OpsDayGroup>, caption: TextStyle, p: PanelInk) {
    val top = pn.plotTop().toPx()
    val plotH = pn.height.toPx() - top - 4.dp.toPx()
    val left = pn.leftScale
    val right = pn.rightScale
    fun yl(v: Double) = top + OpsTimeMath.y(v, left, plotH)
    fun yr(v: Double) = top + OpsTimeMath.y(v, right, plotH)
    fun ys(side: OpsAxisSide, v: Double) = if (side == OpsAxisSide.LEFT) yl(v) else yr(v)
    // shaded spans first (behind everything)
    for (s in pn.spans) {
        val x0 = OpsTimeMath.x(s.from, c).coerceIn(0f, size.width); val x1 = OpsTimeMath.x(s.to, c).coerceIn(0f, size.width)
        if (x1 > x0) drawRect(s.color, Offset(x0, top), Size(x1 - x0, plotH))
    }
    // light grid: one line per tick of the left axis, one per column, and a stronger one at each midnight
    for (t in left.ticks) drawLine(p.grid, Offset(0f, yl(t)), Offset(size.width, yl(t)), strokeWidth = 1f)
    for (i in 0..n) drawLine(p.grid, Offset(i * c, top), Offset(i * c, top + plotH), strokeWidth = 1f)
    for (d in days) if (d.from > 0) drawLine(p.midnight, Offset(d.from * c, 0f), Offset(d.from * c, size.height), strokeWidth = 1.5f)
    // bars
    for (b in pn.bars) {
        val zero = ys(b.side, 0.0.coerceIn(if (b.side == OpsAxisSide.LEFT) left.min else right.min, if (b.side == OpsAxisSide.LEFT) left.max else right.max))
        b.values.forEachIndexed { i, v ->
            if (v == null || v <= 0.0) return@forEachIndexed
            val yv = ys(b.side, v)
            drawRect(b.color, Offset(i * c + c * 0.08f, yv), Size(c * 0.84f, (zero - yv).coerceAtLeast(1f)))
        }
    }
    // lines (with an optional soft area under them)
    for (l in pn.lines) {
        val pts = l.values.mapIndexedNotNull { i, v -> v?.let { Offset(OpsTimeMath.x(i.toFloat(), c), ys(l.side, it)) } }
        if (pts.isEmpty()) continue
        val path = Path()
        var started = false
        l.values.forEachIndexed { i, v ->
            if (v == null) { started = false; return@forEachIndexed }
            val o = Offset(OpsTimeMath.x(i.toFloat(), c), ys(l.side, v))
            if (!started) { path.moveTo(o.x, o.y); started = true } else path.lineTo(o.x, o.y)
        }
        if (l.fill) {
            val area = Path().apply { moveTo(pts.first().x, top + plotH); pts.forEach { lineTo(it.x, it.y) }; lineTo(pts.last().x, top + plotH); close() }
            drawPath(area, l.color.copy(alpha = 0.18f))
        }
        drawPath(path, l.color, style = Stroke(width = l.width.toPx(), cap = StrokeCap.Round,
            pathEffect = if (l.dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 7f)) else null))
        if (pts.size == 1) drawCircle(l.color, radius = l.width.toPx() * 1.5f, center = pts.first())
    }
    // glyphs along the curve (forecast symbols)
    val glyphStyle = TextStyle(fontSize = GLYPH_SP)
    for (g in pn.glyphs) {
        val r = tm.measure(g.glyph, glyphStyle)
        val y = (yl(g.value) - r.size.height - 2.dp.toPx()).coerceIn(0f, top + plotH - r.size.height)
        drawText(r, topLeft = Offset(OpsTimeMath.x(g.index, c) - r.size.width / 2f, y))
    }
    // markers (tide high / low)
    for (m in pn.markers) {
        val o = Offset(OpsTimeMath.x(m.index, c), yl(m.value))
        drawCircle(m.color, radius = 3.5.dp.toPx(), center = o)
        val r = tm.measure(m.label, caption.copy(color = m.color, fontWeight = FontWeight.SemiBold))
        val ty = if (m.above) o.y - r.size.height - 4.dp.toPx() else o.y + 4.dp.toPx()
        drawText(r, topLeft = Offset((o.x - r.size.width / 2f).coerceIn(0f, (size.width - r.size.width).coerceAtLeast(0f)),
            ty.coerceIn(0f, top + plotH - r.size.height)))
    }
    if (pn.note != null) {
        val r = tm.measure(pn.note, caption.copy(color = p.ink))
        drawText(r, topLeft = Offset(8.dp.toPx(), top + plotH / 2f - r.size.height / 2f))
    }
    // the axis strip (sunrise / sunset)
    var y0 = pn.height.toPx()
    if (pn.axisGlyphs.isNotEmpty()) {
        for (g in pn.axisGlyphs) {
            val r = tm.measure(g.glyph, TextStyle(fontSize = 13.sp))
            val x = OpsTimeMath.x(g.index, c)
            drawText(r, topLeft = Offset(x - r.size.width / 2f, y0 + 1.dp.toPx()))
            if (g.caption.isNotEmpty()) {
                val cr = tm.measure(g.caption, caption)
                drawText(cr, topLeft = Offset(x + r.size.width / 2f + 1.dp.toPx(), y0 + (STRIP.toPx() - cr.size.height) / 2f))
            }
        }
        y0 += STRIP.toPx()
    }
    // arrow rows (wind, swell, waves) with their labels (period)
    val rowH = pn.rowH().toPx()
    for (a in pn.arrows) {
        val cx = OpsTimeMath.x(a.index, c)
        val cy = y0 + a.row * rowH + ARROW_ROW.toPx() / 2f
        arrow(cx, cy, ARROW_ROW.toPx() * 0.38f, a.toDeg.toFloat(), a.color)
        if (a.label.isNotEmpty()) {
            val r = tm.measure(a.label, caption)
            drawText(r, topLeft = Offset(cx - r.size.width / 2f, y0 + a.row * rowH + ARROW_ROW.toPx() - 1.dp.toPx()))
        }
    }
}

/** An arrow of half-length [h] centred on ([cx], [cy]) pointing to [toDeg] (0 = up). */
private fun DrawScope.arrow(cx: Float, cy: Float, h: Float, toDeg: Float, color: Color) {
    rotate(toDeg, pivot = Offset(cx, cy)) {
        drawLine(color, Offset(cx, cy + h), Offset(cx, cy - h * 0.4f), strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round)
        val head = Path().apply { moveTo(cx, cy - h); lineTo(cx - h * 0.55f, cy - h * 0.25f); lineTo(cx + h * 0.55f, cy - h * 0.25f); close() }
        drawPath(head, color)
    }
}

/** The chart's own ink (grid, midnight line, note text), palette roles read at composition time and handed to the draw scope. */
private class PanelInk(val grid: Color, val midnight: Color, val ink: Color)

@Composable
private fun OpsTimeLegendRow(entries: List<OpsTimeLegend>, modifier: Modifier) {
    val p = LocalKitPalette.current
    Column(modifier.fillMaxWidth().padding(top = 6.dp)) {
        entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth()) {
                for (e in pair) Row(Modifier.weight(1f).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    when (e.kind) {
                        OpsTimeLegend.Kind.LINE -> Box(Modifier.width(16.dp).height(3.dp).background(e.color))
                        OpsTimeLegend.Kind.DASHED -> Row { Box(Modifier.width(6.dp).height(2.dp).background(e.color)); Spacer(Modifier.width(3.dp)); Box(Modifier.width(6.dp).height(2.dp).background(e.color)) }
                        OpsTimeLegend.Kind.BAR -> Box(Modifier.size(10.dp).background(e.color))
                        OpsTimeLegend.Kind.SPAN -> Box(Modifier.width(16.dp).height(10.dp).background(e.color))
                        OpsTimeLegend.Kind.GLYPH -> Text(e.glyph, fontSize = KitDensity.caption)
                    }
                    Text(e.name, color = p.textPrimary, fontSize = KitDensity.caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 6.dp))
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
