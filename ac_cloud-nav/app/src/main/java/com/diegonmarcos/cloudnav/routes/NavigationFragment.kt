package com.diegonmarcos.cloudnav.routes

import android.content.Context
import android.location.Location
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.diegonmarcos.cloudnav.CockpitMode
import com.diegonmarcos.cloudnav.FragmentHost
import com.diegonmarcos.cloudnav.NavConfig
import com.diegonmarcos.cloudnav.R
import com.diegonmarcos.cloudnav.cockpit.CockpitSensors
import com.diegonmarcos.cloudnav.maps.BuildConfig
import com.diegonmarcos.cloudnav.maps.MapsMapFragment
import com.diegonmarcos.cloudnav.maps.MapsProviderClient
import com.diegonmarcos.cloudnav.maps.NavCardState
import com.diegonmarcos.cloudnav.maps.NavInfo
import com.diegonmarcos.cloudnav.tracker.TrackerInk
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Navigation tab: the shared [NavigationPage] over libs:maps' map fragment, fed by its location fixes and
 * [CockpitSensors], publishing to the background card.
 */
class NavigationFragment : KitComposeFragment() {

    private var mapFragment: MapsMapFragment? = null
    private var sensors: CockpitSensors? = null

    private val model by lazy {
        val app = requireContext().applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val platform = object : NavPlatform {
            override suspend fun search(query: String, lat: Double, lon: Double) =
                withContext(Dispatchers.IO) { MapsProviderClient.forwardSearch(app, query, lat, lon) }
            override fun arrival(minutes: Double): String =
                SimpleDateFormat("HH:mm", Locale.US).format(Date(System.currentTimeMillis() + (minutes * 60_000).toLong()))
            override fun savedMode(): String? = prefs.getString(KEY_MODE, null)
            override fun saveMode(id: String) = prefs.edit().putString(KEY_MODE, id).apply()
            override fun publish(lines: NavLines) = NavCardState.publish(
                NavInfo(lines.destination, lines.maneuver, lines.sub, lines.distance, lines.eta, lines.mode))
        }
        NavigationModel(NavConfig.cockpitModes, NavConfig.defaultCockpitMode, BuildConfig.UI_SEARCH_CHOICES, platform, lifecycleScope) {
            Toast.makeText(app, it, Toast.LENGTH_SHORT).show()
        }
    }

    private val navMap = object : NavMap {
        override fun centerTarget() = mapFragment?.centerTarget()
        override fun applyMode(mode: CockpitMode) {
            mapFragment?.applyNavMode(mode.zoom, mode.tilt, mode.style, mode.followBearing)
        }
        override fun showDestination(lat: Double, lon: Double) {
            mapFragment?.setPins(listOf(MapsMapFragment.Pin(lat, lon, MapsMapFragment.COLOR_RESULT)))
            mapFragment?.recenterOnUser()
        }
    }

    override fun palette(): KitPalette = TrackerInk.palette()

    /** A fresh map page in the current mode, wired to this tab. Called by the host each time its container is new. */
    private fun newMap(): MapsMapFragment =
        MapsMapFragment.newInstance(nav3d = true, fab = true, style = model.mode.style, autoLocate = true).also { map ->
            mapFragment = map
            model.map = navMap
            map.onUserLocation = { loc -> model.onFix(fix(loc)) }
            map.onMapReady = { _ -> navMap.applyMode(model.mode) }
        }

    private fun fix(loc: Location) = NavFix(
        loc.latitude, loc.longitude,
        if (loc.hasSpeed()) loc.speed.toDouble() else null,
        if (loc.hasBearing()) loc.bearing.toDouble() else null,
        if (loc.hasAltitude()) loc.altitude else null,
    )

    @Composable
    override fun Content() {
        NavigationPage(model) {
            FragmentHost(childFragmentManager, R.id.nav_host_navigation, 0, Modifier.fillMaxSize()) { newMap() }
        }
    }

    override fun onResume() {
        super.onResume()
        sensors = CockpitSensors(requireContext()).also {
            model.hasBarometer = it.hasBarometer
            it.onHeading = { deg -> model.feed.onHeading(deg) }
            it.onAttitude = { p, r -> model.feed.onAttitude(p, r) }
            it.onBaroAltitude = { m, v -> model.onBaro(m.toDouble(), v.toDouble()) }
            it.start()
        }
    }

    override fun onDestroy() { NavCardState.clear(); super.onDestroy() }   // #1944 no destination, no navigation lines on the card

    override fun onPause() { sensors?.stop(); sensors = null; super.onPause() }

    private companion object {
        const val PREFS = "cloud_nav_cockpit"
        const val KEY_MODE = "mode"
    }
}
