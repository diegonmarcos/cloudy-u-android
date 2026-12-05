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
import com.diegonmarcos.superapp.daytimelines.Astro
import com.diegonmarcos.superapp.daytimelines.DayRepo
import com.diegonmarcos.superapp.launcher.NotifCard
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeLines
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeService
import com.diegonmarcos.superapp.notificationcenter.WeatherFace
import com.diegonmarcos.superapp.notificationcenter.WeatherFixStore
import com.diegonmarcos.superapp.notificationcenter.WeatherLocation
import kotlinx.coroutines.Dispatchers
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
    const val MAP_NONE = "wxboard:map:none"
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
        return Model(badge, full, cached, fix, runCatching { store.loadError() }.getOrNull(), nowMs, zone, country)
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
    private val DHM = DateTimeFormatter.ofPattern("EEE dd.MM HH:mm", Locale.US)
    private val FULL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    private fun at(ms: Long?, zone: ZoneId, f: DateTimeFormatter = HM): String =
        ms?.let { Instant.ofEpochMilli(it).atZone(zone).format(f) } ?: "—"

    /** The board in a page: reads the model off the main thread, then draws [Content]. */
    @Composable
    fun Board(modifier: Modifier = Modifier) {
        val ctx = LocalContext.current
        val model by produceState<Model?>(null) { value = withContext(Dispatchers.IO) { runCatching { read(ctx) }.getOrNull() } }
        Column(modifier.fillMaxWidth().testTag(WeatherBoardTags.BOARD)) {
            val m = model
            if (m == null) Cap(stringResource(R.string.wxboard_loading)) else Content(m)
        }
    }

    /**
     * The board's body. [badgeLine] filters the badge lines drawn: in the app the #2053 owner-ordered set ([keptBadgeLine]:
     * Weather and Hourly); the parity tests' mutations pass a filter that drops a kept line or draws a removed one and prove
     * the tests go red. [mapView] draws the map for a URL (the app: [WeatherMap.View]; JVM tests: a recorder).
     */
    @Composable
    fun Content(
        m: Model,
        graphic: Boolean = true,
        badgeLine: (WeatherBadgeLines.Line) -> Boolean = { keptBadgeLine(it.id) },
        persistentCard: @Composable () -> Unit = { PersistentCard() },
        mapView: @Composable (String) -> Unit = { WeatherMap.View(it) },
    ) {
        val ctx = LocalContext.current
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(NotifCard.gap)) {
            // #2046 0. FIRST: Notify > Persistent cards > Weather itself, the one card both Notify pages draw (BadgeCard over
            // BadgeCardData, through the board-badge body the Markets / AI boards use). Not a copy: same look, values, actions.
            // #2053 the first table is titled Summary: place (city, country), coordinates and the last update over the card
            Column(Modifier.fillMaxWidth().testTag(WeatherBoardTags.PERSISTENT)) {
                SummaryTitle(m)
                persistentCard()
            }
            // #2046 then Hourly (next 24 h) and Daily (next 7 days) in the reference layout, from the same MET body
            m.full?.let { Forecast(it, m.nowMs, m.zone) }
            // #2053 the third table: the Yr weather map, pinned on the board's position, and a link to the site
            MapCard(m, mapView)
            // 1. the persistent badge: its Weather and Hourly lines (#2053 owner order; the other lines are on the card above)
            Card(WeatherBoardTags.card("badge"), stringResource(R.string.wxboard_badge)) {
                for (l in m.badge.lines) if (badgeLine(l)) {
                    val tap: (() -> Unit)? = when (l.id) {
                        WeatherBadgeLines.ACTION -> m.badge.action?.let { a -> { act(ctx, a) } }
                        WeatherBadgeLines.TAP -> { { open(ctx, l.text) } }
                        else -> null
                    }
                    val label = when (l.id) {
                        WeatherBadgeLines.ACTION -> stringResource(R.string.wxboard_action) + ": "
                        WeatherBadgeLines.TAP -> stringResource(R.string.wxboard_tap) + ": "
                        WeatherBadgeLines.SUB_TEXT -> stringResource(R.string.wxboard_subtext) + ": "
                        else -> ""
                    }
                    Text(label + l.text, color = if (l.id == WeatherBadgeLines.TITLE) NotifCard.title else NotifCard.body,
                        fontSize = if (l.id == WeatherBadgeLines.TITLE) NotifCard.titleSp else NotifCard.bodySp,
                        fontWeight = if (l.id == WeatherBadgeLines.TITLE || tap != null) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.fillMaxWidth().padding(top = 3.dp)
                            .then(if (tap != null) Modifier.clickable { tap() } else Modifier)
                            .testTag(WeatherBoardTags.badge(l.id)))
                }
            }
            // 2. the day timelines graphic (the #2017 board's content, kept)
            if (graphic) Column(Modifier.fillMaxWidth().testTag(WeatherBoardTags.GRAPHIC)) {
                com.diegonmarcos.superapp.daytimelines.DayTimelinesCard(Modifier, NotifCard.title, NotifCard.meta)
            }
            val f = m.full
            if (f == null) {
                Card(WeatherBoardTags.NO_DATA, stringResource(R.string.wxboard_full)) {
                    Cap(stringResource(if (m.cached == null) R.string.wxboard_no_forecast else R.string.wxboard_unparsed, WeatherFull.SOURCE))
                }
            } else {
                Now(f)
                Card(WeatherBoardTags.card("missing"), stringResource(R.string.wxboard_missing_title, WeatherFull.SOURCE)) {
                    if (f.missing.isEmpty()) Cap(stringResource(R.string.wxboard_missing_none))
                    for ((concept, key) in f.missing) KV(concept, stringResource(R.string.wxboard_not_provided, WeatherFull.SOURCE), WeatherBoardTags.missing(key))
                }
                Hourly(f, m.zone)
                Daily(f, m.zone)
            }
            Source(m)
        }
    }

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

    /** #2053 the third table: the Yr weather map in a small web view, centred and pinned on the board's position, and a link. */
    @Composable
    private fun MapCard(m: Model, mapView: @Composable (String) -> Unit) {
        val ctx = LocalContext.current
        val url = WeatherMap.urlFor(m)
        Card(WeatherBoardTags.MAP, stringResource(R.string.wxboard_map)) {
            if (url == null) {
                Text(stringResource(R.string.wxboard_map_none), color = NotifCard.meta, fontSize = NotifCard.metaSp,
                    modifier = Modifier.padding(top = 4.dp).testTag(WeatherBoardTags.MAP_NONE))
            } else {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp)) { mapView(url) }
                Text(url, color = NotifCard.meta, fontSize = NotifCard.metaSp, fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(top = 6.dp).testTag(WeatherBoardTags.MAP_URL))
            }
            Text(stringResource(R.string.wxboard_map_open), color = BLUE, fontSize = NotifCard.bodySp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp).clickable { open(ctx, url ?: WeatherMap.SITE) }.testTag(WeatherBoardTags.MAP_LINK))
            Text(stringResource(R.string.wxboard_map_note), color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.padding(top = 4.dp))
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
    private fun Forecast(f: WeatherFull.Full, nowMs: Long, zone: ZoneId) {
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
            Section("precip", "☔", stringResource(R.string.wxboard_fc_precip), pct(first?.precipPct),
                stringResource(if (isToday) R.string.wxboard_fc_today_amount else R.string.wxboard_fc_day_amount),
                sec.dayPrecipMm?.let { String.format(Locale.US, "%.1f mm", it) } ?: stringResource(R.string.wxboard_fc_not_provided)) {
                PrecipCells(hours, labels)
            }
            Section("wind", "🌬", stringResource(R.string.wxboard_fc_wind), first?.windKmh?.let { "${Math.round(it)} km/h" } ?: "—",
                stringResource(if (isToday) R.string.wxboard_fc_today_high else R.string.wxboard_fc_day_high),
                sec.dayWindHighKmh?.let { "${Math.round(it)} km/h, " + beaufort.getOrElse(WeatherHourly.beaufort(it)) { "" } }
                    ?: stringResource(R.string.wxboard_fc_not_provided)) {
                WindCells(hours, labels)
            }
            Section("humidity", "💧", stringResource(R.string.wxboard_fc_humidity), pct(first?.humidityPct),
                stringResource(if (isToday) R.string.wxboard_fc_today_avg else R.string.wxboard_fc_day_avg),
                sec.dayHumidityAvgPct?.let { pct(it) } ?: stringResource(R.string.wxboard_fc_not_provided)) {
                HumidityCells(hours, labels)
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

    @Composable
    private fun Now(f: WeatherFull.Full) {
        val s = f.now ?: return
        Card(WeatherBoardTags.card("now"), stringResource(R.string.wxboard_now)) {
            for (k in WeatherFull.ordered(s.instant.keys)) KV(WeatherFull.words(k), WeatherFull.value(k, s.instant.getValue(k), f.units), WeatherBoardTags.now(k))
            for (b in WeatherFull.BLOCKS) {
                val blk = s.blocks[b] ?: continue
                Text(WeatherFull.words(b), color = NotifCard.meta, fontSize = NotifCard.metaSp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 8.dp))
                for ((k, v) in blk.summary) KV(WeatherFull.words(k), v, WeatherBoardTags.nowBlock(b, k))
                for ((k, v) in blk.details) KV(WeatherFull.words(k), WeatherFull.value(k, v, f.units), WeatherBoardTags.nowBlock(b, k))
            }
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

    @Composable
    private fun Hourly(f: WeatherFull.Full, zone: ZoneId) {
        val cols = hourlyColumns(f)
        Card(WeatherBoardTags.card("hourly"), stringResource(R.string.wxboard_hourly, WeatherFull.HOURLY_H, f.hourly.size)) {
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row {
                    Head(stringResource(R.string.wxboard_time), 92)
                    for (c in cols) Head(WeatherFull.words(c.substringAfter('.')).let { if ('.' in c) WeatherFull.words(c.substringBefore('.')).removePrefix("Next ") + " · " + it else it }, 110, WeatherBoardTags.hourlyColumn(c))
                }
                for ((i, s) in f.hourly.withIndex()) Row(Modifier.testTag(WeatherBoardTags.hourlyRow(i))) {
                    Cell(at(s.epochMs, zone, DHM), 92)
                    for (c in cols) Cell(cell(s, c, f.units), 110)
                }
            }
        }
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

    @Composable
    private fun Daily(f: WeatherFull.Full, zone: ZoneId) {
        Card(WeatherBoardTags.card("daily"), stringResource(R.string.wxboard_daily, f.daily.size)) {
            Cap(stringResource(R.string.wxboard_daily_note))
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row { for (c in DAILY_COLUMNS) Head(WeatherFull.words(c), if (c == "symbols") 220 else 96, WeatherBoardTags.dailyColumn(c)) }
                for (d in f.daily) {
                    val cells = dailyCells(d, f, zone)
                    Row(Modifier.testTag(WeatherBoardTags.dailyRow(d.date.toString()))) {
                        for (c in DAILY_COLUMNS) Cell(cells.getValue(c), if (c == "symbols") 220 else 96)
                    }
                }
            }
        }
    }

    @Composable
    private fun Source(m: Model) {
        val f = m.full
        val c = m.cached
        Card(WeatherBoardTags.card("source"), stringResource(R.string.wxboard_source)) {
            KV(stringResource(R.string.wxboard_src_name), WeatherFull.SOURCE + " (api.met.no)", WeatherBoardTags.source("name"))
            KV(stringResource(R.string.wxboard_src_product), WeatherFull.PRODUCT, WeatherBoardTags.source("product"))
            KV(stringResource(R.string.wxboard_src_request), c?.let { WeatherFull.endpoint(it.lat, it.lon) } ?: "—", WeatherBoardTags.source("request"))
            KV(stringResource(R.string.wxboard_src_place), c?.place?.ifBlank { null } ?: "—", WeatherBoardTags.source("place"))
            KV(stringResource(R.string.wxboard_src_coords), f?.let { String.format(Locale.US, "%.4f, %.4f%s", it.lat ?: Double.NaN, it.lon ?: Double.NaN,
                it.altitudeM?.let { a -> String.format(Locale.US, " · %.0f m", a) }.orEmpty()) } ?: "—", WeatherBoardTags.source("coords"))
            KV(stringResource(R.string.wxboard_src_fix), m.fix?.let { x ->
                String.format(Locale.US, "%s · ±%.0f m · %s (%s)", x.source.ifBlank { "—" }, x.accuracyM, at(x.timeMs, m.zone, FULL), age(m.nowMs, x.timeMs))
            } ?: "—", WeatherBoardTags.source("fix"))
            KV(stringResource(R.string.wxboard_src_fetched), c?.let { "${at(it.savedMs, m.zone, FULL)} (${age(m.nowMs, it.savedMs)})" } ?: "—", WeatherBoardTags.source("fetched"))
            KV(stringResource(R.string.wxboard_src_updated), f?.updatedAt ?: "—", WeatherBoardTags.source("updated"))
            KV(stringResource(R.string.wxboard_src_error), m.error?.let { "${it.message} · ${at(it.atMs, m.zone, FULL)} (${age(m.nowMs, it.atMs)})" }
                ?: stringResource(R.string.wxboard_src_no_error), WeatherBoardTags.source("error"))
            KV(stringResource(R.string.wxboard_src_steps), f?.let { "${it.steps.size}" } ?: "—", WeatherBoardTags.source("steps"))
            if (f != null && f.units.isNotEmpty()) {
                Text(stringResource(R.string.wxboard_units), color = NotifCard.meta, fontSize = NotifCard.metaSp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 8.dp))
                for ((k, u) in f.units.toSortedMap()) KV(WeatherFull.words(k), u, WeatherBoardTags.unit(k))
            }
        }
    }

    private fun act(ctx: Context, a: WeatherFace.Action) {
        val i = WeatherFace.intentFor(ctx, a)
        runCatching {
            if (i.component?.className == WeatherBadgeService::class.java.name) ctx.startService(i)
            else ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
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
    private fun KV(label: String, value: String, tag: String) {
        Row(Modifier.fillMaxWidth().padding(top = 3.dp).testTag(tag)) {
            Text(label, color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.weight(0.45f).padding(end = 8.dp))
            Text(value, color = NotifCard.body, fontSize = NotifCard.metaSp, modifier = Modifier.weight(0.55f))
        }
    }

    @Composable
    private fun Cap(text: String) = Text(text, color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.padding(top = 4.dp))

    @Composable
    private fun Head(text: String, w: Int, tag: String? = null) = Text(text, color = NotifCard.meta, fontSize = NotifCard.metaSp,
        fontWeight = FontWeight.Medium, maxLines = 2,
        modifier = Modifier.width(w.dp).padding(end = 6.dp, bottom = 4.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier))

    @Composable
    private fun Cell(text: String, w: Int) = Text(text, color = NotifCard.body, fontSize = NotifCard.metaSp, fontFamily = FontFamily.Monospace,
        maxLines = 2, modifier = Modifier.width(w.dp).padding(end = 6.dp, top = 2.dp)
            .clip(RoundedCornerShape(2.dp)))
}
