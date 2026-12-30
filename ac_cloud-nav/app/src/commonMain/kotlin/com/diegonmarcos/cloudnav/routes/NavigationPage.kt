package com.diegonmarcos.cloudnav.routes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudnav.CockpitMode
import com.diegonmarcos.cloudnav.ResultPicker
import com.diegonmarcos.cloudnav.cockpit.CockpitFeed
import com.diegonmarcos.cloudnav.cockpit.CockpitGauge
import com.diegonmarcos.cloudnav.cockpit.CockpitGauges
import com.diegonmarcos.cloudnav.maps.SearchHit
import com.diegonmarcos.cloudnav.places.PlaceDetailLogic
import com.diegonmarcos.cloudnav.tracker.fixed
import com.diegonmarcos.superapp.uikit.KitSearchBar
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** One position fix; a value the device does not report is null. */
data class NavFix(
    val lat: Double,
    val lon: Double,
    val speedMps: Double?,
    val bearing: Double?,
    val altitudeM: Double?,
)

/** What the background card shows of the navigation under way. */
data class NavLines(val destination: String, val maneuver: String, val sub: String, val distance: String, val eta: String, val mode: String)

/** What the Navigation page asks of the map under it. */
interface NavMap {
    fun centerTarget(): Pair<Double, Double>?
    fun applyMode(mode: CockpitMode)

    /** Pins the destination and follows the user again. */
    fun showDestination(lat: Double, lon: Double)
}

/** What the Navigation page asks of the platform besides the map and the sensors. */
interface NavPlatform {
    suspend fun search(query: String, lat: Double, lon: Double): List<SearchHit>

    /** The wall clock `HH:mm` that many minutes from now. */
    fun arrival(minutes: Double): String
    fun savedMode(): String?
    fun saveMode(id: String)
    fun publish(lines: NavLines)
}

/**
 * The Navigation page's state and rules. The vehicle mode retunes the map camera and the instrument panel; position
 * fixes and sensor readings feed the gauges; a destination adds distance and arrival time.
 */
class NavigationModel(
    val modes: List<CockpitMode>,
    defaultModeId: String,
    searchChoices: Int,
    private val platform: NavPlatform,
    private val scope: CoroutineScope,
    private val notice: (String) -> Unit,
) {
    var map: NavMap? = null
    var mode by mutableStateOf(
        platform.savedMode().let { saved -> modes.firstOrNull { it.id == saved } }
            ?: modes.firstOrNull { it.id == defaultModeId }
            ?: modes.firstOrNull() ?: error("No cockpit_modes configured in build.json"),
    )
        private set
    val feed = CockpitFeed()
    val picker = ResultPicker(searchChoices)
    var query by mutableStateOf("")
    var maneuver by mutableStateOf("Set a destination")
        private set
    var maneuverSub by mutableStateOf("Pick a mode, then “Where to?”")
        private set

    /** True when a barometer feeds the altitude; otherwise the position fix does. */
    var hasBarometer = false

    private var destination: SearchHit? = null
    private var speedSum = 0.0
    private var speedCount = 0
    private var last: NavFix? = null
    private var lastAlt: Double? = null

    private val modeLine get() = "${mode.emoji} ${mode.label}"

    fun switchMode(m: CockpitMode) {
        if (m.id == mode.id) return
        mode = m
        platform.saveMode(m.id)
        speedSum = 0.0
        speedCount = 0
        feed.reset()
        map?.applyMode(m)
    }

    fun onBaro(meters: Double, verticalMps: Double) {
        feed.onAltitude(CockpitGauges.metersTo(mode.altUnit, meters))
        feed.onVerticalMps(verticalMps)
    }

    fun onFix(fix: NavFix) {
        val kmh = (fix.speedMps ?: 0.0) * 3.6
        val unit = CockpitGauges.speedUnitLabel(mode.speedUnit)
        feed.onSpeed(CockpitGauges.kmhTo(mode.speedUnit, kmh), unit)

        if (kmh > 0.5) {
            speedSum += kmh
            speedCount++
        }
        val avgKmh = if (speedCount > 0) speedSum / speedCount else 0.0
        feed.onMetric("avg", if (speedCount > 0) "${fixed(CockpitGauges.kmhTo(mode.speedUnit, avgKmh), 0)} $unit" else "—")

        fix.bearing?.let { feed.onMetric("track", "${(it.roundToInt() % 360).toString().padStart(3, '0')}°") }
        feed.onMetric("position", coord(fix.lat, "N", "S"), coord(fix.lon, "E", "W"))

        val alt = fix.altitudeM
        if (alt != null && !hasBarometer) feed.onAltitude(CockpitGauges.metersTo(mode.altUnit, alt))

        // Grade (%) from consecutive fixes: rise / horizontal run.
        val from = last
        val fromAlt = lastAlt
        if (from != null && alt != null && fromAlt != null) {
            val run = PlaceDetailLogic.haversineKm(from.lat, from.lon, fix.lat, fix.lon) * 1000.0
            if (run > 5.0) feed.onMetric("grade", "${CockpitGauges.signed((alt - fromAlt) / run * 100.0)}%")
        }
        last = fix
        if (alt != null) lastAlt = alt

        // Distance + ETA to destination.
        val to = destination ?: return
        val km = PlaceDetailLogic.haversineKm(fix.lat, fix.lon, to.lat, to.lon)
        val distance = if (km < 1.0) "${(km * 1000).roundToInt()} m" else "${fixed(km, 1)} km"
        feed.onMetric("dist", distance)
        val useSpeed = if (avgKmh > 3.0) avgKmh else kmh
        val eta = if (useSpeed > 3.0) platform.arrival(km / useSpeed * 60.0) else "—"
        feed.onMetric("eta", eta)
        platform.publish(NavLines(to.title, maneuver, maneuverSub, distance, eta, modeLine))
    }

    fun setDestination(q: String = query) {
        if (q.isBlank()) return
        val center = map?.centerTarget()
        scope.launch {
            val hits = platform.search(q, center?.first ?: 0.0, center?.second ?: 0.0)
            if (hits.isEmpty()) {
                notice("No match for \"$q\"")
                return@launch
            }
            picker.offer(hits) { hit ->
                destination = hit
                query = hit.title
                maneuver = "Head to ${hit.title}"
                maneuverSub = "$modeLine · follow the route"
                platform.publish(NavLines(hit.title, maneuver, maneuverSub, "", "", modeLine))
                map?.showDestination(hit.lat, hit.lon)
            }
        }
    }

    private fun coord(v: Double, pos: String, neg: String): String = "${fixed(abs(v), 4)}°${if (v >= 0) pos else neg}"
}

