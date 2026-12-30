package com.diegonmarcos.cloudnav.maps

import android.content.Context
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.cos
import kotlin.math.max

/**
 * Generic HTTP wrapper that resolves a coordinate against whichever
 * reverse-geocode provider is active in [MapsProviderPrefs]. Reads
 * the URL template + auth requirement from [MapsProviders] (data-
 * driven from build.json::ui.maps_providers), substitutes
 * `{lat}`/`{lon}`/`{key}`, fires a single HttpURLConnection, parses
 * the response per provider id.
 *
 * No OkHttp / Retrofit dependency added — plain stdlib keeps the
 * APK lean and avoids new transitive conflicts. ~50ms typical latency
 * per call against the public Nominatim/Photon endpoints, fair-use
 * compliant for one-user / one-Stop-per-few-minutes traffic.
 *
 * Caller responsibility:
 *   • Call OFF the main thread ([StopsEnricher] uses Thread{}).
 *   • Respect the 1 req/sec Nominatim fair-use ceiling — the enricher
 *     sleeps 1100ms between calls to be safe.
 *   • Pass a sane User-Agent — Nominatim REQUIRES it (returns 403
 *     otherwise); we send "CloudSuperApp/${BuildConfig.VERSION_NAME}".
 */
object MapsProviderClient {

    /** Reverse-geocode (lat,lon) → place names. Returns null on any
     *  network / parse failure; caller writes back enriched_at=now
     *  anyway so failed Stops aren't infinitely retried. */
    fun reverseGeocode(ctx: Context, lat: Double, lon: Double): ReverseResult? {
        val prefs = MapsProviderPrefs(ctx)
        val keys = MapsApiKeyPrefs(ctx)
        val all = MapsProviders.loadFromBuildConfig()
        val active = all.firstOrNull { it.id == prefs.activeReverse } ?: return null
        val url = active.endpoint
            .replace("{lat}", lat.toString())
            .replace("{lon}", lon.toString())
            .replace("{key}", keys.get(active.id))
        val body = fetch(url) ?: return null
        return PlaceParsing.reverse(active.id, body)
    }

    /**
     * Forward-geocode (search): free text → ranked list of places. Powers
     * the universal search bar — "Berlin", "Tokyo", "Café near me",
     * "Brandenburg Gate", a neighborhood, a country, anything. Hits the
     * ACTIVE search provider ([MapsProviderPrefs.activeSearch], data-driven
     * from build.json::ui.maps_active.search). [focusLat]/[focusLon] bias the
     * ranking toward the user's current map centre when the provider supports
     * it (Photon always, Nominatim ignores them harmlessly).
     *
     * MUST be called off the main thread (NetworkOnMainThreadException
     * otherwise). Returns an empty list on any network/parse failure.
     */
    fun forwardSearch(
        ctx: Context,
        query: String,
        focusLat: Double = 0.0,
        focusLon: Double = 0.0,
        limit: Int = 25,
        radiusKm: Double = 0.0,
    ): List<SearchHit> {
        if (query.isBlank()) return emptyList()
        // Cache hit? (≤ TTL old) — skip the network entirely. Scope (radius)
        // is part of the key so city/country/world cache separately.
        val db = MapsDb.get(ctx)
        val cacheKey = cacheKeyForward(query, focusLat, focusLon, radiusKm)
        db.cacheGet(cacheKey, cacheTtlMs())?.let { return PlaceParsing.hitsFromJson(it).take(limit) }

        val prefs = MapsProviderPrefs(ctx)
        val keys = MapsApiKeyPrefs(ctx)
        val all = MapsProviders.loadFromBuildConfig()
        val active = all.firstOrNull { it.id == prefs.activeSearch && it.searchEndpoint.isNotEmpty() }
            ?: all.firstOrNull { it.kinds.contains("search") && it.searchEndpoint.isNotEmpty() }
            ?: return emptyList()
        var url = active.searchEndpoint
            .replace("{q}", formEncode(query))
            .replace("{lat}", focusLat.toString())
            .replace("{lon}", focusLon.toString())
            .replace("{key}", keys.get(active.id))
        // Radius scope (City/Country) → bound the search to a box around the
        // user. Nominatim-family supports viewbox+bounded; Photon only biases.
        if (radiusKm > 0 && (focusLat != 0.0 || focusLon != 0.0) && PlaceParsing.isNominatimFamily(active.id)) {
            val latDeg = radiusKm / 111.0
            val lonDeg = radiusKm / (111.0 * max(0.1, cos(Math.toRadians(focusLat))))
            val west = focusLon - lonDeg; val east = focusLon + lonDeg
            val north = focusLat + latDeg; val south = focusLat - latDeg
            url += "&viewbox=$west,$north,$east,$south&bounded=1"
        }
        val body = fetch(url) ?: return emptyList()
        val hits = PlaceParsing.search(active.id, body)
        if (hits.isNotEmpty()) db.cachePut(cacheKey, PlaceParsing.hitsToJson(hits))  // don't cache empties/failures.
        return hits.take(limit)
    }

