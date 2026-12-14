package com.diegonmarcos.superapp.boards.mobility

import com.diegonmarcos.superapp.boards.mobility.Transit.Mode
import com.diegonmarcos.superapp.boards.mobility.Transit.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * #2107 the transit cards' pure part on answers recorded 2026-12-13 (app/src/test/resources/mobility): the app's own Overpass query at
 * Weligama (5.97 N 80.39 E, the owner's coast) and Berlin Alexanderplatz (52.5219 N 13.4132 E), and MOTIS 2 stoptimes answers at the stops
 * that query selects (recorded from Transitous before #2107's 2026-12-14 decision took it out of the live path; the fleet MOTIS answers the
 * same schema: Berlin every mode; Weligama answers nothing; Colombo Fort's Lanka Metro Transit buses, scheduled only).
 *   N  nearest stop per mode (and the planted cases: a subway station, a bus depot, a military field, an unconfirmed airfield, out of range)
 *   W  the time windows: 1 h city, 3 h bus and train, 6 h airplane
 *   P  departure parsing: fields, realtime delay, status (on time / delayed / early / cancelled / scheduled), platform change, mode filter,
 *      empty and broken answers
 *   U  the requests (the fleet MOTIS, never Transitous), the walking direction, the stored form
 *   A  the Airplane card's airport website: OSM website, else contact:website, else a web search
 */
class TransitModel2107Test {
    private fun res(n: String) = TransitModel2107Test::class.java.classLoader!!.getResource("mobility/$n")!!.readText()
    private val weligama by lazy { Transit.parseOverpass(res("overpass-weligama-2026-12-13.json"))!! }
    private val berlin by lazy { Transit.parseOverpass(res("overpass-berlin-alex-2026-12-13.json"))!! }
    private val wLat = 5.97; private val wLon = 80.39
    private val bLat = 52.5219; private val bLon = 13.4132
    private val now = Instant.parse("2026-12-13T12:49:00Z").toEpochMilli()
    private fun deps(file: String, mode: Mode) = Transit.parseStoptimes(res("st-$file-2026-12-13.json"), mode.modes)!!

    private fun near(mode: Mode, els: List<Transit.Osm>, lat: Double, lon: Double, osm: String, name: String, m: Int) {
        val s = Transit.nearest(mode, els, lat, lon)
        assertNotNull("$mode has a stop", s); s!!
        assertEquals("$mode osm", osm, s.osm); assertEquals("$mode name", name, s.name)
        assertTrue("$mode distance ${s.distanceM} vs $m", kotlin.math.abs(s.distanceM - m) <= 1)
        assertEquals(mode, s.mode)
    }

    // ── N ──
    @Test fun `N1 Weligama - nearest stop per mode, no tram, the airport with scheduled service`() {
        near(Mode.CITY_BUS, weligama, wLat, wLon, "node/10778980505", "", 554)          // an unnamed stop: the card says "Unnamed city bus stop"
        assertNull("no tram in Sri Lanka", Transit.nearest(Mode.CITY_TRAM, weligama, wLat, wLon))
        near(Mode.BUS, weligama, wLat, wLon, "node/3053064379", "Ahangama", 2709)
        near(Mode.TRAIN, weligama, wLat, wLon, "node/1685576493", "Midigama", 562)
        near(Mode.AIRPLANE, weligama, wLat, wLon, "way/191260717", "Mattala Rajapaksa International Airport", 88449)
        val air = Transit.nearest(Mode.AIRPLANE, weligama, wLat, wLon)!!
        assertEquals("HRI", air.iata); assertEquals("VCRI", air.icao); assertTrue(air.scheduled)
        // Koggala (KCT) is nearer but OSM gives it no scheduled-service tag: it is a candidate, not the pick
        val c = Transit.candidates(Mode.AIRPLANE, weligama).minByOrNull { Transit.distanceM(wLat, wLon, it.lat, it.lon) }!!
        assertEquals("KCT", c.tags["iata"])
        // the air-force fields and seaplane bases never qualify
        assertTrue(Transit.candidates(Mode.AIRPLANE, weligama).none { it.tags["iata"] in setOf("KTY", "ACJ", "WRZ", "TRR", "DIW", "BJT") })
    }

    @Test fun `N2 Berlin - every mode, the intercity station preferred over a nearer city one`() {
        near(Mode.CITY_BUS, berlin, bLat, bLon, "node/4389211800", "Alexanderplatz", 172)
        near(Mode.CITY_TRAM, berlin, bLat, bLon, "node/1789092673", "U Alexanderplatz", 80)
        near(Mode.TRAIN, berlin, bLat, bLon, "node/30217208", "Berlin Alexanderplatz", 152)
        near(Mode.AIRPLANE, berlin, bLat, bLon, "way/859790021", "Berlin Brandenburg Airport \"Willy Brandt\"", 18265)
        // the nearest bus station is the city one at Suedkreuz; the ZOB (9.2 km, under 3x) is the intercity station
        val nearest = Transit.candidates(Mode.BUS, berlin).minByOrNull { Transit.distanceM(bLat, bLon, it.lat, it.lon) }!!
        assertEquals("way/428036219", "${nearest.type}/${nearest.id}")
        near(Mode.BUS, berlin, bLat, bLon, "way/7646338", "Berlin Central Bus Station", 9163)
    }

    private fun osm(id: Long, lat: Double, lon: Double, vararg t: Pair<String, String>) = Transit.Osm("node", id, lat, lon, mapOf(*t))

    @Test fun `N3 planted - subway, depot, military, unconfirmed airfield, out of range`() {
        val here = 10.0 to 10.0
        val els = listOf(
            osm(1, 10.0005, 10.0, "railway" to "station", "station" to "subway", "name" to "U-Bahn"),
            osm(2, 10.002, 10.0, "railway" to "station", "name" to "Hbf"),
            osm(3, 10.001, 10.0, "amenity" to "bus_station", "name" to "City Bus Depot"),
            osm(4, 10.003, 10.0, "amenity" to "bus_station", "name" to "Bus Stand"),
            osm(5, 10.1, 10.0, "aeroway" to "aerodrome", "iata" to "MIL", "icao" to "XMIL", "military" to "airfield"),
            osm(6, 10.2, 10.0, "aeroway" to "aerodrome", "iata" to "CIV", "icao" to "XCIV", "name" to "Airfield"),
            osm(7, 10.3, 10.0, "aeroway" to "aerodrome", "iata" to "SPB"),                       // a seaplane base: no ICAO
            osm(8, 10.02, 10.0, "highway" to "bus_stop", "name" to "Too far"),
        )
        assertEquals("node/2", Transit.nearest(Mode.TRAIN, els, here.first, here.second)!!.osm)
        assertEquals("Bus Stand", Transit.nearest(Mode.BUS, els, here.first, here.second)!!.name)
        val air = Transit.nearest(Mode.AIRPLANE, els, here.first, here.second)!!
        assertEquals("CIV", air.iata); assertFalse("unconfirmed", air.scheduled)
        assertNull("2.2 km is beyond the city bus radius", Transit.nearest(Mode.CITY_BUS, els, here.first, here.second))
        // mutation: the subway is a train when station=subway is dropped (the rule is what excludes it)
        val mutated = els.map { if (it.id == 1L) it.copy(tags = it.tags - "station") else it }
        assertEquals("node/1", Transit.nearest(Mode.TRAIN, mutated, here.first, here.second)!!.osm)
    }

    @Test fun `N4 an instance's error page is no answer, the next mirror is asked`() {
        assertNull(Transit.parseOverpass(res("overpass-error-page-2026-12-13.html")))
        assertNull(Transit.parseOverpass(null)); assertNull(Transit.parseOverpass("{}"))
        assertTrue(weligama.isNotEmpty() && berlin.size > weligama.size)
        assertEquals(3, Transit.OVERPASS.size); assertTrue(Transit.OVERPASS.first().startsWith("https://overpass-api.de/"))
    }

    // ── W ──
    @Test fun `W1 windows - 1 h city, 3 h bus and train, 6 h airplane`() {
        assertEquals(60, Mode.CITY_BUS.windowMin); assertEquals(60, Mode.CITY_TRAM.windowMin)
        assertEquals(180, Mode.BUS.windowMin); assertEquals(180, Mode.TRAIN.windowMin); assertEquals(360, Mode.AIRPLANE.windowMin)
        val tram = deps("berlin-city_tram", Mode.CITY_TRAM)
        assertEquals(42, Transit.window(tram, now, 60).size)
        assertEquals(21, Transit.window(tram, Instant.parse("2026-12-13T13:20:00Z").toEpochMilli(), 60).size)
        val train = deps("berlin-train", Mode.TRAIN)
        assertEquals(150, Transit.window(train, now, 180).size)
        assertEquals(52, Transit.window(train, now, 60).size)
        assertEquals(89, Transit.window(train, Instant.parse("2026-12-13T14:00:00Z").toEpochMilli(), 180).size)
        val bus = deps("berlin-bus", Mode.BUS)
        assertEquals(85, Transit.window(bus, now, 180).size); assertEquals(29, Transit.window(bus, now, 60).size)
        val air = deps("berlin-airplane", Mode.AIRPLANE)
        assertEquals("BER 18:00Z is inside 6 h", 1, Transit.window(air, now, Mode.AIRPLANE.windowMin).size)
        assertEquals("and outside 3 h", 0, Transit.window(air, now, 180).size)
        // every kept row is inside its window, nothing past its end or more than a minute gone
        for (d in Transit.window(train, now, 180)) assertTrue((if (d.cancelled) d.schedMs else d.timeMs) in (now - 60_000L)..(now + 180 * 60_000L))
        assertEquals(22, Transit.window(deps("berlin-city_bus", Mode.CITY_BUS), now, 60).size)
    }

    // ── P ──
    @Test fun `P1 Berlin train - fields, realtime, statuses, platform change, cancellation`() {
        val all = deps("berlin-train", Mode.TRAIN)
        val first = all.first()
        assertEquals(1797166080000L, first.schedMs); assertEquals(1797166080000L, first.rtMs)
        assertEquals("RB14", first.line); assertEquals("Nauen, Bahnhof", first.destination)
        assertEquals("1", first.platform); assertEquals("2", first.scheduledPlatform); assertTrue(first.platformChanged)
        assertEquals(Status.ON_TIME, first.status)
        val w = Transit.window(all, now, 180)
        val by = w.groupingBy { it.status }.eachCount()
        assertEquals(mapOf(Status.ON_TIME to 132, Status.DELAYED to 10, Status.SCHEDULED to 7, Status.CANCELLED to 1), by)
        val cancelled = w.single { it.status == Status.CANCELLED }
        assertEquals("S7", cancelled.line); assertEquals("S Ahrensfelde Bhf (Berlin)", cancelled.destination); assertEquals(1797173700000L, cancelled.schedMs)
        val late = w.first { it.status == Status.DELAYED }
        assertEquals("S5", late.line); assertEquals(1, late.delayMin); assertEquals("+1", Transit.delayText(late))
        assertEquals(2, all.count { it.platformChanged })
        assertTrue(all.zipWithNext().all { (a, b) -> a.timeMs <= b.timeMs })
        assertTrue(all.all { it.mode in Mode.TRAIN.modes })
    }

    @Test fun `P2 tram early, bus scheduled and coach, airplane, mode filter, dedupe`() {
        val early = deps("berlin-city_tram", Mode.CITY_TRAM).filter { it.status == Status.EARLY }
        assertEquals(listOf("M5", "M6"), early.map { it.line }); assertEquals(-1, early[0].delayMin); assertEquals("-1", Transit.delayText(early[0]))
        val bus = deps("berlin-bus", Mode.BUS)
        assertEquals(setOf("BUS", "COACH"), bus.map { it.mode }.toSet())
        val air = deps("berlin-airplane", Mode.AIRPLANE).single()
        assertEquals("BQ1951", air.line); assertEquals("BER - BZO", air.destination); assertEquals(Status.SCHEDULED, air.status); assertEquals("", Transit.delayText(air))
        assertEquals("Skyalps", air.agency)
        // the source's mode filter is not trusted alone: the train answer read as tram keeps nothing
        assertEquals(0, Transit.parseStoptimes(res("st-berlin-train-2026-12-13.json"), Mode.CITY_TRAM.modes)!!.size)
        // one row per trip: the same answer twice over is the same rows
        val root = org.json.JSONObject(res("st-berlin-city_tram-2026-12-13.json"))
        val st = root.getJSONArray("stopTimes"); val n = st.length()
        for (i in 0 until n) st.put(org.json.JSONObject(st.getJSONObject(i).toString()))
        val doubled = root.toString()
        assertEquals(deps("berlin-city_tram", Mode.CITY_TRAM).size, Transit.parseStoptimes(doubled, Mode.CITY_TRAM.modes)!!.size)
    }

    @Test fun `P3 Sri Lanka - Colombo buses scheduled only, Weligama empty, a broken answer is null`() {
        val colombo = deps("colombo-city_bus", Mode.CITY_BUS)
        assertEquals(2, colombo.size); assertEquals("CM02", colombo.first().line); assertTrue(colombo.all { it.status == Status.SCHEDULED })
        for ((f, m) in listOf("weligama-city_bus" to Mode.CITY_BUS, "weligama-bus" to Mode.BUS, "weligama-train" to Mode.TRAIN, "weligama-airplane" to Mode.AIRPLANE))
            assertEquals("$f read and empty (No timetable data for this area)", emptyList<Transit.Departure>(), deps(f, m))
        assertNull(Transit.parseStoptimes(res("overpass-error-page-2026-12-13.html"), Mode.BUS.modes))
        assertNull(Transit.parseStoptimes("{\"error\":\"x\"}", Mode.BUS.modes)); assertNull(Transit.parseStoptimes(null, Mode.BUS.modes))
    }

    // ── U ──
    @Test fun `U1 requests per mode`() {
        val tram = Transit.nearest(Mode.CITY_TRAM, berlin, bLat, bLon)!!
        assertEquals("https://c3-pvt.diegonmarcos.com/motis-api/api/v6/stoptimes?center=52.521945,13.414385&radius=150&n=1&window=3600&mode=TRAM",
            Transit.stoptimesUrl(TransitStore.MOTIS_PUBLIC, tram))
        assertEquals(Transit.stoptimesUrl(TransitStore.MOTIS_PUBLIC, tram), Transit.stoptimesUrl(TransitStore.MOTIS_PUBLIC + "/", tram))
        val air = Transit.nearest(Mode.AIRPLANE, berlin, bLat, bLon)!!
        assertTrue(Transit.stoptimesUrl(TransitStore.MOTIS_PUBLIC, air).endsWith("&radius=3000&n=1&window=21600&mode=AIRPLANE"))
        val train = Transit.nearest(Mode.TRAIN, berlin, bLat, bLon)!!
        assertFalse("Transitous is out of the live path", Transit.stoptimesUrl(TransitStore.MOTIS_PUBLIC, train).contains("transitous"))
        assertTrue(Transit.stoptimesUrl(TransitStore.MOTIS_PUBLIC, train).endsWith("&radius=200&n=1&window=10800&mode=HIGHSPEED_RAIL,LONG_DISTANCE,NIGHT_RAIL,REGIONAL_FAST_RAIL,REGIONAL_RAIL,SUBURBAN"))
        val q = Transit.overpassQuery(wLat, wLon)
        assertEquals("[out:json][timeout:25];(node(around:1000,5.97000,80.39000)[highway=bus_stop];node(around:3000,5.97000,80.39000)[railway=tram_stop];" +
            "nwr(around:30000,5.97000,80.39000)[amenity=bus_station];nwr(around:20000,5.97000,80.39000)[railway=station][station!~\"^(funicular|light_rail|miniature|monorail|subway)$\"];" +
            "nwr(around:20000,5.97000,80.39000)[public_transport=station][train=yes];nwr(around:300000,5.97000,80.39000)[aeroway=aerodrome][iata][icao];);out center tags;", q)
        assertTrue(Transit.overpassUrl(Transit.OVERPASS[0], wLat, wLon).startsWith("https://overpass-api.de/api/interpreter?data=%5Bout%3Ajson%5D"))
        assertEquals(listOf(60, 60, 300, 300, 300), Mode.entries.map { it.refreshS })
    }

    @Test fun `U2 walking direction, distance, maps link`() {
        assertEquals("N", Transit.compass(0)); assertEquals("NE", Transit.compass(45)); assertEquals("N", Transit.compass(350)); assertEquals("NW", Transit.compass(330))
        assertEquals("↘", Transit.arrow(135)); assertEquals("←", Transit.arrow(270))
        assertEquals(90, Transit.bearing(0.0, 0.0, 0.0, 1.0)); assertEquals(180, Transit.bearing(1.0, 0.0, 0.0, 0.0))
        assertEquals(7, Transit.walkMin(554)); assertEquals(1, Transit.walkMin(10))
        assertEquals("554 m", Transit.distanceText(554)); assertEquals("2.7 km", Transit.distanceText(2709)); assertEquals("88 km", Transit.distanceText(88449))
        val s = Transit.nearest(Mode.TRAIN, weligama, wLat, wLon)!!
        assertEquals(163, s.bearingDeg); assertEquals("S", Transit.compass(s.bearingDeg)); assertEquals("↓", Transit.arrow(s.bearingDeg))
        assertEquals("geo:5.965166,80.391488?q=5.965166,80.391488(Midigama)", Transit.geoUri(s))
        assertTrue(Transit.osmUrl(s).startsWith("https://www.openstreetmap.org/?mlat=5.965166&mlon=80.391488"))
    }

    @Test fun `U3 the stored form keeps every field`() {
        val s = Transit.nearest(Mode.AIRPLANE, weligama, wLat, wLon)!!
        assertEquals(s, Transit.decodeStop(Transit.encodeStop(s)))
        val d = deps("berlin-train", Mode.TRAIN)
        assertEquals(d, Transit.decodeDeps(Transit.encodeDeps(d)))
        assertEquals(emptyList<Transit.Departure>(), Transit.decodeDeps("not json"))
        assertEquals("https://www.airport.lk/mria", Transit.decodeStop(Transit.encodeStop(s))!!.website)
        // a stop stored before the website field reads as none (the card then searches)
        val old = Transit.encodeStop(s).apply { remove("website") }
        assertEquals("", Transit.decodeStop(old)!!.website)
    }

    // ── A ──
    @Test fun `A1 the airport website - OSM website, contact website, else a web search`() {
        val hri = Transit.nearest(Mode.AIRPLANE, weligama, wLat, wLon)!!
        assertEquals("https://www.airport.lk/mria", hri.website); assertTrue(Transit.websiteFromOsm(hri))
        assertEquals("https://www.airport.lk/mria", Transit.websiteUrl(hri))
        val ber = Transit.nearest(Mode.AIRPLANE, berlin, bLat, bLon)!!
        assertEquals("BER", ber.iata); assertEquals("https://ber.berlin-airport.de/", Transit.websiteUrl(ber))
        // contact:website when website is absent (Leipzig/Halle in the recorded Berlin answer)
        val lej = berlin.first { it.tags["iata"] == "LEJ" }
        assertEquals("http://www.leipzig-halle-airport.de", Transit.website(lej.tags))
        // no website at all (Koggala): a web search for the airport by name and code
        val kct = weligama.first { it.tags["iata"] == "KCT" && it.type == "node" }
        assertEquals("", Transit.website(kct.tags))
        val k = Transit.Stop(Mode.AIRPLANE, "Koggala Airport", kct.lat, kct.lon, 1, 0, "node/${kct.id}", "KCT", "VCCK", false, Transit.website(kct.tags))
        assertFalse(Transit.websiteFromOsm(k))
        assertEquals("https://duckduckgo.com/?q=Koggala+Airport+KCT+airport+official+website", Transit.websiteUrl(k))
        // a bare host gets https, the first of several, and junk is no link
        assertEquals("https://www.example.org", Transit.website(mapOf("website" to "www.example.org")))
        assertEquals("https://a.example.org", Transit.website(mapOf("website" to "https://a.example.org; https://b.example.org")))
        assertEquals("", Transit.website(mapOf("website" to "not a site")))
        assertEquals("https://c.example.org", Transit.website(mapOf("website" to " ", "contact:website" to "https://c.example.org")))
    }
}