object NavigationTags {
    const val CLUSTER = "navigation:cluster"
    const val BANNER = "navigation:banner"
    const val MANEUVER = "navigation:maneuver"
    fun mode(id: String) = "navigation:mode:$id"
}

@Composable
fun NavigationPage(model: NavigationModel, mapSlot: @Composable () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val mode = model.mode
    Box(Modifier.fillMaxSize()) {
        mapSlot()

        // Top stack: mode switcher · search · maneuver banner.
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                model.modes.forEach { m -> ModeChip(m, m.id == mode.id) { model.switchMode(m) } }
            }
            KitSearchBar(model.query, { model.query = it }, { model.setDestination(); keyboard?.hide() },
                placeholder = "Where to? Address or place…")
            ManeuverBanner(mode, model.maneuver, model.maneuverSub)
        }

        // Bottom instrument cluster, data-driven per mode.
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp).height(150.dp)
            .clip(RoundedCornerShape(20.dp)).background(Color(0xFF0A0D14)).testTag(NavigationTags.CLUSTER)) {
            mode.gauges.forEach { id ->
                CockpitGauge(id, mode, model.feed, Modifier.weight(1f).fillMaxHeight().padding(horizontal = 3.dp))
            }
        }
    }
    model.picker.Host()
}

/** One vehicle of the switcher; the current one is filled with the mode's accent. */
@Composable
private fun ModeChip(m: CockpitMode, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.testTag(NavigationTags.mode(m.id)).clip(RoundedCornerShape(18.dp))
        .background(if (on) Color(m.accent) else Color(CockpitGauges.BG)).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(m.emoji, Modifier.padding(end = 6.dp), fontSize = 18.sp)
        Text(m.label, color = if (on) Color(0xFF0A0D14) else Color(CockpitGauges.TEXT), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ManeuverBanner(mode: CockpitMode, text: String, sub: String) {
    Row(Modifier.fillMaxWidth().testTag(NavigationTags.BANNER).clip(RoundedCornerShape(16.dp)).background(Color(CockpitGauges.BG))
        .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("▲", Modifier.padding(end = 14.dp), color = Color(mode.accent), fontSize = 24.sp)
        Column {
            Text(text, Modifier.testTag(NavigationTags.MANEUVER), color = Color(CockpitGauges.TEXT), fontSize = 17.sp)
            Text(sub, color = Color(CockpitGauges.SUB), fontSize = 12.sp)
        }
    }
}