    /**
     * POI lookup: every place of a given category ([tagQuery] like
     * `amenity=bar`, `shop=supermarket`, `tourism=hotel`) inside the current
     * map viewport bounding box. Uses Overpass (the ACTIVE poi provider's
     * interpreter endpoint, POST body = Overpass QL). Returns nodes + the
     * centroid of ways/relations so big venues (a mall, a park) still pin.
     *
     * MUST be called off the main thread. Empty list on failure.
     */
    fun poiSearch(
        ctx: Context,
        tagQuery: String,
        south: Double, west: Double, north: Double, east: Double,
        limit: Int = 80,
    ): List<SearchHit> {
        if (tagQuery.isBlank()) return emptyList()
        val db = MapsDb.get(ctx)
        val cacheKey = cacheKeyPoi(tagQuery, south, west, north, east)
        db.cacheGet(cacheKey, cacheTtlMs())?.let { return PlaceParsing.hitsFromJson(it).take(limit) }

        val prefs = MapsProviderPrefs(ctx)
        val all = MapsProviders.loadFromBuildConfig()
        val active = all.firstOrNull { it.id == prefs.activePoi && it.endpoint.isNotEmpty() }
            ?: all.firstOrNull { it.kinds.contains("poi") && it.endpoint.isNotEmpty() }
            ?: return emptyList()
        // tagQuery is `key=value`; build a node/way/relation union query.
        val (k, v) = tagQuery.split("=").let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
        if (k.isBlank() || v.isBlank()) return emptyList()
        val bbox = "$south,$west,$north,$east"
        val ql = """
            [out:json][timeout:25];
            (
              node["$k"="$v"]($bbox);
              way["$k"="$v"]($bbox);
              relation["$k"="$v"]($bbox);
            );
            out center $limit;
        """.trimIndent()
        val body = postForm(active.endpoint, "data=" + formEncode(ql)) ?: return emptyList()
        val hits = PlaceParsing.overpass(body)
        if (hits.isNotEmpty()) db.cachePut(cacheKey, PlaceParsing.hitsToJson(hits))
        return hits.take(limit)
    }

    /** Single-shot GET. Returns the response body as a String, or null
     *  on any non-2xx / IOException. */
    private fun fetch(url: String): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", "CloudSuperApp/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally { conn.disconnect() }
    }.getOrNull()

    /** Single-shot POST (form-encoded). Used for Overpass QL. */
    private fun postForm(url: String, formBody: String): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 12000
            readTimeout = 30000
            setRequestProperty("User-Agent", "CloudNav/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Accept", "application/json")
        }
        try {
            conn.outputStream.use { os: OutputStream -> os.write(formBody.toByteArray()) }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally { conn.disconnect() }
    }.getOrNull()

    // ── search cache (forward + POI) ─────────────────────────────────
    // TTL is data-driven (build.json::ui.search_cache.ttl_days). New venues
    // appear slowly, so reusing a query/area for ~a month spares the fair-use
    // Nominatim/Overpass endpoints and makes repeat searches instant.
    private fun cacheTtlMs(): Long = BuildConfig.UI_SEARCH_CACHE_TTL_DAYS.toLong() * 86_400_000L

    /** Forward-search key — query (normalised) + focus rounded to ~11 km +
     *  radius scope so city/country/world cache separately. */
    fun cacheKeyForward(query: String, focusLat: Double, focusLon: Double, radiusKm: Double = 0.0): String =
        PlaceParsing.cacheKeyForward(query, focusLat, focusLon, radiusKm)

    /** POI key — tag + viewport rounded to ~1.1 km so re-searching the same
     *  view hits the cache. */
    fun cacheKeyPoi(tag: String, s: Double, w: Double, n: Double, e: Double): String =
        PlaceParsing.cacheKeyPoi(tag, s, w, n, e)
}
