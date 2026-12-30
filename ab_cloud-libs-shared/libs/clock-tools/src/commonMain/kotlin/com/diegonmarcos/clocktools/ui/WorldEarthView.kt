package com.diegonmarcos.clocktools.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.clocktools.ClockCatalogue
import com.diegonmarcos.clocktools.ClockLogic
import com.diegonmarcos.clocktools.EarthSun
import com.diegonmarcos.clocktools.WorldTable
import com.diegonmarcos.clocktools.localAt
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * #2034 under the World clock's list (rule 16: the list and every field of it stay as they were): a 2D world map with the
 * live day / night (the sun's terminator and a soft twilight band, EarthSun) and the chosen cities pinned with their name
 * and local time; a tap near a city adds it to the list, a tap on a pin removes it. Below it a 3D globe (NASA day and
 * night textures, blended by the real sun direction, a thin atmosphere rim) that turns with a drag or a fling, with the
 * same pins. Map, globe and list read and write ONE store: ClockEngine's zone list (WorldClockScreen's setZones).
 * Offline: the textures and the zone coordinates are bundled (assets/clocktools, LICENSE-earth.txt beside them).
 */

/** #2034 the test tags of the map and the globe. */
object EarthTags {
    const val SECTION = "clock_earth"
    const val MAP = "clock_earth_map"
    const val PICKED = "clock_earth_picked"
    const val GLOBE = "clock_earth_globe"
    const val SPIN = "clock_earth_spin"
}

/** #2034 the globe's GPU path for one pair of textures: [brush] sets the view and the sun of this frame. */
fun interface GlobeBrush {
    fun brush(c: Offset, r: Float, yawDeg: Float, pitchDeg: Float, sun: DoubleArray): ShaderBrush
}

/** #2490 the bundled Earth data and the pixel work each platform does its own way (assets/clocktools on both). */
interface EarthSource {
    /** zone -> its own city's coordinates (tz database zone.tab); empty while it cannot be read. */
    suspend fun zones(): Map<String, WorldTable.LatLon>
    suspend fun day(): ImageBitmap?
    suspend fun night(): ImageBitmap?

    /** A texture as ARGB pixels at [w] x [h], for the globe's CPU path. */
    fun pixels(texture: ImageBitmap, w: Int, h: Int): IntArray

    /** An image of [w] x [h] ARGB pixels. */
    fun image(argb: IntArray, w: Int, h: Int): ImageBitmap

    /** The GPU globe, or null where there is none: the CPU renderer (EarthSun.renderGlobe) draws then. */
    fun globe(day: ImageBitmap, night: ImageBitmap): GlobeBrush? = null
}

/** zone-coords.tsv: zone, latitude, longitude per line; comments and broken lines skipped. */
fun parseZoneTable(lines: Sequence<String>): Map<String, WorldTable.LatLon> =
    lines.filter { it.isNotBlank() && !it.startsWith("#") }.mapNotNull { l ->
        val p = l.split('\t')
        if (p.size < 3) null else p[0] to WorldTable.LatLon(p[1].toDoubleOrNull() ?: return@mapNotNull null, p[2].toDoubleOrNull() ?: return@mapNotNull null)
    }.toMap()

/** The cities the map and the globe can pin and add: the host's catalogue when it has coordinates, else the zone table. */
internal fun earthCatalogue(cat: ClockCatalogue?, zoneTable: Map<String, WorldTable.LatLon>): List<EarthSun.City> {
    val places = cat?.places.orEmpty()
    return if (places.isNotEmpty()) places.map { EarthSun.City(it.zone, it.name, it.lat, it.lon) }
    else zoneTable.map { (z, p) -> EarthSun.City(z, ClockLogic.city(z), p.lat, p.lon) }
}

/** Where a chosen zone is pinned: the host's place for it, else the zone's own city. */
internal fun earthPin(zone: String, cat: ClockCatalogue?, zoneTable: Map<String, WorldTable.LatLon>): EarthSun.City? {
    cat?.at(zone)?.let { return EarthSun.City(zone, it.name, it.lat, it.lon) }
    return zoneTable[zone]?.let { EarthSun.City(zone, ClockLogic.city(zone), it.lat, it.lon) }
}

