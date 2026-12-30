package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp

const val WORLD_MAP_TAG = "clock_world_map"

/** One nominal time-zone band of the map: its offset in hours, its edges and its label. */
data class MapBand(val offset: Int, val west: Double, val east: Double, val label: String)

/** A selected zone's city. */
data class MapPin(val name: String, val lat: Double, val lon: Double)

private fun mapX(lon: Double, w: Double) = (lon + 180.0) / 360.0 * w
private fun mapY(lat: Double, h: Double) = (90.0 - lat) / 180.0 * h

/**
 * #1423 the world map's drawing, shared by the APK and the web page (#2490): [land] and [night] are lon,lat polygons in an
 * equirectangular projection, [bands] the nominal time zones, [pins] the selected cities. [onTap] gets the tapped place.
 * [data] keys the tap handler: what [onTap] reads.
 */
@Composable
fun WorldMapCanvas(
    land: List<DoubleArray>,
    night: DoubleArray,
    bands: List<MapBand>,
    pins: List<MapPin>,
    data: List<Any?>,
    onTap: (lat: Double, lon: Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val ocean = cs.surfaceVariant; val ground = cs.secondaryContainer; val line = cs.outline
    val pin = cs.primary; val text = cs.onSurface
    val family = MaterialTheme.typography.labelSmall.fontFamily
    val measurer = rememberTextMeasurer()
    Canvas(
        modifier.fillMaxWidth().aspectRatio(2f).testTag(WORLD_MAP_TAG).semantics { contentDescription = "World map" }.pointerInput(data) {
            detectTapGestures { o ->
                val w = size.width.toDouble(); val h = size.height.toDouble()
                onTap(90.0 - o.y / h * 180.0, o.x / w * 360.0 - 180.0)
            }
        },
    ) {
        val w = size.width.toDouble(); val h = size.height.toDouble()
        fun pt(lon: Double, lat: Double) = Offset(mapX(lon, w).toFloat(), mapY(lat, h).toFloat())
        fun poly(p: DoubleArray) = Path().apply {
            moveTo(mapX(p[0], w).toFloat(), mapY(p[1], h).toFloat())
            var i = 2
            while (i < p.size) { lineTo(mapX(p[i], w).toFloat(), mapY(p[i + 1], h).toFloat()); i += 2 }
            close()
        }
        fun label(s: String, x: Float, y: Float, color: Color, sp: Float, center: Boolean = false) =
            mapText(measurer, s, x, y, TextStyle(color = color, fontSize = sp.sp, fontFamily = family), center)
        drawRect(ocean)
        for (b in bands) if (b.offset % 2 != 0) drawRect(line.copy(alpha = 0.10f), pt(b.west, 90.0), Size((mapX(b.east, w) - mapX(b.west, w)).toFloat(), size.height))
        for (p in land) drawPath(poly(p), ground)
        drawPath(poly(night), Color.Black.copy(alpha = 0.40f))
        for (b in bands) if (b.west > -180.0) drawLine(line.copy(alpha = 0.5f), pt(b.west, 90.0), pt(b.west, -90.0), strokeWidth = 1f)
        for (b in bands) if (b.offset % 3 == 0) {
            label(b.label.removePrefix("UTC"), mapX((b.west + b.east) / 2, w).toFloat(), size.height - 3 * density, text, 9f, center = true)
        }
        for (c in pins) {
            val o = pt(c.lon, c.lat)
            val d = density
            drawCircle(Color.White, 6 * d, o)
            drawCircle(pin, 4.5f * d, o)
            drawCircle(Color.Black, 6 * d, o, style = Stroke(d))
            label(c.name, o.x + 8 * d, o.y - 4 * d, text, 11f)
        }
    }
}

/** [s] with its baseline at [y], from [x] or centred on it. A label past the right edge is clipped, never measured negative. */
private fun DrawScope.mapText(measurer: TextMeasurer, s: String, x: Float, y: Float, style: TextStyle, center: Boolean) {
    val t = measurer.measure(s, style)
    drawText(t, topLeft = Offset(if (center) x - t.size.width / 2f else x, y - t.firstBaseline))
}
