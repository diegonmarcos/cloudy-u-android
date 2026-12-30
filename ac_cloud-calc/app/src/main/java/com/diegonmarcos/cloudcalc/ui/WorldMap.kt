package com.diegonmarcos.cloudcalc.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.diegonmarcos.superapp.fleetdata.FleetData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudcalc.tools.WorldClockData as W

/**
 * #1423 the World Clock's declared data (worldmap/cities, worldmap/land), the runtime datasets Cloud Store serves through libs:fleet-data-client
 * (#1547; repo data/fleet/app/com.diegonmarcos.cloudcalc/worldmap/), never baked into the APK. Null while not served (first run, provider absent):
 * never throws and a null is never cached, the caller retries.
 */
object WorldAssets {
    @Volatile private var cat: W.Catalogue? = null
    @Volatile private var land: List<DoubleArray>? = null
    private fun <T : Any> served(ctx: Context, dataset: String, parse: (String) -> T): T? =
        runCatching { FleetData.get(ctx, dataset, own = true) { parse(it) } }.getOrNull()
    fun catalogue(ctx: Context): W.Catalogue? = cat ?: served(ctx, "worldmap/cities") { W.parse(it) }?.also { cat = it }
    fun land(ctx: Context): List<DoubleArray>? = land ?: served(ctx, "worldmap/land") { W.parseLand(it) }?.also { land = it }
}

/** The value [load] returns, null until it does (retried every few seconds off the main thread, #1547: Cloud Store has not served the dataset yet). */
@Composable
fun <T : Any> rememberServed(key: Any, load: () -> T?): T? {
    var value by remember(key) { mutableStateOf<T?>(null) }
    LaunchedEffect(key) {
        while (value == null) {
            value = withContext(Dispatchers.IO) { load() }
            if (value == null) delay(3_000)
        }
    }
    return value
}

/** #1423 the World Clock's map on the phone: the served datasets and WorldClockData's maths over [WorldMapCanvas] (commonMain). */
@Composable
fun WorldMap(zones: List<String>, now: Long, onToggle: (String) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val cat = rememberServed("cities") { WorldAssets.catalogue(ctx) }
    val land = rememberServed("land") { WorldAssets.land(ctx) } ?: emptyList()
    val pins = remember(zones, cat) { cat?.let { c -> zones.mapNotNull { W.pinFor(c, it) } }.orEmpty().map { MapPin(it.name, it.lat, it.lon) } }
    WorldMapCanvas(
        land, W.nightPolygon(W.sun(now)), W.bands().map { MapBand(it.offset, it.west, it.east, it.label) }, pins,
        data = listOf(zones, cat),
        onTap = { lat, lon -> cat?.let { c -> W.nearest(c, lat, lon, 6.0) }?.let { onToggle(it.zone) } },
        modifier = modifier,
    )
}
