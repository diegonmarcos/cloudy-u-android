@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.diegonmarcos.clocktools.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.diegonmarcos.clocktools.ClockCatalogue
import com.diegonmarcos.clocktools.ClockData
import com.diegonmarcos.clocktools.ClockEngine
import com.diegonmarcos.clocktools.ClockLogic
import com.diegonmarcos.clocktools.ClockTools
import com.diegonmarcos.clocktools.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The World clock on the phone: ClockEngine's store and time, the app's res words, the manifest's ClockHost data. */
@Composable
fun WorldClockScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val text = WorldText(
        reference = stringResource(R.string.clock_reference), live = stringResource(R.string.clock_live), now = stringResource(R.string.clock_now),
        tomorrow = stringResource(R.string.clock_tomorrow), yesterday = stringResource(R.string.clock_yesterday),
        defaultCity = stringResource(R.string.clock_default_city), addCity = stringResource(R.string.clock_add_city),
        changeDefault = stringResource(R.string.clock_change_default), searchCity = stringResource(R.string.clock_search_city),
        ok = stringResource(R.string.clock_ok), cancel = stringResource(R.string.clock_cancel), pickTime = stringResource(R.string.clock_pick_time),
        polarDay = stringResource(R.string.clock_polar_day), polarNight = stringResource(R.string.clock_polar_night),
        sunEstimated = stringResource(R.string.clock_sun_estimated), sun = stringResource(R.string.clock_sun),
        mapTitle = stringResource(R.string.clock_earth_map_title), mapHint = stringResource(R.string.clock_earth_map_hint),
        added = stringResource(R.string.clock_earth_added), removed = stringResource(R.string.clock_earth_removed),
        already = stringResource(R.string.clock_earth_already), globeTitle = stringResource(R.string.clock_earth_globe_title),
        globeHint = stringResource(R.string.clock_earth_globe_hint), autoRotate = stringResource(R.string.clock_earth_auto_rotate),
    )
    val host = remember(ctx, text) { AndroidWorldHost(ctx, text) }
    WorldClockPage(host, modifier)
}

private class AndroidWorldHost(private val ctx: Context, override val text: WorldText) : WorldHost {
    private val host = ClockTools.host(ctx)
    override val defaultZones: List<String> get() = ClockTools.config(ctx).zones
    override val earth: EarthSource = AndroidEarth(ctx)

    @Composable
    override fun data(): ClockData = rememberClock()

    @Composable
    override fun now(): Long = rememberNow(ClockLogic.SECOND_MS)

    override fun deviceZone(): String = ClockEngine.zone().id
    override fun setZones(zones: List<String>) { ClockEngine.setZones(ctx, zones) }
    override fun setHome(zone: String) { ClockEngine.setHome(ctx, zone) }
    override suspend fun catalogue(): ClockCatalogue? = withContext(Dispatchers.IO) { host.places(ctx).load(ctx) }

    override val map: (@Composable (List<String>, Long, (String) -> Unit) -> Unit)? =
        if (host.hasMap) { zones, now, onToggle -> host.WorldMap(zones, now, onToggle) } else null
}

/**
 * #1668 the whole clock as ONE page (Cloud Tasks > Clock): World clock, Alarms, Timers, Stopwatch, Interval, Bedtime,
 * Pomodoro. #1986 the pages are picked on the Clock's own icon island at the bottom (the reference's alarm, world, stopwatch,
 * timer order, then the rest), over the reference's black and glow; the World clock is drawn as it was, in the host's theme.
 * #1987 a link to a page (ClockLink.pending: a notification tap, or Cloud Calc handing a page over) turns to it.
 */
/*
 * #2054 [page] given: the host draws the Clock's subpages as its own top subpage bar (libs:ui-nav-bars' NavBarTopSecondRow over
 * its build.json::ui.sections clock pages, in ClockSubpages.BAR order, as every app declares its subpages) and FullClock draws
 * that page only, with no island at the bottom. The host also answers ClockLink (old ids through ClockSubpages.resolve). With
 * [page] null FullClock is the #1986 page with its own island, as before.
 */
@Composable
fun FullClock(modifier: Modifier = Modifier, initialTab: Int = 0, page: String? = null) {
    val labels = mapOf(
        "world" to R.string.clock_tab_world, "alarms" to R.string.clock_tab_alarms, "timers" to R.string.clock_tab_timers,
        "stopwatch" to R.string.clock_tab_stopwatch, "interval" to R.string.clock_tab_interval, "bedtime" to R.string.clock_tab_bedtime,
        "pomodoro" to R.string.clock_tab_pomodoro,
    )
    // #1964 the subpage list is ClockSubpages.IDS, declared once for Cloud Calc and Cloud Tasks
    val tabs = com.diegonmarcos.clocktools.ClockSubpages.IDS.map { it to labels.getValue(it) }
    var tab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, tabs.size - 1)) }
    val link = rememberClockLink()
    LaunchedEffect(link) {
        val i = tabs.indexOfFirst { it.first == link }
        if (page == null && i >= 0) { tab = i; com.diegonmarcos.clocktools.ClockLink.pending.value = null }
    }
    // #2054 the host's top bar picked the page (an old id still lands: ClockSubpages.resolve)
    val picked = page?.let { p -> tabs.indexOfFirst { it.first == (com.diegonmarcos.clocktools.ClockSubpages.resolve(p) ?: com.diegonmarcos.clocktools.ClockSubpages.FIRST) } }
    val cur = picked?.takeIf { it >= 0 } ?: tab
    val names = tabs.associate { (id, label) -> id to stringResource(label) }
    val world = tabs[cur].first == "world"
    // #1986 the page on screen, for the host's chrome (Cloud Tasks draws its bars dark on every page but the World clock)
    val shownId = tabs[cur].first
    androidx.compose.runtime.DisposableEffect(shownId) {
        com.diegonmarcos.clocktools.ClockLink.shown.value = shownId
        onDispose { if (com.diegonmarcos.clocktools.ClockLink.shown.value == shownId) com.diegonmarcos.clocktools.ClockLink.shown.value = null }
    }
    Box(modifier.fillMaxSize().testTag(ClockTags.FULL).let { if (world) it else it.clockBackdrop() }) {
        androidx.compose.runtime.CompositionLocalProvider(LocalClockBackdrop provides !world) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (tabs[cur].first) {
                        "world" -> WorldClockScreen()
                        "alarms" -> AlarmsScreen()
                        "timers" -> TimersScreen()
                        "stopwatch" -> StopwatchScreen()
                        "interval" -> IntervalScreen()
                        "bedtime" -> BedtimeScreen()
                        "pomodoro" -> PomodoroScreen()
                    }
                }
                if (page == null) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 6.dp), contentAlignment = Alignment.Center) {
                    val ids = com.diegonmarcos.clocktools.ClockLook.islandOrder(tabs.map { it.first })
                    val item = minOf(44.5.dp, (maxWidth - 24.dp - 11.5.dp) / ids.size)
                    ClockIsland(ids, names, tabs[cur].first, { id -> tab = tabs.indexOfFirst { it.first == id } }, itemWidth = item)
                }
            }
        }
    }
}
