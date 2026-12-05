package com.diegonmarcos.superapp.daytimelines

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.diegonmarcos.superapp.launcher.BadgeCard
import com.diegonmarcos.superapp.launcher.BadgeCardTags
import com.diegonmarcos.superapp.launcher.orderedBadges
import com.diegonmarcos.superapp.notificationcenter.BadgeCardData
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeService
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * #1907 the Persistent Weather card: NOTHING between the title and the graphic, then exactly seven rows (two columns) below it,
 * in the ticket's order and with its labels; a missing value is an em dash. Mutations of this contract are proven red by
 * test/test-weather-card-rows.sh.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w384dp-h3000dp-night-450dpi")
class WeatherRowsTest : KitPageHarness() {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val date = LocalDate.of(2026, 6, 21)
    private val noon = date.atTime(12, 0).atZone(berlin).toInstant().toEpochMilli()
    private val startHour = date.atStartOfDay(berlin).toEpochSecond() / 3600L

    private fun snap(hours: List<Hour>, status: DataStatus = DataStatus(DataStatus.Kind.LIVE, 0L)) =
        DayRepo.Snapshot(DayTimelines.build(date, berlin, "Berlin", 52.52, 13.405, hours, noon), status, null, hours, noon)

    private val full = (0 until 24).map {
        Hour(startHour + it, 10.0 + it, "fair_day", humidityPct = 40.0 + it, windMs = 2.0 + it / 23.0 * 3.0, uv = if (it == 13) 7.46 else 0.0,
            precipPct = if (it == 15) 60.0 else 10.0, precipMm = if (it == 15) 1.5 else 0.2, pressureHpa = 1000.0 + it)
    }

    @Test fun `labels and order are the declared six rows`() {
        val want = listOf(
            "Sun: Dawn / Sunrise / Sunset / Dusk" to "Moon: Rise / Set",
            "Temp: min / max" to "Feels like: min / max",
            "Humidity: min / max" to "Wind: min / max",
            "Precipitation: probability / amount" to "UV index",
            "Pressure: min / max" to "Dew point: min~max (comfort)",
            "Moon phase" to "Sun zodiac / Moon zodiac",
            "Last update: time" to "Location",
        )
        for (s in listOf(null, snap(full), snap(emptyList())))
            assertEquals(want, WeatherRows.rows(s).map { it.left.label to it.right.label })
        assertEquals(7, WeatherRows.LAYOUT.size)
    }

    @Test fun `values come from the forecast and the astronomy, a missing one is an em dash`() {
        val r = WeatherRows.rows(snap(full)).associateBy { it.id }
        val sun = r.getValue("sun_moon").left.value.split(" / ")
        assertEquals(4, sun.size); assertTrue(sun.toString(), sun.none { it == WeatherRows.EM })
        assertTrue(sun.zipWithNext().all { (a, b) -> a < b })
        assertEquals(2, r.getValue("sun_moon").right.value.split(" / ").size)
        assertEquals("10° / 33°", r.getValue("temp").left.value)
        val feels = r.getValue("temp").right.value.split(" / ")
        assertTrue(feels.toString(), feels.none { it == WeatherRows.EM } && feels[0].removeSuffix("°").toInt() < feels[1].removeSuffix("°").toInt())
        assertEquals("40% / 63%", r.getValue("humid_wind").left.value)
        assertEquals("7 km/h / 18 km/h", r.getValue("humid_wind").right.value)
        assertEquals("60% / 6.1 mm", r.getValue("precip_uv").left.value)
        assertEquals("7.5", r.getValue("precip_uv").right.value)
        assertEquals("1000 hPa / 1023 hPa", r.getValue("pressure_dew").left.value)
        // Magnus-Tetens per hour from 10..33 C and 40..63 % rh, then today's min / max
        val dews = full.map { WeatherRows.dewPoint(it.tempC, it.humidityPct)!! }
        assertEquals("${Math.round(dews.min())}°~${Math.round(dews.max())}° (${WeatherRows.dewCategory(dews.max())})", r.getValue("pressure_dew").right.value)
        val given = WeatherRows.rows(snap(full.mapIndexed { i, h -> h.copy(dewC = if (i == 0) -3.4 else 5.0) })).associateBy { it.id }
        assertEquals("-3°~5° (Dry and crisp)", given.getValue("pressure_dew").right.value) // dew_point_temperature wins over Magnus
        assertEquals("—", WeatherRows.rows(snap(full.map { it.copy(humidityPct = null) })).first { it.id == "pressure_dew" }.right.value)
        assertEquals("— / —", WeatherRows.rows(snap(full.map { it.copy(pressureHpa = null) })).first { it.id == "pressure_dew" }.left.value)
        for ((v, c) in listOf(9.9 to "Dry and crisp", 10.0 to "Comfortable", 15.9 to "Comfortable", 16.0 to "Noticeably humid",
            20.9 to "Noticeably humid", 21.0 to "Muggy and oppressive", -4.3 to "Dry and crisp", 15.0 to "Comfortable"))
            assertEquals(v.toString(), c, WeatherRows.dewCategory(v))
        val owner = WeatherRows.rows(snap(full.mapIndexed { i, h -> h.copy(dewC = if (i == 0) 12.0 else 15.0) })).first { it.id == "pressure_dew" }
        assertEquals("12°~15° (Comfortable)", owner.right.value)
        assertEquals(-4.3, WeatherRows.dewPoint(0.0, 73.0)!!, 0.1) // Berlin, the owner's worked example
        assertEquals(20.0, WeatherRows.dewPoint(20.0, 100.0)!!, 1e-9)
        assertEquals(null, WeatherRows.dewPoint(22.0, null))
        assertTrue(r.getValue("phase_zodiac").left.value.endsWith("%"))
        assertEquals(2, r.getValue("phase_zodiac").right.value.split(" / ").size)
        assertEquals("12:00", r.getValue("update_place").left.value)
        assertEquals("Berlin", r.getValue("update_place").right.value)
        // Steadman: 20 C, 50 % rh, 1 m/s is a little under the air temperature in the shade
        val f = WeatherRows.feelsLike(20.0, 50.0, 1.0)!!
        assertTrue(f.toString(), f in 17.0..20.0)
        assertEquals(null, WeatherRows.feelsLike(20.0, null, 1.0))
    }

