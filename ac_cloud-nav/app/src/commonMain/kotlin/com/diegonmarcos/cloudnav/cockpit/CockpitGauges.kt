package com.diegonmarcos.cloudnav.cockpit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudnav.CockpitMode
import com.diegonmarcos.cloudnav.tracker.fixed
import com.diegonmarcos.cloudnav.tracker.radians
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Professional-grade cockpit instruments, drawn on a Compose Canvas (no XML, no assets) so they
 * scale to any panel slot. Each reads the shared [CockpitFeed] the
 * Navigation page fills from position fixes and the device sensors;
 * a change in the feed redraws only the gauges that read it.
 *
 * Registry: [CockpitGauge] maps a build.json gauge id to the right instrument (FIRE rule 6 — the
 * id list is data, this is just the render registry).
 */
class CockpitMetric(val line1: String, val line2: String? = null)

/** The live values the instruments show. Setters the Navigation page calls; a value nobody feeds stays at its rest value. */
class CockpitFeed {
    var speed by mutableDoubleStateOf(0.0); private set
    var speedUnit by mutableStateOf("km/h"); private set
    var heading by mutableFloatStateOf(0f); private set
    var pitch by mutableFloatStateOf(0f); private set
    var roll by mutableFloatStateOf(0f); private set
    var altitude by mutableDoubleStateOf(0.0); private set
    var verticalMps by mutableDoubleStateOf(0.0); private set
    val metrics = mutableStateMapOf<String, CockpitMetric>()

    fun onSpeed(v: Double, unit: String) { speed = max(0.0, v); speedUnit = unit }
    fun onHeading(deg: Float) { heading = ((deg % 360f) + 360f) % 360f }
    fun onAttitude(p: Float, r: Float) { pitch = p.coerceIn(-90f, 90f); roll = r }
    fun onAltitude(v: Double) { altitude = v }
    fun onVerticalMps(v: Double) { verticalMps = v }
    fun onMetric(id: String, value: String, second: String? = null) { metrics[id] = CockpitMetric(value, second) }

    /** Back to rest: a mode switch starts every instrument from nothing, as a fresh panel did. */
    fun reset() {
        speed = 0.0; speedUnit = "km/h"; heading = 0f; pitch = 0f; roll = 0f; altitude = 0.0; verticalMps = 0.0
        metrics.clear()
    }
}

object CockpitGauges {

    const val BG = 0xFF10141C.toInt()
    const val SUB = 0xFFA9B0BD.toInt()
    const val TEXT = 0xFFFFFFFF.toInt()

    /** Full-scale of the speed dial, per unit/vehicle (derived — not a magic literal). */
    fun speedMax(mode: CockpitMode): Int = when (mode.speedUnit) {
        "kn"  -> if (mode.id == "airplane") 500 else 60   // boat vs aircraft groundspeed
        "mph" -> 120
        else  -> 180                                       // km/h
    }

    fun speedUnitLabel(u: String) = when (u) { "kn" -> "kn"; "mph" -> "mph"; else -> "km/h" }
    fun kmhTo(u: String, kmh: Double) = when (u) { "kn" -> kmh / 1.852; "mph" -> kmh / 1.609344; else -> kmh }
    fun metersTo(u: String, m: Double) = if (u == "ft") m * 3.28084 else m

    /** Whole number with its sign, `+` included. */
    fun signed(v: Double): String = fixed(v, 0).let { if (v >= 0) "+$it" else it }

    /** The label a text readout shows for a gauge id (an unknown id is labelled with itself, upper-cased). */
    fun metricLabel(id: String): String = when (id) {
        "grade" -> "GRADE"; "avg" -> "AVG"; "dist" -> "DIST"; "eta" -> "ETA"; "position" -> "POSITION"; "track" -> "TRACK"
        else -> id.uppercase()
    }
}

object CockpitTags {
    fun gauge(id: String) = "cockpit:gauge:$id"
}

