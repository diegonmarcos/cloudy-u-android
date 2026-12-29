package com.diegonmarcos.capitalfinterm.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.capitalfinterm.calc.Block
import com.diegonmarcos.capitalfinterm.calc.Calc
import com.diegonmarcos.capitalfinterm.calc.Cell
import com.diegonmarcos.capitalfinterm.calc.ChartKind
import com.diegonmarcos.capitalfinterm.calc.Field
import com.diegonmarcos.capitalfinterm.calc.Fmt
import com.diegonmarcos.capitalfinterm.calc.Market
import com.diegonmarcos.capitalfinterm.calc.Tone
import com.diegonmarcos.capitalfinterm.ui.fin.FinChip
import com.diegonmarcos.capitalfinterm.ui.fin.FinDim
import com.diegonmarcos.capitalfinterm.ui.fin.FinType
import com.diegonmarcos.capitalfinterm.ui.fin.LocalFinPalette
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.delay

/** The typed values of every PR and VL page, kept while the app lives, so a rate set on one page drives the others. */
object CalcState {
    var values by mutableStateOf(mapOf<String, String>())
}

const val CALC_PAGE = "calc:"

/** #2465 one PR or VL page: the blocks of [Calc.page], drawn. [onOpenPage] follows a page's own jump; [onExport] shares a CSV file. */
@Composable
fun CalcScreen(id: String, market: Market, onOpenPage: (String) -> Unit, onExport: (String, String) -> Unit) {
    val values = CalcState.values
    val blocks = remember(id, values, market) { Calc.page(id, values, market) }
    val clipboard = LocalClipboardManager.current
    val p = LocalFinPalette.current
    fun take(next: Map<String, String>) {
        next[Calc.COPY]?.let { clipboard.setText(AnnotatedString(it)) }
        next[Calc.EXPORT]?.let { onExport(next[Calc.EXPORT_NAME] ?: "export.csv", it) }
        CalcState.values = next - Calc.COPY - Calc.EXPORT - Calc.EXPORT_NAME - Calc.GOTO
        next[Calc.GOTO]?.let(onOpenPage)
    }
    val act: (String) -> Unit = { a -> take(Calc.act(id, CalcState.values, a, market)) }
    val set: (String, String) -> Unit = { k, v -> take(Calc.set(id, CalcState.values - Calc.MESSAGE, k, v, market)) }
    val running = values["fx-ticks"] == "true" || values["fx-tape"] == "true"
    if (id == "pr-fx") LaunchedEffect(running, market) {
        while (running) {
            delay(1500)
            CalcState.values = com.diegonmarcos.capitalfinterm.calc.FxPages.timer(CalcState.values, market)
        }
    }
    Column(Modifier.fillMaxSize().testTag(CALC_PAGE + id)) {
        values[Calc.MESSAGE]?.let { msg ->
            Text(msg, Modifier.fillMaxWidth().background(p.select).clickable { CalcState.values = CalcState.values - Calc.MESSAGE }.padding(horizontal = 8.dp, vertical = 4.dp), color = p.text, style = FinType.caption)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = FinDim.bottomInset), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            blocks.forEachIndexed { b, block ->
                when (block) {
                    is Block.Grid -> {
                        // rows are lazy items (a 480-month schedule), scrolled sideways together
                        item(key = "g:$b") {
                            val scroll = sideways("$id:$b")
                            Column {
                                GridRow(block.headers, scroll, header = true, zebra = false, act = act, set = set)
                            }
                        }
                        items(block.rows.size) { i -> GridRow(block.rows[i], sideways("$id:$b"), header = false, zebra = i % 2 == 1, act = act, set = set) }
                    }
                    is Block.Head -> item(key = "h:$b") { HeadLine(block) }
                    is Block.Note -> item(key = "n:$b") { Text(block.text, Modifier.padding(horizontal = 4.dp, vertical = 4.dp), color = tone(block.tone), style = FinType.caption) }
                    is Block.Inputs -> item(key = "i:$b") { Fields(block.fields, set) }
                    is Block.Actions -> item(key = "a:$b") {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            block.acts.forEach { FinChip(it.label, it.selected) { act(it.id) } }
                        }
                    }
                    is Block.Kpis -> item(key = "k:$b") { Tiles(block, act) }
                    is Block.Chart -> item(key = "c:$b") { ChartBlock(block) }
                }
            }
        }
    }
}