    @Test fun `the notification text is built from the same rows`() {
        val rows = WeatherRows.rows(snap(full))
        val lines = WeatherRows.notificationText(rows).split("\n")
        assertEquals(rows.size, lines.size)
        for ((row, line) in rows.zip(lines)) {
            assertTrue(line, line.contains("${row.left.label}: ${row.left.value}") && line.contains("${row.right.label}: ${row.right.value}"))
        }
        assertTrue(lines[4], lines[4].startsWith("Pressure: min / max: 1000 hPa / 1023 hPa"))
    }

    @Test fun `no data at all gives seven rows of dashes and never throws`() {
        for (s in listOf(null, snap(emptyList(), DataStatus(DataStatus.Kind.NONE, 0L, "offline")))) {
            val r = WeatherRows.rows(s).associateBy { it.id }
            assertEquals(7, r.size)
            for (id in listOf("temp", "humid_wind", "pressure_dew")) for (c in listOf(r.getValue(id).left, r.getValue(id).right))
                assertTrue(c.value, c.value.split(" / ").all { it == WeatherRows.EM || it.startsWith(WeatherRows.EM) })
            assertEquals(WeatherRows.EM, r.getValue("precip_uv").right.value)
            assertEquals(WeatherRows.EM, r.getValue("pressure_dew").right.value)
            assertEquals(WeatherRows.EM, r.getValue("update_place").left.value)
        }
        assertEquals(WeatherRows.EM, WeatherRows.rows(null).first { it.id == "update_place" }.right.value)
    }

    // ---- the card itself
    private fun cardData(): BadgeCardData.Data {
        val b = orderedBadges(androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()).first { it.id == WeatherBadgeService.BADGE_ID }
        return BadgeCardData.Data(b, b.label, "HEADLINE-1907", "SUBLINE-1907", 0.5f,
            listOf(BadgeCardData.Line("09h", "HOURLY-1907")), true, "", System.currentTimeMillis(), null, emptyList(), subText = "INFOLINE-1907")
    }