/** The instrument for [id]; an id with no dial is a labelled text readout. */
@Composable
fun CockpitGauge(id: String, mode: CockpitMode, feed: CockpitFeed, modifier: Modifier = Modifier) {
    val m = modifier.testTag(CockpitTags.gauge(id))
    val accent = Color(mode.accent)
    when (id) {
        "speed"    -> GaugeCanvas(m) { g -> drawSpeed(g, feed.speed, feed.speedUnit, CockpitGauges.speedMax(mode), accent) }
        "heading"  -> GaugeCanvas(m) { g -> drawCompass(g, feed.heading, accent) }
        "attitude" -> GaugeCanvas(m) { g -> drawAttitude(g, feed.pitch, feed.roll, accent) }
        "altitude" -> GaugeCanvas(m) { g -> drawAltitude(g, feed.altitude, mode.altUnit, accent) }
        "vspeed"   -> GaugeCanvas(m) { g -> drawVSpeed(g, feed.verticalMps, mode.altUnit, accent) }
        else       -> GaugeCanvas(m) { g -> drawMetric(g, CockpitGauges.metricLabel(id), feed.metrics[id], accent) }
    }
}

// ── shared drawing context ──────────────────────────────────────────────────
private val PANEL = Color(CockpitGauges.BG)
private val VALUE = Color(CockpitGauges.TEXT)
private val DIM = Color(CockpitGauges.SUB)
private val TRACK = Color(0xFF2A3140)

private enum class At { CENTER, RIGHT }

private class Gx(val s: DrawScope, private val measurer: TextMeasurer) {
    val w = s.size.width
    val h = s.size.height
    fun dp(v: Float) = v * s.density

    fun panel() = s.drawRoundRect(PANEL, Offset(dp(2f), dp(2f)), Size(w - dp(4f), h - dp(4f)), CornerRadius(dp(16f)))

    fun line(x0: Float, y0: Float, x1: Float, y1: Float, color: Color, width: Float, cap: StrokeCap = StrokeCap.Butt) =
        s.drawLine(color, Offset(x0, y0), Offset(x1, y1), width, cap)

    /** Text whose baseline is at [y]; [size] is in dp, so the dial keeps its proportions at any font scale. */
    fun text(value: String, x: Float, y: Float, size: Float, color: Color, bold: Boolean = false, at: At = At.CENTER) {
        val style = TextStyle(color = color, fontSize = (size / s.fontScale).sp, fontFamily = FontFamily.SansSerif,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        val laid = measurer.measure(value, style, softWrap = false, maxLines = 1)
        val left = if (at == At.CENTER) x - laid.size.width / 2f else x - laid.size.width
        s.drawText(laid, topLeft = Offset(left, y - laid.firstBaseline))
    }

    /** A filled triangle. */
    fun triangle(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, color: Color) =
        s.drawPath(Path().apply { moveTo(x0, y0); lineTo(x1, y1); lineTo(x2, y2); close() }, color)
}

/** A canvas the size of its slot; [draw] runs in the draw phase, so the state it reads redraws it. */
@Composable
private fun GaugeCanvas(modifier: Modifier, draw: (Gx) -> Unit) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier.fillMaxSize()) { draw(Gx(this, measurer)) }
}

// ── circular speed dial ──────────────────────────────────────────────────────
private fun drawSpeed(g: Gx, value: Double, unit: String, maxValue: Int, accent: Color) {
    g.panel()
    val stroke = g.dp(9f)
    val pad = g.dp(16f) + stroke
    val cx = g.w / 2f; val cy = g.h / 2f
    val r = min(cx, cy) - pad
    val at = Offset(cx - r, cy - r)
    val box = Size(r * 2, r * 2)
    val startAngle = 135f; val sweepMax = 270f
    g.s.drawArc(TRACK, startAngle, sweepMax, false, at, box, style = Stroke(stroke, cap = StrokeCap.Round))
    val frac = min(1.0, value / maxValue).toFloat()
    g.s.drawArc(accent, startAngle, sweepMax * frac, false, at, box, style = Stroke(stroke, cap = StrokeCap.Round))
    g.text(value.roundToInt().toString(), cx, cy + g.dp(6f), 30f, VALUE, bold = true)
    g.text(unit, cx, cy + g.dp(24f), 11f, DIM)
}

