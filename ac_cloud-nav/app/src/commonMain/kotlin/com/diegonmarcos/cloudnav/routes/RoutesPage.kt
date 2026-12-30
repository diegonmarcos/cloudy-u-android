package com.diegonmarcos.cloudnav.routes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudnav.NavChip
import com.diegonmarcos.cloudnav.ResultPicker
import com.diegonmarcos.cloudnav.maps.ReverseResult
import com.diegonmarcos.cloudnav.maps.RouteMode
import com.diegonmarcos.cloudnav.maps.RouteResult
import com.diegonmarcos.cloudnav.maps.SearchHit
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitSearchBar
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What the Routes page asks of the providers: the APK answers from its request threads, the browser with fetch. */
interface RoutePlaces {
    suspend fun search(query: String, lat: Double, lon: Double): List<SearchHit>
    suspend fun reverse(lat: Double, lon: Double): ReverseResult?
    suspend fun route(mode: RouteMode, stops: List<DoubleArray>): RouteResult?
}

/** What the Routes page asks of the map under it; a point is (lat, lon). */
interface RouteMap {
    fun myLatLon(): Pair<Double, Double>?
    fun centerTarget(): Pair<Double, Double>?
    fun setPins(points: List<Pair<Double, Double>>)
    fun fitTo(points: List<Pair<Double, Double>>)
    fun setRoute(geometry: List<DoubleArray>)
    fun clearRoute()
}

/**
 * The Routes page's state and rules. Start defaults to "Your location"; each searched stop offers the top candidates to
 * choose from (no silent first hit); the mode chips redraw the route; the expand icon compares every mode at once.
 */
