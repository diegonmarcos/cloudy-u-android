package com.diegonmarcos.cloudnav.maps

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL

// The APK's side of PlaceGateway: HttpURLConnection, the places_cache table and the two preference files.

/** A GET carries [agent] and the given timeouts; the Overpass POST its own, longer ones. */
internal class UrlPlaceHttp(private val agent: String, private val connectMs: Int, private val readMs: Int) : PlaceHttp {
    override suspend fun get(url: String): String? = call(url, agent, connectMs, readMs, null)

    override suspend fun postForm(url: String, body: String): String? = call(url, "CloudNav/${BuildConfig.VERSION_NAME}", 12000, 30000, body)

    private fun call(url: String, userAgent: String, connect: Int, read: Int, form: String?): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = if (form == null) "GET" else "POST"
            doOutput = form != null
            connectTimeout = connect
            readTimeout = read
            setRequestProperty("User-Agent", userAgent)
            if (form != null) setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (form != null) conn.outputStream.use { it.write(form.toByteArray()) }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally { conn.disconnect() }
    }.getOrNull()
}

internal class PrefsStore(ctx: Context, name: String) : SettingsStore {
    private val sp = ctx.getSharedPreferences(name, Context.MODE_PRIVATE)
    override fun get(key: String): String? = sp.getString(key, null)
    override fun put(key: String, value: String) { sp.edit().putString(key, value).apply() }
}

/** [http] differs by caller: a search gives up after 8 s, a route after 30. */
internal fun androidPlaces(
    ctx: Context,
    http: PlaceHttp = UrlPlaceHttp("CloudSuperApp/${BuildConfig.VERSION_NAME}", 8000, 8000),
): PlaceGateway {
    val keys = MapsApiKeyPrefs(ctx)
    return PlaceGateway(
        providers = MapsProviders.loadFromBuildConfig(),
        choice = ProviderChoice(
            PrefsStore(ctx, MapsProviderPrefs.FILE),
            mapOf(
                "reverse" to BuildConfig.UI_MAPS_ACTIVE_REVERSE,
                "poi" to BuildConfig.UI_MAPS_ACTIVE_POI,
                "search" to BuildConfig.UI_MAPS_ACTIVE_SEARCH,
            ),
        ),
        apiKey = keys::get,
        http = http,
        cache = object : SearchCache {
            override fun get(key: String, maxAgeMs: Long): String? = MapsDb.get(ctx).cacheGet(key, maxAgeMs)
            override fun put(key: String, json: String) { MapsDb.get(ctx).cachePut(key, json) }
        },
        cacheTtlMs = BuildConfig.UI_SEARCH_CACHE_TTL_DAYS.toLong() * 86_400_000L,
        routingEndpoint = BuildConfig.UI_ROUTING_ENDPOINT,
    )
}
