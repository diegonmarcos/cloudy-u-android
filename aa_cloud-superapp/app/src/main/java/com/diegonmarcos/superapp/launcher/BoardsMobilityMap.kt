package com.diegonmarcos.superapp.launcher

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.location.NavLocation
import com.diegonmarcos.superapp.notificationcenter.PlaceName
import com.diegonmarcos.superapp.uikit.KitTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * #2046 Where the Mobility board's places come from. The position is Cloud Nav's fix over the fleet IPC door ([NavLocation]:
 * this app starts no location fix, #1690); the place name is Android's own [Geocoder] (the resolver the Weather badge uses,
 * [PlaceName]), a street and town when it has one. Both are seams a test replaces with fakes.
 */
internal object MobilityPlaces {
    /** Test seam: the position (default: Cloud Nav's answer). Blocking: call off the main thread. */
    @Volatile var locate: (Context) -> NavLocation.Answer = { NavLocation.ask(it) }

    /** Test seam: the place name of a point, null when the geocoder has none. Blocking: call off the main thread. */
    @Volatile var name: (Context, Double, Double) -> String? = { ctx, lat, lon -> runCatching { geocode(ctx, lat, lon) }.getOrNull() }

    /** "Street number, Town" from an address; the town alone, else PlaceName's pick. */
    fun addressName(street: String?, number: String?, locality: String?, subAdmin: String?, admin: String?, country: String?): String? {
        val s = listOfNotNull(street?.trim()?.ifBlank { null }, number?.trim()?.ifBlank { null }).joinToString(" ").ifBlank { null }
        val town = PlaceName.pick(locality, subAdmin, admin, country)
        return listOfNotNull(s, town).joinToString(", ").ifBlank { null }
    }

    private fun geocode(ctx: Context, lat: Double, lon: Double): String? {
        if (!Geocoder.isPresent()) return null
        val g = Geocoder(ctx, Locale.getDefault())
        val a: Address? = if (Build.VERSION.SDK_INT >= 33) {
            val out = arrayOfNulls<Address>(1)
            val latch = CountDownLatch(1)
            g.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                override fun onGeocode(addresses: MutableList<Address>) { out[0] = addresses.firstOrNull(); latch.countDown() }
                override fun onError(errorMessage: String?) { latch.countDown() }
            })
            latch.await(8, TimeUnit.SECONDS)
            out[0]
        } else {
            @Suppress("DEPRECATION") g.getFromLocation(lat, lon, 1)?.firstOrNull()
        }
        return a?.let { addressName(it.thoroughfare, it.subThoroughfare, it.locality, it.subAdminArea, it.adminArea, it.countryName) }
    }
}

internal object MobilityMapTags {
    const val DIALOG = "mobility:map"
    const val MAP = "mobility:map:view"
    const val PICKED = "mobility:map:picked"
    const val DONE = "mobility:map:done"
}

/**
 * #2046 "Pick on map": a map (MapLibre, the engine of Cloud Nav's libs:maps, with Cloud Nav's Standard OpenStreetMap style);
 * a tap or a long-press drops a pin and fills the field with the reverse-geocoded name and the coordinates.
 */
internal object MobilityMap {
    /** Cloud Nav's "Standard" raster style (build.json ui.map_styles.light of ac_cloud-nav: OpenStreetMap tiles). */
    const val STYLE = """{"version":8,"name":"cloudnav-light","glyphs":"https://demotiles.maplibre.org/font/{fontstack}/{range}.pbf",
"sources":{"raster":{"type":"raster","tiles":["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],"tileSize":256,"attribution":"© OpenStreetMap contributors","maxzoom":19}},
"layers":[{"id":"background","type":"background","paint":{"background-color":"#e8eef4"}},{"id":"raster","type":"raster","source":"raster"}]}"""
    private const val SRC = "mobility-pin"
    private const val LYR = "mobility-pin-layer"

    /**
     * Test seam: the map itself. A JVM render cannot load MapLibre's native library, so a test supplies a fake that "taps"
     * a coordinate; the app draws [MapLibrePick].
     */
    @Volatile var view: @Composable (start: Pair<Double, Double>?, pin: Pair<Double, Double>?, onTap: (Double, Double) -> Unit) -> Unit =
        { start, pin, onTap -> MapLibrePick(start, pin, onTap) }

