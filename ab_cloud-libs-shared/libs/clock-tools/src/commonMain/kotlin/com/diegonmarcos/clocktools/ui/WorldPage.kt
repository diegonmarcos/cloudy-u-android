@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.diegonmarcos.clocktools.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.clocktools.ClockCatalogue
import com.diegonmarcos.clocktools.ClockData
import com.diegonmarcos.clocktools.ClockLogic
import com.diegonmarcos.clocktools.ClockStore
import com.diegonmarcos.clocktools.WorldTable
import com.diegonmarcos.clocktools.dateAt
import com.diegonmarcos.clocktools.localAt
import com.diegonmarcos.clocktools.startOfDayMs
import kotlinx.datetime.TimeZone

/*
 * The World clock (#768, #1377, #1423) as a time converter (#1667): a reference time that is live, or any date and time
 * picked in the default city (Now returns to live); the default city first in the table, changed from its own row or set
 * from any other row; and under every row a 00-24 h day bar over the same instants (WorldTable), so a vertical line at the
 * reference crosses each bar at that city's local hour. Everything else of the old page stays: the live seconds, the date
 * and zone line, the map (when the host draws one), the per-city day shift / offset / UTC / day-night line, move up / down,
 * remove, and Add city.
 */

/** The page's words, from the lib's res/values on both targets. [sun] takes the rise and the set as %1$s and %2$s. */
class WorldText(
    val reference: String, val live: String, val now: String, val tomorrow: String, val yesterday: String, val defaultCity: String,
    val addCity: String, val changeDefault: String, val searchCity: String, val ok: String, val cancel: String, val pickTime: String,
    val polarDay: String, val polarNight: String, val sunEstimated: String, val sun: String,
    val mapTitle: String, val mapHint: String, val added: String, val removed: String, val already: String,
    val globeTitle: String, val globeHint: String, val autoRotate: String,
) {
    companion object {
        /** By resource name, for a target with no R (the browser's string table). */
        fun of(s: (String) -> String) = WorldText(
            reference = s("clock_reference"), live = s("clock_live"), now = s("clock_now"), tomorrow = s("clock_tomorrow"),
            yesterday = s("clock_yesterday"), defaultCity = s("clock_default_city"), addCity = s("clock_add_city"),
            changeDefault = s("clock_change_default"), searchCity = s("clock_search_city"), ok = s("clock_ok"), cancel = s("clock_cancel"),
            pickTime = s("clock_pick_time"), polarDay = s("clock_polar_day"), polarNight = s("clock_polar_night"),
            sunEstimated = s("clock_sun_estimated"), sun = s("clock_sun"), mapTitle = s("clock_earth_map_title"),
            mapHint = s("clock_earth_map_hint"), added = s("clock_earth_added"), removed = s("clock_earth_removed"),
            already = s("clock_earth_already"), globeTitle = s("clock_earth_globe_title"), globeHint = s("clock_earth_globe_hint"),
            autoRotate = s("clock_earth_auto_rotate"),
        )
    }
}

/** #2490 what the World clock page needs from the platform under it: its store, its time, its data and the host app's map. */
interface WorldHost {
    val text: WorldText
    val defaultZones: List<String>
    val earth: EarthSource

    /** The stored document, recomposed on every write. */
    @Composable
    fun data(): ClockData

    /** The time now, ticking each second. */
    @Composable
    fun now(): Long

    fun deviceZone(): String
    fun setZones(zones: List<String>)
    fun setHome(zone: String)

    /** The city catalogue; null while it is not there yet. */
    suspend fun catalogue(): ClockCatalogue?

    /** #1423 an optional world map above the table (Cloud Calc's): a tap toggles a zone. */
    val map: (@Composable (zones: List<String>, now: Long, onToggle: (String) -> Unit) -> Unit)? get() = null
}

