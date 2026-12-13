package com.diegonmarcos.superapp.boards.weather

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.uikit.KitSegmented
import com.diegonmarcos.superapp.daytimelines.Astro
import com.diegonmarcos.superapp.daytimelines.DayRepo
import com.diegonmarcos.superapp.launcher.NotifCard
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeLines
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeService
import com.diegonmarcos.superapp.notificationcenter.WeatherFace
import com.diegonmarcos.superapp.notificationcenter.WeatherFixStore
import com.diegonmarcos.superapp.notificationcenter.WeatherLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Test tags of Notify > Boards > Weather: one per drawn field, so the parity tests compare ids, not pixels. */
object WeatherBoardTags {
    const val BOARD = "wxboard"
    const val GRAPHIC = "wxboard:graphic"
    const val NO_DATA = "wxboard:no-data"
    fun card(id: String) = "wxboard:section:$id"
    /** A line of the persistent badge ([WeatherBadgeLines.Line.id]). */
    fun badge(id: String) = "wxboard:badge:$id"
    fun now(key: String) = "wxboard:now:$key"
    fun nowBlock(block: String, key: String) = "wxboard:now:$block:$key"
    fun missing(key: String) = "wxboard:missing:$key"
    fun hourlyColumn(key: String) = "wxboard:hourly:col:$key"
    fun hourlyRow(i: Int) = "wxboard:hourly:row:$i"
    fun dailyColumn(key: String) = "wxboard:daily:col:$key"
    fun dailyRow(date: String) = "wxboard:daily:row:$date"
    fun source(id: String) = "wxboard:source:$id"
    fun unit(key: String) = "wxboard:unit:$key"
    // #2046 the persistent card on top, then the Hourly / Daily blocks in the reference layout
    const val PERSISTENT = "wxboard:persistent"
    const val FORECAST = "wxboard:forecast"
    const val NOW_HEADER = "wxboard:fc:now"
    const val NOW_TEMP = "wxboard:fc:now:temp"
    const val NOW_CONDITION = "wxboard:fc:now:condition"
    const val NOW_FEELS = "wxboard:fc:now:feels"
    const val HOUR_STRIP = "wxboard:fc:hours"
    const val CHIPS = "wxboard:fc:days"
    fun hour(i: Int) = "wxboard:fc:hour:$i"
    fun chip(i: Int) = "wxboard:fc:day:$i"
    fun chipSelected(i: Int) = "wxboard:fc:day-selected:$i"
    fun section(id: String) = "wxboard:fc:section:$id"
    fun sectionToggle(id: String) = "wxboard:fc:section-toggle:$id"
    fun sectionDay(id: String) = "wxboard:fc:section-day:$id"
    fun sectionCell(id: String, i: Int) = "wxboard:fc:cell:$id:$i"
    // #2053 the first table's title line (Summary, place, coordinates, last update) and the third table (the Yr map)
    const val SUMMARY = "wxboard:summary"
    const val SUMMARY_TITLE = "wxboard:summary:title"
    fun summary(key: String) = "wxboard:summary:$key"
    const val MAP = "wxboard:map"
    const val MAP_VIEW = "wxboard:map:view"
    const val MAP_LINK = "wxboard:map:link"
    const val MAP_URL = "wxboard:map:url"
    /** #2061 the note line the map table drew under the map (removed; the tag only records it) */
    const val MAP_NOTE = "wxboard:map:note"
    const val MAP_NONE = "wxboard:map:none"
    // #2106 the graphics sections (Tables | Maps | Charts) on the shared segment component, and the Charts section's parts
    const val SECTIONS = "wxboard:sections"
    const val CHARTS = "wxboard:charts"
    const val CHARTS_NONE = "wxboard:charts:none"
    const val SEA_NONE = "wxboard:charts:sea-none"
    /** #2106 the Retry under "Sea data not fetched yet" (Tables cards and Chart 3). */
    const val SEA_RETRY = "wxboard:sea-retry"
    fun chart(id: String) = "wxboard:chart:$id"
}

/**
 * #2033 (point 5 and its amendment 2) Notify > Boards > Weather: the FULL weather data, never a summary.
 *
 * Top to bottom: every line, value and action the persistent Weather badge shows ([WeatherBadgeLines], the very list the
 * badge posts, so the board is its superset by construction); the day timelines graphic the #2017 board drew (kept);
 * then everything the source answers ([WeatherFull] over the body the badge cached): now (every instant key, every
 * 1/6/12 h block with its summary and details), the fields MET Norway does not publish ("not provided by MET Norway"),
 * the hourly table for the next 48 h (every key), the daily table for every day the body covers (plus sunrise / sunset,
 * moon rise / set and phase, computed on the phone from the position), then the source: name, product, request, place,
 * coordinates, position fix, fetch time and age, the source's own update time, the last error, the declared units.
 *
 * No fetch here: the board reads what the badge stored (same 4 h cadence, MET's terms). Nothing is invented.
 *
 * #2053 (owner order) the first table carries the title Summary with the city and country, the coordinates and the last
 * update; the third table is the Yr weather map pinned on the position ([WeatherMap]); of the badge part only the badge's
 * Weather and Hourly lines stay ([BADGE_KEPT], an owner-named removal; the card in the first table still shows every line).
 *
 * #2061 (owner order) the map is twice as high (520 dp, full width) and it is the board's LAST part: everything that came after
 * it is removed ([REMOVED_2061], an owner-named removal recorded in the field-parity fixture). The board is now the Summary
 * title and the persistent Weather card, Hourly / Daily in the reference layout, and the Yr map.
 */