/** #2034 the map and the globe, one item under the World clock's list. [onZones] writes the one zone list. */
@Composable
internal fun WorldEarth(zones: List<String>, home: String, ref: Long, cat: ClockCatalogue?, text: WorldText, source: EarthSource, onZones: (List<String>) -> Unit) {
    val zoneTable = rememberLoaded("clock-zone-coords") { source.zones().takeIf { it.isNotEmpty() } } ?: emptyMap()
    val day = rememberLoaded("clock-earth-day") { source.day() }
    val night = rememberLoaded("clock-earth-night") { source.night() }
    val minute = ref / ClockLogic.MINUTE_MS
    // the sun moves a quarter degree a minute: everything lit is redrawn once a minute
    val sun = remember(minute) { EarthSun.subsolar(minute * ClockLogic.MINUTE_MS) }
    val catalogue = remember(cat, zoneTable) { earthCatalogue(cat, zoneTable) }
    val chosen = remember(home, zones) { (listOf(home) + zones).distinct() }
    val pins = remember(chosen, cat, zoneTable) { chosen.mapNotNull { earthPin(it, cat, zoneTable) } }
    val removable = remember(pins, zones) { pins.filter { it.zone in zones } }
    Column(Modifier.fillMaxWidth().padding(top = ClockMetrics.gutter).testTag(EarthTags.SECTION)) {
        HorizontalDivider(Modifier.padding(bottom = ClockMetrics.gap))
        Text(text.mapTitle, style = MaterialTheme.typography.titleMedium)
        Text(text.mapHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        var picked by remember { mutableStateOf<String?>(null) }
        val added = text.added
        val removed = text.removed
        val already = text.already
        DayNightMap(source, day, night, sun, ref, pins, catalogue.size, Modifier.padding(top = ClockMetrics.gap)) { x, y, w, h, radius ->
            val p = EarthSun.pick(removable, catalogue, chosen, x, y, w, h, radius)
            picked = when (p) {
                is EarthSun.Pick.Add -> added.replace("%1\$s", p.city.name)
                is EarthSun.Pick.Remove -> removed.replace("%1\$s", p.city.name)
                is EarthSun.Pick.Already -> already.replace("%1\$s", p.city.name)
                EarthSun.Pick.Nothing -> null
            }
            val next = EarthSun.toggle(zones, p)
            if (next != zones) onZones(next)
        }
        // the brief confirmation of what a tap did
        picked?.let { msg ->
            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = ClockMetrics.small).testTag(EarthTags.PICKED))
            LaunchedEffect(msg) { delay(4_000); if (picked == msg) picked = null }
        }
        Text(text.globeTitle, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = ClockMetrics.gutter))
        Text(text.globeHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val start = pins.firstOrNull()
        EarthGlobe(source, text, day, night, sun, ref, pins, start?.lon ?: sun.lon, start?.lat?.let { EarthSun.clampPitch(it * 0.5) } ?: 20.0,
            Modifier.padding(top = ClockMetrics.gap))
    }
}

/** The label of a pin: the city and its local time at [ref]. */
private fun pinLabel(c: EarthSun.City, ref: Long): String {
    val z = WorldTable.zoneOrNull(c.zone) ?: return c.name
    val t = localAt(ref, z)
    return c.name + " " + WorldTable.hhmm(t.hour * 60 + t.minute)
}

private val PIN = Color(0xFFFF5252)
private val PIN_RING = Color.White
private val LABEL_BG = Color(0xB0000000)
private val SUN = Color(0xFFFFD54F)
private val OCEAN = Color(0xFF0B2545)
private val NIGHT = Color(0xFF02060F)

private fun DrawScope.pin(m: TextMeasurer, at: Offset, label: String, style: TextStyle) {
    drawCircle(PIN_RING, radius = 4.5.dp.toPx(), center = at)
    drawCircle(PIN, radius = 3.dp.toPx(), center = at)
    val t = m.measure(label, style)
    val pad = 3.dp.toPx()
    var x = at.x + 6.dp.toPx()
    if (x + t.size.width + 2 * pad > size.width) x = at.x - 6.dp.toPx() - t.size.width - 2 * pad
    val y = (at.y - t.size.height / 2f - pad).coerceIn(0f, (size.height - t.size.height - 2 * pad).coerceAtLeast(0f))
    drawRoundRect(LABEL_BG, Offset(x, y), Size(t.size.width + 2 * pad, t.size.height + 2 * pad), CornerRadius(pad, pad))
    drawText(t, topLeft = Offset(x + pad, y + pad))
}