// ── compass rose ─────────────────────────────────────────────────────────────
private fun drawCompass(g: Gx, heading: Float, accent: Color) {
    g.panel()
    val cx = g.w / 2f; val cy = g.h / 2f
    val r = min(cx, cy) - g.dp(22f)
    g.s.drawCircle(TRACK, r, Offset(cx, cy), style = Stroke(g.dp(2f)))

    g.s.rotate(-heading, Offset(cx, cy)) {
        for (a in 0 until 360 step 30) {
            val rad = radians(a.toDouble())
            val outer = r; val inner = r - g.dp(if (a % 90 == 0) 12f else 7f)
            val sx = cx + (sin(rad) * outer).toFloat(); val sy = cy - (cos(rad) * outer).toFloat()
            val ex = cx + (sin(rad) * inner).toFloat(); val ey = cy - (cos(rad) * inner).toFloat()
            g.line(sx, sy, ex, ey, DIM, g.dp(2f))
            val label = when (a) { 0 -> "N"; 90 -> "E"; 180 -> "S"; 270 -> "W"; else -> null }
            if (label != null) {
                val lx = cx + (sin(rad) * (r - g.dp(24f))).toFloat()
                val ly = cy - (cos(rad) * (r - g.dp(24f))).toFloat() + g.dp(5f)
                g.text(label, lx, ly, 13f, if (label == "N") accent else VALUE, bold = true)
            }
        }
    }

    // Fixed lubber line (top) + centre heading readout.
    g.triangle(cx, cy - r - g.dp(2f), cx - g.dp(7f), cy - r + g.dp(10f), cx + g.dp(7f), cy - r + g.dp(10f), accent)
    g.text("${(heading.roundToInt() % 360).toString().padStart(3, '0')}°", cx, cy + g.dp(4f), 24f, VALUE, bold = true)
    g.text("HEADING", cx, cy + g.dp(20f), 10f, DIM)
}

// ── artificial horizon (attitude indicator) ──────────────────────────────────
private fun drawAttitude(g: Gx, pitch: Float, roll: Float, accent: Color) {
    val sky = Color(0xFF3A7BD5)
    val ground = Color(0xFF8A5A2B)
    val ladder = Color(0xCCFFFFFF)
    val cx = g.w / 2f; val cy = g.h / 2f
    val centre = Offset(cx, cy)
    val r = min(cx, cy) - g.dp(6f)
    val clip = Path().apply { addOval(Rect(centre, r)) }

    // pixels per degree of pitch
    val ppd = r / 45f
    g.s.clipPath(clip) {
        rotate(-roll, centre) {
            val horizonY = cy + pitch * ppd
            drawRect(sky, Offset(cx - r * 2, horizonY - r * 3), Size(r * 4, r * 3))
            drawRect(ground, Offset(cx - r * 2, horizonY), Size(r * 4, r * 3))
            g.line(cx - r * 1.5f, horizonY, cx + r * 1.5f, horizonY, Color.White, g.dp(2f))
            // pitch ladder every 10°
            for (p in -30..30 step 10) {
                if (p == 0) continue
                val y = cy + (pitch - p) * ppd
                val w = if (p % 20 == 0) g.dp(26f) else g.dp(15f)
                g.line(cx - w, y, cx + w, y, ladder, g.dp(1.5f))
                g.text(abs(p).toString(), cx + w + g.dp(10f), y + g.dp(3f), 9f, Color.White)
            }
        }
    }

    // Fixed aircraft symbol (centre) + bank arc pointer.
    g.line(cx - g.dp(24f), cy, cx - g.dp(8f), cy, accent, g.dp(3f))
    g.line(cx + g.dp(8f), cy, cx + g.dp(24f), cy, accent, g.dp(3f))
    g.s.drawCircle(accent, g.dp(2.5f), centre)
    g.s.rotate(-roll, centre) {
        g.triangle(cx, cy - r, cx - g.dp(6f), cy - r + g.dp(11f), cx + g.dp(6f), cy - r + g.dp(11f), accent)
    }
}

