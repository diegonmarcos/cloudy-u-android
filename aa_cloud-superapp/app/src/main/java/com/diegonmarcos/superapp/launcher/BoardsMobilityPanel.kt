package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.boards.mobility.Transit
import com.diegonmarcos.superapp.boards.mobility.TransitStore
import com.diegonmarcos.superapp.location.NavLocation
import com.diegonmarcos.superapp.notificationcenter.PlaceName
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitListRow
import com.diegonmarcos.superapp.uikit.KitSearchBar
import com.diegonmarcos.superapp.uikit.KitTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** #2017 (amendment 2) The pure part of the Mobility trip planner. */
internal object MobilityModel {
    /** [template] with {from} and {to} replaced by the URL-encoded places; null until both places are given and the template names both.
     *  #2046 a field filled from the map or the location ("Name (lat,lon)") sends its name alone. */
    fun tripUrl(template: String, from: String, to: String): String? {
        val f = forTrip(from); val t = forTrip(to)
        if (f.isEmpty() || t.isEmpty() || !template.contains("{from}") || !template.contains("{to}")) return null
        fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        return template.replace("{from}", enc(f)).replace("{to}", enc(t))
    }

    /** From and To exchanged. */
    fun swap(from: String, to: String): Pair<String, String> = to to from

    /** A fix as the From text: "lat,lon", five decimals. */
    fun place(lat: Double, lon: Double): String = String.format(Locale.US, "%.5f,%.5f", lat, lon)

    /** #2046 a located or picked place as the field shows it: "Name (lat,lon)"; the coordinates alone when there is no name. */
    fun label(name: String?, lat: Double, lon: Double): String {
        val n = name?.trim()?.takeIf { it.isNotEmpty() && !PlaceName.isCoords(it) }
        return if (n == null) place(lat, lon) else "$n (${place(lat, lon)})"
    }

    private val LABELLED = Regex("^(.+?) \\((-?\\d+\\.\\d+),(-?\\d+\\.\\d+)\\)$")

    /** #2046 what a field sends to the trip site: the name of a "Name (lat,lon)" label, else the text as typed (trimmed). */
    fun forTrip(text: String): String = LABELLED.find(text.trim())?.groupValues?.get(1)?.trim() ?: text.trim()

    /** #2046 the coordinates a field carries ("Name (lat,lon)" or "lat,lon"), null for a typed name. */
    fun coordsOf(text: String): Pair<Double, Double>? {
        val t = text.trim()
        LABELLED.find(t)?.let { m -> return m.groupValues[2].toDouble() to m.groupValues[3].toDouble() }
        val p = t.split(',')
        if (p.size != 2) return null
        val a = p[0].trim().toDoubleOrNull() ?: return null; val b = p[1].trim().toDoubleOrNull() ?: return null
        return if (a in -90.0..90.0 && b in -180.0..180.0) a to b else null
    }
}

internal object MobilityTags {
    const val FROM = "mobility:from"
    const val TO = "mobility:to"
    const val SWAP = "mobility:swap"
    const val HERE = "mobility:here"
    const val HERE_WHY = "mobility:here-why"
    const val OPEN = "mobility:open"
    const val TIMES = "mobility:times"
    fun trip(i: Int) = "mobility:trip:$i"
    /** #2046 "Pick on map" of each field, and the line that says From was filled from the current location. */
    const val PICK_FROM = "mobility:pick-from"
    const val PICK_TO = "mobility:pick-to"
    const val AUTO = "mobility:auto"
    fun mode(label: String) = "mobility:mode:$label"
}

/**
 * #2017 (amendment 2) Boards > Mobility: From and To, a swap, and use-my-location for From (Cloud Nav's fix: this app starts no
 * location fix of its own). The modes are the card's declared `rows`; a mode whose source (`value`) is empty has NO timetable
 * source and says so, it never lists a departure. The open-in action sends the trip to the declared trip site (`url`, named by
 * `note`) only on its tap. Nothing leaves the phone before that tap.
 */
