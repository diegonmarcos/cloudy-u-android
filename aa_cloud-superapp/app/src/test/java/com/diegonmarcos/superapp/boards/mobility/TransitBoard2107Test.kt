package com.diegonmarcos.superapp.boards.mobility

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.boards.mobility.Transit.Mode
import com.diegonmarcos.superapp.launcher.BoardMobilityBody
import com.diegonmarcos.superapp.launcher.MobilityPlaces
import com.diegonmarcos.superapp.launcher.Sections
import com.diegonmarcos.superapp.location.NavLocation
import com.diegonmarcos.superapp.ui.KitPageHarness
import com.diegonmarcos.superapp.uikit.KitPartTags
import kotlinx.coroutines.channels.Channel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Collections

/**
 * #2107 Notify > Boards > Mobility, drawn at the owner's phone density (Galaxy A37: 411 dp wide at 420 dpi) from the answers recorded
 * 2026-12-13 (TransitModel2107Test names them), with a fake position (the board's Cloud Nav fix) and no network.
 *   P1 FIELD PARITY (rule 16): the Trip planner is still the first card, declared exactly as main drew it
 *      (parity/mobility-board-parity-2107.json) and drawing every part it drew; the five cards follow in order City Bus, City Tram, Bus,
 *      Train, Airplane; a planted change of the planner goes red
 *   B1 Berlin: every card shows its stop (name, distance, direction, Open in maps) and its departures table, one row per departure of
 *      its window, the statuses as words
 *   B2 Weligama: never blank - the stop and "No timetable data for this area", no tram stop near, the airport with "Departures need a
 *      flight-data provider"
 *   B3 no position: the reason shows; nothing invented
 *   F1 the fleet MOTIS unavailable (not deployed, no leg answered): only the fleet MOTIS is asked (never Transitous); a mode never read is
 *      stored as read with no departures and the reason, so its card keeps the stop and says "No timetable data for this area"; a mode read
 *      before keeps its last departures
 *   R1 refresh: on open (user initiated), on a pull, and on the card's cadence tick (background) - each card once
 *   W  screenshots app/build/board-shots/board-2107-mobility-berlin.png and board-2107-mobility-weligama.png
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h2600dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TransitBoard2107Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private fun res(n: String) = TransitBoard2107Test::class.java.classLoader!!.getResource(n)!!.readText()
    private val now = Instant.parse("2026-12-13T12:49:00Z").toEpochMilli()
    private val realLocate = MobilityPlaces.locate
    private val realName = MobilityPlaces.name
    private val calls: MutableList<Pair<Mode, Boolean>> = Collections.synchronizedList(ArrayList())
    private val ticks = Channel<Unit>(Channel.UNLIMITED)

    private fun city(file: String, lat: Double, lon: Double, place: String, withDeps: Boolean): Map<Mode, TransitStore.Card> {
        val els = Transit.parseOverpass(res("mobility/overpass-$file-2026-12-13.json"))!!
        return Mode.entries.associateWith { m ->
            val stop = Transit.nearest(m, els, lat, lon)
            val body = runCatching { res("mobility/st-$place-${m.id}-2026-12-13.json") }.getOrNull()
            val deps = if (withDeps && stop != null && body != null) Transit.parseStoptimes(body, m.modes)!! else emptyList()
            TransitStore.Card(m, stop, now - 600_000L, deps, now - 60_000L, stop != null, null, lat, lon)
        }
    }
    private val berlin by lazy { city("berlin-alex", 52.5219, 13.4132, "berlin", true) }
    private val weligama by lazy { city("weligama", 5.97, 80.39, "weligama", true) }

    @Before fun seed() {
        TransitCard.clock = { now }
        TransitCard.lastFix = null
        TransitCard.tick = { ticks.receive() }
        MobilityPlaces.name = { _, _, _ -> "Here" }
        TransitStore.fetcher = { _, m, _, _, user -> calls += m to user; true }
    }
    @After fun restore() {
        MobilityPlaces.locate = realLocate; MobilityPlaces.name = realName
        TransitStore.override = null; TransitStore.fetcher = null; TransitStore.http = null
        TransitCard.clock = System::currentTimeMillis; TransitCard.zone = { ZoneId.systemDefault() }; TransitCard.tick = { kotlinx.coroutines.delay(it) }
        TransitCard.lastFix = null
    }

    private fun at(lat: Double, lon: Double) {
        MobilityPlaces.locate = { NavLocation.Answer.Ok(NavLocation.Fix(lat, lon, 12f, now, 0L, "gps", false)) }
    }

    private val panels get() = Sections.byId("boards")!!.stackByPage["mobility"]!!
    private var pull by mutableIntStateOf(0)

    /** The Mobility page as the board draws it: the Trip planner, then each transit card under its declared title. */
    private fun showPage() {
        showKit {
            Column(Modifier.fillMaxWidth().background(Color(0xFF101013)).padding(8.dp).verticalScroll(rememberScrollState()).testTag("board")) {
                BoardMobilityBody(panels.first()) {}
                for (p in panels.drop(1)) {
                    Text(p.title, color = Color(0xFFE6E6EA), modifier = Modifier.padding(top = 12.dp))
                    TransitCard.Body(p.resource, pull) {}
                }
            }
        }
        compose.waitForIdle()
    }

    private fun tags(): Set<String> = compose.onAllNodes(hasAnyAncestor(hasTestTag("board")), useUnmergedTree = true).fetchSemanticsNodes()
        .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }.toSet()
    private fun has(tag: String) = tag in tags() || KitPartTags.listRow(tag) in tags()
    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    // ── P1 ──
    /** A JSON value as plain sorted maps and lists, so two declarations compare by content. */
    private fun canon(v: Any?): Any? = when (v) {
        is JSONObject -> v.keys().asSequence().toSortedSet().associateWith { canon(v.get(it)) }
        is JSONArray -> (0 until v.length()).map { canon(v.get(it)) }
        else -> v
    }

    private fun parityDefects(decl: JSONArray): List<String> {
        val before = JSONObject(res("parity/mobility-board-parity-2107.json"))
        val out = ArrayList<String>()
        val planner = before.getJSONArray("stack_mobility_before").getJSONObject(0)
        if (decl.length() < 1 || canon(planner) != canon(decl.getJSONObject(0))) out += "the Trip planner declaration changed"
        val after = (1 until decl.length()).map { decl.getJSONObject(it) }
        if (after.map { it.optString("kind") to it.optString("resource") } != Mode.entries.map { "board_transit" to it.id }) out += "the transit cards are not the five in order"
        return out
    }

    private fun declared(): JSONArray {
        val bj = JSONObject(File("build.json").takeIf { it.isFile }?.readText() ?: File("../build.json").readText())
        val secs = bj.getJSONObject("ui").getJSONArray("sections")
        for (i in 0 until secs.length()) secs.optJSONObject(i)?.optJSONArray("stack_mobility")?.let { return it }
        error("no stack_mobility")
    }

    @Test fun `P1 the Trip planner is unchanged and drawn whole, then the five cards in order`() {
        assertEquals(emptyList<String>(), parityDefects(declared()))
        assertEquals("board_mobility", panels.first().kind)
        assertEquals(listOf("City Bus", "City Tram", "Bus", "Train", "Airplane"), panels.drop(1).map { it.title })
        assertEquals(listOf(60, 60, 180, 180, 360), panels.drop(1).map { it.limit })
        assertEquals(Mode.entries.map { it.windowMin }, panels.drop(1).map { it.limit })
        // the planted changes go red
        val planted = JSONArray(declared().toString()).apply { getJSONObject(0).getJSONArray("rows").getJSONObject(0).put("value", "Transitous") }
        assertTrue(parityDefects(planted).isNotEmpty())
        val reordered = JSONArray(declared().toString()).let { a -> JSONArray().apply { put(a.get(0)); put(a.get(2)); put(a.get(1)); for (i in 3 until a.length()) put(a.get(i)) } }
        assertTrue(parityDefects(reordered).isNotEmpty())
        // every part the planner drew is still drawn
        at(52.5219, 13.4132); TransitStore.override = { berlin[it] }
        showPage()
        val before = JSONObject(res("parity/mobility-board-parity-2107.json")).getJSONArray("tags_before")
        val missing = (0 until before.length()).map { before.getString(it) }.filter { !has(it) }
        assertEquals(emptyList<String>(), missing)
        assertTrue(shown("No timetable source is declared for this mode yet"))
    }

    // ── B1 ──
    @Test fun `B1 Berlin - stop, direction, maps link and the departures of each window`() {
        at(52.5219, 13.4132); TransitStore.override = { berlin[it] }; TransitCard.zone = { ZoneId.of("Europe/Berlin") }
        showPage()
        compose.waitUntil(10_000) { has(TransitTags.head("airplane")) }
        for (m in Mode.entries) {
            assertTrue("$m stop", has(TransitTags.stop(m.id))); assertTrue("$m maps", has(TransitTags.map(m.id)))
            val n = Transit.window(berlin[m]!!.departures, now, m.windowMin).size
            assertTrue("$m has departures", n > 0)
            assertTrue("$m row ${n - 1}", has(TransitTags.row(m.id, n - 1))); assertFalse("$m row $n", has(TransitTags.row(m.id, n)))
            assertTrue("$m updated", has(TransitTags.updated(m.id))); assertTrue("$m sources", has(TransitTags.sources(m.id)))
        }
        assertTrue(shown("U Alexanderplatz")); assertTrue(shown("80 m")); assertTrue(shown("1 min walk"))
        assertTrue(shown("Berlin Central Bus Station")); assertTrue(shown("(BER)"))
        assertTrue(shown("42 departures in the next 1 h")); assertTrue(shown("150 departures in the next 3 h"))
        assertTrue(shown("cancelled")); assertTrue(shown("delayed 1 min")); assertTrue(shown("on time")); assertTrue(shown("early 1 min"))
        assertTrue(shown("scheduled (no realtime)")); assertTrue(shown("RB14")); assertTrue(shown("13:48"))   // RB14 12:48Z in Berlin time
        assertTrue("airplane is partial, never claimed complete", has(TransitTags.partial("airplane")))
        assertFalse(has(TransitTags.provider("airplane")))
        shot("board-2107-mobility-berlin.png")
    }

    // ── B2 ──
    @Test fun `B2 Weligama - stop and no timetable data, no tram, the airport needs a provider`() {
        at(5.97, 80.39); TransitStore.override = { weligama[it] }; TransitCard.zone = { ZoneId.of("Asia/Colombo") }
        showPage()
        compose.waitUntil(10_000) { has(TransitTags.provider("airplane")) }
        assertTrue(has(TransitTags.none("city_tram"))); assertTrue(shown("No tram stop within 3.0 km"))
        for (m in listOf("city_bus", "bus", "train")) { assertTrue("$m stop", has(TransitTags.stop(m))); assertTrue("$m no data", has(TransitTags.noData(m))) }
        assertTrue(shown("No timetable data for this area.")); assertTrue(shown("Unnamed city bus stop")); assertTrue(shown("Midigama"))
        assertTrue(shown("Mattala Rajapaksa International Airport (HRI)")); assertTrue(shown("Departures need a flight-data provider."))
        // no flight provider: the airport's own website from OSM
        assertTrue(has(TransitTags.website("airplane"))); assertTrue(shown("Airport website"))
        for (m in Mode.entries.filter { it != Mode.AIRPLANE }) assertFalse("$m has no website link", has(TransitTags.website(m.id)))
        // never blank: each card says something of its own
        for (m in Mode.entries) assertTrue("$m blank", tags().any { it.startsWith("transit:${m.id}:") && it != TransitTags.sources(m.id) })
        shot("board-2107-mobility-weligama.png")
    }

    // ── B3 ──
    @Test fun `B3 no position - the reason shows, nothing invented`() {
        MobilityPlaces.locate = { NavLocation.Answer.Unavailable(NavLocation.Why.DENIED, NavLocation.reasonLine(NavLocation.Why.DENIED)) }
        TransitStore.override = { null }
        showPage()
        compose.waitUntil(10_000) { has(TransitTags.nofix("city_bus")) }
        for (m in Mode.entries) { assertTrue(has(TransitTags.nofix(m.id))); assertFalse(has(TransitTags.head(m.id))) }
        assertTrue(calls.isEmpty())
    }

    // ── F1 ──
    @Test fun `F1 the fleet MOTIS unavailable - the stop stays with No timetable data, a read mode keeps its departures`() {
        val overpass = res("mobility/overpass-weligama-2026-12-13.json")
        val colombo = res("mobility/st-colombo-city_bus-2026-12-13.json")
        val asked = Collections.synchronizedList(ArrayList<String>())
        var motisUp = true
        TransitStore.http = { _, url, _ -> asked += url; if (url.contains("/interpreter?")) overpass else if (motisUp) colombo else null }
        ctx.getSharedPreferences(TransitStore.PREFS, 0).edit().clear().commit()
        assertTrue(TransitStore.refreshStops(ctx, 5.97, 80.39, true, now))
        assertTrue(TransitStore.refreshDepartures(ctx, Mode.CITY_BUS, true, now))
        motisUp = false
        assertFalse(TransitStore.refreshDepartures(ctx, Mode.TRAIN, true, now))
        assertFalse(TransitStore.refreshDepartures(ctx, Mode.CITY_BUS, true, now + 60_000L))
        val train = TransitStore.load(ctx, Mode.TRAIN)!!
        assertEquals("Midigama", train.stop!!.name); assertTrue("read, so the card is never blank", train.depRead); assertTrue(train.departures.isEmpty())
        assertTrue(train.error!!, train.error!!.startsWith("the fleet timetable service (MOTIS) is unavailable"))
        val bus = TransitStore.load(ctx, Mode.CITY_BUS)!!
        assertEquals("the last departures stay", 2, bus.departures.size); assertEquals(now, bus.depMs); assertTrue(bus.error != null)
        val deps = asked.filter { !it.contains("/interpreter?") }
        assertEquals(3, deps.size)
        assertTrue(deps.all { it.startsWith(TransitStore.MOTIS_PUBLIC + "/api/v6/stoptimes?center=") })
        assertTrue("Transitous is never asked", asked.none { it.contains("transitous") })
        // the card: its stop and No timetable data for this area, with the reason
        at(5.97, 80.39); TransitCard.zone = { ZoneId.of("Asia/Colombo") }
        showPage()
        compose.waitUntil(10_000) { has(TransitTags.noData("train")) }
        assertTrue(has(TransitTags.stop("train"))); assertTrue(shown("Midigama")); assertTrue(shown("No timetable data for this area."))
        assertTrue(has(TransitTags.error("train"))); assertTrue(shown("MOTIS"))
    }

    // ── R1 ──
    @Test fun `R1 refreshed on open, on pull and on the cadence while shown`() {
        at(52.5219, 13.4132); TransitStore.override = { berlin[it] }
        showPage()
        compose.waitUntil(10_000) { calls.size >= 5 }
        assertEquals("open: each card once, user initiated", Mode.entries.map { it to true }.toSet(), calls.toSet()); assertEquals(5, calls.size)
        compose.runOnUiThread { pull++; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        compose.waitUntil(10_000) { calls.size >= 10 }
        assertEquals(5, calls.drop(5).count { it.second })
        repeat(5) { ticks.trySend(Unit) }
        compose.waitUntil(10_000) { calls.size >= 15 }
        assertEquals("the cadence is a background refresh", 5, calls.drop(10).count { !it.second })
        assertEquals(Mode.entries.toSet(), calls.drop(10).map { it.first }.toSet())
    }

    private fun shot(name: String) {
        var drawn: android.graphics.Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            drawn = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(drawn!!))
        }
        assertEquals(420, ctx.resources.displayMetrics.densityDpi)
        val bmp = drawn!!
        File("build/board-shots").apply { mkdirs() }.let { File(it, name) }.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val seen = HashSet<Int>()
        for (x in 0 until bmp.width step 7) for (y in 0 until bmp.height step 7) seen += bmp.getPixel(x, y)
        assertTrue("$name is blank (${seen.size} colours)", seen.size > 12)
    }
}
