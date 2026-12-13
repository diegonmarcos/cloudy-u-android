package com.diegonmarcos.superapp.boards.mobility

import android.content.Context
import com.diegonmarcos.superapp.core.BackgroundNet
import com.diegonmarcos.superapp.notificationcenter.WeatherModel
import org.json.JSONObject
import java.net.URL

/**
 * #2107 where the transit cards' data comes from and where it is kept. Fetched straight from the phone over public HTTPS (no fleet proxy,
 * so no mesh hop; no credentials) by BackgroundNet job [JOB], with the app's identifying User-Agent (Transitous asks every client for one
 * with a contact), and kept in the prefs store [PREFS] with the time it was read:
 *  - the stops of the five modes (one Overpass query), refetched when the phone moved more than [MOVE_M] or after [STOPS_TTL_MS];
 *  - per mode the last departures read from Transitous, their read time and the last error.
 * The cards draw what [load] returns at once and refresh on open, on pull and on their own cadence while shown ([Transit.Mode.refreshS]).
 */
object TransitStore {
    const val JOB = "mobility-transit"
    const val PREFS = "mobility_transit"
    const val MOVE_M = 300.0
    const val STOPS_TTL_MS = 24 * 3_600_000L

    /** What a card has: its stop (null = none of that mode near), its departures and when each part was read. */
    data class Card(
        val mode: Transit.Mode,
        val stop: Transit.Stop?,
        val stopsMs: Long,
        val departures: List<Transit.Departure>,
        val depMs: Long,
        /** The departures were read and the source had nothing for this place (as opposed to never read). */
        val depRead: Boolean,
        val error: String? = null,
        val hereLat: Double? = null,
        val hereLon: Double? = null,
    )

    /** Test seam: a Robolectric render supplies its own cards. */
    @Volatile var override: ((Transit.Mode) -> Card?)? = null
    /** Test seam: the network (url -> body, null = no answer). */
    @Volatile var http: ((Context, String, Boolean) -> String?)? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** What the last refresh stored for [mode] (null = the stops were never read). */
    fun load(ctx: Context, mode: Transit.Mode): Card? {
        override?.let { return it(mode) }
        val p = prefs(ctx)
        val stopsMs = p.getLong("stops_ms", 0L)
        if (stopsMs <= 0L) return null
        val stop = Transit.decodeStop(runCatching { JSONObject(p.getString("stops", "{}")!!).optJSONObject(mode.id) }.getOrNull())
        return Card(mode, stop, stopsMs, Transit.decodeDeps(p.getString("dep_${mode.id}", null)), p.getLong("dep_${mode.id}_ms", 0L),
            p.contains("dep_${mode.id}"), p.getString("dep_${mode.id}_err", null),
            p.getFloat("lat", Float.NaN).toDouble().takeIf { !it.isNaN() }, p.getFloat("lon", Float.NaN).toDouble().takeIf { !it.isNaN() })
    }

    private fun get(ctx: Context, url: String, userInitiated: Boolean): String? {
        http?.let { return it(ctx, url, userInitiated) }
        val h = BackgroundNet.http(ctx, URL(url), JOB, userInitiated = userInitiated)
        val conn = h.connection.apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", WeatherModel.USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (conn.responseCode !in 200..299) null else h.input().bufferedReader().use { it.readText() }
        } finally {
            h.close()
        }
    }

    /** The stops must be read again: never read, the phone moved, or they are older than a day. */
    fun stopsStale(stopsMs: Long, lat: Double?, lon: Double?, hereLat: Double, hereLon: Double, nowMs: Long): Boolean =
        stopsMs <= 0L || lat == null || lon == null || nowMs - stopsMs > STOPS_TTL_MS || Transit.distanceM(lat, lon, hereLat, hereLon) > MOVE_M

    /** Read the five stops around the phone (one Overpass query, the next mirror on an error page). True when stored. */
    @Synchronized
    fun refreshStops(ctx: Context, lat: Double, lon: Double, userInitiated: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        val p = prefs(ctx)
        val oldLat = p.getFloat("lat", Float.NaN).toDouble().takeIf { !it.isNaN() }
        val oldLon = p.getFloat("lon", Float.NaN).toDouble().takeIf { !it.isNaN() }
        if (!stopsStale(p.getLong("stops_ms", 0L), oldLat, oldLon, lat, lon, nowMs)) return true
        var els: List<Transit.Osm>? = null
        for (base in Transit.OVERPASS) {
            els = runCatching { Transit.parseOverpass(get(ctx, Transit.overpassUrl(base, lat, lon), userInitiated)) }.getOrNull()
            if (els != null) break
        }
        if (els == null) { p.edit().putString("stops_err", "no Overpass instance answered").commit(); return false }
        val stops = JSONObject()
        for (m in Transit.Mode.entries) Transit.nearest(m, els, lat, lon)?.let { stops.put(m.id, Transit.encodeStop(it)) }
        val e = p.edit().putString("stops", stops.toString()).putLong("stops_ms", nowMs).putFloat("lat", lat.toFloat()).putFloat("lon", lon.toFloat())
            .remove("stops_err")
        // a new place: the departures of the old stops are no longer this place's
        for (m in Transit.Mode.entries) e.remove("dep_${m.id}").remove("dep_${m.id}_ms").remove("dep_${m.id}_err")
        e.commit()
        return true
    }

    /** Read [mode]'s departures at its stored stop. True when the source answered (an empty answer included). */
    fun refreshDepartures(ctx: Context, mode: Transit.Mode, userInitiated: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        val stop = load(ctx, mode)?.stop ?: return false
        val body = runCatching { get(ctx, Transit.stoptimesUrl(stop), userInitiated) }.getOrNull()
        val deps = Transit.parseStoptimes(body, mode.modes)
        val e = prefs(ctx).edit()
        if (deps == null) e.putString("dep_${mode.id}_err", "api.transitous.org gave no readable answer")
        else e.putString("dep_${mode.id}", Transit.encodeDeps(deps)).putLong("dep_${mode.id}_ms", nowMs).remove("dep_${mode.id}_err")
        e.commit()
        return deps != null
    }

    /** The card's whole refresh at the phone's position: the stops when stale, then its departures. */
    fun refresh(ctx: Context, mode: Transit.Mode, lat: Double, lon: Double, userInitiated: Boolean): Boolean {
        val seam = fetcher
        if (seam != null) return seam(ctx, mode, lat, lon, userInitiated)
        if (!refreshStops(ctx, lat, lon, userInitiated)) return false
        return refreshDepartures(ctx, mode, userInitiated)
    }

    /** Test seam: a Robolectric render supplies its own refresh. */
    @Volatile var fetcher: ((Context, Transit.Mode, Double, Double, Boolean) -> Boolean)? = null
}
