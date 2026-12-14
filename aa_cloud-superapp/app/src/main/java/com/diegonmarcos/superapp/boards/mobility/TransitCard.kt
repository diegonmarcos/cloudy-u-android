package com.diegonmarcos.superapp.boards.mobility

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.launcher.MobilityPlaces
import com.diegonmarcos.superapp.location.NavLocation
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitListRow
import com.diegonmarcos.superapp.uikit.KitTextButton
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object TransitTags {
    fun card(m: String) = "transit:$m"
    fun stop(m: String) = "transit:$m:stop"
    fun map(m: String) = "transit:$m:map"
    fun none(m: String) = "transit:$m:none"
    fun nofix(m: String) = "transit:$m:nofix"
    fun locating(m: String) = "transit:$m:locating"
    fun unconfirmed(m: String) = "transit:$m:unconfirmed"
    fun head(m: String) = "transit:$m:head"
    fun row(m: String, i: Int) = "transit:$m:row:$i"
    fun status(m: String, i: Int) = "transit:$m:status:$i"
    fun noData(m: String) = "transit:$m:nodata"
    fun noneWindow(m: String) = "transit:$m:nowindow"
    fun provider(m: String) = "transit:$m:provider"
    fun partial(m: String) = "transit:$m:partial"
    fun notRead(m: String) = "transit:$m:notread"
    fun error(m: String) = "transit:$m:error"
    fun retry(m: String) = "transit:$m:retry"
    fun updated(m: String) = "transit:$m:updated"
    fun sources(m: String) = "transit:$m:sources"
    fun website(m: String) = "transit:$m:website"
}

/**
 * #2107 one transit card's body on Notify > Boards > Mobility (the card frame is the board's own stack panel). From top to bottom: the
 * nearest stop of the card's mode (name, distance, walking direction, "Open in maps"), the departures of its window as a table (time with
 * the realtime delay, line, destination, platform, status), then when it was read and the sources. The position is the board's own
 * (Cloud Nav's fix through [MobilityPlaces.locate], the From field's source). Refreshed on open, on each pull ([pull] changes) and every
 * [Transit.Mode.refreshS] seconds while the board is resumed; the last answer shows at once from [TransitStore].
 */
object TransitCard {
    /** Test seam: the clock. */
    @Volatile var clock: () -> Long = System::currentTimeMillis
    /** Test seam: the zone departures are shown in. */
    @Volatile var zone: () -> ZoneId = { ZoneId.systemDefault() }
    /** Test seam: the wait between two refreshes while the board is shown (a test ticks it by hand). */
    @Volatile var tick: suspend (Long) -> Unit = { delay(it) }

    private val fixLock = Mutex()
    @Volatile internal var lastFix: Pair<NavLocation.Answer, Long>? = null

    /** The five cards open together: one position for all of them (reused for 20 s). */
    suspend fun locate(ctx: Context): NavLocation.Answer = fixLock.withLock {
        val now = clock()
        lastFix?.takeIf { now - it.second < 20_000L && it.first is NavLocation.Answer.Ok }?.let { return@withLock it.first }
        withContext(Dispatchers.IO) { MobilityPlaces.locate(ctx) }.also { lastFix = it to now }
    }

    enum class Phase { IDLE, LOCATING, NO_FIX, FAILED }