/**
 * The 2D map: the day texture, the night lights over it through the night mask (EarthSun.nightMask, smooth at the
 * terminator), the sub-solar point, the pins. [onTap] gets the tap in map pixels, the map's size and the tap radius.
 */
@Composable
private fun DayNightMap(source: EarthSource, day: ImageBitmap?, night: ImageBitmap?, sun: EarthSun.Point, ref: Long, pins: List<EarthSun.City>, cities: Int, modifier: Modifier,
                        onTap: (x: Double, y: Double, w: Double, h: Double, radius: Double) -> Unit) {
    val mask: ImageBitmap = remember(sun) {
        val w = 360; val h = 180
        val a = EarthSun.nightMask(w, h, sun)
        source.image(IntArray(a.size) { a[it] shl 24 }, w, h)
    }
    val measurer = rememberTextMeasurer()
    val style = TextStyle(color = Color.White, fontSize = 10.sp)
    val radius = with(LocalDensity.current) { 22.dp.toPx() }.toDouble()
    val tap by rememberUpdatedState(onTap)
    Canvas(
        modifier.fillMaxWidth().aspectRatio(2f).clip(RoundedCornerShape(8.dp))
            .pointerInput(Unit) {
                detectTapGestures { o -> tap(o.x.toDouble(), o.y.toDouble(), size.width.toDouble(), size.height.toDouble(), radius) }
            }
            .semantics { contentDescription = "World map, day and night: $cities cities to pick, ${pins.size} pinned" }.testTag(EarthTags.MAP),
    ) {
        val w = size.width; val h = size.height
        val dst = IntSize(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1))
        if (day != null) drawImage(day, dstOffset = IntOffset.Zero, dstSize = dst, filterQuality = FilterQuality.Medium) else drawRect(OCEAN)
        drawIntoCanvas { c ->
            c.saveLayer(Rect(0f, 0f, w, h), Paint())
            if (night != null) drawImage(night, dstOffset = IntOffset.Zero, dstSize = dst, filterQuality = FilterQuality.Medium) else drawRect(NIGHT)
            drawImage(mask, dstOffset = IntOffset.Zero, dstSize = dst, blendMode = BlendMode.DstIn, filterQuality = FilterQuality.High)
            c.restore()
        }
        val (sx, sy) = EarthSun.toMap(sun.lat, sun.lon, w.toDouble(), h.toDouble())
        drawCircle(SUN, radius = 6.dp.toPx(), center = Offset(sx.toFloat(), sy.toFloat()))
        drawCircle(SUN.copy(alpha = 0.35f), radius = 11.dp.toPx(), center = Offset(sx.toFloat(), sy.toFloat()))
        pins.forEach { c ->
            val (x, y) = EarthSun.toMap(c.lat, c.lon, w.toDouble(), h.toDouble())
            pin(measurer, Offset(x.toFloat(), y.toFloat()), pinLabel(c, ref), style)
        }
    }
}

