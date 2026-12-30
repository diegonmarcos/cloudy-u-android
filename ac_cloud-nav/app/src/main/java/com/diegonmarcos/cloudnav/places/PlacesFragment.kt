package com.diegonmarcos.cloudnav.places

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.diegonmarcos.cloudnav.FragmentHost
import com.diegonmarcos.cloudnav.NavConfig
import com.diegonmarcos.cloudnav.R
import com.diegonmarcos.cloudnav.maps.MapsMapFragment
import com.diegonmarcos.cloudnav.maps.MapsProviderClient
import com.diegonmarcos.cloudnav.maps.SearchHit
import com.diegonmarcos.cloudnav.tracker.TrackerInk
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Places tab: the shared [PlacesPage] over libs:maps' map fragment, asking the APK's providers and opening intents. */
class PlacesFragment : KitComposeFragment() {

    private var mapFragment: MapsMapFragment? = null

    private val model by lazy {
        val app = requireContext().applicationContext
        val finder = object : PlaceFinder {
            override suspend fun search(query: String, lat: Double, lon: Double, radiusKm: Double) = withContext(Dispatchers.IO) {
                MapsProviderClient.forwardSearch(app, query, focusLat = lat, focusLon = lon, radiusKm = radiusKm)
            }
            override suspend fun poi(tagQuery: String, bounds: DoubleArray) = withContext(Dispatchers.IO) {
                MapsProviderClient.poiSearch(app, tagQuery, bounds[0], bounds[1], bounds[2], bounds[3])
            }
        }
        PlacesModel(NavConfig.searchScopes, NavConfig.placeCategories, NavConfig.poiDetailFields, NavConfig.defaultScope,
            finder, lifecycleScope) { Toast.makeText(app, it, Toast.LENGTH_SHORT).show() }
    }

    private val placeMap = object : PlaceMap {
        override fun myLatLon() = mapFragment?.myLatLon()
        override fun centerTarget() = mapFragment?.centerTarget()
        override fun visibleBounds() = mapFragment?.visibleBounds()
        override fun show(hits: List<SearchHit>, kind: PinKind) {
            val color = if (kind == PinKind.RESULT) MapsMapFragment.COLOR_RESULT else MapsMapFragment.COLOR_PLACE
            val pins = hits.mapIndexed { i, h -> MapsMapFragment.Pin(h.lat, h.lon, color, title = h.title, id = i.toString()) }
            mapFragment?.setPins(pins)
            mapFragment?.fitTo(pins)
        }
        override fun recenter(lat: Double, lon: Double, zoom: Double) { mapFragment?.recenter(lat, lon, zoom) }
    }

    private val actions = PlaceActions { action, value, label ->
        val intent = when (action) {
            PlaceAction.URL -> Intent(Intent.ACTION_VIEW, Uri.parse(value))
            PlaceAction.PHONE -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:$value"))
            PlaceAction.EMAIL -> Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$value"))
            PlaceAction.MAPS -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:$value?q=$value(${Uri.encode(label)})"))
        }
        try { startActivity(intent) }
        catch (e: ActivityNotFoundException) { Toast.makeText(context, "No app to handle that", Toast.LENGTH_SHORT).show() }
    }

    override fun palette(): KitPalette = TrackerInk.palette()

    /** A fresh map page, wired to this tab. Called by the host each time its container is new. */
    private fun newMap(): MapsMapFragment = MapsMapFragment.newInstance(fab = true, style = "satellite").also { map ->
        mapFragment = map
        model.map = placeMap
        // Tap a pin → open its rich detail card.
        map.onPinClick = { id -> model.pinClicked(id) }
        // Handed a geo: location by another app (Cloud Nav as a maps app): once
        // the map is ready, drop+centre on the point, or run the address search.
        applyGeoArgs(map)
    }

    @Composable
    override fun Content() {
        PlacesPage(model, actions) {
            FragmentHost(childFragmentManager, R.id.nav_host_places, 0, Modifier.fillMaxSize()) { newMap() }
        }
    }

    /** Act on a geo: hand-off carried in [getArguments]. A point drops a pin
     *  and centres on it; a query runs the forward search. Deferred to
     *  onMapReady so the camera/pin plumbing exists. */
    private fun applyGeoArgs(map: MapsMapFragment) {
        val args = arguments ?: return
        if (args.getBoolean(ARG_HAS_POINT, false)) {
            val lat = args.getDouble(ARG_LAT)
            val lon = args.getDouble(ARG_LON)
            val label = args.getString(ARG_LABEL) ?: "Dropped pin"
            val zoom = if (args.containsKey(ARG_ZOOM)) args.getDouble(ARG_ZOOM) else 16.0
            map.onMapReady = {
                map.setPins(listOf(MapsMapFragment.Pin(lat, lon, MapsMapFragment.COLOR_RESULT, title = label, id = "0")))
                map.recenter(lat, lon, zoom)
            }
        } else {
            val q = args.getString(ARG_QUERY)
            if (!q.isNullOrBlank()) map.onMapReady = { model.search(q) }
        }
    }

    companion object {
        private const val ARG_HAS_POINT = "geo_has_point"
        private const val ARG_LAT = "geo_lat"
        private const val ARG_LON = "geo_lon"
        private const val ARG_LABEL = "geo_label"
        private const val ARG_ZOOM = "geo_zoom"
        private const val ARG_QUERY = "geo_query"

        /** Build a Places screen primed to act on an incoming geo: location — a
         *  point drops+centres a pin; a query runs the forward search. */
        fun forGeo(t: com.diegonmarcos.cloudnav.GeoTarget): PlacesFragment = when (t) {
            is com.diegonmarcos.cloudnav.GeoTarget.Point -> PlacesFragment().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_HAS_POINT, true)
                    putDouble(ARG_LAT, t.lat)
                    putDouble(ARG_LON, t.lon)
                    t.label?.let { putString(ARG_LABEL, it) }
                    t.zoom?.let { putDouble(ARG_ZOOM, it) }
                }
            }
            is com.diegonmarcos.cloudnav.GeoTarget.Query -> PlacesFragment().apply {
                arguments = Bundle().apply { putString(ARG_QUERY, t.text) }
            }
        }
    }
}
