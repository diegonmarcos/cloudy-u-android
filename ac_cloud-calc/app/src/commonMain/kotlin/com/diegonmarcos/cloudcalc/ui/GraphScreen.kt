package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.num.fmt
import kotlinx.coroutines.delay

/** A plotted curve: a null y is a gap. */
data class PlotData(val xs: List<Double>, val ys: List<Double?>, val error: String)

private const val PLOT_DEBOUNCE_MS = 150L

/**
 * Calc > Graph, the one screen of the APK and the web page. [plot] evaluates the typed expression over a range: the APK asks the calc engine,
 * the web page the app's own PlotExpr, and then says so in [note].
 */
@Composable
fun GraphScreen(modeId: String, p: Declarations.Plot, hint: String, note: String = "", plot: suspend (String, Double, Double) -> PlotData) {
    var expr by rememberSaveable(modeId) { mutableStateOf(p.default) }
    var xmin by rememberSaveable(modeId) { mutableStateOf(p.xmin.toString()) }
    var xmax by rememberSaveable(modeId) { mutableStateOf(p.xmax.toString()) }
    var data by remember(modeId) { mutableStateOf(PlotData(emptyList(), emptyList(), "")) }
    LaunchedEffect(expr, xmin, xmax) {
        val lo = xmin.toDoubleOrNull(); val hi = xmax.toDoubleOrNull()
        if (expr.isBlank() || lo == null || hi == null || hi <= lo) return@LaunchedEffect
        delay(PLOT_DEBOUNCE_MS)
        data = plot(expr, lo, hi)
    }
    val line = MaterialTheme.colorScheme.primary
    val axis = MaterialTheme.colorScheme.outline
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter)) {
        OutlinedTextField(
            value = expr, onValueChange = { expr = it },
            label = { Text(hint) },
            modifier = Modifier.fillMaxWidth().testTag(CalcTags.INPUT), singleLine = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
            OutlinedTextField(value = xmin, onValueChange = { xmin = it }, label = { Text("x min") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(value = xmax, onValueChange = { xmax = it }, label = { Text("x max") }, modifier = Modifier.weight(1f), singleLine = true)
        }
        if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (data.error.isNotBlank()) Text(data.error, color = MaterialTheme.colorScheme.error)
        Canvas(Modifier.fillMaxWidth().height(CalcMetrics.plotHeight).padding(vertical = CalcMetrics.gap).testTag(CalcTags.RESULT)) {
            val pts = data.xs.zip(data.ys)
            val ys = pts.mapNotNull { it.second }
            if (pts.isEmpty() || ys.isEmpty()) return@Canvas
            val x0 = data.xs.first(); val x1 = data.xs.last()
            var y0 = ys.min(); var y1 = ys.max()
            if (y1 - y0 < 1e-12) { y0 -= 1; y1 += 1 }
            fun sx(x: Double) = ((x - x0) / (x1 - x0) * size.width).toFloat()
            fun sy(y: Double) = (size.height - (y - y0) / (y1 - y0) * size.height).toFloat()
            if (y0 <= 0 && y1 >= 0) drawLine(axis, Offset(0f, sy(0.0)), Offset(size.width, sy(0.0)))
            if (x0 <= 0 && x1 >= 0) drawLine(axis, Offset(sx(0.0), 0f), Offset(sx(0.0), size.height))
            val path = Path()
            var pen = false
            for ((x, y) in pts) {
                if (y == null) {
                    pen = false
                } else if (!pen) {
                    path.moveTo(sx(x), sy(y))
                    pen = true
                } else {
                    path.lineTo(sx(x), sy(y))
                }
            }
            drawPath(path, line, style = Stroke(width = CalcMetrics.stroke.toPx()))
        }
        if (data.ys.isNotEmpty()) {
            val ys = data.ys.filterNotNull()
            if (ys.isNotEmpty()) Text("y ∈ [" + "%.4g".fmt(ys.min()) + ", " + "%.4g".fmt(ys.max()) + "]", style = MaterialTheme.typography.bodySmall)
        }
    }
}