/** The globe: GPU shader when available, else the CPU image; the atmosphere rim and the pins are drawn over either. */
@Composable
private fun EarthGlobe(source: EarthSource, text: WorldText, day: ImageBitmap?, night: ImageBitmap?, sun: EarthSun.Point, ref: Long, pins: List<EarthSun.City>, startYaw: Double, startPitch: Double, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    var savedYaw by rememberSaveable { mutableStateOf(startYaw.toFloat()) }
    var savedPitch by rememberSaveable { mutableStateOf(startPitch.toFloat()) }
    val yaw = remember { Animatable(savedYaw) }
    val pitch = remember { Animatable(savedPitch) }
    var spin by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(spin) {
        // optional slow auto-rotate: 6° a second the way the Earth turns (the surface moves west to east, left to right, so
        // the longitude at the centre falls)
        var last = 0L
        while (spin) {
            val t = withFrameNanos { it }
            if (last != 0L && !yaw.isRunning) yaw.snapTo(yaw.value - (t - last) / 1e9f * 6f)
            last = t
        }
        savedYaw = yaw.value
    }
    val gpu: GlobeBrush? = remember(day, night) { if (day == null || night == null) null else source.globe(day, night) }
    // the CPU path: a small image, made again when the view or the minute changes
    val cpuDay = remember(day, gpu) { if (gpu == null && day != null) source.pixels(day, 512, 256) else null }
    val cpuNight = remember(night, gpu) { if (gpu == null && night != null) source.pixels(night, 512, 256) else null }
    var cpuImage by remember { mutableStateOf<ImageBitmap?>(null) }
    val viewKey = Triple((yaw.value * 2f).roundToInt(), (pitch.value * 2f).roundToInt(), sun)
    if (gpu == null && cpuDay != null && cpuNight != null) LaunchedEffect(viewKey) {
        val n = 240
        val px = withContext(Dispatchers.Default) {
            EarthSun.renderGlobe(n, cpuDay, 512, 256, cpuNight, 512, 256, yaw.value.toDouble(), pitch.value.toDouble(), sun)
        }
        cpuImage = source.image(px, n, n)
    }
    val measurer = rememberTextMeasurer()
    val style = TextStyle(color = Color.White, fontSize = 10.sp)
    val sunV = remember(sun) { EarthSun.vector(sun.lat, sun.lon) }
    Column(modifier.fillMaxWidth()) {
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(1f)
                .pointerInput(Unit) {
                    val tracker = VelocityTracker()
                    detectDragGestures(
                        onDragStart = { tracker.resetTracking(); scope.launch { yaw.stop() } },
                        onDragEnd = {
                            val v = tracker.calculateVelocity()
                            val k = 180f / (size.width.coerceAtLeast(1))
                            scope.launch { yaw.animateDecay(-v.x * k, exponentialDecay(frictionMultiplier = 1.2f)); savedYaw = yaw.value }
                            savedPitch = pitch.value
                        },
                    ) { change, drag ->
                        tracker.addPosition(change.uptimeMillis, change.position)
                        val k = 180f / (size.width.coerceAtLeast(1))
                        scope.launch {
                            yaw.snapTo(yaw.value - drag.x * k)
                            pitch.snapTo(EarthSun.clampPitch((pitch.value + drag.y * k).toDouble()).toFloat())
                        }
                    }
                }
                .semantics { contentDescription = "Globe, day and night" }.testTag(EarthTags.GLOBE),
        ) {
            val r = size.minDimension / 2f * 0.86f
            val c = Offset(size.width / 2f, size.height / 2f)
            // the atmosphere: a thin blue glow just outside the disc
            drawCircle(
                Brush.radialGradient(
                    0f to Color.Transparent, 0.90f to Color.Transparent, 0.925f to Color(0xCC6FA8FF), 1f to Color.Transparent,
                    center = c, radius = r * 1.08f,
                ),
                radius = r * 1.08f, center = c,
            )
            if (gpu != null) {
                drawCircle(gpu.brush(c, r, yaw.value, pitch.value, sunV), radius = r, center = c)
            } else {
                val img = cpuImage
                if (img != null) drawImage(img, dstOffset = IntOffset((c.x - r).toInt(), (c.y - r).toInt()), dstSize = IntSize((2 * r).toInt(), (2 * r).toInt()),
                    filterQuality = FilterQuality.Medium)
                else drawCircle(OCEAN, radius = r, center = c)
            }
            pins.forEach { p ->
                val v = EarthSun.project(p.lat, p.lon, yaw.value.toDouble(), pitch.value.toDouble())
                if (v[2] > 0.05) pin(measurer, Offset(c.x + (v[0] * r).toFloat(), c.y - (v[1] * r).toFloat()), pinLabel(p, ref), style)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = spin, onClick = { spin = !spin }, label = { Text(text.autoRotate) },
                modifier = Modifier.testTag(EarthTags.SPIN))
        }
    }
}