@Composable
fun WorldClockPage(host: WorldHost, modifier: Modifier = Modifier) {
    val text = host.text
    val d = host.data()
    val live = host.now()
    // #1667 null = live; else the instant picked. Saved across rotation, never stored: the converter is a view.
    var picked by rememberSaveable { mutableStateOf<Long?>(null) }
    val ref = picked ?: live
    val device = host.deviceZone()
    val home = ClockStore.home(d, device)
    val homeZone = WorldTable.zoneOrNull(home) ?: WorldTable.zoneOrNull(device) ?: TimeZone.UTC
    val zones = d.zones ?: host.defaultZones
    val cat = rememberLoaded("places") { host.catalogue() }
    // #2034 the bundled zone table (zone.tab): the map and globe pin a zone there when the host has no place for it, so the
    // row's sunrise / sunset come from the same point; the 06-18 h estimate is left for a zone neither knows.
    val zoneTable = rememberLoaded("clock-zone-coords") { host.earth.zones().takeIf { it.isNotEmpty() } } ?: emptyMap()
    // Recomputed once a minute while live (the day bars move by minutes), at once when anything else changes.
    val rows = remember(home, zones, ref / ClockLogic.MINUTE_MS, cat, zoneTable) {
        WorldTable.rows(home, zones, ref, coords = { z -> WorldTable.coords(z, { cat?.at(it)?.let { p -> WorldTable.LatLon(p.lat, p.lon) } }, zoneTable) })
    }
    var adding by rememberSaveable { mutableStateOf(false) }
    var editingHome by rememberSaveable { mutableStateOf(false) }
    var pickDate by rememberSaveable { mutableStateOf(false) }
    var pickTime by rememberSaveable { mutableStateOf(false) }
    fun setZones(z: List<String>) { host.setZones(z) }

    LazyColumn(modifier.fillMaxSize().testTag(ClockTags.WORLD), contentPadding = PaddingValues(ClockMetrics.gutter)) {
        item {
            val t = localAt(ref, homeZone)
            // #1970 an analog dial of the default city beside its digital time, as the other clock pages' dials
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ClockMetrics.gutter)) {
                AnalogDial(ref, homeZone, Modifier.size(112.dp).testTag(ClockTags.WORLD_DIAL))
                Column {
                    Text(if (picked == null) hhmmssText(t) else hhmmText(t), style = MaterialTheme.typography.displayMedium, fontFamily = FontFamily.Monospace)
                    Text(dayText(t) + "  ·  " + homeZone.id, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // The converter: the reference time is live, or a date and time in the default city.
            Row(Modifier.fillMaxWidth().padding(top = ClockMetrics.gap), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ClockMetrics.small)) {
                Text(text.reference, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                AssistChip(onClick = { pickDate = true }, label = { Text(dayText(t)) }, modifier = Modifier.testTag(ClockTags.REF_DATE))
                AssistChip(onClick = { pickTime = true }, label = { Text(hhmmText(t)) }, modifier = Modifier.testTag(ClockTags.REF_TIME))
                TextButton(onClick = { picked = null }, enabled = picked != null, modifier = Modifier.testTag(ClockTags.REF_NOW)) {
                    Text(if (picked == null) text.live else text.now)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = ClockMetrics.gap))
            host.map?.let { map ->
                // #1423 the host's world map: a tap adds or removes the nearest city.
                map(zones, ref, { z -> setZones(if (z in zones) zones - z else zones + z) })
                HorizontalDivider(Modifier.padding(vertical = ClockMetrics.gap))
            }
        }
        items(rows, key = { it.zone }) { row ->
            val z = WorldTable.zoneOrNull(row.zone) ?: return@items
            val i = zones.indexOf(row.zone)
            Column(Modifier.fillMaxWidth().padding(vertical = ClockMetrics.small).testTag(ClockTags.row(row.zone))) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text((if (row.isDefault) "★ " else "") + ClockLogic.city(row.zone), style = MaterialTheme.typography.titleMedium)
                        val shift = when (ClockLogic.dayShift(z, homeZone, ref)) {
                            1 -> text.tomorrow + ", "
                            -1 -> text.yesterday + ", "
                            else -> ""
                        }
                        // #1377 the city's UTC offset and whether it is day or night there (#1667: from the sun when its coordinates are known).
                        val day = row.bar.spans.firstOrNull { row.bar.reference >= it.from && row.bar.reference <= it.to }?.day
                            ?: ClockLogic.isDay(z, ref)
                        val sky = if (day) "☀ day" else "☾ night"
                        val head = if (row.isDefault) text.defaultCity else ClockLogic.offsetText(z, homeZone, ref)
                        Text(shift + head + "  ·  " + ClockLogic.utcText(z, ref) + "  ·  " + sky,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(hhmmText(localAt(ref, z)), style = MaterialTheme.typography.headlineMedium)
                    if (row.isDefault) {
                        TextButton(onClick = { editingHome = true }, modifier = Modifier.testTag(ClockTags.EDIT_DEFAULT)) { Text("✎") }
                    } else {
                        TextButton(onClick = {
                            // The old default city stays in the table.
                            if (home !in zones) setZones(listOf(home) + zones)
                            host.setHome(row.zone)
                        }, modifier = Modifier.testTag(ClockTags.setDefault(row.zone))) { Text("☆") }
                    }
                    TextButton(onClick = { if (i > 0) setZones(zones.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0) { Text("↑") }
                    TextButton(onClick = { if (i in 0 until zones.size - 1) setZones(zones.toMutableList().apply { add(i + 1, removeAt(i)) }) }, enabled = i in 0 until zones.size - 1) { Text("↓") }
                    TextButton(onClick = { setZones(zones - row.zone) }, enabled = i >= 0) { Text("✕") }
                }
                DayBar(row.bar, Modifier.testTag(ClockTags.bar(row.zone)))
                Text(barCaption(text, row.bar), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            OutlinedButton(onClick = { adding = true }, Modifier.padding(top = ClockMetrics.gap).testTag(ClockTags.ADD_CITY)) {
                Text(text.addCity)
            }
        }
        // #2034 under the list: the 2D day/night map (tap a city to add it, a pin to remove it) and the 3D globe; they write the
        // same zone list as the rows above
        item(key = "earth") { WorldEarth(zones, home, ref, cat, text, host.earth, onZones = { setZones(it) }) }
    }
    if (adding) ZonePicker(cat, text.addCity, text.cancel, text.searchCity, onDismiss = { adding = false }) { id ->
        adding = false
        if (id !in zones) setZones(zones + id)
    }
    if (editingHome) ZonePicker(cat, text.changeDefault, text.cancel, text.searchCity, onDismiss = { editingHome = false }) { id ->
        editingHome = false
        host.setHome(id)
    }
    if (pickDate) {
        val zoneNow = localAt(ref, homeZone)
        val state = rememberDatePickerState(initialSelectedDateMillis = startOfDayMs(zoneNow.date, TimeZone.UTC))
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickDate = false
                    state.selectedDateMillis?.let { ms ->
                        val date = dateAt(ms, TimeZone.UTC)
                        picked = WorldTable.reference(homeZone, date, zoneNow.hour * 60 + zoneNow.minute)
                    }
                }) { Text(text.ok) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(text.cancel) } },
        ) { DatePicker(state) }
    }
    if (pickTime) {
        val zoneNow = localAt(ref, homeZone)
        val state = rememberTimePickerState(zoneNow.hour, zoneNow.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text(text.pickTime) },
            text = { TimeInput(state) },
            confirmButton = {
                TextButton(onClick = {
                    pickTime = false
                    picked = WorldTable.reference(homeZone, zoneNow.date, state.hour * 60 + state.minute)
                }) { Text(text.ok) }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text(text.cancel) } },
        )
    }
}