// ── vertical altitude tape ───────────────────────────────────────────────────
private fun drawAltitude(g: Gx, value: Double, unit: String, accent: Color) {
    g.panel()
    val cx = g.w / 2f; val cy = g.h / 2f
    val step = if (unit == "ft") 100.0 else 20.0     // one labelled tick
    val ppUnit = g.dp(0.35f)                          // px per unit — compact tape
    val rightX = g.w - g.dp(10f)
    g.s.clipRect(g.dp(4f), g.dp(6f), g.w - g.dp(4f), g.h - g.dp(6f)) {
        var mark = (value / step).roundToInt() * step - 4 * step
        var i = 0
        while (i <= 8) {
            val y = cy + ((value - mark) * ppUnit).toFloat()
            g.line(rightX - g.dp(10f), y, rightX, y, DIM, g.dp(1.5f))
            g.text(mark.roundToInt().toString(), rightX - g.dp(14f), y + g.dp(4f), 10f, DIM, at = At.RIGHT)
            mark += step; i++
        }
    }
    // Centre readout box.
    g.s.drawRoundRect(accent, Offset(g.dp(4f), cy - g.dp(15f)), Size(g.w - g.dp(8f), g.dp(30f)), CornerRadius(g.dp(5f)))
    g.text(value.roundToInt().toString(), cx, cy + g.dp(6f), 16f, PANEL, bold = true)
    g.text("ALT $unit", cx, g.dp(18f), 10f, DIM)
}

// ── vertical speed indicator ─────────────────────────────────────────────────
private fun drawVSpeed(g: Gx, mps: Double, altUnit: String, accent: Color) {
    g.panel()
    val cx = g.w / 2f; val cy = g.h / 2f
    val half = min(g.h, g.w) / 2f - g.dp(30f)
    g.line(cx, cy - half, cx, cy + half, TRACK, g.dp(4f), StrokeCap.Round)
    g.line(cx - g.dp(18f), cy, cx + g.dp(18f), cy, DIM, g.dp(1.5f))
    // Display in ft/min for aircraft, else m/s. Full scale ±maxDisp.
    val display: Double; val maxDisp: Double; val unit: String
    if (altUnit == "ft") { display = mps * 196.85; maxDisp = 2000.0; unit = "ft/min" }
    else { display = mps; maxDisp = 5.0; unit = "m/s" }
    val frac = (display / maxDisp).coerceIn(-1.0, 1.0)
    val endY = cy - (frac * half).toFloat()
    g.line(cx, cy, cx, endY, accent, g.dp(10f), StrokeCap.Round)
    g.text(CockpitGauges.signed(display), cx, g.h - g.dp(20f), 15f, VALUE, bold = true)
    g.text(unit, cx, g.h - g.dp(6f), 10f, DIM)
}

// ── text readout (avg / dist / eta / grade / position / track) ────────────────
private fun drawMetric(g: Gx, label: String, metric: CockpitMetric?, accent: Color) {
    g.panel()
    val line1 = metric?.line1 ?: "—"
    val line2 = metric?.line2
    val cx = g.w / 2f; val cy = g.h / 2f
    if (line2 == null) {
        g.text(line1, cx, cy + g.dp(4f), 22f, VALUE, bold = true)
    } else {
        g.text(line1, cx, cy - g.dp(6f), 14f, VALUE, bold = true)
        g.text(line2, cx, cy + g.dp(14f), 14f, VALUE, bold = true)
    }
    g.text(label, cx, g.h - g.dp(12f), 11f, accent)
}