object WeatherBoard {

    /** Everything the board draws, read once off the main thread. */
    data class Model(
        val badge: WeatherBadgeLines.Badge,
        val full: WeatherFull.Full?,
        val cached: WeatherFixStore.Cached?,
        val fix: WeatherLocation.Fix?,
        val error: WeatherFixStore.FetchError?,
        val nowMs: Long,
        val zone: ZoneId,
        /** #2053 the geocoder's country of the forecast point (null = the geocoder has none). */
        val country: String? = null,
        /** #2106 sunrise / sunset (MET Norway) and the marine hours (Open-Meteo Marine) the badge service stored; null = never fetched. */
        val extras: WeatherSea.Extras? = null,
    )

    /** Test seam: a Robolectric render supplies its own model (fake source). */
    @Volatile var override: ((Context) -> Model)? = null

    fun read(ctx: Context, nowMs: Long = System.currentTimeMillis()): Model {
        override?.let { return it(ctx) }
        val zone = ZoneId.systemDefault()
        val store = WeatherFixStore(ctx)
        val state = runCatching { WeatherBadgeService.cachedFace(ctx, store) }
            .getOrElse { WeatherFace.State.NoLocation(WeatherLocation.Reason.SEARCHING) }
        val snap = runCatching { DayRepo.snapshot(ctx, nowMs, allowFetch = false) }.getOrNull()
        val badge = WeatherBadgeLines.of(ctx, state, snap, WeatherBadgeService.showHourly(ctx), nowMs)
        val cached = runCatching { store.loadForecast() }.getOrNull()
        val full = cached?.let { WeatherFull.parse(it.body, Instant.ofEpochMilli(nowMs), zone) }
        val fix = runCatching { store.load() }.getOrNull()
        val pt = cached?.takeIf { !it.lat.isNaN() && !it.lon.isNaN() }?.let { it.lat to it.lon } ?: fix?.let { it.lat to it.lon }
        val country = pt?.let { (la, lo) -> runCatching { com.diegonmarcos.superapp.notificationcenter.PlaceName.country(ctx, la, lo) }.getOrNull() }
        val extras = runCatching { WeatherSea.load(ctx) }.getOrNull()
        return Model(badge, full, cached, fix, runCatching { store.loadError() }.getOrNull(), nowMs, zone, country, extras)
    }

    fun age(nowMs: Long, thenMs: Long): String {
        val m = ((nowMs - thenMs) / 60_000L).coerceAtLeast(0)
        return when { m < 1 -> "now"; m < 60 -> "$m min ago"; m < 1_440 -> "${m / 60} h ${m % 60} min ago"; else -> "${m / 1_440} d ago" }
    }

    /**
     * #2053 point 1 (owner-named removal): of the part that comes from the persistent Weather badge, only the badge's
     * Weather lines (its title: headline and place; its text: the day's high and low) and its Hourly line stay on the
     * board. The seven day rows, the position line, the button, the info line and the tap target are no longer drawn
     * here; the badge itself still posts every line, and the first table (the persistent card) still shows them.
     * Recorded item by item in the field-parity fixture parity/weather-board-parity.json.
     */
    val BADGE_KEPT: List<String> = listOf(WeatherBadgeLines.TITLE, WeatherBadgeLines.TEXT, WeatherBadgeLines.HOURLY)

    fun keptBadgeLine(id: String): Boolean = id in BADGE_KEPT

    /** #2053 the Summary title's place: the city the badge stored (not a coordinates fallback) and the country, or null. */
    fun city(m: Model): String? = m.cached?.place?.trim()?.takeIf { it.isNotBlank() && !com.diegonmarcos.superapp.notificationcenter.PlaceName.isCoords(it) }

    /** #2053 simple coordinates "lat, lon" (3 decimals) of the board's position, or null. */
    fun coords(m: Model): String? = WeatherMap.point(m)?.let { (la, lo) -> String.format(Locale.US, "%.3f, %.3f", la, lo) }

    /** #2053 when the board's data was last updated: the time the stored forecast was fetched, or null. */
    fun updatedMs(m: Model): Long? = m.cached?.savedMs?.takeIf { it > 0L }

    private val HM = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    private fun at(ms: Long?, zone: ZoneId, f: DateTimeFormatter = HM): String =
        ms?.let { Instant.ofEpochMilli(it).atZone(zone).format(f) } ?: "—"

