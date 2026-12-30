package com.diegonmarcos.cloudnav.tracker

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToLong

/** One night's sleep place on a trip: the city and, when known, where. */
data class TripStop(val date: LocalDate, val city: String, val lat: Double?, val lon: Double?)

/**
 * A trip: consecutive nights away from [home]. [start] is the departure day (the evening of the first night away),
 * [end] the return day, the date the last night away ended on (or the last day known when [ongoing]). [vehicleM] sums the vehicle modes of those days.
 */
data class Trip(val start: LocalDate, val end: LocalDate, val nights: Int, val cities: List<String>, val vehicleM: Map<Mode, Double>,
                val stops: List<TripStop>, val ongoing: Boolean) {
    val distanceM: Double get() = vehicleM.values.sum()
}

data class TripsResult(val home: String?, val owner: Boolean, val trips: List<Trip>)

/**
 * Trips from the per-day aggregates (the same [DayStats] the Cities / Places / World tabs and tracker/daily read). Pure.
 * The sleep that ENDS on a date is that date's night (see [Aggregates.perDay]), so a night away is a date whose [DayStats.sleepCity]
 * differs from home. A date with no recorded sleep keeps the previous known city (the phone was off or the sleep unplaced);
 * before the first known city it is skipped. A missing calendar date ends a trip.
 */
object Trips {
    const val HOME_WINDOW_DAYS = 90

    private fun norm(c: String?) = c?.trim()?.takeIf { it.isNotEmpty() }
    private fun same(a: String, b: String) = a.equals(b, ignoreCase = true)

    /**
     * Most frequent sleep city of the last [HOME_WINDOW_DAYS] dates up to the newest date that has one; a tie goes to the more recent.
     * #1887 the window ends at the last recorded sleep, not at the last date given: an imported history that ends months before today
     * still has its home (and so its trips).
     */
    fun detectHome(days: List<DayStats>): String? {
        val sorted = days.sortedBy { it.date }
        val last = sorted.lastOrNull { norm(it.sleepCity) != null }?.date ?: return null
        val inWin = sorted.filter { it.date > last.minus(HOME_WINDOW_DAYS, DateTimeUnit.DAY) }
        val counts = LinkedHashMap<String, Int>(); val lastSeen = HashMap<String, LocalDate>()
        for (d in inWin) { val c = norm(d.sleepCity) ?: continue
            val key = counts.keys.firstOrNull { same(it, c) } ?: c
            counts[key] = (counts[key] ?: 0) + 1; lastSeen[key] = d.date }
        return counts.entries.maxWithOrNull(compareBy({ it.value }, { lastSeen[it.key] }))?.key
    }

    /** The trip's map: the located sleep stops joined in order (line coloured by the main vehicle mode), one bed marker per city. */
    fun route(t: Trip): RouteModel {
        val pts = t.stops.filter { it.lat != null && it.lon != null }
        val line = pts.map { LatLon(it.lat!!, it.lon!!) }.let { l -> l.filterIndexed { i, p -> i == 0 || p != l[i - 1] } }
        val mode = t.vehicleM.maxByOrNull { it.value }?.key ?: Mode.UNKNOWN
        return RouteModel(if (line.size >= 2) listOf(RouteLine(mode, line)) else emptyList(),
            pts.distinctBy { it.city.lowercase() }.map { RouteMarker(LatLon(it.lat!!, it.lon!!), "stay_sleep", it.city) }, null)
    }

    /** [homeOverride] (the owner's choice) wins over the detected home. */
    fun group(days: List<DayStats>, homeOverride: String? = null): TripsResult {
        val sorted = days.sortedBy { it.date }
        val override = norm(homeOverride)
        val home = override ?: detectHome(sorted) ?: return TripsResult(null, false, emptyList())
        val trips = ArrayList<Trip>()
        var run = ArrayList<Pair<DayStats, String>>()
        var carry: String? = null; var prev: LocalDate? = null
        fun flush(ongoing: Boolean) {
            if (run.isEmpty()) return
            val first = run.first().first.date; val lastD = run.last().first.date
            val cities = ArrayList<String>(); val stops = ArrayList<TripStop>(); val veh = LinkedHashMap<Mode, Double>()
            for ((d, c) in run) {
                if (cities.none { same(it, c) }) cities += c
                stops += TripStop(d.date, c, d.sleepLat, d.sleepLon)
            }
            // the departure day (evening of the first night) through the return day
            for (d in sorted) if (d.date >= first.minus(1, DateTimeUnit.DAY) && d.date <= lastD)
                d.vehicleM.forEach { (m, v) -> veh[m] = (veh[m] ?: 0.0) + v }
            trips += Trip(first.minus(1, DateTimeUnit.DAY), lastD, run.size, cities, veh, stops, ongoing)
            run = ArrayList()
        }
        for (d in sorted) {
            if (prev != null && d.date != prev!!.plus(1, DateTimeUnit.DAY)) { flush(false); carry = null }
            prev = d.date
            val c = norm(d.sleepCity) ?: carry ?: continue
            carry = c
            if (same(c, home)) flush(false) else run.add(d to c)
        }
        flush(ongoing = true)
        return TripsResult(home, override != null, trips)
    }
}

/** Wire shape of `tracker/trips` (contract version [VERSION]): fields are only added within a version. */
object TripsJson {
    const val VERSION = 1
    fun toJson(r: TripsResult): JsonObject = buildJsonObject {
        put("version", VERSION); put("home", r.home ?: ""); put("home_source", if (r.owner) "owner" else "auto")
        putJsonArray("trips") {
            for (t in r.trips.asReversed()) addJsonObject {
                put("start", t.start.toString()); put("end", t.end.toString()); put("nights", t.nights)
                putJsonArray("cities") { t.cities.forEach { add(it) } }
                put("distance_m", t.distanceM.roundToLong())
                putJsonObject("vehicle_m") { t.vehicleM.forEach { (m, v) -> put(m.name.lowercase(), v.roundToLong()) } }
                putJsonArray("route") {
                    for (s in t.stops) addJsonObject {
                        put("date", s.date.toString()); put("city", s.city)
                        if (s.lat != null && s.lon != null) { put("lat", s.lat); put("lon", s.lon) }
                    }
                }
                put("ongoing", t.ongoing)
            }
        }
    }
}
