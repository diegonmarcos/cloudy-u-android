package com.diegonmarcos.cloudme.money

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.fleet.platform.FleetFmt
import kotlin.math.abs

private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** "d MMM", "EEE d MMM" and "MMM yyyy" in English, as the page's dates have always read. */
internal fun FleetDate.short(): String = "$dayOfMonth ${MONTHS[monthValue - 1]}"
internal fun FleetDate.day(): String = DAYS[dayOfWeek.value - 1] + " " + short()
internal fun FleetDate.monthName(): String = "${MONTHS[monthValue - 1]} $year"

/** #2409 the look of the approved mock (cloud-me-pvt-tasks 4___ASSETS___/2409/money-mock.html): its colours and building blocks. */
internal object M {
    val bg = Color(0xFF06080C)
    val card = Color(0xFF11151F)
    val panel = Color(0xFF0D1018)
    val line = Color(0xFF1F2532)
    val ink = Color(0xFFF1F3F8)
    val soft = Color(0xFFA9B3C7)
    val mute = Color(0xFF7D879B)
    val dim = Color(0xFF3B4458)
    val teal = Color(0xFF38D9A9)
    val green = Color(0xFF63E6BE)
    val red = Color(0xFFFF8787)
    val blue = Color(0xFF4DABF7)
    val violet = Color(0xFF9775FA)
    val amber = Color(0xFFFFD43B)
    val series = listOf(Color(0xFF12B886), Color(0xFF3B5BDB), Color(0xFFF08C00), Color(0xFFAE3EC9), Color(0xFFE03131), Color(0xFF1098AD), Color(0xFF5D6880))

    const val DASH = "\u2014"

    /** 1 768.80 */
    fun amount(v: Double, decimals: Int = 2): String = FleetFmt.number(v, decimals).replace(',', ' ')

    /** 1,768.80, as the #2403 tables wrote it. */
    fun table(v: Double): String = FleetFmt.number(v, 2)

    fun pct(v: Double, decimals: Int = 1): String = FleetFmt.fixed(v, decimals) + "%"
    fun signed(v: Double, decimals: Int = 1): String = (if (v > 0) "+" else "") + FleetFmt.fixed(v, decimals)
    fun money(currency: String, v: Double, decimals: Int = 0): String = (if (v < 0) "\u2212" else "") + symbol(currency) + amount(abs(v), decimals)
    fun symbol(currency: String): String = when (currency) { "EUR" -> "\u20ac"; "USD" -> "$"; else -> "$currency " }
}

/** #2434 the SAMPLE badge of every hero whose figures the sample drives. */
@Composable
internal fun SampleBadge(text: String = "SAMPLE") {
    Text(text, color = Color(0xFFF3E3B0), fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp).testTag("me:money:sample:badge").clip(RoundedCornerShape(10.dp)).background(Color(0xFF5C4A1C)).padding(horizontal = 8.dp, vertical = 3.dp))
}

@Composable
internal fun Section(title: String, note: String = "") {
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, color = M.ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text(note, color = M.mute, fontSize = 11.sp)
    }
}

@Composable
internal fun Panel(modifier: Modifier = Modifier, title: String = "", content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(M.panel).border(1.dp, M.line, RoundedCornerShape(18.dp)).padding(10.dp)) {
        if (title.isNotEmpty()) Text(title.uppercase(), color = M.mute, fontSize = 10.sp, modifier = Modifier.padding(bottom = 6.dp))
        content()
    }
}

/** One of the figures of a summary grid; [reason] stands under a dash. */
internal data class Kpi(val key: String, val label: String, val value: String?, val note: String = "", val tone: Color = M.ink, val noteTone: Color = M.mute, val reason: String = "")

internal fun kpi(key: String, label: String, f: Fig, format: (Double) -> String, note: String = "", tone: Color = M.ink, noteTone: Color = M.mute) =
    Kpi(key, label, f.v?.let(format), if (f.v == null) f.why else note, tone, if (f.v == null) M.mute else noteTone, f.why)