    /** The board in a page: reads the model off the main thread, then draws [Content]. */
    @Composable
    fun Board(modifier: Modifier = Modifier) {
        val ctx = LocalContext.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        var model by remember { mutableStateOf<Model?>(null) }
        var seaFetch by remember { mutableStateOf(WeatherSea.SeaFetch.IDLE) }
        // #2106 first-open fetch: sunrise / sea data never fetched -> fetch now, off the main thread, then redraw from the store
        fun fetchSea() {
            val m = model ?: return
            if (seaFetch == WeatherSea.SeaFetch.RUNNING) return
            val pt = WeatherMap.point(m)
            if (pt == null) { seaFetch = WeatherSea.SeaFetch.FAILED; return }
            seaFetch = WeatherSea.SeaFetch.RUNNING
            scope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching { WeatherSea.fetchNow(ctx, pt.first, pt.second) }.getOrDefault(false) }
                withContext(Dispatchers.IO) { runCatching { read(ctx) }.getOrNull() }?.let { model = it }
                seaFetch = if (ok) WeatherSea.SeaFetch.IDLE else WeatherSea.SeaFetch.FAILED
            }
        }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            model = withContext(Dispatchers.IO) { runCatching { read(ctx) }.getOrNull() }
            if (model?.let { WeatherSea.needsFetch(it.extras) } == true) fetchSea()
        }
        Column(modifier.fillMaxWidth().testTag(WeatherBoardTags.BOARD)) {
            val m = model
            if (m == null) Cap(stringResource(R.string.wxboard_loading)) else Content(m, seaFetch = seaFetch, onRetrySea = { fetchSea() })
        }
    }

    /**
     * The board's body, top to bottom: the Summary title over the persistent Weather card (first table), Hourly / Daily in the
     * reference layout (second table), the Yr map (third table). #2061 (owner order, an owner-named removal) NOTHING is drawn
     * after the map: the badge part, the day timelines graphic, the no-data card, Now, "not provided by MET Norway", the hourly
     * and daily tables and the source table are gone from the board ([REMOVED_2061], recorded in the field-parity fixture
     * parity/weather-board-parity.json); the Weather badge itself still posts every line and the persistent card on top still
     * shows them. [mapView] draws the map for a URL (the app: [WeatherMap.View]; JVM tests: a recorder). [afterMap] is the
     * tests' mutation seam (a part drawn after the map must turn them red); the app passes nothing there.
     *
     * #2106 (owner order) under the Summary block the board's graphics are three sections on the shared segment component (libs:ui-kit
     * KitSegmented), in this order: Tables (the #2046 Hourly / Daily card: Now, the hour strip, the day chips and the metric cards,
     * now Temperature, Precipitation, Humidity, Wind, Tides, Swell), Maps (the #2053 / #2061 Map table, renamed; inside it nothing is
     * drawn after the map, as #2061 ordered) and Charts (new: [WeatherChartsView]). One section is shown at a time; no field is dropped,
     * each one moved under its section (parity/weather-board-parity.json `sections_2106`, WeatherBoard2106Test). [section] is the first
     * section shown (null = Tables; the tests pick one); the owner's pick is kept across recompositions.
     */
    @Composable
    fun Content(
        m: Model,
        persistentCard: @Composable () -> Unit = { PersistentCard() },
        mapView: @Composable (String) -> Unit = { WeatherMap.View(it) },
        afterMap: @Composable () -> Unit = {},
        section: String? = null,
        seaFetch: WeatherSea.SeaFetch = WeatherSea.SeaFetch.IDLE,
        onRetrySea: () -> Unit = {},
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(NotifCard.gap)) {
            // #2046 0. FIRST: Notify > Persistent cards > Weather itself, the one card both Notify pages draw (BadgeCard over
            // BadgeCardData, through the board-badge body the Markets / AI boards use). Not a copy: same look, values, actions.
            // #2053 the first table is titled Summary: place (city, country), coordinates and the last update over the card
            Column(Modifier.fillMaxWidth().testTag(WeatherBoardTags.PERSISTENT)) {
                SummaryTitle(m)
                persistentCard()
            }
            // #2106 Tables | Maps | Charts, in the order build.json declares (stack_weather[board_weather].sections)
            var picked by rememberSaveable(section) { mutableStateOf(section ?: TABLES) }
            KitSegmented(SECTIONS.map { it to stringResource(SECTION_LABELS.getValue(it)) }, picked, { picked = it }, tag = WeatherBoardTags.SECTIONS)
            when (picked) {
                // #2046 Tables: Hourly (next 24 h) and Daily (next 7 days) in the reference layout, from the same MET body
                TABLES -> m.full?.let { Forecast(it, m.nowMs, m.zone, m.extras, seaFetch, onRetrySea) }
                // #2106 Charts: the meteograms (temperature / precipitation / icons, wind, tides / swell / sun)
                CHARTS -> WeatherChartsView.Charts(m, seaFetch, onRetrySea)
                // #2053 Maps: the Yr weather map, pinned on the board's position, and a link to the site; #2061 twice as high
                // (WeatherMap.HEIGHT_DP), full width, and the last thing of its section
                else -> {
                    MapCard(m, mapView)
                    afterMap()
                }
            }
        }
    }

    /** #2106 the graphics sections, in order (build.json ui.sections[communication].stack_weather[board_weather].sections). */
    const val TABLES = "tables"
    const val MAPS = "maps"
    const val CHARTS = "charts"
    val SECTIONS: List<String> = listOf(TABLES, MAPS, CHARTS)
    private val SECTION_LABELS = mapOf(TABLES to R.string.wxboard_sec_tables, MAPS to R.string.wxboard_sec_maps, CHARTS to R.string.wxboard_sec_charts)

    /** #2106 the metric cards of Tables, in order (build.json ... board_weather.metrics); each is a [WeatherBoardTags.section]. */
    val METRICS: List<String> = listOf("temp", "precip", "humidity", "wind", "tides", "swell")

    /**
     * #2061 the parts the board drew after the map, by test tag, removed on the owner's order (listed in the ticket before the
     * removal and recorded in parity/weather-board-parity.json `removed_2061`): the badge part, the day timelines graphic, the
     * no-data card, Now, the fields MET Norway does not publish, the hourly table, the daily table and the source table; and the
     * map table's own URL line and note, which it drew under the map (the link to the site moved above the map).
     */
    val REMOVED_2061: List<String> = listOf(WeatherBoardTags.card("badge"), WeatherBoardTags.GRAPHIC, WeatherBoardTags.NO_DATA,
        WeatherBoardTags.card("now"), WeatherBoardTags.card("missing"), WeatherBoardTags.card("hourly"), WeatherBoardTags.card("daily"),
        WeatherBoardTags.card("source"), WeatherBoardTags.MAP_URL, WeatherBoardTags.MAP_NOTE)

    /**
     * #2046 The persistent Weather card exactly as Notify > Persistent cards draws it: [com.diegonmarcos.superapp.launcher.BoardBadgeBody]
     * reads [com.diegonmarcos.superapp.notificationcenter.BadgeCardData] for the weather badge and draws the one card renderer
     * (BadgeCard -> BadgeCardBody). WeatherFirstBlock2046Test proves the identity by render and by source.
     */
    @Composable
    fun PersistentCard() = com.diegonmarcos.superapp.launcher.BoardBadgeBody(WeatherBadgeService.BADGE_ID)

    /** #2053 the Summary title line: "Summary", then the city and country, the coordinates and the last update (time and age). */
    @Composable
    private fun SummaryTitle(m: Model) {
        val none = stringResource(R.string.wxboard_sum_unknown)
        val place = listOfNotNull(city(m), m.country?.trim()?.takeIf { it.isNotBlank() }).joinToString(", ").ifBlank { none }
        val upd = updatedMs(m)
        Column(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 6.dp).testTag(WeatherBoardTags.SUMMARY)) {
            Text(stringResource(R.string.wxboard_summary), color = NotifCard.title, fontSize = NotifCard.titleSp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag(WeatherBoardTags.SUMMARY_TITLE))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                Text(place, color = NotifCard.body, fontSize = NotifCard.bodySp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag(WeatherBoardTags.summary("place")))
                Text("  ·  " + (coords(m) ?: none), color = NotifCard.body, fontSize = NotifCard.bodySp,
                    modifier = Modifier.testTag(WeatherBoardTags.summary("coords")))
                Text("  ·  " + (upd?.let { stringResource(R.string.wxboard_sum_updated, at(it, m.zone), age(m.nowMs, it)) }
                    ?: stringResource(R.string.wxboard_sum_never)), color = NotifCard.body, fontSize = NotifCard.bodySp,
                    modifier = Modifier.testTag(WeatherBoardTags.summary("updated")))
            }
        }
    }

    /**
     * #2053 the third table: the Yr weather map in a small web view, centred and pinned on the board's position, and a link.
     * #2061 (owner order) the map is the LAST thing drawn: the link to the site sits under the table's title, above the map;
     * the URL line and the note that were drawn under the map are removed ([REMOVED_2061]).
     */
    @Composable
    private fun MapCard(m: Model, mapView: @Composable (String) -> Unit) {
        val ctx = LocalContext.current
        val url = WeatherMap.urlFor(m)
        Card(WeatherBoardTags.MAP, stringResource(R.string.wxboard_map)) {
            Text(stringResource(R.string.wxboard_map_open), color = BLUE, fontSize = NotifCard.bodySp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp).clickable { open(ctx, url ?: WeatherMap.SITE) }.testTag(WeatherBoardTags.MAP_LINK))
            if (url == null) {
                Text(stringResource(R.string.wxboard_map_none), color = NotifCard.meta, fontSize = NotifCard.metaSp,
                    modifier = Modifier.padding(top = 4.dp).testTag(WeatherBoardTags.MAP_NONE))
            } else {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp)) { mapView(url) }
            }
        }
    }

    private val BLUE = Color(0xFF8AB4F8)
    private const val COL_W = 58

    private fun deg(c: Double?): String = c?.let { "${Math.round(it)}°" } ?: "—"
    private fun pct(p: Double?): String = p?.let { "${Math.round(it)}%" } ?: "—"

    /**
     * #2046 Hourly and Daily in the reference layout: the Now header (temperature, icon, condition, feels-like), the hourly
     * strip (temperature, precipitation probability, icon, hour), the day chips (weekday, icon, max / min; a tap switches the
     * hours and the sections to that day), then Precipitation, Wind and Humidity over the same hours, each expandable.
     * MET Norway's locationforecast publishes no warnings, so no warning pill is drawn (none is invented).
     */
    @Composable
    private fun Forecast(f: WeatherFull.Full, nowMs: Long, zone: ZoneId, extras: WeatherSea.Extras? = null,
                         seaFetch: WeatherSea.SeaFetch = WeatherSea.SeaFetch.IDLE, onRetrySea: () -> Unit = {}) {
        val chips = remember(f, nowMs) { WeatherHourly.chips(f, nowMs, zone) }
        var sel by rememberSaveable { mutableStateOf(0) }
        val pick = sel.coerceIn(0, (chips.size - 1).coerceAtLeast(0))
        val hours = remember(f, pick, nowMs) { WeatherHourly.hoursFor(f, pick, chips, nowMs, zone) }
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val date = chips.getOrNull(pick)?.date ?: today
        val sec = remember(f, date) { WeatherHourly.sections(f, date, zone) }
        val hourMs = nowMs - Math.floorMod(nowMs, 3_600_000L)
        val nowLabel = stringResource(R.string.wxboard_fc_now)
        val labels = hours.map { h -> if (pick == 0 && h.epochMs == hourMs) nowLabel else h.time }
        val isToday = pick == 0
        Card(WeatherBoardTags.FORECAST, if (isToday) stringResource(R.string.wxboard_fc_hourly, WeatherHourly.HOURS)
            else stringResource(R.string.wxboard_fc_hourly_day, WeatherHourly.weekday(date) + " " + date.dayOfMonth)) {
            NowHeader(f)
            HourStrip(hours, labels)
            Text(stringResource(R.string.wxboard_fc_daily, chips.size), color = NotifCard.title, fontSize = NotifCard.bodySp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
            DayChips(chips, pick) { sel = it }
            val first = hours.firstOrNull()
            val beaufort = stringArrayResource(R.array.wxboard_beaufort)
            val chip = chips.getOrNull(pick)
            // #2106 the metric cards in the owner's order: Temperature, Precipitation, Humidity, Wind, Tides, Swell (METRICS)
            Section("temp", "🌡", stringResource(R.string.wxboard_fc_temp), deg(first?.tempC),
                stringResource(if (isToday) R.string.wxboard_fc_today_highlow else R.string.wxboard_fc_day_highlow),
                if (chip?.maxC == null && chip?.minC == null) stringResource(R.string.wxboard_fc_not_provided) else "${deg(chip?.maxC)} / ${deg(chip?.minC)}") {
                CurveCells("temp", hours.map { it.tempC }, labels) { deg(it) }
            }
            Section("precip", "☔", stringResource(R.string.wxboard_fc_precip), pct(first?.precipPct),
                stringResource(if (isToday) R.string.wxboard_fc_today_amount else R.string.wxboard_fc_day_amount),
                sec.dayPrecipMm?.let { String.format(Locale.US, "%.1f mm", it) } ?: stringResource(R.string.wxboard_fc_not_provided)) {
                PrecipCells(hours, labels)
            }
            Section("humidity", "💧", stringResource(R.string.wxboard_fc_humidity), pct(first?.humidityPct),
                stringResource(if (isToday) R.string.wxboard_fc_today_avg else R.string.wxboard_fc_day_avg),
                sec.dayHumidityAvgPct?.let { pct(it) } ?: stringResource(R.string.wxboard_fc_not_provided)) {
                HumidityCells(hours, labels)
            }
            Section("wind", "🌬", stringResource(R.string.wxboard_fc_wind), first?.windKmh?.let { "${Math.round(it)} km/h" } ?: "—",
                stringResource(if (isToday) R.string.wxboard_fc_today_high else R.string.wxboard_fc_day_high),
                sec.dayWindHighKmh?.let { "${Math.round(it)} km/h, " + beaufort.getOrElse(WeatherHourly.beaufort(it)) { "" } }
                    ?: stringResource(R.string.wxboard_fc_not_provided)) {
                WindCells(hours, labels)
            }
            // #2106 Tides and Swell: Open-Meteo Marine at the forecast point (WeatherSea); inland the cards say there is no sea data
            val sea = extras?.sea?.takeIf { it.hasData }
            val seaNote = WeatherSea.note(extras, sea != null, seaFetch)
            val seaNone = WeatherChartsView.seaText(seaNote, extras) ?: stringResource(R.string.wxboard_sea_none)
            val retry = seaNote == WeatherSea.SeaNote.NOT_FETCHED_RETRY || seaNote == WeatherSea.SeaNote.ERROR_RETRY
            val seaIdx = hours.map { h -> sea?.at(h.epochMs) }
            fun <T> col(v: List<T>?): List<T?> = seaIdx.map { i -> i?.let { v?.getOrNull(it) } }
            val i0 = seaIdx.firstOrNull()
            val tides = sea?.let { WeatherCharts.tidesOn(it, date, zone) }.orEmpty()
            Section("tides", "🌊", stringResource(R.string.wxboard_fc_tides), i0?.let { sea?.level?.getOrNull(it) }?.let { m2(it) } ?: "—",
                stringResource(if (isToday) R.string.wxboard_fc_today_tides else R.string.wxboard_fc_day_tides),
                if (sea == null) seaNone else tides.joinToString("  ·  ") { (if (it.high) "▲ " else "▼ ") + at(it.epochMs, zone) + " " + m2(it.heightM) }
                    .ifBlank { stringResource(R.string.wxboard_fc_not_provided) }) {
                if (sea == null) { Cap(seaNone); if (retry) RetryLink(onRetrySea) } else CurveCells("tides", col(sea.level), labels) { v -> v?.let { m2(it) } ?: "—" }
            }
            val dayIdx = if (sea == null) emptyList() else sea.times.indices.filter { Instant.ofEpochMilli(sea.times[it]).atZone(zone).toLocalDate() == date }
            val top = dayIdx.maxByOrNull { sea?.swellH?.getOrNull(it) ?: -1.0 }
            val waveTop = dayIdx.mapNotNull { sea?.waveH?.getOrNull(it) }.maxOrNull()
            Section("swell", "🏄", stringResource(R.string.wxboard_fc_swell),
                i0?.let { i -> sea?.swellH?.getOrNull(i)?.let { h -> m1(h) + (sea?.swellPeriod?.getOrNull(i)?.let { " · " + sec0(it) } ?: "") } } ?: "—",
                stringResource(if (isToday) R.string.wxboard_fc_today_swell else R.string.wxboard_fc_day_swell),
                if (sea == null) seaNone else listOfNotNull(
                    top?.let { t -> sea.swellH.getOrNull(t)?.let { h -> listOfNotNull(m1(h), sea.swellPeriod.getOrNull(t)?.let { sec0(it) },
                        sea.swellDir.getOrNull(t)?.let { stringResource(R.string.wxboard_fc_from, WeatherFull.compass(it)) }).joinToString(", ") } },
                    waveTop?.let { stringResource(R.string.wxboard_fc_waves, m1(it)) },
                ).joinToString("  ·  ").ifBlank { stringResource(R.string.wxboard_fc_not_provided) }) {
                if (sea == null) { Cap(seaNone); if (retry) RetryLink(onRetrySea) }
                else SwellCells(col(sea.swellH), col(sea.swellPeriod), col(sea.swellDir), col(sea.waveH), labels)
            }
            Cap(stringResource(R.string.wxboard_fc_note, WeatherFull.SOURCE))
        }
    }

    @Composable
    private fun NowHeader(f: WeatherFull.Full) {
        val n = WeatherHourly.now(f) ?: return
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).testTag(WeatherBoardTags.NOW_HEADER), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.wxboard_fc_now), color = NotifCard.body, fontSize = NotifCard.bodySp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(deg(n.tempC), color = NotifCard.title, fontSize = 48.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.testTag(WeatherBoardTags.NOW_TEMP))
                    Text(WeatherHourly.icon(n.symbol), fontSize = 36.sp, modifier = Modifier.padding(start = 6.dp))
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(n.condition ?: stringResource(R.string.wxboard_fc_not_provided), color = NotifCard.title, fontSize = NotifCard.titleSp,
                    fontWeight = FontWeight.Medium, modifier = Modifier.testTag(WeatherBoardTags.NOW_CONDITION))
                Text(n.feelsLikeC?.let { stringResource(R.string.wxboard_fc_feels, deg(it)) }
                    ?: stringResource(R.string.wxboard_fc_feels_missing, WeatherFull.SOURCE),
                    color = NotifCard.body, fontSize = NotifCard.bodySp, modifier = Modifier.padding(top = 4.dp).testTag(WeatherBoardTags.NOW_FEELS))
            }
        }
    }

    @Composable
    private fun HourStrip(hours: List<WeatherHourly.Hour>, labels: List<String>) {
        if (hours.isEmpty()) { Cap(stringResource(R.string.wxboard_fc_no_steps, WeatherFull.SOURCE)); return }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).horizontalScroll(rememberScrollState()).testTag(WeatherBoardTags.HOUR_STRIP)) {
            for ((i, h) in hours.withIndex()) Column(Modifier.width(COL_W.dp).testTag(WeatherBoardTags.hour(i)),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(deg(h.tempC), color = NotifCard.title, fontSize = NotifCard.bodySp)
                Text(pct(h.precipPct), color = BLUE, fontSize = NotifCard.metaSp, modifier = Modifier.padding(top = 4.dp))
                Text(WeatherHourly.icon(h.symbol), fontSize = 22.sp, modifier = Modifier.padding(top = 2.dp))
                Text(labels[i], color = NotifCard.body, fontSize = NotifCard.metaSp, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }

    @Composable
    private fun DayChips(chips: List<WeatherHourly.DayChip>, selected: Int, onPick: (Int) -> Unit) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()).testTag(WeatherBoardTags.CHIPS),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((i, c) in chips.withIndex()) {
                val on = i == selected
                Column(Modifier.width(66.dp).clip(RoundedCornerShape(14.dp)).background(NotifCard.pill)
                    .then(if (on) Modifier.border(1.5.dp, NotifCard.title, RoundedCornerShape(14.dp)) else Modifier)
                    .clickable { onPick(i) }.padding(vertical = 8.dp)
                    .testTag(if (on) WeatherBoardTags.chipSelected(i) else WeatherBoardTags.chip(i)),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(WeatherHourly.weekday(c.date), color = if (on) NotifCard.title else NotifCard.body, fontSize = NotifCard.bodySp,
                        fontWeight = FontWeight.Medium)
                    Text(WeatherHourly.icon(c.symbol), fontSize = 22.sp, modifier = Modifier.padding(top = 4.dp))
                    Text("${deg(c.maxC)}/${deg(c.minC)}", color = NotifCard.body, fontSize = NotifCard.metaSp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }

    /** An expandable section: icon, name · current value, chevron; open: the day figure, then the per-hour cells. */
    @Composable
    private fun Section(id: String, icon: String, name: String, current: String, dayLabel: String, dayValue: String, cells: @Composable () -> Unit) {
        var open by rememberSaveable(id) { mutableStateOf(true) }
        Column(Modifier.fillMaxWidth().padding(top = 14.dp).testTag(WeatherBoardTags.section(id))) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }.testTag(WeatherBoardTags.sectionToggle(id)),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(NotifCard.pill), contentAlignment = Alignment.Center) {
                    Text(icon, fontSize = 18.sp)
                }
                Text(name, color = NotifCard.title, fontSize = NotifCard.titleSp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 12.dp))
                Text(" · $current", color = NotifCard.body, fontSize = NotifCard.titleSp, modifier = Modifier.weight(1f))
                Text(if (open) "⌃" else "⌄", color = NotifCard.title, fontSize = NotifCard.titleSp)
            }
            if (open) {
                Row(Modifier.padding(top = 10.dp).testTag(WeatherBoardTags.sectionDay(id))) {
                    Text("$dayLabel ", color = NotifCard.body, fontSize = NotifCard.bodySp)
                    Text(dayValue, color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = FontWeight.Bold)
                }
                Box(Modifier.fillMaxWidth().padding(top = 8.dp)) { cells() }
            }
        }
    }

    /** #2106 the Retry of a failed or never-started sea / sunrise fetch, in the board's link style. */
    @Composable
    private fun RetryLink(onRetry: () -> Unit) {
        Text(stringResource(R.string.wxboard_sea_retry), color = BLUE, fontSize = NotifCard.bodySp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp).clickable { onRetry() }.testTag(WeatherBoardTags.SEA_RETRY))
    }

    private fun m1(v: Double): String = String.format(Locale.US, "%.1f m", v)
    private fun m2(v: Double): String = String.format(Locale.US, "%.2f m", v)
    private fun sec0(v: Double): String = String.format(Locale.US, "%.0f s", v)

    /** #2106 a value per hour over a curve (Temperature, Tides), in the Humidity cells' style. */
    @Composable
    private fun CurveCells(id: String, vals: List<Double?>, labels: List<String>, text: (Double?) -> String) {
        val known = vals.filterNotNull()
        val span = ((known.maxOrNull() ?: 1.0) - (known.minOrNull() ?: 0.0)).coerceAtLeast(0.1)
        val lo = (known.minOrNull() ?: 0.0) - span * 0.1
        val hi = (known.maxOrNull() ?: 1.0) + span * 0.1
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row {
                for ((i, v) in vals.withIndex()) Text(text(v), color = NotifCard.body, fontSize = NotifCard.metaSp, textAlign = TextAlign.Center,
                    modifier = Modifier.width(COL_W.dp).testTag(WeatherBoardTags.sectionCell(id, i)))
            }
            Canvas(Modifier.width((COL_W * vals.size.coerceAtLeast(1)).dp).height(40.dp)) {
                val w = size.width / vals.size.coerceAtLeast(1)
                val pts = vals.withIndex().mapNotNull { (i, v) -> v?.let { Offset(w * (i + 0.5f), (size.height * (1 - (it - lo) / (hi - lo))).toFloat()) } }
                if (pts.size >= 2) {
                    val path = Path().apply { moveTo(pts[0].x, pts[0].y); for (p in pts.drop(1)) lineTo(p.x, p.y) }
                    drawPath(path, BLUE, style = Stroke(width = 4f))
                }
            }
            Row { for (l in labels) Text(l, color = NotifCard.body, fontSize = NotifCard.metaSp, textAlign = TextAlign.Center, modifier = Modifier.width(COL_W.dp)) }
        }
    }

    /** #2106 swell per hour: height, the arrow where it goes (the source gives where it comes from), period, then the wave height. */
    @Composable
    private fun SwellCells(h: List<Double?>, period: List<Double?>, fromDeg: List<Double?>, wave: List<Double?>, labels: List<String>) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            for (i in h.indices) Column(Modifier.width(COL_W.dp).testTag(WeatherBoardTags.sectionCell("swell", i)),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(h[i]?.let { String.format(Locale.US, "%.1f", it) } ?: "—", color = NotifCard.title, fontSize = NotifCard.bodySp)
                Text(if (fromDeg[i] == null) "·" else "↑", color = BLUE, fontSize = 20.sp,
                    modifier = Modifier.padding(vertical = 4.dp).rotate(((fromDeg[i] ?: 0.0) + 180.0).toFloat()))
                Text(period[i]?.let { sec0(it) } ?: "—", color = NotifCard.body, fontSize = NotifCard.metaSp)
                Text(wave[i]?.let { "≈" + String.format(Locale.US, "%.1f", it) } ?: "—", color = BLUE, fontSize = NotifCard.metaSp)
                Text(labels[i], color = NotifCard.body, fontSize = NotifCard.metaSp)
            }
        }
    }

    @Composable
    private fun PrecipCells(hours: List<WeatherHourly.Hour>, labels: List<String>) {
        val max = hours.mapNotNull { it.precipMm }.maxOrNull()?.takeIf { it > 0 } ?: 1.0
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            for ((i, h) in hours.withIndex()) Column(Modifier.width(COL_W.dp).testTag(WeatherBoardTags.sectionCell("precip", i)),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(h.precipMm?.let { String.format(Locale.US, "%.1f", it) + if (h.periodH > 1) "/${h.periodH}h" else "" } ?: "—",
                    color = NotifCard.title, fontSize = NotifCard.metaSp)
                Box(Modifier.height(30.dp), contentAlignment = Alignment.BottomCenter) {
                    val frac = ((h.precipMm ?: 0.0) / max).toFloat().coerceIn(0f, 1f)
                    Box(Modifier.width(44.dp).height((6 + 22 * frac).dp).clip(RoundedCornerShape(6.dp))
                        .background(if (h.precipMm == null) NotifCard.pill else BLUE.copy(alpha = 0.35f + 0.65f * frac)))
                }
                Text(pct(h.precipPct), color = BLUE, fontSize = NotifCard.metaSp, modifier = Modifier.padding(top = 4.dp))
                Text(labels[i], color = NotifCard.body, fontSize = NotifCard.metaSp)
            }
        }
    }

    @Composable
    private fun WindCells(hours: List<WeatherHourly.Hour>, labels: List<String>) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            for ((i, h) in hours.withIndex()) Column(Modifier.width(COL_W.dp).testTag(WeatherBoardTags.sectionCell("wind", i)),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(h.windKmh?.let { "${Math.round(it)}" } ?: "—", color = NotifCard.title, fontSize = NotifCard.bodySp)
                // the arrow points where the wind goes (MET gives the direction it comes FROM)
                Text(if (h.windFromDeg == null) "·" else "↑", color = BLUE, fontSize = 20.sp,
                    modifier = Modifier.padding(vertical = 6.dp).rotate(((h.windFromDeg ?: 0.0) + 180.0).toFloat()))
                Text(labels[i], color = NotifCard.body, fontSize = NotifCard.metaSp)
            }
        }
    }

    @Composable
    private fun HumidityCells(hours: List<WeatherHourly.Hour>, labels: List<String>) {
        val vals = hours.map { it.humidityPct }
        val lo = (vals.filterNotNull().minOrNull() ?: 0.0) - 2.0
        val hi = (vals.filterNotNull().maxOrNull() ?: 100.0) + 2.0
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row {
                for ((i, v) in vals.withIndex()) Text(pct(v), color = NotifCard.body, fontSize = NotifCard.metaSp, textAlign = TextAlign.Center,
                    modifier = Modifier.width(COL_W.dp).testTag(WeatherBoardTags.sectionCell("humidity", i)))
            }
            Canvas(Modifier.width((COL_W * hours.size.coerceAtLeast(1)).dp).height(40.dp)) {
                val w = size.width / hours.size.coerceAtLeast(1)
                val pts = vals.withIndex().mapNotNull { (i, v) ->
                    v?.let { Offset(w * (i + 0.5f), (size.height * (1 - (it - lo) / (hi - lo))).toFloat()) }
                }
                if (pts.size >= 2) {
                    val path = Path().apply { moveTo(pts[0].x, pts[0].y); for (p in pts.drop(1)) lineTo(p.x, p.y) }
                    drawPath(path, BLUE, style = Stroke(width = 4f))
                }
            }
            Row { for (l in labels) Text(l, color = NotifCard.body, fontSize = NotifCard.metaSp, textAlign = TextAlign.Center, modifier = Modifier.width(COL_W.dp)) }
        }
    }

    /** The hourly table: one column per key the hourly steps carry (instant keys, then each block's summary and details). */
    fun hourlyColumns(f: WeatherFull.Full): List<String> {
        val inst = WeatherFull.ordered(f.hourly.flatMap { it.instant.keys }.toSet())
        val blk = WeatherFull.BLOCKS.flatMap { b ->
            val sum = f.hourly.flatMap { it.blocks[b]?.summary?.keys.orEmpty() }.toSet().sorted().map { "$b.$it" }
            val det = f.hourly.flatMap { it.blocks[b]?.details?.keys.orEmpty() }.toSet().sorted().map { "$b.$it" }
            sum + det
        }
        return inst + blk
    }

    fun cell(step: WeatherFull.Step, col: String, units: Map<String, String>): String {
        val dot = col.indexOf('.')
        if (dot < 0) return step.instant[col]?.let { WeatherFull.value(col, it, units) } ?: "—"
        val b = step.blocks[col.substring(0, dot)] ?: return "—"
        val k = col.substring(dot + 1)
        return b.summary[k] ?: b.details[k]?.let { WeatherFull.value(k, it, units) } ?: "—"
    }

    /** The daily table's columns, in order: from the source, then the phone's own sun and moon computation. */
    val DAILY_COLUMNS = listOf("date", "symbols", "min", "max", "precipitation", "precipitation_probability", "thunder_probability",
        "wind_max", "gust_max", "steps", "sunrise", "sunset", "dawn", "dusk", "moonrise", "moonset", "moon_phase")

    fun dailyCells(d: WeatherFull.Day, f: WeatherFull.Full, zone: ZoneId): Map<String, String> {
        val lat = f.lat; val lon = f.lon
        val sun = if (lat != null && lon != null) runCatching { Astro.solarDay(d.date, zone, lat, lon) }.getOrNull() else null
        val moon = if (lat != null && lon != null) runCatching { Astro.moonDay(d.date, zone, lat, lon) }.getOrNull() else null
        val noon = d.date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val phase = runCatching { Astro.phase(noon) }.getOrNull()
        fun c(v: Double?) = v?.let { String.format(Locale.US, "%.1f °C", it) } ?: "—"
        fun p(v: Double?) = v?.let { String.format(Locale.US, "%.0f%%", it) } ?: "—"
        fun w(v: Double?) = v?.let { String.format(Locale.US, "%.1f m/s", it) } ?: "—"
        return mapOf(
            "date" to d.date.toString(), "symbols" to d.symbols.joinToString(", ").ifBlank { "—" },
            "min" to c(d.minC), "max" to c(d.maxC),
            "precipitation" to (d.precipMm?.let { String.format(Locale.US, "%.1f mm", it) } ?: "—"),
            "precipitation_probability" to p(d.maxPrecipPct), "thunder_probability" to p(d.maxThunderPct),
            "wind_max" to w(d.maxWindMs), "gust_max" to w(d.maxGustMs), "steps" to d.steps.toString(),
            "sunrise" to at(sun?.sunrise, zone), "sunset" to at(sun?.sunset, zone), "dawn" to at(sun?.dawn, zone), "dusk" to at(sun?.dusk, zone),
            "moonrise" to at(moon?.rise, zone), "moonset" to at(moon?.set, zone),
            "moon_phase" to (phase?.let { String.format(Locale.US, "%s %.0f%%", it.name, it.illumination * 100) } ?: "—"),
        )
    }

    private fun open(ctx: Context, url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    @Composable
    private fun Card(tag: String, title: String, body: @Composable () -> Unit) {
        Column(Modifier.fillMaxWidth().clip(NotifCard.shape).background(NotifCard.surface)
            .padding(horizontal = NotifCard.pad, vertical = 12.dp).testTag(tag)) {
            Text(title, color = NotifCard.title, fontSize = NotifCard.titleSp, fontWeight = FontWeight.SemiBold)
            body()
        }
    }

    @Composable
    private fun Cap(text: String) = Text(text, color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.padding(top = 4.dp))

}