    private fun pinFc(pin: Pair<Double, Double>?): FeatureCollection =
        FeatureCollection.fromFeatures(if (pin == null) emptyList() else listOf(Feature.fromGeometry(Point.fromLngLat(pin.second, pin.first))))

    @Composable
    fun MapLibrePick(start: Pair<Double, Double>?, pin: Pair<Double, Double>?, onTap: (Double, Double) -> Unit) {
        val ctx = LocalContext.current
        val tap by rememberUpdatedState(onTap)
        val holder = remember { arrayOfNulls<MapLibreMap>(1) }
        val mv = remember {
            MapLibre.getInstance(ctx)
            MapView(ctx).also { v ->
                v.onCreate(null)
                v.getMapAsync { m ->
                    holder[0] = m
                    m.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(start?.first ?: 20.0, start?.second ?: 0.0)).zoom(if (start != null) 13.0 else 2.0).build()
                    m.setStyle(Style.Builder().fromJson(STYLE)) { st ->
                        st.addSource(GeoJsonSource(SRC, pinFc(pin)))
                        st.addLayer(CircleLayer(LYR, SRC).withProperties(
                            PropertyFactory.circleRadius(9f), PropertyFactory.circleColor("#E53935"),
                            PropertyFactory.circleStrokeColor("#FFFFFF"), PropertyFactory.circleStrokeWidth(3f)))
                    }
                    m.addOnMapClickListener { ll -> tap(ll.latitude, ll.longitude); true }
                    m.addOnMapLongClickListener { ll -> tap(ll.latitude, ll.longitude); true }
                }
            }
        }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle, mv) {
            var started = false; var resumed = false
            val obs = LifecycleEventObserver { _, e ->
                when (e) {
                    Lifecycle.Event.ON_START -> { mv.onStart(); started = true }
                    Lifecycle.Event.ON_RESUME -> { mv.onResume(); resumed = true }
                    Lifecycle.Event.ON_PAUSE -> { mv.onPause(); resumed = false }
                    Lifecycle.Event.ON_STOP -> { mv.onStop(); started = false }
                    else -> {}
                }
            }
            lifecycle.addObserver(obs)
            onDispose {
                lifecycle.removeObserver(obs)
                if (resumed) mv.onPause()
                if (started) mv.onStop()
                mv.onDestroy()
            }
        }
        LaunchedEffect(pin) { holder[0]?.style?.getSourceAs<GeoJsonSource>(SRC)?.setGeoJson(pinFc(pin)) }
        AndroidView(factory = { mv }, modifier = Modifier.fillMaxSize().testTag(MobilityMapTags.MAP))
    }

    /**
     * The picker dialog: the map, the picked place under it, Done. [onFill] gets the field text ("Name (lat,lon)", or the
     * coordinates alone while the geocoder has no name) as soon as a pin is dropped and again when its name arrives.
     */
    @Composable
    fun PickDialog(title: String, start: Pair<Double, Double>?, onFill: (String) -> Unit, onDismiss: () -> Unit) {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        var pin by remember { mutableStateOf<Pair<Double, Double>?>(null) }
        var picked by remember { mutableStateOf("") }
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF1E1E22)).padding(12.dp)
                .testTag(MobilityMapTags.DIALOG)) {
                Text(title, color = Color.White)
                Text(stringResource(R.string.board_mobility_map_hint), color = Color(0xFFB0B0B5), modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
                Box(Modifier.fillMaxWidth().height(420.dp).clip(RoundedCornerShape(12.dp))) {
                    view(start, pin) { lat, lon ->
                        pin = lat to lon
                        picked = MobilityModel.place(lat, lon)
                        onFill(picked)
                        scope.launch {
                            val n = withContext(Dispatchers.IO) { MobilityPlaces.name(ctx, lat, lon) }
                            if (pin == (lat to lon)) { picked = MobilityModel.label(n, lat, lon); onFill(picked) }
                        }
                    }
                }
                Text(if (picked.isBlank()) stringResource(R.string.board_mobility_map_none) else picked, color = Color.White,
                    modifier = Modifier.padding(top = 8.dp).testTag(MobilityMapTags.PICKED))
                Text(stringResource(R.string.board_mobility_map_source), color = Color(0xFF9A9AA0), modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.fillMaxWidth()) {
                    Box(Modifier.weight(1f))
                    KitTextButton(onDismiss, Modifier.testTag(MobilityMapTags.DONE)) { Text(stringResource(R.string.board_mobility_map_done)) }
                }
            }
        }
    }
}
