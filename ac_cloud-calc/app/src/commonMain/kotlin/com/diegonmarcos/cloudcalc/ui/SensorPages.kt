@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.measure.Bands
import com.diegonmarcos.cloudcalc.measure.Baseline
import com.diegonmarcos.cloudcalc.measure.Cadence
import com.diegonmarcos.cloudcalc.measure.Formulas
import com.diegonmarcos.cloudcalc.measure.Sensors
import com.diegonmarcos.cloudcalc.measure.Units
import com.diegonmarcos.cloudcalc.measure.Vibration
import com.diegonmarcos.cloudcalc.num.fmt
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetString
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// #1377 Measure > Sensors, drawn by both targets over build.json::sensors: the group cards, the device's own list, compass, vibration and metal.

/** The tag each Sensors page puts on its root, so the browser walk sees the page and not a listing. */
internal const val SENSOR_PAGE = "sensor_page"

/** One sensor the device itself reports, described by its host. */
data class DeviceSensor(val key: String, val name: String, val androidType: Int, val details: String)

/** What the Sensors pages need of the device: what it has, what it may be asked, and live values. */
interface SensorHost {
    val catalog: Sensors.Catalog

    fun present(d: Sensors.Decl): Boolean

    /** Whether each sensor may be read now; re-read when a grant changes. */
    @Composable fun rememberGrants(): (Sensors.Decl) -> Boolean

    /** The tap on Allow: the only place a permission is asked for. */
    fun allow(d: Sensors.Decl)
    val allowText: String

    /** Raw values of [d] (before its raw scale) until the returned function is called. */
    fun listen(d: Sensors.Decl, onValues: (DoubleArray) -> Unit): () -> Unit

    fun all(): List<DeviceSensor>

    /** The wall-clock time now, as the device writes it. */
    fun timeText(): String
}

private fun spec(mode: Declarations.Mode): JsonObject = Json.parseToJsonElement(mode.spec).jsonObject
private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

/** As Sensors.format writes a reading. */
private fun sensorNumber(v: Double, decimals: Int): String = "%.${maxOf(decimals, 0)}f".fmt(v)

private fun show(v: Double, decimals: Int): String = if (v.isNaN()) "—" else sensorNumber(v, decimals)

/** Feeds the newest values of [d] into [latest] while [active]; it draws nothing. */
@Composable
private fun SensorFeed(host: SensorHost, d: Sensors.Decl, active: Boolean, latest: SnapshotStateMap<String, DoubleArray>) {
    DisposableEffect(d.id, active) {
        val stop: () -> Unit = if (active) host.listen(d) { latest[d.id] = it } else ({})
        onDispose { stop() }
    }
}

// ── the sensor groups: one card per declared sensor ───────────────────────────────────────────────

@Composable
fun SensorGroupPage(mode: Declarations.Mode, host: SensorHost) {
    val cat = host.catalog
    val group = remember(mode.id) { spec(mode).text("group") }
    val sensors = remember(group) { cat.inGroup(group) }
    val latest = remember(mode.id) { mutableStateMapOf<String, DoubleArray>() }
    val isGranted = host.rememberGrants()
    // Every sensor of the group is fed from here, not from its card, so a card scrolled out of view still keeps its derived neighbours current.
    sensors.forEach { d -> SensorFeed(host, d, host.present(d) && isGranted(d), latest) }
    // A derived value may need a sensor of another group (never fed otherwise).
    val outside = remember(group) {
        sensors.flatMap { s -> s.derived.flatMap { it.needs } }.distinct().filter { id -> sensors.none { it.id == id } }.mapNotNull { cat.sensor(it) }
    }
    outside.forEach { d -> SensorFeed(host, d, host.present(d) && isGranted(d), latest) }
    LazyColumn(
        Modifier.fillMaxSize().probed(SENSOR_PAGE),
        contentPadding = PaddingValues(CalcMetrics.gutter),
        verticalArrangement = Arrangement.spacedBy(CalcMetrics.gap),
    ) {
        items(sensors, key = { it.id }) { d -> SensorCard(host, d, cat, latest, isGranted(d)) }
    }
}

