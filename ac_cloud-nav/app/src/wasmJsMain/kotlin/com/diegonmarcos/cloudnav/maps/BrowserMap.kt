@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudnav.maps

import com.diegonmarcos.cloudnav.CockpitMode
import com.diegonmarcos.cloudnav.places.PinKind
import com.diegonmarcos.cloudnav.places.PlaceMap
import com.diegonmarcos.cloudnav.routes.NavMap
import com.diegonmarcos.cloudnav.routes.RouteMap
import kotlin.js.JsAny
import kotlin.js.JsArray
import kotlin.js.JsModule
import kotlin.js.JsNumber
import kotlin.js.get
import kotlin.js.toDouble
import kotlin.math.hypot

/** MapLibre GL JS, bundled into the page from npm. */
@JsModule("maplibre-gl")
private external object MapLibreLib : JsAny

/**
 * A map under the Compose canvas: a fixed div on the document, below the page's root, seen through the hole the page's map
 * slot clears. It takes no input of its own; the slot's gestures move it, so Compose's controls over it keep theirs.
 */
@JsFun(
    """(lib) => {
      const M = lib.default || lib;
      const root = document.getElementById('root');
      root.style.position = 'relative'; root.style.zIndex = '1';
      if (!document.getElementById('nav-map-css')) {
        const css = document.createElement('style'); css.id = 'nav-map-css';
        css.textContent = '.maplibregl-map{overflow:hidden}.maplibregl-canvas{position:absolute;left:0;top:0}.maplibregl-marker{position:absolute;top:0;left:0;will-change:transform}';
        document.head.appendChild(css);
      }
      const div = document.createElement('div');
      div.style.cssText = 'position:fixed;z-index:0;left:0;top:0;width:1px;height:1px;visibility:hidden';
      document.body.appendChild(div);
      const map = new M.Map({ container: div, style: { version: 8, sources: {}, layers: [] }, center: [0, 20], zoom: 1.5,
        interactive: false, attributionControl: false, preserveDrawingBuffer: true });
      const h = { M, div, map, markers: [], route: null, state: { stage: 'style', lastError: null, shownMs: -1 }, started: Date.now() };
      // a refused tile or style is reported, not thrown: the page stays usable
      map.on('error', (e) => { h.state.lastError = String((e.error && e.error.message) || e.type); console.warn('map: ' + h.state.lastError); });
      h.draw = () => {
        if (!h.route) return;
        if (map.getSource('nav-route')) { map.getSource('nav-route').setData(h.route); return; }
        try {
          map.addSource('nav-route', { type: 'geojson', data: h.route });
          map.addLayer({ id: 'nav-route', type: 'line', source: 'nav-route', layout: { 'line-join': 'round', 'line-cap': 'round' },
            paint: { 'line-color': '#4DA3FF', 'line-width': 6 } });
        } catch (e) {}
      };
      map.on('styledata', () => h.draw());
      map.on('idle', () => { if (map.isStyleLoaded() && map.areTilesLoaded() && h.state.shownMs < 0) { h.state.shownMs = Date.now() - h.started; h.state.stage = 'shown'; } });
      return h;
    }""",
)
private external fun jsCreate(lib: JsAny): JsAny

/** The page shows this map: the walk reads its state and how much of it is painted. */
@JsFun(
    """(h, x, y, w, hh) => {
      const s = h.div.style;
      s.left = x + 'px'; s.top = y + 'px'; s.width = w + 'px'; s.height = hh + 'px'; s.visibility = 'visible';
      h.map.resize();
      window.__cad = h.state;
      window.cadPaint = () => {
        const c = document.createElement('canvas'); c.width = 64; c.height = 64;
        const x2 = c.getContext('2d'); x2.drawImage(h.map.getCanvas(), 0, 0, 64, 64);
        const d = x2.getImageData(0, 0, 64, 64).data, n = new Map();
        for (let i = 0; i < d.length; i += 4) { const k = (d[i] << 16) | (d[i + 1] << 8) | d[i + 2]; n.set(k, (n.get(k) || 0) + 1); }
        let most = 0; for (const v of n.values()) if (v > most) most = v;
        return { pct: 100 * (1 - most / 4096) };
      };
    }""",
)
private external fun jsPlace(h: JsAny, x: Double, y: Double, width: Double, height: Double)

