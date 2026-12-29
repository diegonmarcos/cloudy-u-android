package com.diegonmarcos.superapp.boards.mobility

import android.content.Context
import com.diegonmarcos.superapp.core.BackgroundNet
import com.diegonmarcos.superapp.core.BackgroundNetRefused
import com.diegonmarcos.superapp.fleetendpoints.FleetHttp
import com.diegonmarcos.superapp.notificationcenter.WeatherModel
import org.json.JSONObject
import java.net.URL

/**
 * #2107 where the transit cards' data comes from and where it is kept. All of it runs under BackgroundNet job [JOB], with the app's
 * identifying User-Agent, and is kept in the prefs store [PREFS] with the time it was read:
 *  - the stops of the five modes (one Overpass query, public HTTPS straight from the phone, keyless), refetched when the phone moved more
 *    than [MOVE_M] or after [STOPS_TTL_MS];
 *  - per mode the last departures read from the fleet MOTIS ([MOTIS_PUBLIC], declared in ac_cloud-account/build.json::fleet_endpoints as
 *    motis-api) through the shared fleet transport [FleetHttp.routed]: mesh first (http://motis-api.mesh.diegonmarcos.com:8093, no
 *    credential), then the public c3-pvt path with the fleet bearer, which the transport adds on that origin only. Their read time and the
 *    last error are kept too. When the fleet MOTIS cannot be reached (not deployed yet, no leg answered, an error status), a mode never read
 *    before is stored as read with no departures, so its card keeps the stop and says "No timetable data for this area" (never blank, never
 *    invented); a mode read before keeps its last departures and their time. Transitous is no longer called (#2107 decision 2026-12-14).
 * The cards draw what [load] returns at once and refresh on open, on pull and on their own cadence while shown ([Transit.Mode.refreshS]).
 */
object TransitStore {
    const val JOB = "mobility-transit"
    const val PREFS = "mobility_transit"
    const val MOVE_M = 300.0
    const val STOPS_TTL_MS = 24 * 3_600_000L
    /** #2107 the fleet MOTIS: its public c3-pvt base (fleet_endpoints motis-api public_domain + public_path); the transport plans the mesh leg. */
    const val MOTIS_PUBLIC = "https://c3-pvt.diegonmarcos.com/motis-api"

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

    /**
     * #2107 one GET of the fleet MOTIS under job [JOB]: refused before any connection when the job may not run now, then [FleetHttp.routed]
     * (mesh first, public c3-pvt with the fleet bearer). (body, "") on a 2xx, (null, why) otherwise; the bytes are counted on the ledger.
     */
    private fun fleetGet(ctx: Context, url: String, userInitiated: Boolean): Pair<String?, String> {
        http?.let { seam -> return seam(ctx, url, userInitiated).let { it to if (it == null) "no answer" else "" } }
        return BackgroundNet.session(ctx, JOB, userInitiated) { s ->
            if (!s.admit.allowed) throw BackgroundNetRefused(JOB, s.admit.reason)
            val r = FleetHttp.routed("GET", url, mapOf("User-Agent" to WeatherModel.USER_AGENT, "Accept" to "application/json"), null, null,
                10_000, 30_000)
            s.count(r.body.size.toLong(), 0)
            val via = r.route?.name?.lowercase() ?: "direct"
            if (r.code in 200..299) String(r.body, Charsets.UTF_8) to "" else null to "HTTP ${r.code} ($via)"
        }
    }

    /** #2093 the connections From → To from the fleet MOTIS (blocking). (trips, "") or (null, why); nothing is stored. */
    fun trips(ctx: Context, from: Pair<Double, Double>, to: Pair<Double, Double>): Pair<List<Transit.Trip>?, String> {
        val (body, why) = runCatching { fleetGet(ctx, Transit.planUrl(MOTIS_PUBLIC, from.first, from.second, to.first, to.second), true) }
            .getOrElse { null to (it.message?.take(120) ?: it.javaClass.simpleName) }
        val trips = Transit.parsePlan(body)
        return trips to if (trips == null) why.ifEmpty { "no readable answer" } else ""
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

    /**
     * Read [mode]'s departures at its stored stop from the fleet MOTIS. True when it answered (an empty answer included). When it did not,
     * the reason is kept as the mode's last error and a mode never read before is stored as read with no departures (the card then says
     * "No timetable data for this area" under its stop); a mode read before keeps its last departures.
     */
    fun refreshDepartures(ctx: Context, mode: Transit.Mode, userInitiated: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        val stop = load(ctx, mode)?.stop ?: return false
        val (body, why) = runCatching { fleetGet(ctx, Transit.stoptimesUrl(MOTIS_PUBLIC, stop), userInitiated) }
            .getOrElse { null to (it.message?.take(120) ?: it.javaClass.simpleName) }
        val deps = Transit.parseStoptimes(body, mode.modes)
        val p = prefs(ctx)
        val e = p.edit()
        if (deps == null) {
            e.putString("dep_${mode.id}_err", "the fleet timetable service (MOTIS) is unavailable: " + why.ifEmpty { "no readable answer" })
            if (!p.contains("dep_${mode.id}")) e.putString("dep_${mode.id}", Transit.encodeDeps(emptyList())).putLong("dep_${mode.id}_ms", nowMs)
        } else e.putString("dep_${mode.id}", Transit.encodeDeps(deps)).putLong("dep_${mode.id}_ms", nowMs).remove("dep_${mode.id}_err")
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
