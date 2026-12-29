package com.diegonmarcos.superapp.boards.mobility

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.OffsetDateTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * #2107 Notify > Boards > Mobility: the five transit cards after the Trip planner (City Bus, City Tram, Bus, Train, Airplane), the pure
 * part. Declared in build.json ui.sections[boards].stack_mobility (kind board_transit, `resource` = [Mode.id], `limit` = the window in
 * minutes) and pinned against [Mode] by test/test-mobility-transit-2107.sh.
 *
 * Sources:
 *  1. the nearest stop: OpenStreetMap through the Overpass API (free, keyless, straight from the phone; ONE query for the five modes,
 *     [overpassQuery]); mirrors in [OVERPASS] order, the next one tried when an instance answers an error page instead of JSON.
 *  2. the departures: the fleet's own MOTIS (motis-api, MIT, on open-licence GTFS feeds only; [stoptimesUrl] on the base
 *     [TransitStore.MOTIS_PUBLIC]), reached through the shared fleet transport, mesh first, then the public c3-pvt path with the fleet
 *     bearer. Transitous is out of the live path (#2107 decision 2026-12-14: its terms require an open-source client and this app has
 *     none), so no request goes to api.transitous.org. Where the fleet MOTIS has no feed, or cannot be reached, a card keeps its stop and
 *     says "No timetable data for this area". Flights: no free keyless provider exists and none is signed up; the Airplane card keeps the
 *     airlines present in the open GTFS feeds, its provider line and a link to the airport's own website ([websiteUrl]). Nothing is ever
 *     invented.
 */
object Transit {
    /** Overpass instances, tried in order (the main instance, then the public mirrors). */
    val OVERPASS = listOf("https://overpass-api.de/api/interpreter", "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter")
    /** #2107 the departures route of MOTIS 2 (pinned image 2.11.4 serves /api/v6/stoptimes), under the fleet MOTIS base. */
    const val MOTIS_STOPTIMES = "/api/v6/stoptimes"
    /** The open GTFS feeds the fleet MOTIS reads, with their licences (CC BY 4.0 needs this attribution link on every card). */
    const val SOURCES_URL = "https://mobilitydatabase.org/feeds/gtfs/mdb-3490"
    const val OSM_SOURCE = "OpenStreetMap (Overpass API)"
    const val DEP_SOURCE = "Fleet MOTIS (open GTFS feeds)"

    /**
     * One card. [searchM] the Overpass radius of its stop, [depRadiusM] the MOTIS radius around that stop, [windowMin] the departure
     * window, [refreshS] the refresh while the board is shown, [modes] the MOTIS modes asked for and kept.
     */
    enum class Mode(val id: String, val searchM: Int, val depRadiusM: Int, val windowMin: Int, val refreshS: Int, val modes: List<String>) {
        CITY_BUS("city_bus", 1_000, 250, 60, 60, listOf("BUS")),
        CITY_TRAM("city_tram", 3_000, 150, 60, 60, listOf("TRAM")),
        BUS("bus", 30_000, 150, 180, 300, listOf("COACH", "BUS")),
        TRAIN("train", 20_000, 200, 180, 300,
            listOf("HIGHSPEED_RAIL", "LONG_DISTANCE", "NIGHT_RAIL", "REGIONAL_FAST_RAIL", "REGIONAL_RAIL", "SUBURBAN")),
        AIRPLANE("airplane", 300_000, 3_000, 360, 300, listOf("AIRPLANE"));

        companion object { fun of(id: String): Mode? = entries.firstOrNull { it.id == id } }
    }

    /** Railway stations that are not trains (OSM `station=*`). */
    val NOT_TRAIN = setOf("subway", "light_rail", "monorail", "funicular", "miniature")
    private val DEPOT = Regex("(?i)\\b(depot|dippo|garage)\\b")
    private val INTERCITY = Regex("(?i)(\\bZOB\\b|omnibusbahnhof|fernbus|central bus|intercity|inter-city|long[- ]distance|expressway|\\bcoach)")

    // ── the nearest stop ─────────────────────────────────────────────

    /** One OSM element as the cards read it ([center] of a way / relation). */
    data class Osm(val type: String, val id: Long, val lat: Double, val lon: Double, val tags: Map<String, String>)