class RoutesModel(
    val modes: List<RouteMode>,
    defaultModeId: String,
    searchChoices: Int,
    private val places: RoutePlaces,
    private val scope: CoroutineScope,
    private val notice: (String) -> Unit,
) {
    var map: RouteMap? = null
    val stops = mutableStateListOf(Stop(RouteStops.YOUR_LOCATION, null))
    var activeModeId by mutableStateOf(defaultModeId)
        private set
    var query by mutableStateOf("")
    var summary by mutableStateOf("Add a destination to see the route")
        private set
    var statsOpen by mutableStateOf(false)
    var statsNote by mutableStateOf<String?>(null)
        private set
    val stats = mutableStateMapOf<String, String>() // mode id -> "distance · time"
    var editing by mutableStateOf<Int?>(null) // the stop whose action menu is open
    var renaming by mutableStateOf<Int?>(null) // the stop being re-searched
    val picker = ResultPicker(searchChoices)

    fun choose(modeId: String) {
        activeModeId = modeId
        recompute()
    }

    fun addDestination(q: String) {
        if (q.isBlank()) return
        val center = map?.centerTarget()
        scope.launch {
            val hits = places.search(q, center?.first ?: 0.0, center?.second ?: 0.0)
            if (hits.isEmpty()) {
                notice("No match for \"$q\"")
                return@launch
            }
            picker.offer(hits) { hit ->
                stops.add(Stop(hit.title, hit.lat to hit.lon))
                query = ""
                recompute()
            }
        }
    }

    /** A long press on the map: the point is a stop at once (the route traces), then gets a nicer label. */
    fun addFromMap(lat: Double, lon: Double) {
        val stop = Stop(RouteStops.droppedPinLabel(lat, lon), lat to lon)
        stops.add(stop)
        recompute()
        notice("Marked — tracing route…")
        scope.launch {
            val r = places.reverse(lat, lon)
            val name = r?.placeName?.substringBefore(",")?.trim()?.ifEmpty { null } ?: r?.city ?: return@launch
            val i = stops.indexOf(stop)
            if (i >= 0) stops[i] = Stop(name, lat to lon)
        }
    }

    fun act(index: Int, action: StopAction) {
        editing = null
        when (action) {
            StopAction.RENAME -> renaming = index
            StopAction.UP -> move(index, -1)
            StopAction.DOWN -> move(index, 1)
            StopAction.REMOVE -> {
                stops.removeAt(index)
                recompute()
            }
        }
    }

    private fun move(index: Int, delta: Int) {
        val moved = RouteStops.moved(stops.toList(), index, delta)
        stops.clear()
        stops.addAll(moved)
        recompute()
    }

    fun rename(index: Int, q: String) {
        renaming = null
        if (q.isBlank()) return
        val center = map?.centerTarget()
        scope.launch {
            val hits = places.search(q, center?.first ?: 0.0, center?.second ?: 0.0)
            if (hits.isEmpty()) {
                notice("No match")
                return@launch
            }
            picker.offer(hits) { hit ->
                if (index in stops.indices) stops[index] = Stop(hit.title, hit.lat to hit.lon)
                recompute()
            }
        }
    }

    private fun coords(): List<DoubleArray> = RouteStops.coords(stops.toList(), map?.myLatLon())

    fun recompute() {
        val map = map ?: return
        val pins = stops.mapNotNull { it.latLon }
        map.setPins(pins)
        val coords = coords()
        if (coords.size < 2) {
            map.clearRoute()
            summary = RouteStops.idleSummary(stops.toList())
            return
        }
        val mode = modes.firstOrNull { it.id == activeModeId } ?: return
        summary = "Routing…"
        scope.launch {
            val r = places.route(mode, coords)
            if (r == null) {
                summary = "No ${mode.label.lowercase()} route found"
                map.clearRoute()
                return@launch
            }
            map.setRoute(r.geometry)
            summary = "${mode.emoji} ${RouteStops.distance(r.distanceKm)} · ${RouteStops.duration(r.durationSec)}" +
                if (r.estimated) "  (est.)" else ""
            if (pins.isNotEmpty()) map.fitTo(pins)
        }
    }

    fun openStats() {
        val coords = coords()
        stats.clear()
        statsOpen = true
        if (coords.size < 2) {
            statsNote = "Add at least one destination (and your location) to compare travel options."
            return
        }
        statsNote = null
        modes.forEach { mode ->
            stats[mode.id] = "…"
            scope.launch {
                val r = places.route(mode, coords)
                stats[mode.id] = if (r == null) {
                    "—"
                } else {
                    "${RouteStops.distance(r.distanceKm)} · ${RouteStops.duration(r.durationSec)}" + if (r.estimated) " (est.)" else ""
                }
            }
        }
    }
}

@Composable
fun RoutesPage(model: RoutesModel, mapSlot: @Composable () -> Unit) {
    val p = LocalKitPalette.current
    val keyboard = LocalSoftwareKeyboardController.current
    Box(Modifier.fillMaxSize()) {
        mapSlot()

        // Top routing card.
        KitCard(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp).testTag(RoutesTags.CARD)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Route", Modifier.weight(1f), color = p.textPrimary, style = MaterialTheme.typography.titleMedium)
                Text("⤢", Modifier.testTag(RoutesTags.EXPAND).clickable { model.openStats() }.padding(horizontal = 8.dp),
                    color = p.accent, style = MaterialTheme.typography.titleLarge)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KitSearchBar(model.query, { model.query = it }, { model.addDestination(model.query); keyboard?.hide() }, Modifier.weight(1f),
                    placeholder = "Add a stop — place, address, city…")
                Text("+", Modifier.testTag(RoutesTags.ADD).clip(RoundedCornerShape(50)).background(p.accent)
                    .clickable { model.addDestination(model.query); keyboard?.hide() }.padding(horizontal = 14.dp, vertical = 4.dp),
                    color = p.tileInk, style = MaterialTheme.typography.titleLarge)
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                model.modes.forEach { m ->
                    NavChip("${m.emoji} ${m.label}", m.id == model.activeModeId, { model.choose(m.id) }, tag = "mode:${m.id}")
                }
            }
            model.stops.forEachIndexed { i, s ->
                Text("${i + 1}.  ${s.label}", Modifier.fillMaxWidth().testTag(RoutesTags.stop(i)).clickable { model.editing = i }.padding(vertical = 4.dp),
                    color = if (s.latLon == null) p.accent else p.textPrimary, style = MaterialTheme.typography.bodyMedium)
            }
            Text(model.summary, Modifier.testTag(RoutesTags.SUMMARY), color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
        }

        if (model.statsOpen) StatsSheet(Modifier.align(Alignment.BottomCenter), model.modes, model.stats, model.statsNote) { model.statsOpen = false }
    }

    model.picker.Host()
    model.editing?.let { i ->
        model.stops.getOrNull(i)?.let { s -> StopActions(s.label, { model.editing = null }) { action -> model.act(i, action) } }
    }
    model.renaming?.let { i ->
        model.stops.getOrNull(i)?.let { s -> RenameDialog(s.label, { model.renaming = null }) { q -> model.rename(i, q) } }
    }
}