    private val id = WeatherBadgeService.BADGE_ID
    private fun top(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
    private fun bottom(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom

    @Test fun `nothing is drawn between the title and the graphic and the rows sit below it in order`() {
        // The card loads its snapshot twice on Dispatchers.IO (without, then with a request): each landing recomposes and
        // re-measures it. Read before both have landed and a landing races the reads' own idling ("performMeasureAndLayout
        // called during measure layout", x86_64 of Ship SuperApp 47469028093). The test waits until both landed, with no
        // waitForIdle inside the condition (the ClockWorld2034Test fix, 9d259991a), then idles once outside it.
        // #2053 that wait still raced (x86_64 of Ship SuperApp 47554805715, inside showKit's own idle): a landing from the IO thread
        // can arrive at any point of the first frames. The snapshot is now read HERE, on the test thread, before anything is
        // drawn, and the seam hands it over without dispatching: both loads complete on the main thread inside the first
        // composition's effects, so no landing can arrive during a measure. Pinned below (and its mutation in the next test).
        val loads = SyncLoads(DayRepo.snapshot(org.robolectric.RuntimeEnvironment.getApplication(), allowFetch = false))
        DayTimelinesSource.load = loads.load(dispatch = false)
        showKit { Column { BadgeCard(cardData()) } }
        compose.waitForIdle()
        assertEquals("both loads landed before the first idle ended", 2, loads.landed.get())
        assertTrue("every load ran on the main thread: ${loads.threads}", loads.threads.all { it == mainThread })
        val titleBottom = bottom(BadgeCardTags.title(id)); val graphicTop = top(DayTimelinesTags.CARD)
        assertTrue("graphic below the title", graphicTop >= titleBottom)
        // No node (text, bar, progress) whose box lies between the title row and the graphic.
        val between = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode().let { root ->
            fun walk(n: androidx.compose.ui.semantics.SemanticsNode): List<androidx.compose.ui.semantics.SemanticsNode> = listOf(n) + n.children.flatMap(::walk)
            walk(root).filter { it.boundsInRoot.height > 0f && it.boundsInRoot.top >= titleBottom - 0.5f && it.boundsInRoot.bottom <= graphicTop + 0.5f }
        }
        assertTrue("between title and graphic: " + between.map { it.config.toString() }, between.isEmpty())
        for (t in listOf("HEADLINE-1907", "SUBLINE-1907", "HOURLY-1907", "INFOLINE-1907"))
            assertEquals(t, 0, compose.onAllNodesWithText(t, useUnmergedTree = true).fetchSemanticsNodes().size)
        // The seven rows, below the graphic, in the declared order, with the declared labels.
        val tops = WeatherRows.LAYOUT.map { top(BadgeCardTags.weatherRow(id, it.first)) }
        assertTrue("rows below the graphic", tops.all { it > top(DayTimelinesTags.CARD) })
        assertEquals("rows in order", tops.sorted(), tops)
        assertEquals(7, tops.toSet().size)
        for ((_, l, r) in WeatherRows.LAYOUT) for (t in listOf(l, r))
            assertEquals(t, 1, compose.onAllNodesWithText(t, useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test fun `what left the gap is kept in the detail view`() {
        showKit { Column { BadgeCard(cardData()) } }
        compose.onNodeWithTag(BadgeCardTags.weatherDetail(id), useUnmergedTree = true).assertDoesNotExist()
        // A real touch, one idle, and the detail view is there: no wall-clock wait. This test failed in 5 arm64 ship runs of 2026-12-02
        // (and once on 2026-11-25) because the card's first snapshot is loaded on Dispatchers.IO, outside the test's control, and the
        // card used to draw its footer from one call site while loading and from another once loaded: a snapshot landing after the tap
        // disposed the footer's remembered "open" and the detail view closed again, for good, so no wait could ever see it (#2026).
        // Here the snapshot may still land on either side of the tap; the two tests below pin each side on purpose.
        compose.onNodeWithTag(BadgeCardTags.weatherDetailToggle(id), useUnmergedTree = true).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(BadgeCardTags.weatherDetail(id), useUnmergedTree = true).assertExists()
        for (t in listOf("HEADLINE-1907", "SUBLINE-1907", "HOURLY-1907", "INFOLINE-1907"))
            compose.onAllNodesWithText(t, useUnmergedTree = true).fetchSemanticsNodes().also { assertEquals(t, 1, it.size) }
        assertTrue(top(BadgeCardTags.weatherDetail(id)) > top(BadgeCardTags.weatherRow(id, "update_place")))
    }

    // ---- #2026 the footer's state across the load

    @After fun restoreTheSnapshotSource() { DayTimelinesSource.load = DayTimelinesSource.DEFAULT }

    private val mainThread: Thread get() = android.os.Looper.getMainLooper().thread

    /**
     * #2053 a snapshot source the test controls: the first load (no request) answers [snap], the second (with a request) answers
     * null, so the card keeps the first one exactly as it keeps DEFAULT's answer when the request fails. [dispatch] = the
     * mutation: the same answer handed over from the IO dispatcher, as DEFAULT does.
     */
    private class SyncLoads(val snap: DayRepo.Snapshot?) {
        val landed = java.util.concurrent.atomic.AtomicInteger()
        val threads: MutableList<Thread> = java.util.Collections.synchronizedList(ArrayList())
        fun load(dispatch: Boolean): suspend (android.content.Context, Boolean) -> DayRepo.Snapshot? = { _, fetch ->
            val answer: suspend () -> DayRepo.Snapshot? = { threads += Thread.currentThread(); landed.incrementAndGet(); if (fetch) null else snap }
            if (dispatch) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { answer() } else answer()
        }
    }

    @Test fun `mutation - a snapshot handed over from the IO dispatcher is caught by the main-thread check`() {
        // run on the test (main) thread, nothing drawn: the seam itself, as the card's effect calls it, twice
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val sync = SyncLoads(null).also { l -> kotlinx.coroutines.runBlocking { l.load(false)(app, false); l.load(false)(app, true) } }
        assertTrue("the synchronous seam stays on the main thread", sync.threads.size == 2 && sync.threads.all { it == mainThread })
        val io = SyncLoads(null).also { l -> kotlinx.coroutines.runBlocking { l.load(true)(app, false); l.load(true)(app, true) } }
        assertTrue("the IO hand-over is seen off the main thread: ${io.threads}", io.threads.size == 2 && io.threads.none { it == mainThread })
    }

    private fun detailCount() = compose.onAllNodesWithTag(BadgeCardTags.weatherDetail(id), useUnmergedTree = true).fetchSemanticsNodes().size
    private fun headerCount() = compose.onAllNodesWithTag(DayTimelinesTags.HEADER, useUnmergedTree = true).fetchSemanticsNodes().size

    /**
     * The card with its first snapshot held back by the test: [early] true lands it before the tap on Details, false after it.
     * Both orders must end with the loaded card AND the detail view open; "after" is the order that used to close it.
     */
    private fun detailSurvivesTheLoad(early: Boolean) {
        val first = kotlinx.coroutines.CompletableDeferred<DayRepo.Snapshot?>()
        val asked = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
        DayTimelinesSource.load = { _, allowFetch -> asked += allowFetch; if (allowFetch) null else first.await() }
        showKit { Column { BadgeCard(cardData()) } }
        assertEquals("the card is still loading", 0, headerCount())
        assertEquals(listOf(false), asked.toList())
        fun land() {
            first.complete(snap(full)); compose.waitForIdle()
            compose.waitUntil(5_000) { headerCount() == 1 } // the load is the asynchronous step; the detail view below gets no wait
        }
        fun tap() { compose.onNodeWithTag(BadgeCardTags.weatherDetailToggle(id), useUnmergedTree = true).performClick(); compose.waitForIdle() }
        if (early) { land(); assertEquals(0, detailCount()); tap() } else { tap(); assertEquals("open while loading", 1, detailCount()); land() }
        assertEquals("the loaded card is drawn", 1, headerCount())
        assertEquals("the refresh that returned nothing kept the first snapshot", listOf(false, true), asked.toList())
        assertEquals("the detail view is still open once the snapshot is there", 1, detailCount())
        for (t in listOf("HEADLINE-1907", "SUBLINE-1907", "HOURLY-1907", "INFOLINE-1907"))
            assertEquals(t, 1, compose.onAllNodesWithText(t, useUnmergedTree = true).fetchSemanticsNodes().size)
        // and it closes again only when it is tapped again
        tap(); assertEquals(0, detailCount())
    }

    @Test fun `the detail view opened while the card was loading stays open when the snapshot lands`() = detailSurvivesTheLoad(early = false)

    @Test fun `the detail view opens on a card whose snapshot landed before the tap`() = detailSurvivesTheLoad(early = true)

    @Test fun `a footer keeps what it remembers when the loading card becomes the loaded one`() {
        val shown = mutableStateOf<DayRepo.Snapshot?>(null)
        val seen = ArrayList<Boolean>()
        showKit {
            DayTimelinesBody(shown.value, noon) { s ->
                var taps by remember { mutableStateOf(0) }
                seen += (s != null)
                Text("taps=$taps", Modifier.clickable { taps++ }.testTag("footer-2026"))
            }
        }
        fun footerText() = compose.onNodeWithTag("footer-2026", useUnmergedTree = true).fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString { it.text }
        assertEquals("taps=0", footerText())
        repeat(2) { compose.onNodeWithTag("footer-2026", useUnmergedTree = true).performClick(); compose.waitForIdle() }
        assertEquals("taps=2", footerText())
        compose.runOnUiThread { shown.value = snap(full) }; compose.waitForIdle()
        assertEquals("the loaded card is drawn", 1, headerCount())
        assertTrue("the footer was drawn for the loading card and then for the loaded one: $seen", seen.first() == false && seen.last() == true)
        assertEquals("the footer's remembered state survived the load", "taps=2", footerText())
        // back to loading (a card never does this today) keeps it as well: one footer, whatever the snapshot is
        compose.runOnUiThread { shown.value = null }; compose.waitForIdle()
        assertEquals(0, headerCount()); assertEquals("taps=2", footerText())
    }
}
