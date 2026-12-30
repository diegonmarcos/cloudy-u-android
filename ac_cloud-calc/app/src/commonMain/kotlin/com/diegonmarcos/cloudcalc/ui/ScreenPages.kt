package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.measure.Screen
import com.diegonmarcos.cloudcalc.num.fmt
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.uikit.safeDrawText
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The test tags the Sensors screens are driven by. */
object SensorTags {
    fun card(id: String) = "sensor_card_$id"
    fun absent(id: String) = "sensor_absent_$id"
    fun allow(id: String) = "sensor_allow_$id"
    fun value(id: String) = "sensor_value_$id"
    const val ALL_LIST = "sensor_all_list"
    const val COMPASS_HEADING = "compass_heading"
    const val SEISMO_RMS = "seismo_rms"
    const val METAL_DELTA = "metal_delta"
    const val RULER = "ruler_canvas"
    const val PROTRACTOR = "protractor_canvas"
    const val PROTRACTOR_ANGLE = "protractor_angle"
}

/** The ruler at [dpi] pixels per inch; [hint] says what that density is taken from. */
@Composable
fun RulerPage(mode: Declarations.Mode, dpi: Double, hint: String) {
    val units = remember(mode.id) { Json.parseToJsonElement(mode.spec).jsonObject.getValue("units").jsonArray.map { it.jsonPrimitive.content } }
    var unit by rememberSaveable(mode.id) { mutableStateOf(units.first()) }
    val ink = MaterialTheme.colorScheme.onSurface
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = ink, fontSize = 11.sp)
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize().probed(SensorTags.RULER)) {
            val inch = unit == "in"
            val stepMm = if (inch) Screen.MM_PER_INCH / 16.0 else 1.0
            val perMajor = if (inch) 16 else 10
            val perMid = if (inch) 8 else 5
            var n = 0
            while (true) {
                val y = Screen.mmToPx(n * stepMm, dpi).toFloat()
                if (y > size.height) break
                val len = when { n % perMajor == 0 -> 44.dp.toPx(); n % perMid == 0 -> 30.dp.toPx(); else -> 18.dp.toPx() }
                drawLine(ink, Offset(0f, y), Offset(len, y), strokeWidth = CalcMetrics.hairline.toPx())
                if (n % perMajor == 0 && n > 0) {
                    safeDrawText(measurer, (n / perMajor).toString(), Offset(len + 6.dp.toPx(), y - 7.dp.toPx()), style = labelStyle)
                }
                n++
            }
        }
        Row(Modifier.align(Alignment.TopEnd).padding(CalcMetrics.gap), horizontalArrangement = Arrangement.spacedBy(CalcMetrics.small)) {
            units.forEach { u ->
                FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(fleetString(if (u == "in") "ruler_unit_in" else "ruler_unit_mm")) })
            }
        }
        Text(hint, Modifier.align(Alignment.BottomEnd).padding(CalcMetrics.gap), style = MaterialTheme.typography.bodySmall)
    }
}

/** The arm's angle for a point [x], [y] of a [width] by [height] board: a point below the base line snaps to the nearer end. */
internal fun protractorAngle(width: Int, height: Int, x: Float, y: Float): Double {
    val a = Screen.angleDeg(width / 2.0, height * 0.9, x.toDouble(), y.toDouble())
    return if (a <= 180.0) a else if (a > 270.0) 0.0 else 180.0
}

@Composable
fun ProtractorPage() {
    var angle by rememberSaveable { mutableStateOf(45.0) }
    val ink = MaterialTheme.colorScheme.onSurface
    val arm = MaterialTheme.colorScheme.primary
    val place = { p: Offset, box: IntSize -> angle = protractorAngle(box.width, box.height, p.x, p.y) }
    Column(Modifier.fillMaxSize().padding(CalcMetrics.gutter), verticalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
        Text("%.1f°".fmt(angle), style = MaterialTheme.typography.displaySmall, modifier = Modifier.probed(SensorTags.PROTRACTOR_ANGLE))
        Fact(fleetString("protractor_supplement"), "%.1f°".fmt(180.0 - angle))
        Canvas(
            Modifier.weight(1f).fillMaxWidth().probed(SensorTags.PROTRACTOR)
                .pointerInput(Unit) { detectTapGestures { place(it, size) } }
                .pointerInput(Unit) { detectDragGestures { change, _ -> place(change.position, size) } },
        ) {
            val c = Offset(size.width / 2f, size.height * 0.9f)
            val r = minOf(size.width / 2f, size.height * 0.85f)
            drawLine(ink, Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = CalcMetrics.stroke.toPx())
            drawArc(ink, 180f, 180f, false, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r), style = Stroke(CalcMetrics.hairline.toPx()))
            for (deg in 0..180 step 10) {
                val rad = deg * PI / 180
                val inner = if (deg % 30 == 0) r * 0.88f else r * 0.94f
                drawLine(
                    ink,
                    Offset(c.x + (inner * cos(rad)).toFloat(), c.y - (inner * sin(rad)).toFloat()),
                    Offset(c.x + (r * cos(rad)).toFloat(), c.y - (r * sin(rad)).toFloat()),
                    strokeWidth = CalcMetrics.hairline.toPx(),
                )
            }
            val rad = angle * PI / 180
            drawLine(arm, c, Offset(c.x + (r * cos(rad)).toFloat(), c.y - (r * sin(rad)).toFloat()), strokeWidth = CalcMetrics.stroke.toPx() * 2)
        }
        Text(fleetString("protractor_hint"), style = MaterialTheme.typography.bodySmall)
    }
}