@Composable
private fun SensorCard(host: SensorHost, d: Sensors.Decl, cat: Sensors.Catalog, latest: SnapshotStateMap<String, DoubleArray>, granted: Boolean) {
    val present = remember(d.id) { host.present(d) }
    var asked by remember(d.id) { mutableStateOf(false) }
    var unit by rememberSaveable(d.id) { mutableStateOf(d.unit) }
    Card(Modifier.fillMaxWidth().testTag(SensorTags.card(d.id))) {
        Column(Modifier.padding(CalcMetrics.gutter), verticalArrangement = Arrangement.spacedBy(CalcMetrics.small)) {
            Text(d.label, style = MaterialTheme.typography.titleSmall)
            when {
                !present -> Text(fleetString("sensor_absent"), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag(SensorTags.absent(d.id)))
                !granted -> {
                    Text(fleetString(if (asked) "sensor_denied" else "sensor_perm_why"))
                    OutlinedButton(onClick = { asked = true; host.allow(d) }, modifier = Modifier.testTag(SensorTags.allow(d.id))) {
                        Text(host.allowText)
                    }
                }
                else -> {
                    if (d.units.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.small)) {
                        d.units.forEach { u -> FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) }) }
                    }
                    Readings(host, d, cat, unit, latest)
                }
            }
        }
    }
}