@Composable
internal fun BoardMobilityBody(panel: Sections.StackPanel, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var from by rememberSaveable { mutableStateOf("") }
    var to by rememberSaveable { mutableStateOf("") }
    var hereWhy by rememberSaveable { mutableStateOf("") }
    // #2046 From auto-fills with the current position (Cloud Nav's fix) and its place name when the board opens; once.
    var autoTried by rememberSaveable { mutableStateOf(false) }
    var autoFilled by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) {
        if (autoTried || from.isNotBlank()) return@LaunchedEffect
        autoTried = true
        when (val a = withContext(Dispatchers.IO) { MobilityPlaces.locate(ctx) }) {
            is NavLocation.Answer.Ok -> {
                val n = withContext(Dispatchers.IO) { MobilityPlaces.name(ctx, a.fix.lat, a.fix.lon) }
                if (from.isBlank()) { from = MobilityModel.label(n, a.fix.lat, a.fix.lon); autoFilled = true; hereWhy = "" }
            }
            is NavLocation.Answer.Unavailable -> hereWhy = a.detail
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().testTag(MobilityTags.FROM)) {
            KitSearchBar(from, { from = it }, {}, placeholder = stringResource(R.string.board_mobility_from), clearLabel = stringResource(R.string.board_mobility_clear))
        }
        Row(Modifier.fillMaxWidth().padding(vertical = KitDensity.small / 2)) {
            KitTextButton({ val s = MobilityModel.swap(from, to); from = s.first; to = s.second }, Modifier.testTag(MobilityTags.SWAP)) {
                Text(stringResource(R.string.board_mobility_swap))
            }
            KitTextButton({
                scope.launch {
                    when (val a = withContext(Dispatchers.IO) { NavLocation.ask(ctx) }) {
                        is NavLocation.Answer.Ok -> {
                            from = MobilityModel.place(a.fix.lat, a.fix.lon); hereWhy = ""
                            val n = withContext(Dispatchers.IO) { MobilityPlaces.name(ctx, a.fix.lat, a.fix.lon) }
                            from = MobilityModel.label(n, a.fix.lat, a.fix.lon); autoFilled = true
                        }
                        is NavLocation.Answer.Unavailable -> hereWhy = a.detail
                    }
                }
            }, Modifier.testTag(MobilityTags.HERE)) { Text(stringResource(R.string.board_mobility_here)) }
            KitTextButton({ picking = "from" }, Modifier.testTag(MobilityTags.PICK_FROM)) { Text(stringResource(R.string.board_mobility_pick_from)) }
        }
        if (autoFilled && from.isNotBlank()) AggCaption(stringResource(R.string.board_mobility_auto), Modifier.testTag(MobilityTags.AUTO))
        if (hereWhy.isNotBlank()) AggCaption(hereWhy, Modifier.testTag(MobilityTags.HERE_WHY))
        Box(Modifier.fillMaxWidth().testTag(MobilityTags.TO)) {
            KitSearchBar(to, { to = it }, {}, placeholder = stringResource(R.string.board_mobility_to), clearLabel = stringResource(R.string.board_mobility_clear))
        }
        Row(Modifier.fillMaxWidth()) {
            KitTextButton({ picking = "to" }, Modifier.testTag(MobilityTags.PICK_TO)) { Text(stringResource(R.string.board_mobility_pick_to)) }
        }
        if (picking.isNotEmpty()) {
            val target = picking
            val start = MobilityModel.coordsOf(if (target == "to") to else from) ?: MobilityModel.coordsOf(from) ?: MobilityModel.coordsOf(to)
            MobilityMap.PickDialog(
                stringResource(if (target == "to") R.string.board_mobility_map_title_to else R.string.board_mobility_map_title_from), start,
                onFill = { v -> if (target == "to") to = v else { from = v; autoFilled = false } },
                onDismiss = { picking = "" })
        }
        for (m in panel.rows) KitListRow(m.label,
            secondary = if (m.value.isBlank()) stringResource(R.string.board_mobility_no_source) else stringResource(R.string.board_mobility_source, m.value),
            tag = MobilityTags.mode(m.label))
        if (panel.rows.any { it.value.isNotBlank() }) TripTimetable(MobilityModel.coordsOf(from), MobilityModel.coordsOf(to))
        val url = MobilityModel.tripUrl(panel.url, from, to)
        if (panel.url.isNotBlank()) {
            KitTextButton({ url?.let(onOpen) }, Modifier.testTag(MobilityTags.OPEN), enabled = url != null) {
                Text(stringResource(R.string.board_mobility_open, panel.note.ifBlank { panel.url }))
            }
            AggCaption(stringResource(R.string.board_mobility_open_note, panel.note.ifBlank { panel.url }))
        }
    }
}

/**
 * #2093 bus trip timetables From → To from the fleet's own MOTIS: departure, arrival, duration, line and operator, changes.
 * The two positions are sent only on the tap, and only to the fleet server.
 */
@Composable
private fun TripTimetable(from: Pair<Double, Double>?, to: Pair<Double, Double>?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // an answer belongs to the places it was asked for
    var answer by remember(from, to) { mutableStateOf<Pair<List<Transit.Trip>?, String>?>(null) }
    var busy by remember(from, to) { mutableStateOf(false) }
    KitTextButton({
        if (from != null && to != null) scope.launch {
            busy = true
            answer = withContext(Dispatchers.IO) { TransitStore.trips(ctx, from, to) }
            busy = false
        }
    }, Modifier.testTag(MobilityTags.TIMES), enabled = from != null && to != null && !busy) {
        Text(stringResource(R.string.board_mobility_times))
    }
    AggCaption(stringResource(R.string.board_mobility_times_sent))
    if (from == null || to == null) AggCaption(stringResource(R.string.board_mobility_times_need))
    val a = answer ?: return
    val trips = a.first
    when {
        trips == null -> AggCaption(stringResource(R.string.board_mobility_times_failed, a.second))
        trips.isEmpty() -> AggCaption(stringResource(R.string.board_mobility_times_none))
        else -> trips.forEachIndexed { i, t ->
            KitListRow(stringResource(R.string.board_mobility_times_row, clock(t.depMs), clock(t.arrMs), t.durationMin, t.changes),
                secondary = t.lines.joinToString(" → "), tag = MobilityTags.trip(i))
        }
    }
}

private fun clock(ms: Long): String = DateTimeFormatter.ofPattern("EEE HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))