private val scrolls = HashMap<String, androidx.compose.foundation.ScrollState>()
private fun sideways(key: String) = scrolls.getOrPut(key) { androidx.compose.foundation.ScrollState(0) }

@Composable
private fun tone(t: Tone): Color {
    val p = LocalFinPalette.current
    return when (t) { Tone.PLAIN -> p.text; Tone.GOOD -> p.up; Tone.BAD -> p.down; Tone.WARN -> p.amber; Tone.ACCENT -> p.accent; Tone.MUTED -> p.text2 }
}

@Composable
private fun HeadLine(h: Block.Head) {
    val p = LocalFinPalette.current
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).background(p.head2).padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(h.title, color = p.yellow, style = FinType.label)
        if (h.note.isNotEmpty()) Text(h.note, color = p.text2, style = FinType.caption)
    }
}

@Composable
private fun Fields(fields: List<Field>, set: (String, String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // numbers sit two to a row; choices and toggles take the whole width
        val rows = mutableListOf<List<Field>>()
        var pair = mutableListOf<Field>()
        for (f in fields) {
            if (f.options.isNotEmpty() || f.toggle) {
                if (pair.isNotEmpty()) { rows += pair; pair = mutableListOf() }
                rows += listOf(f)
            } else {
                pair.add(f)
                if (pair.size == 2) { rows += pair; pair = mutableListOf() }
            }
        }
        if (pair.isNotEmpty()) rows += pair
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { f -> Box(Modifier.weight(1f)) { FieldView(f, set) } }
                if (row.size == 1 && row[0].options.isEmpty() && !row[0].toggle) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FieldView(f: Field, set: (String, String) -> Unit) {
    val p = LocalFinPalette.current
    when {
        f.toggle -> FinChip((if (f.value == "true") "[x] " else "[ ] ") + f.label, f.value == "true") { set(f.key, (f.value != "true").toString()) }
        f.options.size > 8 -> Column {
            Text(f.label, color = p.text2, style = FinType.caption)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                f.options.forEach { (v, l) -> FinChip(l, v == f.value) { set(f.key, v) } }
            }
        }
        f.options.isNotEmpty() -> Column {
            Text(f.label, color = p.text2, style = FinType.caption)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                f.options.forEach { (v, l) -> FinChip(l, v == f.value) { set(f.key, v) } }
            }
        }
        else -> Column {
            Text(f.label, color = p.text2, style = FinType.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Input(f.key, f.value, Modifier.fillMaxWidth(), set)
            val lo = f.min
            val hi = f.max
            if (lo != null && hi != null && hi > lo) {
                val v = (f.value.toDoubleOrNull() ?: lo).coerceIn(lo, hi)
                Slider(v.toFloat(), { set(f.key, Fmt.plain(kotlin.math.round(it * 20.0) / 20)) }, Modifier.fillMaxWidth().height(24.dp), valueRange = lo.toFloat()..hi.toFloat())
            }
        }
    }
}

@Composable
private fun Input(key: String, value: String, modifier: Modifier, set: (String, String) -> Unit) {
    val p = LocalFinPalette.current
    BasicTextField(
        value, { set(key, it) }, modifier.background(p.surfaceRaised).border(1.dp, p.hairline).padding(horizontal = 6.dp, vertical = 4.dp).testTag("calc_input:$key"),
        singleLine = true, textStyle = FinType.num.copy(color = p.accent), cursorBrush = SolidColor(p.accent),
    )
}

@Composable
private fun Tiles(block: Block.Kpis, act: (String) -> Unit) {
    val p = LocalFinPalette.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        block.items.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                pair.forEach { k ->
                    Column(Modifier.weight(1f).background(p.surface).clickable(enabled = k.action.isNotEmpty()) { act(k.action) }.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Text(k.label, color = p.text2, style = FinType.caption)
                        Text(k.value, color = tone(k.tone), style = FinType.numStrong)
                        if (k.sub.isNotEmpty()) Text(k.sub, color = p.text2, style = FinType.caption)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun GridRow(cells: List<Cell>, scroll: androidx.compose.foundation.ScrollState, header: Boolean, zebra: Boolean, act: (String) -> Unit, set: (String, String) -> Unit) {
    val p = LocalFinPalette.current
    Row(Modifier.fillMaxWidth().background(if (header) p.head else if (zebra) p.zebra else Color.Transparent).horizontalScroll(scroll)) {
        cells.forEachIndexed { i, cell ->
            var box = Modifier.width(if (i == 0) 136.dp else 96.dp)
            if (cell.selected) box = box.border(1.dp, p.accent)
            if (cell.action.isNotEmpty()) box = box.clickable { act(cell.action) }
            Column(box.padding(horizontal = 4.dp, vertical = 3.dp), horizontalAlignment = if (i == 0) Alignment.Start else Alignment.End) {
                when {
                    cell.field.isNotEmpty() -> Input(cell.field, cell.text, Modifier.fillMaxWidth(), set)
                    cell.spark.size > 1 -> Spark(cell.spark, tone(cell.tone))
                    else -> Text(cell.text, color = if (header) p.yellow else tone(cell.tone), style = if (header) FinType.label else FinType.numSmall)
                }
                cell.range?.let { RangeBar(it.first, it.second) }
                if (cell.sub.isNotEmpty()) Text(cell.sub, color = if (cell.tone == Tone.PLAIN) p.text2 else tone(cell.tone), style = FinType.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Spark(v: List<Double>, color: Color) {
    Canvas(Modifier.width(74.dp).height(20.dp)) {
        val lo = v.min()
        val span = (v.max() - lo).takeIf { it > 0 } ?: 1.0
        fun at(i: Int) = Offset(i * size.width / (v.size - 1), (size.height - (v[i] - lo) / span * size.height).toFloat())
        for (i in 1 until v.size) drawLine(color, at(i - 1), at(i), 2f)
    }
}

@Composable
private fun RangeBar(value: Double, composite: Double) {
    val p = LocalFinPalette.current
    Canvas(Modifier.width(76.dp).height(8.dp)) {
        val y = size.height / 2
        drawLine(p.hairline, Offset(0f, y), Offset(size.width, y), 4f)
        drawLine(if (composite >= value) p.up else p.down, Offset((value * size.width).toFloat(), y), Offset((composite * size.width).toFloat(), y), 4f)
        drawCircle(p.text, 3f, Offset((value * size.width).toFloat(), y))
        drawCircle(p.accent, 4f, Offset((composite * size.width).toFloat(), y))
    }
}

/** Charts on a Canvas; the scale's ends, the labels and the legend are text. */
@Composable
private fun ChartBlock(chart: Block.Chart) {
    val p = LocalFinPalette.current
    val colors = listOf(p.blue, p.accent, p.up, p.amber)
    val all = chart.series.flatMap { it.values }.filter { it.isFinite() }
    if (all.isEmpty()) return
    if (chart.kind == ChartKind.HBARS) {
        val values = chart.series.first().values
        val span = max(1e-12, values.maxOf { kotlin.math.abs(it - chart.base) })
        val signed = values.any { it < chart.base }
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            if (chart.refLabel.isNotEmpty()) Text(chart.refLabel + " " + Fmt.plain(chart.base), color = p.text2, style = FinType.caption)
            chart.labels.forEachIndexed { i, label ->
                Row(Modifier.fillMaxWidth().height(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.width(80.dp), color = p.text2, style = FinType.caption, maxLines = 1)
                    Canvas(Modifier.weight(1f).fillMaxHeight()) {
                        val zero = if (signed) size.width / 2 else 0f
                        val w = ((values[i] - chart.base) / span * (if (signed) size.width / 2 else size.width)).toFloat()
                        drawRect(if (w >= 0) p.up else p.down, Offset(min(zero, zero + w), 2f), Size(max(1f, kotlin.math.abs(w)), size.height - 4f))
                        drawLine(p.hairline, Offset(zero, 0f), Offset(zero, size.height), 1f)
                    }
                    Text(Fmt.n(values[i], if (kotlin.math.abs(values[i]) >= 1000) 0 else 2), Modifier.width(72.dp).padding(start = 4.dp), color = p.text, style = FinType.numSmall, maxLines = 1)
                }
            }
        }
        return
    }
    val n = chart.labels.size
    val stacked = chart.kind == ChartKind.STACKED
    val top = max(if (stacked) (0 until n).maxOf { i -> chart.series.sumOf { it.values.getOrElse(i) { 0.0 } } } else all.max(), chart.ref ?: all.max())
    val bottom = when (chart.kind) {
        ChartKind.BARS, ChartKind.STACKED -> min(0.0, all.min())
        else -> min(all.min(), chart.ref ?: all.min())
    }
    val span = (top - bottom).takeIf { it > 0 } ?: 1.0
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(Fmt.n(top, if (kotlin.math.abs(top) >= 1000) 0 else 2), color = p.text2, style = FinType.caption)
        Canvas(Modifier.fillMaxWidth().height(180.dp).background(p.surface)) {
            fun y(v: Double) = (size.height - (v - bottom) / span * size.height).toFloat()
            val slot = size.width / max(1, n)
            when (chart.kind) {
                ChartKind.LINES -> chart.series.forEachIndexed { s, series ->
                    fun at(i: Int) = Offset(slot * (i + 0.5f), y(series.values[i]))
                    for (i in series.values.indices) {
                        drawCircle(colors[s % colors.size], 4f, at(i))
                        if (i > 0) drawLine(colors[s % colors.size], at(i - 1), at(i), 3f)
                    }
                }
                ChartKind.FLOAT -> for (i in 0 until n) {
                    val lo = chart.series[0].values[i]
                    val hi = chart.series[1].values[i]
                    val color = if (i == 0) p.text3 else if (i == n - 1) p.blue else p.accent
                    drawRect(color, Offset(slot * i + slot * 0.15f, y(hi)), Size(slot * 0.7f, max(3f, y(lo) - y(hi))))
                }
                else -> for (i in 0 until n) {
                    var base = 0.0
                    val w = if (stacked) slot * 0.7f else slot * 0.8f / chart.series.size
                    chart.series.forEachIndexed { s, series ->
                        val v = series.values.getOrElse(i) { 0.0 }
                        val from = if (stacked) base else 0.0
                        val x = slot * i + if (stacked) slot * 0.15f else slot * 0.1f + w * s
                        drawRect(colors[s % colors.size], Offset(x, y(max(from, from + v))), Size(max(1f, w), max(1f, kotlin.math.abs(y(from) - y(from + v)))))
                        base += v
                    }
                }
            }
            chart.ref?.let { drawLine(p.yellow, Offset(0f, y(it)), Offset(size.width, y(it)), 2f) }
        }
        Text(Fmt.n(bottom, if (kotlin.math.abs(bottom) >= 1000) 0 else 2), color = p.text2, style = FinType.caption)
        // labels under their slots; long series show every k-th
        val step = max(1, (n + 5) / 6)
        Row(Modifier.fillMaxWidth()) {
            for (i in 0 until n step step) Text(chart.labels[i], Modifier.weight(1f), color = p.text2, style = FinType.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (chart.kind != ChartKind.FLOAT) chart.series.forEachIndexed { s, it -> Text(it.name, color = colors[s % colors.size], style = FinType.caption) }
            if (chart.refLabel.isNotEmpty()) Text(chart.refLabel, color = p.yellow, style = FinType.caption)
        }
    }
}
