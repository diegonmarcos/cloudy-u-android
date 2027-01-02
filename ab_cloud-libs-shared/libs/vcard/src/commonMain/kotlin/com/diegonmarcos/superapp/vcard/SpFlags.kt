package com.diegonmarcos.superapp.vcard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// #2535 the two São Paulo flags of the Brasil ID, drawn as the owner's approved mock (mock-sp-flags v3): the State flag (thirteen
// stripes, the red canton with the white disc, the blue map of Brazil and four gold stars) and the City flag (white, the open red
// cross of the Order of Christ set toward the hoist with its flared ends, the white disc ringed red holding the city's arms).

private val Red = Color(0xFFD52B1E)
private val ShieldRed = Color(0xFFC8102E)
private val Dark = Color(0xFF6E0A18)

private fun path(d: String): Path = PathParser().parsePathString(d).toPath()

/** The State of São Paulo, filling the [w]×[h] draw area. */
internal fun DrawScope.spStateFlag(w: Float, h: Float) {
    for (i in 0 until 13) drawRect(if (i % 2 == 0) Color.Black else Color.White, Offset(0f, i * h / 13), Size(w, h / 13 + 0.5f))
    val cw = w * 0.46f
    val ch = h * 7f / 13
    drawRect(Color(0xFFE01E2B), Offset.Zero, Size(cw, ch))
    val c = Offset(cw / 2, ch / 2)
    val r = ch * 0.32f
    drawCircle(Color.White, r, c)
    val map = listOf(-.55f to -.35f, -.15f to -.6f, .25f to -.5f, .55f to -.2f, .62f to .05f, .35f to .3f, .15f to .62f, -.05f to .45f, -.25f to .2f, -.6f to .05f)
    drawPath(Path().apply { map.forEachIndexed { i, (x, y) -> val p = Offset(c.x + x * r * 0.85f, c.y + y * r * 0.85f); if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }, Color(0xFF002776))
    val star = ch * 0.085f
    for ((x, y) in listOf(0.13f to 0.15f, 0.87f to 0.15f, 0.13f to 0.85f, 0.87f to 0.85f)) {
        drawPath(Path().apply {
            for (k in 0 until 10) {
                val a = -PI / 2 + k * PI / 5
                val rr = if (k % 2 == 0) star else star * 0.4f
                val px = cw * x + rr * cos(a).toFloat()
                val py = ch * y + rr * sin(a).toFloat()
                if (k == 0) moveTo(px, py) else lineTo(px, py)
            }
            close()
        }, Color(0xFFFFCC29))
    }
}

/** The city's arms, in their own units (about -50..50 across, -40..80 down), drawn at the current transform. */
private class Arms(val motto: List<TextLayoutResult>) {
    val shield = path("M-27,-20 H27 V12 Q27,40 0,48 Q-27,40 -27,12 Z")
    val bordure = path("M-23.5,-16.5 H23.5 V12 Q23.5,36.5 0,44 Q-23.5,36.5 -23.5,12 Z")
    val vambrace = path("M-21,40 L-24,31 L-11,11 L-3.5,15.5 Z")
    val plates = path("M-20.5,27 L-11.5,32 M-17,21.5 L-8.5,26 M-13.5,16 L-5.5,20.5")
    val gauntlet = path("M-12.5,8.5 q3.5,-3.5 9,-.5 q2,4 -1.5,8.5 q-6,1 -8.5,-2 q-1,-3 1,-6 z")
    val fingers = path("M-10.5,9.5 h6.5 M-11,12 h6.8 M-10.5,14.5 h6")
    val staffTip = path("M-2.5,-15 l1.6,-4.5 l1.6,4.5 z")
    val guidon = path("M-2,-13 H20 L14,-5 L20,3 H-2 Z")
    val cross = path("M5.2,-10.6 h3.6 l-.6,2.6 h3.2 v3.6 h-3.2 l.6,2.6 h-3.6 l.6,-2.6 h-3.2 v-3.6 h3.2 z")
    val crossInner = path("M6.3,-8.9 h1.4 v3.4 h-1.4 z M5.1,-7.9 h3.8 v1.4 h-3.8 z")
    val crownBand = path("M-27,-22 H27 V-29 H-27 Z")
    val towers = listOf(-25f, -14f, -4f, 6f, 16f).map { x -> path("M$x,-29 V-37 h1.6 v2 h1.6 v-2 h1.6 v2 h1.6 v-2 h1.6 V-29 Z") to path("M${x + 2.8f},-29 v-3 q1.2,-1.6 2.4,0 v3 z") }
    val branches = path("M-9,52 Q-46,34 -40,-14 M9,52 Q46,34 40,-14")
    val ribbon = path("M-46,50 Q0,64 46,50 L43,58 L49,64 Q0,79 -49,64 L-43,58 Z")

    /** The branch curve at [t], mirrored by [side]. */
    private fun branch(t: Float, side: Int): Offset {
        val u = 1 - t
        return Offset(side * (u * u * 9 + 2 * u * t * 46 + t * t * 40), u * u * 52 + 2 * u * t * 34 + t * t * -14)
    }

    fun DrawScope.draw() {
        val leaf = Color(0xFF2E7D32)
        drawPath(branches, Color(0xFF1F5E2A), style = Stroke(1.6f, cap = StrokeCap.Round))
        for (side in listOf(-1, 1)) for (k in 0 until 7) {
            val at = branch(k / 6f, side)
            val angle = (if (side < 0) -60f else 60f) + side * k * 8f
            for (off in listOf(-1, 1)) {
                val a = (angle + off * 55f) * PI.toFloat() / 180f
                val c = Offset(at.x + 4.5f * cos(a), at.y + 4.5f * sin(a))
                rotate(a * 180f / PI.toFloat(), c) { drawOval(leaf, Offset(c.x - 5.2f, c.y - 2.1f), Size(10.4f, 4.2f)) }
            }
            if (k % 2 == 1) drawCircle(ShieldRed, 1.7f, at)
        }
        drawPath(shield, ShieldRed)
        drawPath(shield, Dark, style = Stroke(1.4f))
        drawPath(bordure, Color.White, style = Stroke(1.6f))
        val steel = Color(0xFFE6EBEF)
        val line = Color(0xFF7F8B96)
        drawLine(Color(0xFFF4F4F4), Offset(-9.5f, 34f), Offset(-2.5f, -15f), 2.2f, StrokeCap.Round)
        drawPath(staffTip, Color(0xFFF4F4F4))
        drawPath(vambrace, steel)
        drawPath(vambrace, line, style = Stroke(0.9f, join = StrokeJoin.Round))
        drawPath(plates, Color(0xFF9AA5AF), style = Stroke(0.8f))
        drawPath(gauntlet, steel)
        drawPath(gauntlet, line, style = Stroke(0.9f))
        drawPath(fingers, Color(0xFF9AA5AF), style = Stroke(0.6f))
        drawPath(guidon, Color.White)
        drawPath(guidon, Color(0xFFB9B9B9), style = Stroke(0.5f))
        drawPath(cross, ShieldRed)
        drawPath(crossInner, Color.White)
        val gold = Color(0xFFD9A71C)
        val goldLine = Color(0xFF7D5A0C)
        drawPath(crownBand, gold)
        drawPath(crownBand, goldLine, style = Stroke(0.8f))
        for ((tower, gate) in towers) { drawPath(tower, gold); drawPath(tower, goldLine, style = Stroke(0.8f)); drawPath(gate, Color(0xFF8E1020)) }
        drawPath(ribbon, ShieldRed)
        drawPath(ribbon, Dark, style = Stroke(1f))
        motto()
    }

    /** NON DVCOR DVCO along the ribbon's curve, one letter at a time, centred as the mock's textPath. */
    private fun DrawScope.motto() {
        fun q(t: Float) = Offset(-42f + 84f * t, (1 - t) * (1 - t) * 59.5f + 2 * (1 - t) * t * 72.5f + t * t * 59.5f)
        val samples = (0..200).map { q(it / 200f) }
        val lengths = FloatArray(samples.size).also { for (i in 1 until samples.size) { val d = samples[i] - samples[i - 1]; it[i] = it[i - 1] + sqrt(d.x * d.x + d.y * d.y) } }
        val total = lengths.last()
        val spacing = 0.6f
        val width = motto.sumOf { it.size.width.toDouble() }.toFloat() + spacing * (motto.size - 1)
        var s = (total - width) / 2
        for (glyph in motto) {
            val mid = s + glyph.size.width / 2f
            val i = lengths.indexOfFirst { it >= mid }.coerceIn(1, samples.size - 1)
            val p = samples[i]
            val d = samples[i] - samples[i - 1]
            val angle = atan2(d.y, d.x) * 180f / PI.toFloat()
            rotate(angle, p) { translate(p.x - glyph.size.width / 2f, p.y - glyph.firstBaseline) { drawText(glyph, Color.White) } }
            s += glyph.size.width + spacing
        }
    }
}

/** The letters of the motto laid out at 7.4 of the arms' units, for [spCityFlag]. */
@Composable
internal fun rememberSpCityMotto(): List<TextLayoutResult> {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(density) {
        val style = TextStyle(color = Color.White, fontSize = with(density) { 7.4f.toSp() }, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
        "NON DVCOR DVCO".map { measurer.measure(it.toString(), style) }
    }
}

/** The City of São Paulo, filling the [w]×[h] draw area; [motto] from [rememberSpCityMotto]. */
internal fun DrawScope.spCityFlag(w: Float, h: Float, motto: List<TextLayoutResult>) {
    drawRect(Color.White, Offset.Zero, Size(w, h))
    val cx = w * 0.3125f
    val cy = h / 2
    val a = h * 0.10f
    val t = h * 0.055f
    val r = h * 0.30f
    for (y in listOf(cy - a, cy + a - t)) drawRect(Red, Offset(0f, y), Size(w, t))
    for (x in listOf(cx - a, cx + a - t)) drawRect(Red, Offset(x, 0f), Size(t, h))
    fun flare(p0: Offset, p1: Offset, e0: Offset, e1: Offset, c0: Offset, c1: Offset) = drawPath(Path().apply {
        moveTo(p0.x, p0.y); quadraticTo(c0.x, c0.y, e0.x, e0.y); lineTo(e1.x, e1.y); quadraticTo(c1.x, c1.y, p1.x, p1.y); close()
    }, Red)
    val l = w * 0.07f
    val f = h * 0.27f
    val v = h * 0.085f
    val g = h * 0.28f
    flare(Offset(w - l, cy - a), Offset(w - l, cy + a), Offset(w, cy - f), Offset(w, cy + f), Offset(w - l * 0.25f, cy - a * 1.2f), Offset(w - l * 0.25f, cy + a * 1.2f))
    flare(Offset(l, cy - a), Offset(l, cy + a), Offset(0f, cy - f), Offset(0f, cy + f), Offset(l * 0.25f, cy - a * 1.2f), Offset(l * 0.25f, cy + a * 1.2f))
    flare(Offset(cx - a, v), Offset(cx + a, v), Offset(cx - g, 0f), Offset(cx + g, 0f), Offset(cx - a * 1.2f, v * 0.25f), Offset(cx + a * 1.2f, v * 0.25f))
    flare(Offset(cx - a, h - v), Offset(cx + a, h - v), Offset(cx - g, h), Offset(cx + g, h), Offset(cx - a * 1.2f, h - v * 0.25f), Offset(cx + a * 1.2f, h - v * 0.25f))
    drawCircle(Color.White, r, Offset(cx, cy))
    drawCircle(Red, r, Offset(cx, cy), style = Stroke(h * 0.026f))
    val arms = Arms(motto)
    withTransform({ translate(cx, cy - r * 0.04f); scale(r / 66f, r / 66f, Offset.Zero) }) { with(arms) { draw() } }
}