object RoutesTags {
    const val CARD = "routes:card"
    const val EXPAND = "routes:expand"
    const val ADD = "routes:add"
    const val SUMMARY = "routes:summary"
    const val STATS = "routes:stats"
    const val STATS_CLOSE = "routes:stats:close"
    const val RENAME_FIELD = "routes:rename:field"
    const val RENAME_GO = "routes:rename:go"
    fun stop(i: Int) = "routes:stop:$i"
    fun action(a: StopAction) = "routes:action:${a.name.lowercase()}"
    fun stat(modeId: String) = "routes:stat:$modeId"
}

enum class StopAction(val label: String) {
    RENAME("Rename / re-search"), UP("Move up"), DOWN("Move down"), REMOVE("Remove")
}

/** The all-modes comparison over the map. */
@Composable
private fun StatsSheet(modifier: Modifier, modes: List<RouteMode>, stats: Map<String, String>, note: String?, onClose: () -> Unit) {
    val p = LocalKitPalette.current
    Column(modifier.fillMaxWidth().testTag(RoutesTags.STATS).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
        .background(p.surface).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Box(Modifier.align(Alignment.CenterHorizontally).width(40.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.hairline))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Travel options", Modifier.weight(1f), color = p.textPrimary, style = MaterialTheme.typography.titleMedium)
            Text("✕", Modifier.testTag(RoutesTags.STATS_CLOSE).clickable(onClick = onClose).padding(8.dp), color = p.textSecondary,
                style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
            if (note != null) Text(note, color = p.textSecondary, style = MaterialTheme.typography.bodyMedium)
            else modes.forEach { m ->
                Text("${m.emoji} ${m.label}     ${stats[m.id] ?: "…"}", Modifier.testTag(RoutesTags.stat(m.id)).padding(vertical = 10.dp),
                    color = p.textPrimary, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun StopActions(title: String, onDismiss: () -> Unit, onPick: (StopAction) -> Unit) {
    val p = LocalKitPalette.current
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = p.surfaceSelected, titleContentColor = p.textPrimary,
        title = { Text(title) },
        text = {
            Column {
                for (a in StopAction.values()) {
                    Text(a.label, Modifier.fillMaxWidth().testTag(RoutesTags.action(a)).clickable { onPick(a) }.padding(vertical = 12.dp),
                        color = p.textPrimary, style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onSearch: (String) -> Unit) {
    val p = LocalKitPalette.current
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = p.surfaceSelected, titleContentColor = p.textPrimary,
        title = { Text("Edit stop") },
        text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().testTag(RoutesTags.RENAME_FIELD), singleLine = true) },
        confirmButton = { TextButton(onClick = { onSearch(text) }, modifier = Modifier.testTag(RoutesTags.RENAME_GO)) { Text("Search", color = p.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = p.accent) } },
    )
}
