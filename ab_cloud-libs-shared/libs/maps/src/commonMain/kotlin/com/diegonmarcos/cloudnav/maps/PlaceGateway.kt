package com.diegonmarcos.cloudnav.maps

// The place and routing requests behind interfaces: the APK answers them with HttpURLConnection, SQLite and SharedPreferences,
// the browser with fetch and localStorage.

/** One request to a provider; null on a non-2xx answer or no answer. */
interface PlaceHttp {
    suspend fun get(url: String): String?
    suspend fun postForm(url: String, body: String): String?
}

/** Search answers kept for the declared time. */
interface SearchCache {
    fun get(key: String, maxAgeMs: Long): String?
    fun put(key: String, json: String)
}

/** A named string store: what the user chose on this device. */
interface SettingsStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

/** [SearchCache] over a [SettingsStore], each entry `<written ms>|<json>`. */
class StoredSearchCache(private val store: SettingsStore, private val now: () -> Long) : SearchCache {
    override fun get(key: String, maxAgeMs: Long): String? {
        val entry = store.get(PREFIX + key) ?: return null
        val at = entry.substringBefore('|').toLongOrNull() ?: return null
        return if (now() - at > maxAgeMs) null else entry.substringAfter('|')
    }

    override fun put(key: String, json: String) = store.put(PREFIX + key, "${now()}|$json")

    private companion object {
        const val PREFIX = "search:"
    }
}

/** The provider chosen per slot (`active_search`, `active_reverse`, `active_poi`), the declared one until the user picks. */
class ProviderChoice(private val store: SettingsStore, private val declared: Map<String, String>) {
    fun active(slot: String): String = store.get("active_$slot") ?: declared[slot].orEmpty()
    fun choose(slot: String, id: String) = store.put("active_$slot", id)
}

class PlaceGateway(
    private val providers: List<MapsProvider>,
    private val choice: ProviderChoice,
    private val apiKey: (providerId: String) -> String,
    private val http: PlaceHttp,
    private val cache: SearchCache,
    private val cacheTtlMs: Long,
    private val routingEndpoint: String,
) {
    suspend fun reverse(lat: Double, lon: Double): ReverseResult? {
        val active = providers.firstOrNull { it.id == choice.active("reverse") } ?: return null
        val body = http.get(PlaceRequests.reverseUrl(active, lat, lon, apiKey(active.id))) ?: return null
        return PlaceParsing.reverse(active.id, body)
    }

    suspend fun search(query: String, focusLat: Double = 0.0, focusLon: Double = 0.0, limit: Int = 25, radiusKm: Double = 0.0): List<SearchHit> {
        if (query.isBlank()) return emptyList()
        val key = PlaceParsing.cacheKeyForward(query, focusLat, focusLon, radiusKm)
        cache.get(key, cacheTtlMs)?.let { return PlaceParsing.hitsFromJson(it).take(limit) }
        val active = PlaceRequests.searchProvider(providers, choice.active("search")) ?: return emptyList()
        val body = http.get(PlaceRequests.searchUrl(active, query, focusLat, focusLon, radiusKm, apiKey(active.id))) ?: return emptyList()
        return kept(key, PlaceParsing.search(active.id, body), limit)
    }

    suspend fun poi(tagQuery: String, south: Double, west: Double, north: Double, east: Double, limit: Int = 80): List<SearchHit> {
        if (tagQuery.isBlank()) return emptyList()
        val key = PlaceParsing.cacheKeyPoi(tagQuery, south, west, north, east)
        cache.get(key, cacheTtlMs)?.let { return PlaceParsing.hitsFromJson(it).take(limit) }
        val active = PlaceRequests.poiProvider(providers, choice.active("poi")) ?: return emptyList()
        val form = PlaceRequests.poiBody(tagQuery, south, west, north, east, limit) ?: return emptyList()
        val body = http.postForm(active.endpoint, form) ?: return emptyList()
        return kept(key, PlaceParsing.overpass(body), limit)
    }

    /** A route through two or more [stops] ([lat,lon] each); null on fewer or when the router gives none. */
    suspend fun route(mode: RouteMode, stops: List<DoubleArray>): RouteResult? {
        if (stops.size < 2) return null
        if (mode.engine == "geodesic") return RouteEngine.geodesic(mode, stops)
        val body = http.get(RouteEngine.valhallaUrl(routingEndpoint, mode, stops)) ?: return null
        return RouteEngine.valhalla(mode, stops, body)
    }

    /** Empties and failures are not cached. */
    private fun kept(key: String, hits: List<SearchHit>, limit: Int): List<SearchHit> {
        if (hits.isNotEmpty()) cache.put(key, PlaceParsing.hitsToJson(hits))
        return hits.take(limit)
    }
}