    /** The stop of a card: where it is, how far and which way from the phone, and how sure we are an airport is served. */
    data class Stop(
        val mode: Mode,
        val name: String,
        val lat: Double,
        val lon: Double,
        val distanceM: Int,
        val bearingDeg: Int,
        val osm: String,
        val iata: String = "",
        val icao: String = "",
        /** Airplane: OSM tags it as international, regional or public; false = the nearest civil airfield, scheduled service unconfirmed. */
        val scheduled: Boolean = true,
        /** #2107 the stop's own website from OSM (`website`, else `contact:website`), "" when OSM has none ([websiteUrl] then searches). */
        val website: String = "",
    )

    /** The query for all five modes around one point (each mode within its own [Mode.searchM]). */
    fun overpassQuery(lat: Double, lon: Double): String {
        fun a(m: Mode) = String.format(Locale.US, "around:%d,%.5f,%.5f", m.searchM, lat, lon)
        return "[out:json][timeout:25];(" +
            "node(${a(Mode.CITY_BUS)})[highway=bus_stop];" +
            "node(${a(Mode.CITY_TRAM)})[railway=tram_stop];" +
            "nwr(${a(Mode.BUS)})[amenity=bus_station];" +
            "nwr(${a(Mode.TRAIN)})[railway=station][station!~\"^(${NOT_TRAIN.sorted().joinToString("|")})$\"];" +
            "nwr(${a(Mode.TRAIN)})[public_transport=station][train=yes];" +
            "nwr(${a(Mode.AIRPLANE)})[aeroway=aerodrome][iata][icao];" +
            ");out center tags;"
    }

    fun overpassUrl(base: String, lat: Double, lon: Double): String = base + "?data=" + URLEncoder.encode(overpassQuery(lat, lon), "UTF-8")

    /** The elements of an Overpass answer; null when it is not one (an instance's HTML error page, a cut body). */
    fun parseOverpass(body: String?): List<Osm>? = runCatching {
        val root = JSONObject(body ?: return null)
        val a = root.getJSONArray("elements")
        (0 until a.length()).mapNotNull { i ->
            val e = a.getJSONObject(i)
            val c = e.optJSONObject("center")
            val lat = c?.optDouble("lat") ?: e.optDouble("lat")
            val lon = c?.optDouble("lon") ?: e.optDouble("lon")
            if (lat.isNaN() || lon.isNaN()) return@mapNotNull null
            val tags = e.optJSONObject("tags")?.let { t -> t.keys().asSequence().associateWith { t.getString(it) } }.orEmpty()
            Osm(e.optString("type"), e.optLong("id"), lat, lon, tags)
        }
    }.getOrNull()

