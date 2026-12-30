package com.diegonmarcos.cloudnav.maps

import android.content.Context
import kotlinx.coroutines.runBlocking

/**
 * The blocking face of [PlaceGateway] for the APK's own threads: the provider active in [MapsProviderPrefs], the
 * URL templates from build.json::ui.maps_providers, the answers cached in [MapsDb].
 *
 * Caller responsibility:
 *   • Call OFF the main thread ([StopsEnricher] uses Thread{}).
 *   • Respect the 1 req/sec Nominatim fair-use ceiling — the enricher
 *     sleeps 1100ms between calls to be safe.
 */
object MapsProviderClient {

    /** Reverse-geocode (lat,lon) → place names. Returns null on any
     *  network / parse failure; caller writes back enriched_at=now
     *  anyway so failed Stops aren't infinitely retried. */
    fun reverseGeocode(ctx: Context, lat: Double, lon: Double): ReverseResult? =
        runBlocking { androidPlaces(ctx).reverse(lat, lon) }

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
    ): List<SearchHit> = runBlocking { androidPlaces(ctx).search(query, focusLat, focusLon, limit, radiusKm) }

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
    ): List<SearchHit> = runBlocking { androidPlaces(ctx).poi(tagQuery, south, west, north, east, limit) }

    /** Forward-search key — query (normalised) + focus rounded to ~11 km +
     *  radius scope so city/country/world cache separately. */
    fun cacheKeyForward(query: String, focusLat: Double, focusLon: Double, radiusKm: Double = 0.0): String =
        PlaceParsing.cacheKeyForward(query, focusLat, focusLon, radiusKm)

    /** POI key — tag + viewport rounded to ~1.1 km so re-searching the same
     *  view hits the cache. */
    fun cacheKeyPoi(tag: String, s: Double, w: Double, n: Double, e: Double): String =
        PlaceParsing.cacheKeyPoi(tag, s, w, n, e)
}
