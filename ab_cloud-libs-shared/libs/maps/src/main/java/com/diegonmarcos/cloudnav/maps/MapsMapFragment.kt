package com.diegonmarcos.cloudnav.maps

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.location.Location
import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * Shared interactive MapLibre map — embedded by Routes / Navigation / Places
 * and the day-detail view. Data-driven raster basemaps ([MapStyles]); a
 * Map-switcher FAB (under the locate-me FAB) cycles Standard → Dark →
 * Satellite at runtime.
 *
 *   • [onMapReady]      fired once the GL style is loaded.
 *   • [setPins]/[clearPins]  coloured POI dots.
 *   • [recenterOnUser]  one-shot fused-location fix → camera + blue dot.
 *   • [recenter]/[fitTo]/[centerTarget]/[visibleBounds]  camera helpers.
 *   • ARG_NAV3D  start tilted (Navigation's 3D view).
 *   • ARG_STYLE  initial style key (defaults dark for nav3d, else light).
 *   • ARG_FAB    show the locate-me + switcher FABs (default true).
 */
class MapsMapFragment : KitComposeFragment() {

    /** One coloured dot to render. [color] is a CSS hex string. [title] is the
     *  always-on map label; [id] is echoed back by [onPinClick] on tap. */
    data class Pin(
        val lat: Double,
        val lon: Double,
        val color: String = COLOR_RESULT,
        val title: String = "",
        val id: String = "",
    )

    var onMapReady: ((MapLibreMap) -> Unit)? = null

    /** Fired on every successful my-location fix. Navigation drives its HUD. */
    var onUserLocation: ((Location) -> Unit)? = null

    /** Fired with a pin's [Pin.id] when its marker/label is tapped. */
    var onPinClick: ((String) -> Unit)? = null

    /** Fired with (lat, lon) on a long-press anywhere on the map. */
    var onMapLongClick: ((Double, Double) -> Unit)? = null

    /** Fired on every camera change — for a caller-drawn overlay to re-project. */
    var onCameraChanged: (() -> Unit)? = null

    /** Fired on every single-tap with the tapped LatLng — for a caller-drawn
     *  overlay to hit-test its own pins in screen space. */
    var onMapClickAt: ((LatLng) -> Unit)? = null

    /** Fired every time a GL style finishes (re)loading and the base overlays
     *  (route/pins/me) are registered — the moment a caller can (re)install its
     *  own extra fill layers, which are lost on every style switch. */
    var onStyleReady: ((Style) -> Unit)? = null

    /** Add (or refresh) a choropleth fill + outline from a TYPED
     *  [FeatureCollection] (NOT a JSON string — MapLibre 11.7 silently drops
     *  string geojson, see [routeFeatureCollection]). Inserted BELOW the
     *  route/pins overlays so pins stay on top. Idempotent per id. */
    fun addFillLayer(
        sourceId: String, fillId: String, outlineId: String,
        fc: FeatureCollection, fillColor: String, fillOpacity: Float, lineColor: String,
        colorProp: String? = null,
    ) {
        val style = if (styleReady) map?.style else null
        style ?: return
        if (style.getSource(sourceId) == null) style.addSource(GeoJsonSource(sourceId, fc))
        else style.getSourceAs<GeoJsonSource>(sourceId)?.setGeoJson(fc)
        val anchor = style.getLayer(LYR_ROUTE)
        // A data-driven colour (per-feature "col" property) OR a constant fill.
        val colorExpr =
            if (colorProp != null) PropertyFactory.fillColor(Expression.toColor(Expression.get(colorProp)))
            else PropertyFactory.fillColor(fillColor)
        // Re-added on every style reload; if the layer already exists, refresh
        // its paint so a paint-mode switch takes effect without a full rebuild.
        style.getLayer(fillId)?.let { (it as? FillLayer)?.setProperties(colorExpr, PropertyFactory.fillOpacity(fillOpacity)) }
        if (style.getLayer(fillId) == null) {
            val fill = FillLayer(fillId, sourceId).withProperties(colorExpr, PropertyFactory.fillOpacity(fillOpacity))
            if (anchor != null) style.addLayerBelow(fill, LYR_ROUTE) else style.addLayer(fill)
        }
        if (style.getLayer(outlineId) == null) {
            val line = LineLayer(outlineId, sourceId).withProperties(
                PropertyFactory.lineColor(lineColor),
                PropertyFactory.lineWidth(1f),
                PropertyFactory.lineOpacity(0.9f),
            )
            if (anchor != null) style.addLayerBelow(line, LYR_ROUTE) else style.addLayer(line)
        }
    }

    /** Remove a fill layer previously added by [addFillLayer]. */
    fun removeFillLayer(sourceId: String, fillId: String, outlineId: String) {
        val style = map?.style ?: return
        style.getLayer(outlineId)?.let { style.removeLayer(it) }
        style.getLayer(fillId)?.let { style.removeLayer(it) }
        style.getSource(sourceId)?.let { style.removeSource(it) }
    }

    /** Feature count a fill source reports — test hook for the FillLayer path. */
    fun debugFillFeatureCount(sourceId: String): Int =
        runCatching {
            map?.style?.getSourceAs<GeoJsonSource>(sourceId)
                ?.querySourceFeatures(null as Expression?)?.size ?: -1
        }.getOrDefault(-2)

    /** Feature count the native pin source reports — proves the CircleLayer pins
     *  render (typed FeatureCollection) on this stack. */
    fun debugPinFeatureCount(): Int = debugFillFeatureCount(SRC_PINS)

    /** Where the map is in its bring-up (test diagnostics: a pin count of -1 alone cannot say which step never happened). */
    fun debugState(): String = "mapView=${mapView != null} attached=${mapView?.isAttachedToWindow} size=${mapView?.width}x${mapView?.height} " +
        "shown=${mapView?.isShown} map=${map != null} style=${map?.style != null} styleReady=$styleReady styleKey=$styleKey " +
        "viewCreated=${view != null} resumed=$isResumed forwarded=$forwarded viewLifecycle=${viewLifecycleOwnerLiveData.value?.lifecycle?.currentState}"

    /** Project a geo coordinate to a screen pixel (null until the map is ready).
     *  Lets a caller draw its own pin overlay on top of the map — bypassing the
     *  GeoJSON/CircleLayer pin path. */
    fun screenFor(lat: Double, lon: Double): android.graphics.PointF? =
        map?.projection?.toScreenLocation(LatLng(lat, lon))

    private var mapView: MapView? = null
    private var map: MapLibreMap? = null
    private var styleReady = false
    /** The lifecycle events the MapView was handed (test diagnostics: a MapView never started never gets its GL surface). */
    private var forwarded = ""

    private var pins: List<Pin> = emptyList()
    private var me: LatLng? = null
    private var routeGeometry: List<DoubleArray> = emptyList()  // [lat,lon] points
    // Compose reads these (the style sheet's tick, the 3D button's dimming); the map code writes them.
    private var styleKey by mutableStateOf("dark")
    private var styleMenu by mutableStateOf(false)
    private var savedState: Bundle? = null

    private val nav3d: Boolean get() = arguments?.getBoolean(ARG_NAV3D, false) ?: false
    private val showFab: Boolean get() = arguments?.getBoolean(ARG_FAB, true) ?: true
    private val autoLocate: Boolean get() = arguments?.getBoolean(ARG_AUTOLOCATE, false) ?: false
    /** Start at a whole-world camera instead of the user's last GPS fix —
     *  for global-overview screens (Explored). Without this, a device with
     *  tracker history opens the map zoomed ~14 into the user's own city and
     *  pins on other continents are simply off-screen ("empty map"), while a
     *  fresh device/emulator (no fix → world zoom) looks fine — the exact
     *  device-vs-CI split that hid the Explored bug. */
    private val worldView: Boolean get() = arguments?.getBoolean(ARG_WORLD_VIEW, false) ?: false
    /** Render the map into a TextureView (not the default SurfaceView) so a
     *  caller-drawn overlay (Explored's pins) composites in the SAME frame as
     *  the map and stays glued during pan/zoom instead of trailing/shaking. */
    private val textureMode: Boolean get() = arguments?.getBoolean(ARG_TEXTURE, false) ?: false
    private var autoLocateDone = false

    // Fading scale bar (bottom-right): shows while the zoom changes, fades on idle.
    private val scaleBar = MapsScaleBarState()
    private var lastScaleZoom = Double.NaN

    // Cockpit-mode camera overrides (null → fall back to nav3d defaults). Set via [applyNavMode].
    private var modeZoom: Double? = null
    private var modeTilt: Double? = null
    private var modeFollowBearing: Boolean = true
    private val effZoom: Double get() = modeZoom ?: if (nav3d) NAV_ZOOM else 16.0
    private val effTilt: Double get() = modeTilt ?: if (nav3d) NAV_TILT else if (manual3d) TILT_3D else 0.0

    // User-toggled 3D buildings tilt (independent of nav3d cockpit mode).
    // Persisted so it survives style switches / process death. Applied lazily
    // — the pref read needs a Context, unavailable until onCreateView.
    private var manual3d by mutableStateOf(false)

    override fun palette(): KitPalette = MapsInk.palette()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedState = savedInstanceState
    }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val mv = remember { createMapView(ctx) }
        // The MapView is a drawn View with its own lifecycle: forward the view's (the observer is
        // caught up to the current state when added, so a late composition still gets start/resume).
        // onDestroy stays in onDestroyView, which runs whether or not the composition is still up.
        val lifecycle = viewLifecycleOwner.lifecycle
        DisposableEffect(lifecycle, mv) {
            val observer = LifecycleEventObserver { _, event ->
                forwarded += event.name.removePrefix("ON_") + ","
                when (event) {
                    Lifecycle.Event.ON_START -> mv.onStart()
                    Lifecycle.Event.ON_RESUME -> mv.onResume()
                    Lifecycle.Event.ON_PAUSE -> mv.onPause()
                    Lifecycle.Event.ON_STOP -> mv.onStop()
                    else -> {}
                }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        Box(Modifier.fillMaxSize()) {
            AndroidView(factory = { mv }, modifier = Modifier.fillMaxSize())
            // Fading scale bar — bottom-right, below the FAB column; on every map.
            MapsScaleBar.Bar(scaleBar, Modifier.align(Alignment.BottomEnd).padding(16.dp))
            if (showFab) Fabs(Modifier.align(Alignment.BottomEnd))
            if (styleMenu) StyleSheet()
        }
    }

    /** Creates the MapLibre view and wires its listeners; runs once per view creation. */
    private fun createMapView(ctx: android.content.Context): MapView {
        MapLibre.getInstance(ctx)   // idempotent one-shot init.
        MapTileCache.ensure(ctx)    // #2039 the declared ambient tile cache, once per process

        // Every screen's raw style request (an explicit ARG_STYLE, else DARK —
        // Cloud Nav is a dark-mode app) resolves through the user's Basemap
        // choice: an explicit pin wins outright; otherwise the family preference
        // maps this screen's raster pick to its vector/hybrid equivalent
        // (dark → vector_dark by default).
        val rawStyle = arguments?.getString(ARG_STYLE) ?: "dark"
        val basemapPrefs = MapsBasemapPrefs(ctx)
        styleKey = basemapPrefs.resolve(rawStyle)
        manual3d = basemapPrefs.is3d

        val prefs = MapsTrackerPrefs(ctx)
        val initialLat = if (worldView) 15.0 else if (prefs.hasLastFix()) prefs.lastFixLat else 20.0
        val initialLon = if (worldView) 0.0 else if (prefs.hasLastFix()) prefs.lastFixLon else 0.0
        val initialZoom = if (worldView) 0.8 else if (prefs.hasLastFix()) 14.0 else 2.0

        val mv = if (textureMode)
            MapView(ctx, MapLibreMapOptions.createFromAttributes(ctx).textureMode(true))
        else MapView(ctx)
        mapView = mv
        mv.onCreate(savedState)

        mv.getMapAsync { m ->
            map = m
            // Native compass: appears when rotated, tap = snap back to north.
            m.uiSettings.isCompassEnabled = true
            // Two-finger drag to tilt between top-down and isometric --
            // matches the WebView terrain view's gesture. Verified this was
            // already the MapLibre Native SDK default (tiltGesturesEnabled
            // = true, pitch range 0-60 degrees, per its own source) with
            // nothing in this app disabling it or intercepting the touch
            // (no custom gesture detector, no ViewPager2/scroll-container
            // host anywhere in the codebase) -- made explicit here to
            // remove any doubt, not because a disabling cause was found.
            m.uiSettings.isTiltGesturesEnabled = true
            m.uiSettings.isRotateGesturesEnabled = true
            m.cameraPosition = CameraPosition.Builder()
                .target(LatLng(initialLat, initialLon))
                .zoom(initialZoom)
                .tilt(if (nav3d) NAV_TILT else 0.0)
                .build()
            applyStyle(styleKey, firstLoad = true)

            // Tap a pin → resolve its feature → echo the id back to the caller.
            m.addOnMapClickListener { latLng ->
                // Overlay-drawn pins (Explored) hit-test in screen space via
                // onMapClickAt; GeoJSON-layer pins (Places/etc) via onPinClick.
                onMapClickAt?.invoke(latLng)
                val cb = onPinClick ?: return@addOnMapClickListener false
                val pt = m.projection.toScreenLocation(latLng)
                val feats = m.queryRenderedFeatures(pt, LYR_PINS, LYR_PIN_LABELS)
                val id = feats.firstOrNull { it.hasProperty("id") }?.getStringProperty("id")
                if (!id.isNullOrEmpty()) { cb(id); true } else false
            }
            // Custom-overlay support (Explored draws its own dots on top): notify
            // on every camera change so the overlay re-projects, and expose the
            // projection. Bypasses the GeoJSON/CircleLayer pin path entirely.
            m.addOnCameraMoveListener { onCameraChanged?.invoke(); onScaleCameraChange(m, moving = true) }
            m.addOnCameraIdleListener { onCameraChanged?.invoke(); onScaleCameraChange(m, moving = false) }
            m.addOnMapLongClickListener { latLng ->
                val cb = onMapLongClick ?: return@addOnMapLongClickListener false
                cb(latLng.latitude, latLng.longitude); true
            }
        }
        return mv
    }

    /** The FAB column over the map: Space View, 3D buildings, map style, face north, locate-me. */
    @Composable
    private fun Fabs(modifier: Modifier) {
        val ctx = LocalContext.current
        val p = LocalKitPalette.current
        Column(
            modifier.padding(end = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.End,
        ) {
            // Space View: Solar System (planets/moons/orbits) + star dust +
            // constellations, stacked above the 3D FAB. Renamed from
            // "Constellations" -- see SpaceViewActivity/space_view.html.
            // (Terrain is NOT a separate FAB — it's an entry in the existing map-style
            // switcher sheet, same as any other basemap.)
            SmallFloatingActionButton(
                onClick = {
                    // The native AR "point phone at sky" view
                    // (com.diegonmarcos.cloudnav.sky.ConstellationsActivity)
                    // is still in the codebase, just not wired to this button.
                    val intent = android.content.Intent().apply {
                        setClassName(ctx.packageName, "com.diegonmarcos.cloudnav.SpaceViewActivity")
                    }
                    try {
                        ctx.startActivity(intent)
                    } catch (e: android.content.ActivityNotFoundException) {
                        Toast.makeText(ctx, "Space View unavailable", Toast.LENGTH_SHORT).show()
                    }
                },
                containerColor = p.surfaceSelected, contentColor = p.textPrimary,
                modifier = Modifier.testTag("maps:fab:space"),
            ) { Icon(painterResource(R.drawable.ic_constellation), contentDescription = "Space View") }

            // 3D buildings toggle (above the style switcher): dimmed when this style has none to extrude.
            SmallFloatingActionButton(
                onClick = {
                    if (!styleHasBuildings()) {
                        Toast.makeText(ctx, "Switch to a vector style to see 3D buildings", Toast.LENGTH_SHORT).show()
                    }
                    toggle3d()
                },
                containerColor = p.surfaceSelected, contentColor = p.textPrimary,
                modifier = Modifier.alpha(if (manual3d) 1f else if (styleHasBuildings()) 0.7f else 0.4f).testTag("maps:fab:3d"),
            ) { Icon(painterResource(R.drawable.ic_3d_cube), contentDescription = "Toggle 3D buildings") }

            // Map-style switcher.
            SmallFloatingActionButton(
                onClick = { styleMenu = true },
                containerColor = p.surfaceSelected, contentColor = p.textPrimary,
                modifier = Modifier.testTag("maps:fab:style"),
            ) { Icon(painterResource(R.drawable.ic_map_layers), contentDescription = "Switch map style") }

            // Reset-to-north (between switcher and locate-me).
            SmallFloatingActionButton(
                onClick = { resetNorth() },
                containerColor = p.surfaceSelected, contentColor = p.textPrimary,
                modifier = Modifier.testTag("maps:fab:north"),
            ) { Icon(painterResource(R.drawable.ic_compass_north), contentDescription = "Face north") }

            // Locate-me (bottom of the stack).
            FloatingActionButton(
                onClick = { recenterOnUser() },
                containerColor = p.accent, contentColor = p.tileInk,
                modifier = Modifier.testTag("maps:fab:locate"),
            ) { Icon(painterResource(R.drawable.ic_my_location), contentDescription = "Find my location") }
        }
    }

    // ── public API ───────────────────────────────────────────────────
    fun setPins(newPins: List<Pin>) {
        pins = newPins
        android.util.Log.i("MapPins", "setPins ${newPins.size} inst=${System.identityHashCode(this)} styleReady=$styleReady")
        pushPins()
    }
    fun clearPins() = setPins(emptyList())

    fun centerTarget(): Pair<Double, Double>? =
        map?.cameraPosition?.target?.let { it.latitude to it.longitude }

    /** Current map zoom (MapLibre scale: ~1 = whole world, ~15 = street). Used
     *  by the Explored pin overlay to size dots relative to zoom. */
    fun currentZoom(): Double = map?.cameraPosition?.zoom ?: 2.0

    /** Last my-location fix, or null. The Routes "Your location" origin. */
    fun myLatLon(): Pair<Double, Double>? = me?.let { it.latitude to it.longitude }

    /** Draw a route line through [geometry] ([lat,lon] points). Empty clears. */
    fun setRoute(geometry: List<DoubleArray>) { routeGeometry = geometry; pushRoute() }
    fun clearRoute() = setRoute(emptyList())

    fun visibleBounds(): DoubleArray? {
        val b = map?.projection?.visibleRegion?.latLngBounds ?: return null
        return doubleArrayOf(b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast)
    }

    fun recenter(lat: Double, lon: Double, zoom: Double = 15.0) {
        map?.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom)
                    .tilt(effTilt).build()
            )
        )
    }

    /** Rotate the camera back to north-up (bearing 0), keeping target/zoom. */
    fun resetNorth() {
        map?.animateCamera(CameraUpdateFactory.bearingTo(0.0))
    }

    /** True when the current style is vector (not raster, not the satellite
     *  hybrid) — the only kind that carries real building geometry to extrude. */
    fun styleHasBuildings(): Boolean {
        val s = MapStyles.get(styleKey)
        return s.vectorStyleUrl != null && !s.hybrid
    }

    /** Flip the manual "3D buildings" tilt on/off, animating the camera to the
     *  new [effTilt] while preserving target/zoom/bearing. Persisted so it
     *  survives style switches and process death; independent of nav3d's
     *  transient cockpit tilt (never touches [modeTilt]). */
    fun toggle3d() {
        manual3d = !manual3d
        context?.let { MapsBasemapPrefs(it).is3d = manual3d }
        val cur = map?.cameraPosition ?: return
        val b = CameraPosition.Builder(cur).tilt(effTilt)
        // Building geometry only exists in z14+ vector tiles; if the user turns
        // 3D on while zoomed out, lift to street level so buildings are actually
        // in frame (otherwise the tilt reveals an empty flat map — "nothing
        // happens"). Leave zoom alone when turning 3D off.
        if (manual3d && cur.zoom < 15.0) b.zoom(16.5)
        map?.animateCamera(CameraUpdateFactory.newCameraPosition(b.build()))
    }

    /** Current manual-3D toggle state — the 3D FAB reflects this on rebuild. */
    fun is3dOn(): Boolean = manual3d

    /** Keep the scale bar current; reveal it on a zoom change, fade it on idle. */
    private fun onScaleCameraChange(m: MapLibreMap, moving: Boolean) {
        val sb = scaleBar
        val cam = m.cameraPosition
        val lat = cam.target?.latitude ?: return
        sb.update(m.projection.getMetersPerPixelAtLatitude(lat), MapsScaleBar.maxWidthPx(resources.displayMetrics.density))
        if (moving) {
            val zoomChanged = lastScaleZoom.isNaN() || kotlin.math.abs(cam.zoom - lastScaleZoom) > 0.01
            if (zoomChanged) { sb.showNow(); lastScaleZoom = cam.zoom }
        } else {
            sb.scheduleHide()
        }
    }

    /**
     * Test/diagnostic probe (MAIN THREAD only): first = feature count in the
     * pins GeoJSON source (data plumbed into the style), second = pin circles
     * actually RENDERED in the current viewport (GL really drew them). -1 =
     * map/style not ready yet. Backs the CI emulator render test
     * (ExploredRenderTest) — the machine check this screen never had while it
     * shipped broken four times on static review alone.
     */
    /** Test/diagnostic: render the current GL map (basemap + pins) to a Bitmap
     *  offscreen — works on a headless emulator where UiAutomation screenshots
     *  return null. Backs ExploredRenderTest's evidence PNG. */
    fun snapshot(cb: (android.graphics.Bitmap) -> Unit) {
        val m = map ?: return
        m.snapshot(cb)
    }

    fun pinProbe(): Pair<Int, Int> {
        val m = map ?: return -1 to -1
        val src = runCatching {
            m.style?.getSourceAs<GeoJsonSource>(SRC_PINS)
                ?.querySourceFeatures(null as Expression?)?.size ?: -1
        }.getOrDefault(-1)
        val mv = mapView ?: return src to -1
        if (mv.width == 0 || mv.height == 0) return src to -1
        val rendered = runCatching {
            m.queryRenderedFeatures(
                android.graphics.RectF(0f, 0f, mv.width.toFloat(), mv.height.toFloat()),
                LYR_PINS,
            ).size
        }.getOrDefault(-1)
        return src to rendered
    }

    /**
     * Retune the live camera + basemap for a cockpit mode (Navigation tab).
     * Switches the raster style if it changed, updates zoom/tilt/heading-follow,
     * and re-frames on the last known position (or fetches one).
     */
    fun applyNavMode(zoom: Double, tilt: Double, rawStyleKey: String, followBearing: Boolean) {
        modeZoom = zoom; modeTilt = tilt; modeFollowBearing = followBearing
        val ctx = context
        val resolved = if (ctx != null) MapsBasemapPrefs(ctx).resolve(rawStyleKey) else rawStyleKey
        val m = map
        if (m == null) { this.styleKey = resolved; return }  // pre-map: onCreate reads styleKey
        if (resolved != this.styleKey) {
            this.styleKey = resolved
            applyStyle(resolved, firstLoad = false)
        }
        val here = me
        if (here != null) {
            m.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(here).zoom(zoom).tilt(tilt)
                        .bearing(if (followBearing) m.cameraPosition.bearing else 0.0).build()
                )
            )
        } else recenterOnUser()
    }

    fun fitTo(pts: List<Pin>) {
        val m = map ?: return
        val all = (pts.map { LatLng(it.lat, it.lon) } + listOfNotNull(me))
        if (all.isEmpty()) return
        if (all.size == 1) { recenter(all[0].latitude, all[0].longitude, 15.0); return }
        // getCameraForLatLngBounds is NULLABLE — for very wide (multi-continent)
        // bounds it can fail, and the old newLatLngBounds animateCamera then
        // silently no-ops, leaving the camera wherever it was (e.g. zoomed into
        // the user's home city with every pin off-screen). Fall back to an
        // explicit centred world-ish view so the pins are ALWAYS on screen.
        runCatching {
            val bounds = LatLngBounds.Builder().apply { all.forEach { include(it) } }.build()
            val pad = dp(48)
            val cam = m.getCameraForLatLngBounds(bounds, intArrayOf(pad, pad, pad, pad))
            if (cam != null) {
                m.animateCamera(CameraUpdateFactory.newCameraPosition(cam))
            } else {
                val cLat = all.map { it.latitude }.average()
                val cLon = all.map { it.longitude }.average()
                m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(cLat, cLon), 1.0))
            }
        }.onFailure {
            val cLat = all.map { it.latitude }.average()
            val cLon = all.map { it.longitude }.average()
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(cLat, cLon), 1.0))
        }
    }

    fun recenterOnUser() {
        val ctx = context ?: return
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) fetchAndCenter() else {
            // #1274 the host's Permissions page asks for location; this lib never does.
            toast("Permissions needed: Precise location")
            context?.let { MapsPermissions.openPermissions(it, listOf(Manifest.permission.ACCESS_FINE_LOCATION)) }
        }
    }

    // ── style switching ──────────────────────────────────────────────
    /** Tap the map-style FAB → a dark bottom sheet with a rich row per style
     *  (kind glyph + label + one-line description + a ✓ on the current one) — jump
     *  straight to one instead of blindly cycling through them. */
    @Composable
    private fun StyleSheet() {
        val ctx = LocalContext.current
        val p = LocalKitPalette.current
        MapsSheet(onDismiss = { styleMenu = false }) {
            Text("Map style", color = p.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp))
            MapStyles.order.forEach { key ->
                val s = MapStyles.get(key)
                val (glyph, kind) = when {
                    s.hybrid -> "🛰️" to "Imagery + English labels"
                    s.vectorStyleUrl != null -> "✨" to "Vector · English labels · sharp"
                    else -> "🗺️" to "Raster tiles"
                }
                val selected = key == styleKey
                Row(
                    Modifier.fillMaxWidth().testTag("maps:style:$key")
                        .background(if (selected) p.accent.copy(alpha = 0.12f) else p.surfaceSelected)
                        .clickable {
                            styleMenu = false
                            if (key != styleKey) {
                                styleKey = key
                                applyStyle(key, firstLoad = false)
                                toast("Map: ${s.label}")
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(glyph, fontSize = 22.sp, modifier = Modifier.padding(end = 14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.label, color = if (selected) p.accent else p.textPrimary, fontSize = 16.sp,
                            fontWeight = FontWeight.Medium)
                        Text(kind, color = p.textSecondary, fontSize = 12.sp)
                    }
                    if (selected) Text("✓", color = p.accent, fontSize = 18.sp)
                }
            }
            // Real 3D terrain (mountains that rise on tilt) + forest tint — MapLibre Native
            // (everything above) has no terrain support at all, so this is a separate
            // MapLibre GL JS WebView screen, listed here as a style-menu entry rather than
            // its own FAB. EXPERIMENTAL: loads gl-js from a CDN (no offline support yet).
            Row(
                Modifier.fillMaxWidth().testTag("maps:style:terrain")
                    .clickable {
                        styleMenu = false
                        val cam = map?.cameraPosition
                        val target = cam?.target
                        val intent = android.content.Intent().apply {
                            setClassName(ctx.packageName, "com.diegonmarcos.cloudnav.TerrainActivity")
                            if (target != null) {
                                putExtra("lat", target.latitude)
                                putExtra("lon", target.longitude)
                                putExtra("zoom", cam.zoom)
                            }
                        }
                        try {
                            ctx.startActivity(intent)
                        } catch (e: android.content.ActivityNotFoundException) {
                            Toast.makeText(ctx, "Terrain view unavailable", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🏔️", fontSize = 22.sp, modifier = Modifier.padding(end = 14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Terrain (experimental)", color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text("Real 3D mountains + forest · separate screen, online only", color = p.textSecondary, fontSize = 12.sp)
                }
            }
        }
    }

    /**
     * (Re)load the basemap + re-add our overlay sources/layers.
     *   • raster — inline JSON, synchronous.
     *   • vector — fetches + localizes a remote GL style off-thread ([VectorStyleLoader]).
     *   • hybrid — fetches a vector overlay and composites it over a raster
     *     style's imagery off-thread ([VectorStyleLoader.buildHybrid]).
     * Vector/hybrid network failure falls back to [Style.rasterFallback]
     * (toasted — never a blank map); [firstLoad]'s onMapReady/auto-locate only
     * fires once the eventual style actually applies.
     */
    private fun applyStyle(key: String, firstLoad: Boolean) {
        val m = map ?: return
        styleReady = false
        val s = MapStyles.get(key)
        when {
            s.hybrid -> {
                val base = MapStyles.get(s.baseStyleKey ?: "satellite")
                Thread {
                    val json = s.vectorOverlayUrl?.let { VectorStyleLoader.buildHybrid(base, it, s.labelFieldPref) }
                    ui { applyRemoteResult(json, s, m, firstLoad) }
                }.start()
            }
            s.vectorStyleUrl != null -> {
                Thread {
                    val json = VectorStyleLoader.loadLocalized(s.vectorStyleUrl, s.labelFieldPref, MapStyles.hillshade)
                    ui { applyRemoteResult(json, s, m, firstLoad) }
                }.start()
            }
            else -> m.setStyle(Style.Builder().fromJson(MapStyles.styleJson(s))) { style -> onStyleLoaded(style, m, firstLoad) }
        }
    }

    /** Applies a fetched vector/hybrid style JSON, or falls back to raster on failure. */
    private fun applyRemoteResult(json: String?, s: MapStyles.Style, m: MapLibreMap, firstLoad: Boolean) {
        if (json == null) {
            val fallback = s.rasterFallback ?: if (nav3d) "dark" else "light"
            toast("${s.label} unavailable — using raster")
            styleKey = fallback
            applyStyle(fallback, firstLoad)
            return
        }
        map?.setStyle(Style.Builder().fromJson(json)) { style -> onStyleLoaded(style, m, firstLoad) }
    }

    /** Re-add pins/route/me overlays after any style (re)load, raster or vector. */
    private fun onStyleLoaded(style: Style, m: MapLibreMap, firstLoad: Boolean) {
        // Route line FIRST so pins/me render on top of it.
        style.addSource(GeoJsonSource(SRC_ROUTE, routeFeatureCollection()))
        style.addLayer(
            LineLayer(LYR_ROUTE, SRC_ROUTE).withProperties(
                PropertyFactory.lineColor(COLOR_ROUTE),
                PropertyFactory.lineWidth(5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        )
        android.util.Log.i("MapPins", "onStyleLoaded pins=${pins.size} inst=${System.identityHashCode(this)} firstLoad=$firstLoad")
        style.addSource(GeoJsonSource(SRC_PINS, featureCollection(pins)))
        style.addLayer(
            CircleLayer(LYR_PINS, SRC_PINS).withProperties(
                // toColor: coerce the "color" STRING property to a colour —
                // a bare get() yields a string type the circle-color paint
                // won't accept, leaving pins uncoloured.
                PropertyFactory.circleColor(Expression.toColor(Expression.get("color"))),
                // Zoom-interpolated radius: small at world zoom (so hundreds of
                // pins don't overflow into a blob), larger zoomed in. Native GL,
                // so it stays glued to the map (no overlay shake).
                PropertyFactory.circleRadius(
                    Expression.interpolate(
                        Expression.linear(), Expression.zoom(),
                        Expression.stop(2f, 3f),
                        Expression.stop(6f, 7f),
                        Expression.stop(12f, 11f),
                    )
                ),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f),
            )
        )
        // Always-on title label above each pin (the "balloon" text).
        style.addLayer(
            SymbolLayer(LYR_PIN_LABELS, SRC_PINS).withProperties(
                PropertyFactory.textField(Expression.get("title")),
                PropertyFactory.textSize(12f),
                PropertyFactory.textColor("#FFFFFF"),
                PropertyFactory.textHaloColor("#101418"),
                PropertyFactory.textHaloWidth(1.6f),
                PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                PropertyFactory.textOffset(arrayOf(0f, 0.9f)),
                PropertyFactory.textAllowOverlap(false),
                PropertyFactory.textOptional(true),
            )
        )
        // DIAGNOSTIC: is the pins source/layer actually registered in the
        // style, and how many layers total? (Confirms addSource/addLayer took.)
        android.util.Log.i(
            "MapPins",
            "styleState src=${style.getSource(SRC_PINS) != null} " +
                "layer=${style.getLayer(LYR_PINS) != null} " +
                "totalLayers=${style.layers.size} firstPinLayerAbove=${style.layers.indexOfFirst { it.id == LYR_PINS }}",
        )
        // Delayed self-query from inside the fragment (avoids the external
        // probe's timing): how many features does the source report once tiles
        // have had a moment to load?
        mapView?.postDelayed({
            val n = runCatching {
                map?.style?.getSourceAs<GeoJsonSource>(SRC_PINS)
                    ?.querySourceFeatures(null as Expression?)?.size ?: -1
            }.getOrDefault(-2)
            android.util.Log.i("MapPins", "selfQuery SRC_PINS features=$n")
        }, 4000)
        style.addSource(GeoJsonSource(SRC_ME, featureCollection(emptyList())))
        style.addLayer(
            CircleLayer(LYR_ME, SRC_ME).withProperties(
                PropertyFactory.circleColor(COLOR_ME),
                PropertyFactory.circleRadius(8f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(3f),
            )
        )
        styleReady = true
        pushMe()
        pushRoute()
        // Let callers (re)install their own extra fill layers — they are wiped
        // by every style switch, so this must fire on EVERY style load.
        onStyleReady?.invoke(style)
        if (firstLoad) {
            onMapReady?.invoke(m)
            // Auto-locate once on open (Routes) → drops the my-location dot
            // and fires onUserLocation so the route can auto-render.
            if (autoLocate && !autoLocateDone) { autoLocateDone = true; recenterOnUser() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchAndCenter() {
        val ctx = context ?: return
        val fused = LocationServices.getFusedLocationProviderClient(ctx)
        // #1666 one-shot, from Locate (or the Routes page's open): noted in the app's location-use ledger.
        com.diegonmarcos.superapp.perms.LocationUse.note(ctx, "libs:maps MapsMapFragment.fetchAndCenter (map open / Locate)",
            "FusedLocationProviderClient.lastLocation / getCurrentLocation", com.diegonmarcos.superapp.perms.LocationUse.Trigger.BUTTON)
        fused.lastLocation.addOnSuccessListener { last ->
            if (last != null) onLoc(last)
            else fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
                .addOnSuccessListener { cur -> if (cur != null) onLoc(cur) else toast("No location fix yet") }
                .addOnFailureListener { toast("Location unavailable") }
        }.addOnFailureListener { toast("Location unavailable") }
    }

    private fun onLoc(loc: Location) {
        me = LatLng(loc.latitude, loc.longitude)
        pushMe()
        onUserLocation?.invoke(loc)
        map?.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(loc.latitude, loc.longitude))
                    .zoom(effZoom)
                    .tilt(effTilt)
                    .bearing(if (modeFollowBearing && loc.hasBearing()) loc.bearing.toDouble() else 0.0)
                    .build()
            )
        )
    }

    // ── GeoJSON plumbing ─────────────────────────────────────────────
    private fun pushPins() {
        if (!styleReady) return
        map?.style?.getSourceAs<GeoJsonSource>(SRC_PINS)?.setGeoJson(featureCollection(pins))
    }

    private fun pushMe() {
        if (!styleReady) return
        val list = me?.let { listOf(Pin(it.latitude, it.longitude, COLOR_ME)) } ?: emptyList()
        map?.style?.getSourceAs<GeoJsonSource>(SRC_ME)?.setGeoJson(featureCollection(list))
    }

    private fun pushRoute() {
        if (!styleReady) return
        map?.style?.getSourceAs<GeoJsonSource>(SRC_ROUTE)?.setGeoJson(routeFeatureCollection())
    }

    /** A FeatureCollection holding one LineString. Typed MapLibre geojson —
     *  NOT a raw JSON string: under MapLibre 11.7 a String passed to
     *  GeoJsonSource/setGeoJson was NOT parsed into features (the source stayed
     *  empty → every pin invisible, `querySourceFeatures`=0). Root cause of the
     *  Explored "empty map" that survived six review-only fixes; only the CI
     *  emulator probe (src=0 with pins=228 confirmed delivered) pinned it down. */
    private fun routeFeatureCollection(): FeatureCollection {
        if (routeGeometry.size < 2) return FeatureCollection.fromFeatures(emptyList())
        val line = LineString.fromLngLats(routeGeometry.map { Point.fromLngLat(it[1], it[0]) })
        return FeatureCollection.fromFeatures(listOf(Feature.fromGeometry(line)))
    }

    private fun featureCollection(items: List<Pin>): FeatureCollection =
        FeatureCollection.fromFeatures(
            items.map { p ->
                Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
                    addStringProperty("color", p.color)
                    addStringProperty("title", p.title)
                    addStringProperty("id", p.id)
                }
            }
        )

    private fun toast(msg: String) { context?.let { Toast.makeText(it, msg, Toast.LENGTH_SHORT).show() } }
    private fun ui(block: () -> Unit) { if (!isAdded) return; activity?.runOnUiThread { if (isAdded) block() } }
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onLowMemory(){ super.onLowMemory(); mapView?.onLowMemory() }
    override fun onDestroyView() {
        mapView?.onDestroy(); mapView = null; map = null; styleReady = false; styleMenu = false
        super.onDestroyView()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState); mapView?.onSaveInstanceState(outState)
    }

    companion object {
        const val ARG_NAV3D = "nav3d"
        const val ARG_FAB   = "fab"
        const val ARG_STYLE = "style"
        const val ARG_AUTOLOCATE = "autolocate"
        const val ARG_WORLD_VIEW = "world_view"
        const val ARG_TEXTURE = "texture_mode"

        const val COLOR_RESULT = "#D93025"
        const val COLOR_PLACE  = "#1A73E8"
        const val COLOR_DAY    = "#0B8043"
        const val COLOR_ME     = "#1A73E8"

        private const val SRC_PINS  = "pins-src"
        private const val LYR_PINS  = "pins-layer"
        private const val LYR_PIN_LABELS = "pins-labels"
        private const val SRC_ME    = "me-src"
        private const val LYR_ME    = "me-layer"
        private const val SRC_ROUTE = "route-src"
        private const val LYR_ROUTE = "route-layer"
        private const val COLOR_ROUTE = "#1A73E8"

        private const val NAV_TILT = 55.0
        private const val NAV_ZOOM = 18.0
        private const val TILT_3D = 60.0

        fun newInstance(
            nav3d: Boolean = false,
            fab: Boolean = true,
            style: String? = null,
            autoLocate: Boolean = false,
            worldView: Boolean = false,
            textureMode: Boolean = false,
        ) =
            MapsMapFragment().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_NAV3D, nav3d)
                    putBoolean(ARG_FAB, fab)
                    putBoolean(ARG_AUTOLOCATE, autoLocate)
                    putBoolean(ARG_WORLD_VIEW, worldView)
                    putBoolean(ARG_TEXTURE, textureMode)
                    if (style != null) putString(ARG_STYLE, style)
                }
            }
    }
}