    /** Great-circle distance in metres. */
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
        val dp = p2 - p1; val dl = Math.toRadians(lon2 - lon1)
        val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Initial bearing from the phone to the stop, 0..359 (0 = north). */
    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Int {
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2); val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).roundToInt() % 360
    }

    /** The eight-point compass word of a bearing. */
    fun compass(deg: Int): String = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((deg % 360) + 360) % 360 + 22) / 45 % 8]

    /** The arrow of a bearing (the way to walk, north up). */
    fun arrow(deg: Int): String = listOf("↑", "↗", "→", "↘", "↓", "↙", "←", "↖")[(((deg % 360) + 360) % 360 + 22) / 45 % 8]

    /** Walking minutes at 80 m a minute (4.8 km/h), at least 1. */
    fun walkMin(m: Int): Int = ((m + 79) / 80).coerceAtLeast(1)

    /** "350 m" / "4.4 km" / "88 km". */
    fun distanceText(m: Int): String = when {
        m < 1_000 -> "$m m"
        m < 10_000 -> String.format(Locale.US, "%.1f km", m / 1000.0)
        else -> "${(m / 1000.0).roundToInt()} km"
    }

    private fun Osm.name(): String? = (tags["name:en"] ?: tags["name"] ?: tags["official_name"] ?: tags["short_name"])?.trim()?.ifBlank { null }

    private fun Osm.isTrain(): Boolean {
        if (tags["station"] in NOT_TRAIN) return false
        if (tags["subway"] == "yes" && tags["train"] != "yes") return false
        return tags["railway"] == "station" || (tags["public_transport"] == "station" && tags["train"] == "yes")
    }

    /** Whether OSM says the airport has scheduled service: `aerodrome` / `aerodrome:type` international, regional or public. */
    fun scheduled(t: Map<String, String>): Boolean =
        listOfNotNull(t["aerodrome"], t["aerodrome:type"]).any { v -> listOf("international", "regional", "public").any { v.contains(it) } }

    private fun civil(t: Map<String, String>): Boolean {
        val kind = listOfNotNull(t["aerodrome"], t["aerodrome:type"]).joinToString(" ")
        val military = t["military"] != null || t["landuse"] == "military" || t["operator:type"] == "military" || kind.contains("military")
        return !t.containsKey("disused") && !t.containsKey("abandoned") && !kind.contains("private") && (!military || scheduled(t))
    }

    /** The elements a card may pick from. */
    fun candidates(mode: Mode, all: List<Osm>): List<Osm> = when (mode) {
        Mode.CITY_BUS -> all.filter { it.tags["highway"] == "bus_stop" }
        Mode.CITY_TRAM -> all.filter { it.tags["railway"] == "tram_stop" }
        Mode.BUS -> all.filter { it.tags["amenity"] == "bus_station" && !DEPOT.containsMatchIn(it.name().orEmpty()) }
        Mode.TRAIN -> all.filter { it.isTrain() }
        Mode.AIRPLANE -> all.filter { it.tags["aeroway"] == "aerodrome" && !it.tags["iata"].isNullOrBlank() && !it.tags["icao"].isNullOrBlank() && civil(it.tags) }
    }

    /**
     * The card's stop: the nearest candidate within [Mode.searchM]. Bus prefers a station OSM marks as intercity (coach, ZOB, long
     * distance, expressway) when it is no further than three times the nearest one. Airplane takes the nearest airport with scheduled
     * service ([scheduled]); only when there is none, the nearest civil airfield, flagged unconfirmed. Null = nothing of that mode near.
     */
    fun nearest(mode: Mode, all: List<Osm>, lat: Double, lon: Double): Stop? {
        val c = candidates(mode, all).map { it to distanceM(lat, lon, it.lat, it.lon) }.filter { it.second <= mode.searchM }.sortedBy { it.second }
        if (c.isEmpty()) return null
        val pick = when (mode) {
            Mode.BUS -> c.firstOrNull { (o, d) -> d <= c.first().second * 3 && (o.tags["coach"] == "yes" || INTERCITY.containsMatchIn(o.name().orEmpty())) } ?: c.first()
            Mode.AIRPLANE -> c.firstOrNull { scheduled(it.first.tags) } ?: c.first()
            else -> c.first()
        }
        val (o, d) = pick
        return Stop(mode, o.name() ?: "", o.lat, o.lon, d.roundToInt(), bearing(lat, lon, o.lat, o.lon), "${o.type}/${o.id}",
            o.tags["iata"].orEmpty(), o.tags["icao"].orEmpty(), mode != Mode.AIRPLANE || scheduled(o.tags), website(o.tags))
    }

    /** #2107 the OSM website of an element: `website`, else `contact:website`, as an https URL ("" when neither is a usable link). */
    fun website(t: Map<String, String>): String {
        val raw = listOfNotNull(t["website"], t["contact:website"]).map { it.split(';').first().trim() }.firstOrNull { it.isNotEmpty() } ?: return ""
        val u = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) raw else "https://$raw"
        return if (Regex("^https?://[^\\s/]+\\.[^\\s/]+.*$", RegexOption.IGNORE_CASE).matches(u)) u else ""
    }

    /** #2107 the Airplane card's link: the airport's own website from OSM, else a web search for it (name, IATA code, "airport"). */
    fun websiteUrl(s: Stop): String = s.website.ifBlank {
        "https://duckduckgo.com/?q=" + URLEncoder.encode(listOf(s.name.ifBlank { s.icao }, s.iata, "airport official website").filter { it.isNotBlank() }
            .joinToString(" "), "UTF-8")
    }

    /** True when [websiteUrl] is the airport's own site from OSM (false = a web search). */
    fun websiteFromOsm(s: Stop): Boolean = s.website.isNotBlank()

    /** The maps app link of a stop (any app that handles geo:, the system picks). */
    fun geoUri(s: Stop): String = String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)", s.lat, s.lon, s.lat, s.lon,
        URLEncoder.encode(s.name.ifBlank { s.mode.id }, "UTF-8").replace("+", "%20"))

    /** The same place on openstreetmap.org (when no app takes geo:). */
    fun osmUrl(s: Stop): String = String.format(Locale.US, "https://www.openstreetmap.org/?mlat=%.6f&mlon=%.6f#map=18/%.6f/%.6f", s.lat, s.lon, s.lat, s.lon)

    // ── departures ───────────────────────────────────────────────────

    /** MOTIS stoptimes around [s] for its mode's window on the MOTIS at [base] (the API returns at least `n`, the window filter is [window]). */
    fun stoptimesUrl(base: String, s: Stop): String = String.format(Locale.US, "%s%s?center=%.6f,%.6f&radius=%d&n=1&window=%d&mode=%s",
        base.trimEnd('/'), MOTIS_STOPTIMES, s.lat, s.lon, s.mode.depRadiusM, s.mode.windowMin * 60, s.mode.modes.joinToString(","))

    enum class Status { ON_TIME, DELAYED, EARLY, CANCELLED, SCHEDULED }

    /** One departure. [rtMs] is the realtime time when the source has realtime for it, else null (scheduled only). */
    data class Departure(
        val schedMs: Long,
        val rtMs: Long?,
        val line: String,
        val destination: String,
        val platform: String,
        val scheduledPlatform: String,
        val cancelled: Boolean,
        val mode: String,
        val agency: String,
        val stop: String,
        val trip: String,
    ) {
        val timeMs: Long get() = rtMs ?: schedMs
        /** Whole minutes late (negative = early), null without realtime. */
        val delayMin: Int? get() = rtMs?.let { ((it - schedMs) / 60_000L).toInt() }
        val status: Status get() = when {
            cancelled -> Status.CANCELLED
            rtMs == null -> Status.SCHEDULED
            delayMin!! >= 1 -> Status.DELAYED
            delayMin!! <= -1 -> Status.EARLY
            else -> Status.ON_TIME
        }
        val platformChanged: Boolean get() = platform.isNotBlank() && scheduledPlatform.isNotBlank() && platform != scheduledPlatform
    }

    private fun ms(s: String?): Long? = if (s.isNullOrBlank()) null else runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
    private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k, "").trim()

    /**
     * A MOTIS stoptimes answer: departures of [modes] only (the API's mode filter is not trusted alone), one row per trip, in time
     * order. Null on a contract break (not JSON, no `stopTimes`).
     */
    fun parseStoptimes(body: String?, modes: List<String>): List<Departure>? = runCatching {
        val a = JSONObject(body ?: return null).getJSONArray("stopTimes")
        val out = LinkedHashMap<String, Departure>()
        for (i in 0 until a.length()) {
            val st = a.getJSONObject(i)
            val mode = st.str("mode")
            if (modes.isNotEmpty() && mode !in modes) continue
            val p = st.optJSONObject("place") ?: continue
            val sched = ms(p.str("scheduledDeparture")) ?: ms(p.str("departure")) ?: continue
            val real = st.optBoolean("realTime", false)
            val rt = if (real) ms(p.str("departure")) else null
            val line = listOf(st.str("displayName"), st.str("routeShortName"), st.str("tripShortName"), st.str("routeLongName")).firstOrNull { it.isNotEmpty() }.orEmpty()
            val dest = st.str("headsign").ifEmpty { st.optJSONObject("tripTo")?.str("name").orEmpty() }
            val cancelled = st.optBoolean("cancelled", false) || st.optBoolean("tripCancelled", false) || p.optBoolean("cancelled", false)
            val trip = st.str("tripId").ifEmpty { "$line|$sched" }
            val d = Departure(sched, rt, line, dest, p.str("track"), p.str("scheduledTrack"), cancelled, mode, st.str("agencyName"), p.str("name"), trip)
            out.putIfAbsent("$trip|$sched", d)
        }
        out.values.sortedWith(compareBy({ it.timeMs }, { it.line }))
    }.getOrNull()

    /** The departures that leave within [minutes] of [nowMs] (a minute's grace behind; a cancelled one by its scheduled time). */
    fun window(deps: List<Departure>, nowMs: Long, minutes: Int): List<Departure> {
        val end = nowMs + minutes * 60_000L
        return deps.filter { d -> val t = if (d.cancelled) d.schedMs else d.timeMs; t >= nowMs - 60_000L && t <= end }
    }

    // ── #2093 trip timetables From → To ──────────────────────────────

    /** The MOTIS 2.11 plan route. */
    const val MOTIS_PLAN = "/api/v6/plan"
    /** The planner modes with a declared source (the Bus row of build.json stack_mobility). */
    val TRIP_MODES = listOf("BUS", "COACH")

    /** `radius` matches stops around both points: the fleet MOTIS holds timetables only, no street data. */
    fun planUrl(base: String, fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): String = String.format(Locale.US,
        "%s%s?fromPlace=%.6f,%.6f&toPlace=%.6f,%.6f&radius=1000&numItineraries=5&transitModes=%s",
        base.trimEnd('/'), MOTIS_PLAN, fromLat, fromLon, toLat, toLon, TRIP_MODES.joinToString(","))

    /** One connection. [lines] is "line · operator" of each ride, in order. */
    data class Trip(val depMs: Long, val arrMs: Long, val durationMin: Int, val changes: Int, val lines: List<String>)

    /** A MOTIS plan answer: the connections that ride [TRIP_MODES] only (walking legs aside), by departure. Null on a contract break. */
    fun parsePlan(body: String?): List<Trip>? = runCatching {
        val a = JSONObject(body ?: return null).getJSONArray("itineraries")
        (0 until a.length()).mapNotNull { i ->
            val it = a.getJSONObject(i)
            val legs = it.getJSONArray("legs")
            val rides = (0 until legs.length()).map { n -> legs.getJSONObject(n) }.filter { l -> l.str("mode") != "WALK" }
            if (rides.isEmpty() || rides.any { l -> l.str("mode") !in TRIP_MODES }) return@mapNotNull null
            val lines = rides.map { l ->
                val line = listOf(l.str("displayName"), l.str("routeShortName"), l.str("headsign")).firstOrNull { s -> s.isNotEmpty() }.orEmpty()
                listOf(line, l.str("agencyName")).filter { s -> s.isNotEmpty() }.joinToString(" · ")
            }
            Trip(ms(it.str("startTime")) ?: return@mapNotNull null, ms(it.str("endTime")) ?: return@mapNotNull null,
                it.getInt("duration") / 60, it.getInt("transfers"), lines)
        }.sortedBy { it.depMs }
    }.getOrNull()

    // ── the stored form (prefs) ──────────────────────────────────────

    fun encodeStop(s: Stop): JSONObject = JSONObject().put("mode", s.mode.id).put("name", s.name).put("lat", s.lat).put("lon", s.lon)
        .put("distance", s.distanceM).put("bearing", s.bearingDeg).put("osm", s.osm).put("iata", s.iata).put("icao", s.icao).put("scheduled", s.scheduled)
        .put("website", s.website)

    fun decodeStop(o: JSONObject?): Stop? = runCatching {
        o ?: return null
        Stop(Mode.of(o.getString("mode"))!!, o.optString("name"), o.getDouble("lat"), o.getDouble("lon"), o.getInt("distance"), o.getInt("bearing"),
            o.optString("osm"), o.optString("iata"), o.optString("icao"), o.optBoolean("scheduled", true), o.optString("website"))
    }.getOrNull()

    fun encodeDeps(deps: List<Departure>): String = JSONArray().apply {
        for (d in deps) put(JSONObject().put("s", d.schedMs).put("r", d.rtMs ?: JSONObject.NULL).put("l", d.line).put("d", d.destination)
            .put("p", d.platform).put("sp", d.scheduledPlatform).put("c", d.cancelled).put("m", d.mode).put("a", d.agency).put("st", d.stop).put("t", d.trip))
    }.toString()

    fun decodeDeps(s: String?): List<Departure> = runCatching {
        val a = JSONArray(s ?: return emptyList())
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            Departure(o.getLong("s"), if (o.isNull("r")) null else o.getLong("r"), o.optString("l"), o.optString("d"), o.optString("p"), o.optString("sp"),
                o.optBoolean("c"), o.optString("m"), o.optString("a"), o.optString("st"), o.optString("t"))
        }
    }.getOrDefault(emptyList())

    /** "+3" / "-1" / "" (no realtime or on time). */
    fun delayText(d: Departure): String = d.delayMin?.takeIf { abs(it) >= 1 }?.let { if (it > 0) "+$it" else "$it" }.orEmpty()
}