@Composable
internal fun KpiGrid(items: List<Kpi>) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { k ->
                    Column(Modifier.weight(1f).testTag("me:money:kpi:${k.key}").clip(RoundedCornerShape(14.dp)).background(M.card).border(1.dp, M.line, RoundedCornerShape(14.dp)).padding(horizontal = 9.dp, vertical = 8.dp)) {
                        Text(k.label.uppercase(), color = M.mute, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(k.value ?: M.DASH, color = if (k.value == null) M.mute else k.tone, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        Text(k.note, color = k.noteTone, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** A labelled line with a value on the right. */
@Composable
internal fun Line(label: String, value: String, tone: Color = M.ink, leading: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        leading()
        Text(label, color = M.soft, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = tone, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A table row: the first cell takes the slack, the rest are right-aligned at their width. */
@Composable
internal fun Cells(cells: List<String>, widths: List<Dp>, header: Boolean = false, tones: List<Color?> = emptyList(), modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        cells.forEachIndexed { i, c ->
            val color = tones.getOrNull(i) ?: if (header) M.mute else M.ink
            val size = if (header) 9.sp else 11.sp
            if (i == 0) Text(c, color = color, fontSize = size, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            else Text(c, color = color, fontSize = size, textAlign = TextAlign.End, modifier = Modifier.width(widths[i - 1]), maxLines = 1)
        }
    }
}

/** One flex bar split by share. */
@Composable
internal fun SplitBar(parts: List<Pair<Double, Color>>) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(12.dp).clip(RoundedCornerShape(7.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        parts.filter { it.first > 0 }.forEach { (share, color) -> Box(Modifier.weight(share.toFloat()).fillMaxHeight().background(color)) }
    }
}

@Composable
internal fun Bars(values: List<Double>, labels: List<String>, color: Color, peak: Color? = null, height: Dp = 70.dp) {
    val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
        values.forEach { v -> Box(Modifier.weight(1f).fillMaxHeight((v / max).toFloat().coerceIn(0.02f, 1f)).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(if (peak != null && v == max) peak else color)) }
    }
    Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.forEach { Text(it, color = M.mute, fontSize = 9.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f), maxLines = 1) }
    }
}

/** Shares by group, the five largest and the rest. */
@Composable
internal fun Exposure(title: String, shares: List<Pair<String, Double>>, modifier: Modifier = Modifier) {
    Panel(modifier, title) {
        if (shares.isEmpty()) Text("${M.DASH} no positions", color = M.mute, fontSize = 11.sp)
        shares.take(5).forEach { Line(it.first, M.pct(it.second, 0)) }
        if (shares.size > 5) Line("+ ${shares.size - 5} more", M.pct(shares.drop(5).sumOf { it.second }, 0), M.mute)
    }
}

/** One drawn series: values left to right over the whole width of [span] points, on a shared scale. */
internal data class Trace(val values: List<Double>, val color: Color, val width: Float = 2f, val fill: Boolean = false, val dashed: Boolean = false, val from: Int = 0)

@Composable
internal fun LineChart(traces: List<Trace>, modifier: Modifier, level: Double? = null, levelColor: Color = M.mute, zeroBased: Boolean = true, span: Int = 0) {
    val all = traces.flatMap { it.values } + listOfNotNull(level)
    if (all.isEmpty()) return
    val max = all.max()
    val min = if (zeroBased) 0.0 else all.min()
    val n = maxOf(span, traces.maxOf { it.from + it.values.size })
    Canvas(modifier) {
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        fun x(i: Int) = if (n <= 1) 0f else size.width * i / (n - 1)
        fun y(v: Double) = (size.height - 2f) - ((v - min) / range).toFloat() * (size.height - 4f)
        traces.forEach { t ->
            if (t.values.isEmpty()) return@forEach
            val path = Path()
            t.values.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(t.from), y(v)) else path.lineTo(x(t.from + i), y(v)) }
            if (t.fill) {
                val area = Path().apply { addPath(path); lineTo(x(t.from + t.values.size - 1), size.height); lineTo(x(t.from), size.height); close() }
                drawPath(area, Brush.verticalGradient(listOf(t.color.copy(alpha = 0.5f), t.color.copy(alpha = 0f))))
            }
            drawPath(path, t.color, style = Stroke(width = t.width.dp.toPx(), pathEffect = if (t.dashed) PathEffect.dashPathEffect(floatArrayOf(12f, 10f)) else null))
        }
        level?.let { drawLine(levelColor, Offset(0f, y(it)), Offset(size.width, y(it)), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))) }
    }
}

@Composable
internal fun Flags(flags: List<Flag>, empty: String) {
    Panel(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("me:money:flags")) {
        if (flags.isEmpty()) Text(empty, color = M.mute, fontSize = 11.sp)
        flags.forEach { f ->
            val (mark, tone) = when (f.kind) { "good" -> "\u2713" to M.green; "unusual", "loser" -> "\u2193" to M.red; "duplicate", "concentration" -> "\u25ce" to M.violet; else -> "!" to M.amber }
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("me:money:flag:${f.kind}"), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(26.dp).height(26.dp).clip(RoundedCornerShape(8.dp)).background(tone.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) { Text(mark, color = tone, fontSize = 13.sp) }
                Column {
                    Text(f.title, color = M.ink, fontSize = 12.sp)
                    if (f.detail.isNotEmpty()) Text(f.detail, color = M.mute, fontSize = 10.sp)
                }
            }
        }
    }
}