private fun barCaption(text: WorldText, b: WorldTable.Bar): String {
    val start = WorldTable.hhmm(b.startMinute)
    val sun = when (b.sky) {
        WorldTable.Sky.POLAR_DAY -> text.polarDay
        WorldTable.Sky.POLAR_NIGHT -> text.polarNight
        WorldTable.Sky.ESTIMATED -> text.sunEstimated
        WorldTable.Sky.TIMES -> text.sun.replace("%1\$s", WorldTable.hhmm(b.rise ?: 0)).replace("%2\$s", WorldTable.hhmm(b.set ?: 0))
    }
    return "$start →  ·  $sun"
}

/**
 * #1667 one city's day bar: daylight and night over the shared window, a tick at the city's local 00 / 06 / 12 / 18 h and
 * a line at the reference instant. Drawn on a Canvas: every value comes from WorldTable.Bar, so nothing here can throw.
 */
@Composable
fun DayBar(bar: WorldTable.Bar, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val dayC = Color(0xFFF6C453)
    val nightC = cs.surfaceVariant
    val tick = cs.outline
    val ref = cs.error
    val label = cs.onSurfaceVariant
    Box(modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Canvas(Modifier.fillMaxWidth().height(ClockMetrics.dayBar).semantics { contentDescription = "Day bar" }) {
            val w = size.width
            val h = size.height
            bar.spans.forEach { s ->
                drawRect(if (s.day) dayC else nightC, topLeft = Offset((s.from * w).toFloat(), 0f), size = Size(((s.to - s.from) * w).toFloat().coerceAtLeast(0f), h))
            }
            bar.marks.forEach { m ->
                val x = (m.at * w).toFloat()
                drawLine(tick, Offset(x, if (m.hour == 0) 0f else h * 0.5f), Offset(x, h), strokeWidth = if (m.hour == 0) 2f else 1f)
            }
            val x = (bar.reference * w).toFloat()
            drawLine(ref, Offset(x, 0f), Offset(x, h), strokeWidth = 3f)
        }
    }
    Row(Modifier.fillMaxWidth()) {
        // The bar's own local hour labels, placed by weight between the marks.
        var last = 0.0
        bar.marks.forEach { m ->
            if (m.at - last > 0.0001) Box(Modifier.weight((m.at - last).toFloat()))
            Text(m.hour.toString().padStart(2, '0'), fontSize = 9.sp, color = label)
            last = m.at
        }
        if (1.0 - last > 0.0001) Box(Modifier.weight((1.0 - last).toFloat()))
    }
}