@JsFun("(h) => { h.div.style.visibility = 'hidden'; }")
private external fun jsHide(h: JsAny)

@JsFun(
    """(h, style, inline, overlay) => {
      const next = inline ? JSON.parse(style) : style;
      if (!overlay) { h.map.setStyle(next); return; }
      // imagery with the overlay's roads and labels on it
      fetch(overlay, { credentials: 'omit' }).then(r => r.json()).then(o => {
        next.sources = Object.assign({}, o.sources, next.sources);
        next.glyphs = o.glyphs || next.glyphs;
        next.sprite = o.sprite;
        next.layers = next.layers.concat((o.layers || []).filter(l => l.type === 'symbol' || (l.type === 'line' && l['source-layer'] === 'transportation')));
        h.map.setStyle(next);
      }).catch(() => h.map.setStyle(next));
    }""",
)
private external fun jsStyle(h: JsAny, style: String, inline: Boolean, overlay: String)

@JsFun("(h, lat, lon, zoom) => h.map.jumpTo(zoom > 0 ? { center: [lon, lat], zoom: zoom } : { center: [lon, lat] })")
private external fun jsCenter(h: JsAny, lat: Double, lon: Double, zoom: Double)

@JsFun("(h, pitch, bearing) => h.map.jumpTo({ pitch: pitch, bearing: bearing })")
private external fun jsAim(h: JsAny, pitch: Double, bearing: Double)

@JsFun("(h, bearing) => h.map.jumpTo({ bearing: bearing })")
private external fun jsBearing(h: JsAny, bearing: Double)

@JsFun("(h, dx, dy) => h.map.panBy([dx, dy], { duration: 0 })")
private external fun jsPan(h: JsAny, dx: Double, dy: Double)

@JsFun("(h, by) => h.map.jumpTo({ zoom: h.map.getZoom() + by })")
private external fun jsZoom(h: JsAny, by: Double)

@JsFun("(h) => { const c = h.map.getCenter(); return [c.lat, c.lng]; }")
private external fun jsCentre(h: JsAny): JsArray<JsNumber>

@JsFun("(h) => { const b = h.map.getBounds(); return [b.getSouth(), b.getWest(), b.getNorth(), b.getEast()]; }")
private external fun jsBounds(h: JsAny): JsArray<JsNumber>

@JsFun("(h, x, y) => { const p = h.map.unproject([x, y]); return [p.lat, p.lng]; }")
private external fun jsUnproject(h: JsAny, x: Double, y: Double): JsArray<JsNumber>

@JsFun("(h, lat, lon) => { const p = h.map.project([lon, lat]); return [p.x, p.y]; }")
private external fun jsProject(h: JsAny, lat: Double, lon: Double): JsArray<JsNumber>

@JsFun("(h) => { h.markers.forEach(m => m.remove()); h.markers = []; }")
private external fun jsClearPins(h: JsAny)

@JsFun("(h, lat, lon, color) => h.markers.push(new h.M.Marker({ color: color }).setLngLat([lon, lat]).addTo(h.map))")
private external fun jsPin(h: JsAny, lat: Double, lon: Double, color: String)

/** [line] is `lat,lon;lat,lon;...`; empty removes the drawn route. */
@JsFun(
    """(h, line) => {
      const points = line ? line.split(';').map(p => p.split(',').map(Number)) : [];
      h.route = { type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: points.map(p => [p[1], p[0]]) } };
      h.draw();
      if (points.length > 1) h.fit(points);
    }""",
)
private external fun jsRoute(h: JsAny, line: String)

@JsFun(
    """(h, line) => {
      const points = line.split(';').map(p => p.split(',').map(Number));
      if (points.length === 1) { h.map.jumpTo({ center: [points[0][1], points[0][0]], zoom: 15 }); return; }
      const lats = points.map(p => p[0]), lons = points.map(p => p[1]);
      const size = Math.min(h.div.clientWidth, h.div.clientHeight);
      h.map.fitBounds([[Math.min(...lons), Math.min(...lats)], [Math.max(...lons), Math.max(...lats)]],
        { padding: Math.min(64, Math.floor(size / 4)), duration: 0 });
    }""",
)
private external fun jsFit(h: JsAny, line: String)

