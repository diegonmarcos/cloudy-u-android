package com.diegonmarcos.superapp.boards.weather

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    fun section(id: String) = "wxboard:section:$id"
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
        return Model(badge, full, cached, runCatching { store.load() }.getOrNull(), runCatching { store.loadError() }.getOrNull(), nowMs, zone)
    }

    fun age(nowMs: Long, thenMs: Long): String {
        val m = ((nowMs - thenMs) / 60_000L).coerceAtLeast(0)
        return when { m < 1 -> "now"; m < 60 -> "$m min ago"; m < 1_440 -> "${m / 60} h ${m % 60} min ago"; else -> "${m / 1_440} d ago" }
    }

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
     * The board's body. [badgeLine] filters the badge lines drawn: always true in the app; the parity test's mutation passes
     * a filter that drops one line and proves the test goes red.
     */
    @Composable
    fun Content(m: Model, graphic: Boolean = true, badgeLine: (WeatherBadgeLines.Line) -> Boolean = { true }) {
        val ctx = LocalContext.current
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(NotifCard.gap)) {
            // 1. the persistent badge, every line
            Card(WeatherBoardTags.section("badge"), stringResource(R.string.wxboard_badge)) {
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
                Card(WeatherBoardTags.section("missing"), stringResource(R.string.wxboard_missing_title, WeatherFull.SOURCE)) {
                    if (f.missing.isEmpty()) Cap(stringResource(R.string.wxboard_missing_none))
                    for ((concept, key) in f.missing) KV(concept, stringResource(R.string.wxboard_not_provided, WeatherFull.SOURCE), WeatherBoardTags.missing(key))
                }
                Hourly(f, m.zone)
                Daily(f, m.zone)
            }
            Source(m)
        }
    }

    @Composable
    private fun Now(f: WeatherFull.Full) {
        val s = f.now ?: return
        Card(WeatherBoardTags.section("now"), stringResource(R.string.wxboard_now)) {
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
        Card(WeatherBoardTags.section("hourly"), stringResource(R.string.wxboard_hourly, WeatherFull.HOURLY_H, f.hourly.size)) {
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
        Card(WeatherBoardTags.section("daily"), stringResource(R.string.wxboard_daily, f.daily.size)) {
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
        Card(WeatherBoardTags.section("source"), stringResource(R.string.wxboard_source)) {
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