@Composable
internal fun ZonePicker(cat: ClockCatalogue?, title: String, cancel: String, searchHint: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    // A zone the device's tzdata does not know is not offered.
    val known = remember { TimeZone.availableZoneIds }
    val cities = remember(query, cat) { cat?.search(query)?.filter { it.zone in known }?.take(200) ?: emptyList() }
    val zones = remember(query, cat) {
        (cat ?: ClockCatalogue(emptyList(), known.filter { it.contains('/') }.sorted()) { it }).searchZones(query).filter { it in known }.take(200)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(cancel) } },
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(searchHint) })
                LazyColumn(Modifier.height(ClockMetrics.plotHeight).testTag(CITY_LIST_TAG)) {
                    items(cities, key = { "c:" + it.subtitle + it.name + it.zone }) { c ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(c.zone) }.padding(vertical = ClockMetrics.small)) {
                            Text((if (c.capital) "★ " else "") + c.name + "  ·  " + c.subtitle)
                            Text(c.zone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (cities.isNotEmpty()) item { HorizontalDivider(Modifier.padding(vertical = ClockMetrics.small)) }
                    items(zones, key = { "z:$it" }) { id ->
                        Text(ClockLogic.city(id) + "  ·  " + id, Modifier.fillMaxWidth().clickable { onPick(id) }.padding(vertical = ClockMetrics.gap))
                    }
                }
            }
        },
    )
}

const val CITY_LIST_TAG = "clock_city_list"