private fun JsArray<JsNumber>.pair(): Pair<Double, Double> = get(0)!!.toDouble() to get(1)!!.toDouble()

private const val PIN_RESULT = "#4DA3FF"
private const val PIN_PLACE = "#FB923C"
private const val PIN_REACH_PX = 28.0

/** One page's map. [onPinClick] gets the index of the tapped pin, as the phone's map does. */
class BrowserMap(private val styles: WebStyles, private val screenStyle: String) : PlaceMap, RouteMap, NavMap {
    private val h: JsAny by lazy { jsCreate(MapLibreLib) }
    private var pins: List<Pair<Double, Double>> = emptyList()
    private var shownStyle: String = ""
    private var followBearing = false

    /** The last fix the page got, or null while the browser has given none. */
    var user: Pair<Double, Double>? = null
        private set
    var onPinClick: (String) -> Unit = {}

    /** The style this page draws now. */
    var key: String = screenStyle
        private set

    fun attributionOf(style: String): String = styles.style(style).attribution

    fun place(x: Double, y: Double, width: Double, height: Double) = jsPlace(h, x, y, width, height)
    fun hide() = jsHide(h)

    fun useStyle(next: String) {
        key = next
        if (next == shownStyle) return
        shownStyle = next
        val s = styles.style(next)
        jsStyle(h, s.style, s.inline, s.overlayUrl)
    }

    fun nextStyle() = useStyle(styles.next(key))

    fun located(lat: Double, lon: Double, bearing: Double?) {
        val first = user == null
        user = lat to lon
        if (followBearing) {
            jsCenter(h, lat, lon, 0.0)
            bearing?.let { jsBearing(h, it) }
        } else if (first) {
            jsCenter(h, lat, lon, 15.0)
        }
    }

    fun panBy(dx: Double, dy: Double) = jsPan(h, dx, dy)
    fun zoomBy(by: Double) = jsZoom(h, by)
    fun at(x: Double, y: Double): Pair<Double, Double> = jsUnproject(h, x, y).pair()

    fun tap(x: Double, y: Double) {
        val hit = pins.indices.minByOrNull { distance(it, x, y) } ?: return
        if (distance(hit, x, y) <= PIN_REACH_PX) onPinClick(hit.toString())
    }

    // a marker's head sits above its point
    private fun distance(i: Int, x: Double, y: Double): Double {
        val (px, py) = jsProject(h, pins[i].first, pins[i].second).pair()
        return hypot(px - x, py - 20.0 - y)
    }

    private fun draw(points: List<Pair<Double, Double>>, color: String) {
        pins = points
        jsClearPins(h)
        points.forEach { jsPin(h, it.first, it.second, color) }
    }

    override fun myLatLon(): Pair<Double, Double>? = user
    override fun centerTarget(): Pair<Double, Double>? = jsCentre(h).pair()
    override fun visibleBounds(): DoubleArray? = jsBounds(h).let { b -> DoubleArray(4) { b.get(it)!!.toDouble() } }

    override fun show(hits: List<SearchHit>, kind: PinKind) {
        draw(hits.map { it.lat to it.lon }, if (kind == PinKind.RESULT) PIN_RESULT else PIN_PLACE)
        fitTo(pins)
    }

    override fun recenter(lat: Double, lon: Double, zoom: Double) = jsCenter(h, lat, lon, zoom)
    override fun setPins(points: List<Pair<Double, Double>>) = draw(points, PIN_RESULT)

    override fun fitTo(points: List<Pair<Double, Double>>) {
        if (points.isNotEmpty()) jsFit(h, points.joinToString(";") { "${it.first},${it.second}" })
    }

    override fun setRoute(geometry: List<DoubleArray>) = jsRoute(h, geometry.joinToString(";") { "${it[0]},${it[1]}" })
    override fun clearRoute() = jsRoute(h, "")

    override fun applyMode(mode: CockpitMode) {
        followBearing = mode.followBearing   // the slot draws mode.style as the phone resolves it
        jsAim(h, mode.tilt, 0.0)
        val at = user
        if (at != null) jsCenter(h, at.first, at.second, mode.zoom)
    }

    override fun showDestination(lat: Double, lon: Double) {
        setPins(listOf(lat to lon))
        user?.let { jsCenter(h, it.first, it.second, 0.0) }
    }
}
