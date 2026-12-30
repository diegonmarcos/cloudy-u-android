package com.diegonmarcos.cloudnav.routes

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.diegonmarcos.cloudnav.FragmentHost
import com.diegonmarcos.cloudnav.R
import com.diegonmarcos.cloudnav.maps.BuildConfig
import com.diegonmarcos.cloudnav.maps.MapsMapFragment
import com.diegonmarcos.cloudnav.maps.MapsProviderClient
import com.diegonmarcos.cloudnav.maps.MapsRouting
import com.diegonmarcos.cloudnav.maps.RouteMode
import com.diegonmarcos.cloudnav.tracker.TrackerInk
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Routes tab: the shared [RoutesPage] over libs:maps' map fragment, asking the APK's providers. */
class RoutesFragment : KitComposeFragment() {

    private var mapFragment: MapsMapFragment? = null

    private val model by lazy {
        val app = requireContext().applicationContext
        val places = object : RoutePlaces {
            override suspend fun search(query: String, lat: Double, lon: Double) =
                withContext(Dispatchers.IO) { MapsProviderClient.forwardSearch(app, query, lat, lon) }
            override suspend fun reverse(lat: Double, lon: Double) =
                withContext(Dispatchers.IO) { MapsProviderClient.reverseGeocode(app, lat, lon) }
            override suspend fun route(mode: RouteMode, stops: List<DoubleArray>) =
                withContext(Dispatchers.IO) { MapsRouting.route(app, mode, stops) }
        }
        RoutesModel(MapsRouting.modes(), MapsRouting.defaultModeId(), BuildConfig.UI_SEARCH_CHOICES, places, lifecycleScope) {
            Toast.makeText(app, it, Toast.LENGTH_SHORT).show()
        }
    }

    private val routeMap = object : RouteMap {
        override fun myLatLon() = mapFragment?.myLatLon()
        override fun centerTarget() = mapFragment?.centerTarget()
        override fun setPins(points: List<Pair<Double, Double>>) { mapFragment?.setPins(pins(points)) }
        override fun fitTo(points: List<Pair<Double, Double>>) { mapFragment?.fitTo(pins(points)) }
        override fun setRoute(geometry: List<DoubleArray>) { mapFragment?.setRoute(geometry) }
        override fun clearRoute() { mapFragment?.clearRoute() }
    }

    private fun pins(points: List<Pair<Double, Double>>) =
        points.map { MapsMapFragment.Pin(it.first, it.second, MapsMapFragment.COLOR_RESULT) }

    override fun palette(): KitPalette = TrackerInk.palette()

    /** A fresh map page, wired to this tab. Called by the host each time its container is new. */
    private fun newMap(): MapsMapFragment = MapsMapFragment.newInstance(fab = true, autoLocate = true).also { map ->
        mapFragment = map
        model.map = routeMap
        // Recompute once the user locates (the "Your location" origin resolves).
        // onUserLocation uses android.location.Location — no MapLibre type leaks
        // into the app module (unlike onMapReady).
        map.onUserLocation = { model.recompute() }
        // Long-press the map → mark that spot as a stop and (re)trace the route.
        map.onMapLongClick = { lat, lon -> model.addFromMap(lat, lon) }
    }

    @Composable
    override fun Content() {
        RoutesPage(model) {
            FragmentHost(childFragmentManager, R.id.nav_host_routes, 0, Modifier.fillMaxSize()) { newMap() }
        }
    }
}