@Composable
private fun Readings(host: SensorHost, d: Sensors.Decl, cat: Sensors.Catalog, unit: String, latest: SnapshotStateMap<String, DoubleArray>) {
    val raw = latest[d.id]
    if (raw == null) {
        Text(fleetString("sensor_waiting"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val v = d.scaled(raw)
    fun axis(i: Int): String {
        val x = v[i]
        if (x.isNaN()) return "—"
        val u = d.unitOfAxis(i)
        val onChosen = u == d.unit && unit != d.unit
        val shown = if (onChosen) Units.convert(cat.conversions, x, u, unit) ?: x else x
        val label = if (onChosen) unit else u
        return sensorNumber(shown, d.decimalsOfAxis(i)) + if (label.isEmpty()) "" else " $label"
    }
    when (d.display) {
        "scalar" -> {
            val none = v.isEmpty() || v[0].isNaN()
            Text(
                if (none) fleetString("sensor_not_reported") else axis(0),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.testTag(SensorTags.value(d.id)),
            )
        }
        "state" -> Text(show(v.firstOrNull() ?: Double.NaN, 0), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag(SensorTags.value(d.id)))
        "vector", "rotation", "gnss" -> d.axes.forEachIndexed { i, a -> if (i < v.size) Fact(a, axis(i)) }
        "event" -> EventReadout(d, raw)
        "trigger" -> TriggerReadout(host, raw)
        "presence" -> Text(
            fleetString(if ((v.firstOrNull() ?: 0.0) > 0.5) "sensor_nfc_on" else "sensor_nfc_off"),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.testTag(SensorTags.value(d.id)),
        )
    }
    d.derived.forEach { dv -> DerivedRow(host, dv, v, cat, latest) }
}

@Composable
private fun DerivedRow(host: SensorHost, dv: Sensors.Derived, own: DoubleArray, cat: Sensors.Catalog, latest: SnapshotStateMap<String, DoubleArray>) {
    val lacking = dv.needs.firstOrNull { id -> cat.sensor(id)?.let { !host.present(it) } ?: true }
    if (lacking != null) {
        Fact(dv.label, fleetString("sensor_needs").fleetFormat(cat.sensor(lacking)?.label ?: lacking))
        return
    }
    val r = Sensors.derive(cat, dv, own) { id -> latest[id]?.let { raw -> cat.sensor(id)?.scaled(raw) } }
    val words = r?.words
    val text = when {
        r == null -> "—"
        words != null && dv.unit.isEmpty() -> words
        else -> sensorNumber(r.number, dv.decimals) + (if (dv.unit.isEmpty()) "" else " ${dv.unit}") + (words?.let { " · $it" } ?: "")
    }
    Fact(dv.label, text)
}

@Composable
private fun EventReadout(d: Sensors.Decl, raw: DoubleArray) {
    var count by remember(d.id) { mutableIntStateOf(0) }
    val times = remember(d.id) { mutableStateListOf<Long>() }
    var now by remember(d.id) { mutableStateOf(FleetClock.nowMs()) }
    LaunchedEffect(raw) {
        count++
        times.add(FleetClock.nowMs())
        while (times.size > 60) times.removeAt(0)
    }
    LaunchedEffect(d.id) { while (true) { now = FleetClock.nowMs(); delay(1000) } }
    Text(count.toString(), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag(SensorTags.value(d.id)))
    Fact(fleetString("sensor_events_since"), count.toString())
    Cadence.perMinute(times.toList(), now)?.let { Fact(fleetString("sensor_cadence"), fleetString("sensor_cadence_value").fleetFormat(it)) }
}

@Composable
private fun TriggerReadout(host: SensorHost, raw: DoubleArray) {
    var count by remember { mutableIntStateOf(0) }
    var last by remember { mutableStateOf("") }
    LaunchedEffect(raw) {
        count++
        last = host.timeText()
    }
    Fact(fleetString("sensor_events_since"), count.toString())
    Fact(fleetString("sensor_last"), last)
}

// ── All sensors: SensorManager's own list ─────────────────────────────────────────────────────────

@Composable
fun SensorAllPage(host: SensorHost) {
    val cat = host.catalog
    val list = remember { host.all() }
    if (list.isEmpty()) {
        Text(fleetString("sensor_all_none"), Modifier.padding(CalcMetrics.gutter).probed(SENSOR_PAGE))
        return
    }
    Column(Modifier.fillMaxSize().probed(SENSOR_PAGE)) {
        Text(fleetString("sensor_all_count").fleetFormat(list.size), Modifier.padding(CalcMetrics.gutter), style = MaterialTheme.typography.titleSmall)
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().testTag(SensorTags.ALL_LIST),
            contentPadding = PaddingValues(horizontal = CalcMetrics.gutter, vertical = CalcMetrics.small),
            verticalArrangement = Arrangement.spacedBy(CalcMetrics.gap),
        ) {
            items(list, key = { it.key }) { s ->
                val known = cat.sensors.firstOrNull { it.source == "sensor" && it.androidType == s.androidType }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(CalcMetrics.gutter), verticalArrangement = Arrangement.spacedBy(CalcMetrics.hairline)) {
                        Text(s.name, style = MaterialTheme.typography.titleSmall)
                        Text(s.details, style = MaterialTheme.typography.bodySmall)
                        Text(
                            known?.let { fleetString("sensor_all_in").fleetFormat(it.group) } ?: fleetString("sensor_all_vendor"),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

// ── tools ─────────────────────────────────────────────────────────────────────────────────────────

@Composable
fun SensorCompassPage(mode: Declarations.Mode, host: SensorHost) {
    val cat = host.catalog
    val spec = remember(mode.id) { spec(mode) }
    val gravity = cat.sensor(spec.text("gravity"))?.takeIf { host.present(it) }
        ?: cat.sensor(spec.text("accelerometer"))?.takeIf { host.present(it) }
    val field = cat.sensor(spec.text("field"))?.takeIf { host.present(it) }
    if (gravity == null || field == null) {
        Text(fleetString("compass_missing"), Modifier.padding(CalcMetrics.gutter).probed(SENSOR_PAGE), color = MaterialTheme.colorScheme.error)
        return
    }
    val latest = remember(mode.id) { mutableStateMapOf<String, DoubleArray>() }
    SensorFeed(host, gravity, true, latest)
    SensorFeed(host, field, true, latest)
    val g = latest[gravity.id]
    val m = latest[field.id]
    val heading = if (g != null && m != null && g.size >= 3 && m.size >= 3) Formulas.heading(g[0], g[1], g[2], m[0], m[1], m[2]) else null
    Column(Modifier.fillMaxSize().probed(SENSOR_PAGE).verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter), verticalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
        Text(
            heading?.let { "%.0f° %s".fmt(it, Bands.label(cat.bands[spec.text("band")].orEmpty(), it).orEmpty()) } ?: fleetString("compass_waiting"),
            style = MaterialTheme.typography.displaySmall, modifier = Modifier.testTag(SensorTags.COMPASS_HEADING),
        )
        val ink = MaterialTheme.colorScheme.onSurface
        val north = MaterialTheme.colorScheme.error
        Canvas(Modifier.fillMaxWidth().height(CalcMetrics.plotHeight)) {
            val c = Offset(size.width / 2, size.height / 2)
            val r = size.minDimension / 2.2f
            drawCircle(ink, r, c, style = Stroke(CalcMetrics.hairline.toPx()))
            if (heading != null) rotate(-heading.toFloat(), c) {
                drawLine(north, c, Offset(c.x, c.y - r), strokeWidth = CalcMetrics.stroke.toPx() * 2)
                drawLine(ink, c, Offset(c.x, c.y + r), strokeWidth = CalcMetrics.stroke.toPx())
            }
        }
        if (m != null) Fact(fleetString("compass_field"), "%.1f µT".fmt(Formulas.norm(field.scaled(m))))
        Text(fleetString("compass_hint"), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun SensorSeismoPage(mode: Declarations.Mode, host: SensorHost) {
    val cat = host.catalog
    val spec = remember(mode.id) { spec(mode) }
    val d = cat.sensor(spec.text("sensor"))?.takeIf { host.present(it) }
    if (d == null) {
        Text(fleetString("seismo_missing"), Modifier.padding(CalcMetrics.gutter).probed(SENSOR_PAGE), color = MaterialTheme.colorScheme.error)
        return
    }
    val winSize = spec.text("window").toInt()
    val latest = remember(mode.id) { mutableStateMapOf<String, DoubleArray>() }
    SensorFeed(host, d, true, latest)
    val window = remember(mode.id) { Vibration.Window(winSize) }
    var stats by remember(mode.id) { mutableStateOf<Vibration.Stats?>(null) }
    val trace = remember(mode.id) { mutableStateListOf<Float>() }
    val raw = latest[d.id]
    LaunchedEffect(raw) {
        if (raw == null) return@LaunchedEffect
        val mag = Formulas.norm(d.scaled(raw))
        window.add(mag)
        val st = window.stats()
        stats = st
        if (st != null) trace.add((mag - st.mean).toFloat())
        while (trace.size > winSize) trace.removeAt(0)
    }
    Column(Modifier.fillMaxSize().probed(SENSOR_PAGE).verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter), verticalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
        val st = stats
        Text(
            st?.let { Bands.label(cat.bands[spec.text("band")].orEmpty(), it.rms).orEmpty() } ?: fleetString("sensor_waiting"),
            style = MaterialTheme.typography.displaySmall,
        )
        if (st != null) {
            Fact(fleetString("seismo_rms"), "%.3f m/s²".fmt(st.rms))
            Fact(fleetString("seismo_peak"), "%.3f m/s²  (%.1f mg)".fmt(st.peak, st.peak / Formulas.STANDARD_GRAVITY * 1000))
            LinearProgressIndicator(progress = { (st.rms / 3.0).coerceIn(0.0, 1.0).toFloat() }, modifier = Modifier.fillMaxWidth().testTag(SensorTags.SEISMO_RMS))
        }
        val line = MaterialTheme.colorScheme.primary
        Canvas(Modifier.fillMaxWidth().height(CalcMetrics.spectrumHeight)) {
            if (trace.size < 2) return@Canvas
            val peak = trace.maxOf { abs(it) }.coerceAtLeast(0.05f)
            val path = Path()
            trace.forEachIndexed { i, y ->
                val px = i * size.width / (winSize - 1)
                val py = size.height / 2 - y / peak * size.height / 2
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(path, line, style = Stroke(CalcMetrics.stroke.toPx()))
        }
        OutlinedButton(onClick = { window.clear(); trace.clear(); stats = null }) { Text(fleetString("seismo_reset")) }
        Text(fleetString("seismo_hint"), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun SensorMetalPage(mode: Declarations.Mode, host: SensorHost) {
    val cat = host.catalog
    val spec = remember(mode.id) { spec(mode) }
    val d = cat.sensor(spec.text("sensor"))?.takeIf { host.present(it) }
    if (d == null) {
        Text(fleetString("metal_missing"), Modifier.padding(CalcMetrics.gutter).probed(SENSOR_PAGE), color = MaterialTheme.colorScheme.error)
        return
    }
    val latest = remember(mode.id) { mutableStateMapOf<String, DoubleArray>() }
    SensorFeed(host, d, true, latest)
    val need = spec.text("baseline_samples").toInt()
    val baseline = remember(mode.id) { Baseline(need) }
    var seen by remember(mode.id) { mutableIntStateOf(0) }
    val raw = latest[d.id]
    val now = raw?.let { Formulas.norm(d.scaled(it)) }
    LaunchedEffect(raw) {
        if (now != null && !baseline.ready) { baseline.add(now); seen = minOf(seen + 1, need) }
    }
    Column(Modifier.fillMaxSize().probed(SENSOR_PAGE).verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter), verticalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
        val delta = now?.let { baseline.delta(it) }
        Text(
            when {
                now == null -> fleetString("sensor_waiting")
                delta == null -> fleetString("metal_calibrating").fleetFormat(seen, need)
                else -> Bands.label(cat.bands[spec.text("band")].orEmpty(), abs(delta)).orEmpty()
            },
            style = MaterialTheme.typography.headlineMedium,
        )
        if (now != null) Fact(fleetString("metal_field"), "%.1f µT".fmt(now))
        baseline.value?.let { Fact(fleetString("metal_baseline"), "%.1f µT".fmt(it)) }
        if (delta != null) {
            Fact(fleetString("metal_delta"), "%+.1f µT".fmt(delta))
            LinearProgressIndicator(progress = { (abs(delta) / 100.0).coerceIn(0.0, 1.0).toFloat() }, modifier = Modifier.fillMaxWidth().testTag(SensorTags.METAL_DELTA))
        }
        OutlinedButton(onClick = { baseline.reset(); seen = 0 }) { Text(fleetString("metal_reset")) }
    }
}