    @Composable
    fun Body(modeId: String, pull: Int, onOpen: (String) -> Unit) {
        val p = LocalKitPalette.current
        val ctx = LocalContext.current
        val mode = Transit.Mode.of(modeId)
        if (mode == null) { Text(modeId, color = p.textSecondary, fontSize = KitDensity.caption); return }
        val m = mode.id
        val scope = rememberCoroutineScope()
        var card by remember { mutableStateOf(TransitStore.load(ctx, mode)) }
        var phase by remember { mutableStateOf(Phase.IDLE) }
        var why by remember { mutableStateOf("") }
        var now by remember { mutableLongStateOf(clock()) }
        val run: suspend (Boolean) -> Unit = { user ->
            phase = Phase.LOCATING
            when (val a = locate(ctx)) {
                is NavLocation.Answer.Ok -> {
                    val ok = withContext(Dispatchers.IO) { runCatching { TransitStore.refresh(ctx, mode, a.fix.lat, a.fix.lon, user) }.getOrDefault(false) }
                    card = withContext(Dispatchers.IO) { TransitStore.load(ctx, mode) }
                    phase = if (ok) Phase.IDLE else Phase.FAILED
                }
                is NavLocation.Answer.Unavailable -> { why = a.detail; phase = Phase.NO_FIX }
            }
            now = clock()
        }
        LaunchedEffect(pull) { run(true) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle, m) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) { tick(mode.refreshS * 1000L); run(false) }
            }
        }
        Column(Modifier.fillMaxWidth().testTag(TransitTags.card(m))) {
            val c = card
            val stop = c?.stop
            when {
                phase == Phase.NO_FIX && stop == null -> Caption(stringResource(R.string.board_transit_no_fix, why), TransitTags.nofix(m))
                c == null -> Caption(stringResource(R.string.board_transit_locating), TransitTags.locating(m))
                stop == null -> Caption(stringResource(R.string.board_transit_none, kind(mode), Transit.distanceText(mode.searchM)), TransitTags.none(m))
                else -> StopRow(stop, onOpen)
            }
            if (phase == Phase.NO_FIX && stop != null) Caption(stringResource(R.string.board_transit_no_fix, why), TransitTags.nofix(m))
            if (stop != null && c != null) Departures(mode, c, now, phase) { scope.launch { run(true) } }
            if (phase == Phase.FAILED && c?.stop == null) Row(Modifier.fillMaxWidth()) {
                KitTextButton({ scope.launch { run(true) } }, Modifier.testTag(TransitTags.retry(m))) { Text(stringResource(R.string.board_transit_retry)) }
            }
            KitTextButton({ onOpen(Transit.SOURCES_URL) }, Modifier.testTag(TransitTags.sources(m))) { Text(stringResource(R.string.board_transit_sources_open)) }
            Caption(stringResource(R.string.board_transit_sources), "")
        }
    }

    @Composable
    private fun kind(mode: Transit.Mode): String = stringResource(when (mode) {
        Transit.Mode.CITY_BUS -> R.string.board_transit_kind_city_bus
        Transit.Mode.CITY_TRAM -> R.string.board_transit_kind_city_tram
        Transit.Mode.BUS -> R.string.board_transit_kind_bus
        Transit.Mode.TRAIN -> R.string.board_transit_kind_train
        Transit.Mode.AIRPLANE -> R.string.board_transit_kind_airplane
    })

    @Composable
    private fun Caption(text: String, tag: String) {
        val p = LocalKitPalette.current
        Text(text, color = p.textSecondary, fontSize = KitDensity.caption,
            modifier = Modifier.fillMaxWidth().padding(vertical = KitDensity.small / 2).then(if (tag.isEmpty()) Modifier else Modifier.testTag(tag)))
    }

    @Composable
    private fun StopRow(s: Transit.Stop, onOpen: (String) -> Unit) {
        val ctx = LocalContext.current
        val m = s.mode.id
        val name = s.name.ifBlank { stringResource(R.string.board_transit_unnamed, kind(s.mode)) } +
            (if (s.iata.isNotBlank()) " (${s.iata})" else "")
        val walk = if (s.distanceM <= 5_000) " · " + stringResource(R.string.board_transit_walk, Transit.walkMin(s.distanceM)) else ""
        val line = "${Transit.distanceText(s.distanceM)} ${Transit.arrow(s.bearingDeg)} ${Transit.compass(s.bearingDeg)}$walk"
        KitListRow(name, secondary = line, tag = TransitTags.stop(m), trailing = {
            KitTextButton({
                try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Transit.geoUri(s))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (_: ActivityNotFoundException) { onOpen(Transit.osmUrl(s)) }
            }, Modifier.testTag(TransitTags.map(m))) { Text(stringResource(R.string.board_transit_map)) }
        })
        if (!s.scheduled) Caption(stringResource(R.string.board_transit_unconfirmed), TransitTags.unconfirmed(m))
        // #2107 no flight provider: the airport's own site (OpenStreetMap website / contact:website), else a web search for it
        if (s.mode == Transit.Mode.AIRPLANE) Row(Modifier.fillMaxWidth()) {
            KitTextButton({ onOpen(Transit.websiteUrl(s)) }, Modifier.testTag(TransitTags.website(m))) {
                Text(stringResource(if (Transit.websiteFromOsm(s)) R.string.board_transit_website else R.string.board_transit_website_search))
            }
        }
    }

    private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    @Composable
    private fun Departures(mode: Transit.Mode, c: TransitStore.Card, now: Long, phase: Phase, retry: () -> Unit) {
        val p = LocalKitPalette.current
        val m = mode.id
        val zid = zone()
        val win = Transit.window(c.departures, now, mode.windowMin)
        val span = stringResource(R.string.board_transit_window_h, mode.windowMin / 60)
        when {
            !c.depRead -> Caption(stringResource(R.string.board_transit_not_read), TransitTags.notRead(m))
            mode == Transit.Mode.AIRPLANE && win.isEmpty() -> {
                Caption(stringResource(R.string.board_transit_flight_provider), TransitTags.provider(m))
                Caption(stringResource(R.string.board_transit_flight_provider_note), "")
            }
            c.departures.isEmpty() -> Caption(stringResource(R.string.board_transit_no_data), TransitTags.noData(m))
            win.isEmpty() -> Caption(stringResource(R.string.board_transit_none_window, span), TransitTags.noneWindow(m))
            else -> {
                Caption(stringResource(R.string.board_transit_count, win.size, span), "")
                if (mode == Transit.Mode.AIRPLANE) Caption(stringResource(R.string.board_transit_flight_partial), TransitTags.partial(m))
                Row(Modifier.fillMaxWidth().padding(vertical = KitDensity.small / 2).testTag(TransitTags.head(m))) {
                    for ((label, w) in listOf(R.string.board_transit_head_time to 0.9f, R.string.board_transit_head_line to 0.8f,
                        R.string.board_transit_head_dest to 1.8f, R.string.board_transit_head_platform to 0.6f, R.string.board_transit_head_status to 1.1f))
                        Text(stringResource(label), color = p.textSecondary, fontSize = KitDensity.caption, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            modifier = Modifier.weight(w))
                }
                HorizontalDivider(color = p.hairline, thickness = KitDensity.rule)
                win.forEachIndexed { i, d ->
                    Row(Modifier.fillMaxWidth().padding(vertical = KitDensity.small / 2).testTag(TransitTags.row(m, i))) {
                        val t = Instant.ofEpochMilli(d.schedMs).atZone(zid).format(HM)
                        val delay = Transit.delayText(d)
                        Text(if (delay.isEmpty()) t else "$t $delay", color = if (d.status == Transit.Status.DELAYED) p.warn else p.textPrimary,
                            fontSize = KitDensity.body, maxLines = 1, modifier = Modifier.weight(0.9f))
                        Text(d.line, color = p.accent, fontSize = KitDensity.body, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.8f))
                        Text(d.destination, color = p.textPrimary, fontSize = KitDensity.body, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1.8f))
                        Text(if (d.platformChanged) "${d.platform}*" else d.platform.ifBlank { d.scheduledPlatform }.ifBlank { "–" },
                            color = if (d.platformChanged) p.warn else p.textPrimary, fontSize = KitDensity.body, maxLines = 1, modifier = Modifier.weight(0.6f))
                        Text(statusText(d), color = statusColor(d.status), fontSize = KitDensity.caption, maxLines = 2,
                            modifier = Modifier.weight(1.1f).testTag(TransitTags.status(m, i)))
                    }
                }
            }
        }
        c.error?.let { Caption(stringResource(R.string.board_transit_error, it), TransitTags.error(m)) }
        if (c.depRead && c.depMs > 0) {
            val at = Instant.ofEpochMilli(c.depMs).atZone(zid).format(HM)
            Caption(stringResource(R.string.board_transit_updated, at, ((now - c.depMs).coerceAtLeast(0) / 60_000L).toInt()), TransitTags.updated(m))
        }
        if (phase == Phase.FAILED) Row(Modifier.fillMaxWidth()) {
            KitTextButton(retry, Modifier.testTag(TransitTags.retry(m))) { Text(stringResource(R.string.board_transit_retry)) }
        }
    }

    @Composable
    private fun statusText(d: Transit.Departure): String = when (d.status) {
        Transit.Status.ON_TIME -> stringResource(R.string.board_transit_status_on_time)
        Transit.Status.DELAYED -> stringResource(R.string.board_transit_status_delayed, d.delayMin ?: 0)
        Transit.Status.EARLY -> stringResource(R.string.board_transit_status_early, -(d.delayMin ?: 0))
        Transit.Status.CANCELLED -> stringResource(R.string.board_transit_status_cancelled)
        Transit.Status.SCHEDULED -> stringResource(R.string.board_transit_status_scheduled)
    }

    @Composable
    private fun statusColor(s: Transit.Status) = LocalKitPalette.current.let { p ->
        when (s) {
            Transit.Status.ON_TIME -> p.ok
            Transit.Status.DELAYED -> p.warn
            Transit.Status.EARLY -> p.accent
            Transit.Status.CANCELLED -> p.bad
            Transit.Status.SCHEDULED -> p.textSecondary
        }
    }
}
