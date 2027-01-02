package com.diegonmarcos.cloudnews

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The keys the page keeps its Events choices under. */
object EventsKeys {
    const val PREFS = "ef.prefs"
    const val SKIPPED = "ef.skipped"
    const val SOURCES = "sd.prefs"
}

/** The Events tab's words, the same as the page's (held by EventsTabParityTest). */
object EventsText {
    const val TITLE = "Events"
    const val SOURCES = "Sources"
    const val TO = "to"
    const val LOADING = "Loading "
    const val EVENTS = " events"
    const val CACHED = "cached"
    const val REFRESH = "Refresh"
    const val EMPTY = "No events for these filters in "
    const val WIDEN = "Try a wider time range, another category, or switch a source on."
    const val PICK_DAY = "Tap a day to see its events."
    const val NO_DAY = "No events on this day."
    const val CAUGHT_UP = "All caught up"
    const val BEEN_THROUGH = "You have been through all "
    const val SAVED_ARE = " events. Saved ones are in the Saved tab."
    const val SWIPE = " · swipe right to save, left to skip"
    const val SAVE = "Save"
    const val SAVED = "Saved ✓"
    const val SKIP = "Skip"
    const val SEARCH = "Search a city or country"
    const val CLOSE = "Close"
    const val NO_CITY = "No city matches “"
    const val NEEDS_TOKEN = "Add your Apify token in Configs > Apify"
}

/** What the tab keeps while another tab is shown: the choices, the last search and where the reader is in it. */
class EventsState {
    var prefs by mutableStateOf<EventsPrefs?>(null)
    var found by mutableStateOf<Found?>(null)
    var loading by mutableStateOf(false)
    var skipped by mutableStateOf(emptySet<String>())
    var saved by mutableStateOf(emptySet<String>())
    var month by mutableStateOf<LocalDate?>(null)
    var day by mutableStateOf<LocalDate?>(null)
    var card by mutableStateOf(0)
    var picking by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var choices = ""
    private var job: Job? = null

    fun load(host: EventsHost, cfg: EventsConfig, scope: CoroutineScope, zone: TimeZone, force: Boolean) {
        val wanted = prefs ?: return
        job?.cancel()
        loading = true
        job = scope.launch {
            runCatching { saved = savedEventsOf(host.call("savedEvents")).map { it.id }.toSet() }
            val result = runFinder(host, cfg, wanted, force, zone)
            found = result
            month = dayOf(result.range.from, zone).let { LocalDate(it.year, it.month.number, 1) }
            day = null
            card = 0
            loading = false
        }
    }
}

private fun timeLine(e: FoundEvent, zone: TimeZone): String {
    val at = Instant.fromEpochMilliseconds(e.start).toLocalDateTime(zone)
    val date = "${SavedText.WEEKDAYS[at.date.dayOfWeek.isoDayNumber - 1].take(3)}, ${SavedText.MONTHS[at.month.number - 1].take(3)} ${at.day}"
    return if (e.allDay) date else "$date · ${at.hour.toString().padStart(2, '0')}:${at.minute.toString().padStart(2, '0')}"
}

private fun place(e: FoundEvent) = listOf(e.venue, e.city).filter { it.isNotEmpty() }.joinToString(", ")
private fun placeAndPrice(e: FoundEvent) = place(e) + if (e.price.isEmpty()) "" else " · ${e.price}"

/** What the engine stores when an event is saved: the page's saveShape. */
fun savedShape(e: FoundEvent, cfg: EventsConfig): String = buildJsonObject {
    put("id", e.id)
    put("calendarId", e.source)
    put("calendarLabel", cfg.label(e.source))
    put("color", e.color)
    put("title", e.title)
    put("location", place(e))
    put("start", e.start)
    put("end", if (e.end > 0) e.end else e.start + 3_600_000)
    put("allDay", e.allDay)
}.toString()

private class EventsLook(val colors: NewsColors, val ramp: Ramp, val cfg: EventsConfig, val images: Boolean, val host: EventsHost, val zone: TimeZone) {
    val caption = ramp.caption.sp
    val meta = ramp.meta.sp
    val body = ramp.body.sp
    val title = ramp.title.sp
    fun space(step: Int) = (step * ramp.scale).dp
}

/** #2490 the Events tab: city, views, categories, time range and sources over the finder's results as a calendar, a list or swipe cards. */
@Composable
fun EventsScreen(host: EventsHost, state: EventsState, dark: Boolean, images: Boolean, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val zone = remember { TimeZone.currentSystemDefault() }
    val cfg = remember(host) { EventsConfig(host.eventConfig()) }
    val look = EventsLook(remember(dark) { NewsColors(dark) }, cfg.ramp, cfg, images, host, zone)
    val colors = look.colors

    fun change(next: EventsPrefs, search: Boolean) {
        state.prefs = next
        state.card = 0
        scope.launch { host.store(EventsKeys.PREFS, next.toJson()) }
        if (search) state.load(host, cfg, scope, zone, false)
    }
    LaunchedEffect(host) {
        val prefs = eventsPrefs(cfg, host.stored(EventsKeys.PREFS))
        // Configs may have switched a source (or an actor) since the last search
        val choices = prefs.sources.toString() + host.stored(EventsKeys.SOURCES) + host.demo()
        val stale = state.found == null || state.loading || choices != state.choices
        state.choices = choices
        state.prefs = prefs
        state.skipped = skippedOf(host.stored(EventsKeys.SKIPPED))
        if (stale) state.load(host, cfg, scope, zone, false)
        else runCatching { state.saved = savedEventsOf(host.call("savedEvents")).map { it.id }.toSet() }
    }
    fun toggleSave(e: FoundEvent) {
        scope.launch {
            runCatching { bridgeAnswer(host.call("saveEvent", savedShape(e, cfg))).asObject() }
                .onSuccess { r ->
                    if (r["ok"].str() != "false") state.saved = if (r["saved"].flag()) state.saved + e.id else state.saved - e.id
                    state.error = null
                    host.savedChanged()
                }
                .onFailure { state.error = SavedText.TOGGLE_FAILED + it.message?.let { why -> ": $why" }.orEmpty() }
        }
    }

    val prefs = state.prefs ?: return
    val found = state.found
    val city = cfg.city(prefs.city)
    fun filtered(category: String) = applyFilters(
        found?.events.orEmpty(), category, prefs.sources, found?.range, if (prefs.view == "cards") state.skipped else emptySet(),
    )
    val list = filtered(prefs.category)
    val counts = countByCategory(filtered("all"))

    Box(modifier.fillMaxSize().background(colors.page)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = look.space(24), end = look.space(24), bottom = 96.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = look.space(16)), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(EventsText.TITLE, color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                    Row(Modifier.clip(CircleShape).background(colors.surfaceStrong).clickable { state.picking = true }.padding(horizontal = 12.dp, vertical = 7.dp)) {
                        Text("● ${city.name} ", color = colors.text, fontSize = look.body)
                        Text("${city.country} ▾", color = colors.textMuted, fontSize = look.body)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = look.space(8)).clip(RoundedCornerShape(10.dp)).background(colors.surfaceStrong).padding(3.dp)) {
                    cfg.views.forEach { v ->
                        val on = prefs.view == v.id
                        Text(
                            v.label,
                            Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (on) colors.bg else Color.Transparent)
                                .clickable { change(prefs.copy(view = v.id), false) }.padding(vertical = 7.dp),
                            color = if (on) colors.text else colors.textMuted, fontSize = look.body, textAlign = TextAlign.Center,
                        )
                    }
                }
                Chips(look) {
                    cfg.categories.forEach { c ->
                        Chip(look, prefs.category == c.id, { change(prefs.copy(category = c.id), false) }) { ink ->
                            if (c.id != "all") Box(Modifier.padding(end = 5.dp).size(7.dp).clip(CircleShape).background(Color(eventColor(c.color))))
                            Text(c.label, color = ink, fontSize = look.meta)
                            if (found != null) Text(" ${counts[c.id] ?: 0}", color = ink.copy(alpha = 0.6f), fontSize = look.caption)
                        }
                    }
                }
                Chips(look) {
                    cfg.whens.forEach { w ->
                        Chip(look, prefs.whenId == w.id, { change(prefs.copy(whenId = w.id), w.rule != "custom" || prefs.from.isNotEmpty()) }) { ink ->
                            Text(w.label, color = ink, fontSize = look.meta)
                        }
                    }
                }
                if (prefs.whenId == "custom") Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateField(look, prefs.from) { change(prefs.copy(from = it), true) }
                    Text(EventsText.TO, color = colors.textMuted, fontSize = look.meta)
                    DateField(look, prefs.to) { change(prefs.copy(to = it), prefs.from.isNotEmpty()) }
                }
                Chips(look) {
                    Text(EventsText.SOURCES, Modifier.padding(end = 4.dp), color = colors.textMuted, fontSize = look.caption)
                    cfg.ticketers.forEach { t ->
                        val on = prefs.sources[t.id] == true
                        Chip(look, on, { change(prefs.copy(sources = prefs.sources + (t.id to !on)), true) }) { ink ->
                            Text(t.short.ifEmpty { t.label }, color = ink, fontSize = look.meta)
                        }
                    }
                }
                Status(look, state, city, list.size) { state.load(host, cfg, scope, zone, true) }
                state.error?.let { Text(it, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.errorBg).padding(12.dp), color = colors.errorText, fontSize = look.body) }
            }
            when {
                found == null -> Unit
                list.isEmpty() && prefs.view != "calendar" && prefs.view != "cards" -> item { Note(look, EventsText.EMPTY + city.name + ".\n" + EventsText.WIDEN) }
                prefs.view == "calendar" -> {
                    item { Calendar(look, state, list) }
                    val day = state.day
                    val dayEvents = list.filter { dayOf(it.start, zone) == day }
                    if (day == null) item { Note(look, EventsText.PICK_DAY) }
                    else if (dayEvents.isEmpty()) item { Note(look, EventsText.NO_DAY) }
                    else items(dayEvents, key = { it.id }) { e -> EventRow(look, e, e.id in state.saved) { toggleSave(e) } }
                }
                prefs.view == "cards" -> item {
                    if (list.isEmpty()) Note(look, EventsText.EMPTY + city.name + ".\n" + EventsText.WIDEN)
                    else list.getOrNull(state.card)?.let { e ->
                        Card(look, e, state.card, list.size, e.id in state.saved) { keep ->
                            if (keep) {
                                if (e.id !in state.saved) toggleSave(e)
                                state.card++
                            } else {
                                // a skipped event leaves the list, so the index already points at the next
                                state.skipped = state.skipped + e.id
                                scope.launch { host.store(EventsKeys.SKIPPED, skippedJson(state.skipped)) }
                            }
                        }
                    } ?: Column(Modifier.fillMaxWidth()) {
                        Text(EventsText.CAUGHT_UP, Modifier.fillMaxWidth().padding(top = 18.dp), color = colors.text, fontSize = look.title, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        Note(look, EventsText.BEEN_THROUGH + list.size + EventsText.SAVED_ARE)
                    }
                }
                else -> list.groupBy { dayOf(it.start, zone) }.forEach { (day, events) ->
                    item(key = "day:$day") { Text(dayHeading(day), Modifier.padding(top = look.space(16), bottom = look.space(4)), color = colors.textSecondary, fontSize = look.meta, fontWeight = FontWeight.Bold) }
                    items(events, key = { it.id }) { e -> EventRow(look, e, e.id in state.saved) { toggleSave(e) } }
                }
            }
        }
        if (state.picking) CityPicker(look, prefs.city, { state.picking = false }) { state.picking = false; change(prefs.copy(city = it), true) }
    }
}

@Composable
private fun Chips(look: EventsLook, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = look.space(4)), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        content()
    }
}

@Composable
private fun Chip(look: EventsLook, on: Boolean, onClick: () -> Unit, content: @Composable (Color) -> Unit) {
    val colors = look.colors
    Row(
        Modifier.clip(CircleShape).background(if (on) colors.fill else colors.surface).border(1.dp, colors.border, CircleShape)
            .clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content(if (on) colors.fillText else colors.textSecondary) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(look: EventsLook, value: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Text(
        value.ifEmpty { "yyyy-mm-dd" },
        Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, look.colors.border, RoundedCornerShape(8.dp)).clickable { open = true }.padding(horizontal = 10.dp, vertical = 7.dp),
        color = if (value.isEmpty()) look.colors.textMuted else look.colors.text, fontSize = look.body,
    )
    if (open) {
        val picker = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                Text("OK", Modifier.clickable {
                    open = false
                    // the picker's millis are that day at UTC midnight
                    picker.selectedDateMillis?.let { onPick(dateKey(dayOf(it, TimeZone.UTC))) }
                }.padding(16.dp))
            },
        ) { DatePicker(picker) }
    }
}

@Composable
private fun Status(look: EventsLook, state: EventsState, city: City, count: Int, refresh: () -> Unit) {
    val colors = look.colors
    val found = state.found
    Column(Modifier.fillMaxWidth().padding(vertical = look.space(4))) {
        if (state.loading) Text(EventsText.LOADING + city.name + "…", color = colors.textMuted, fontSize = look.meta)
        else if (found != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$count${EventsText.EVENTS}", color = colors.textMuted, fontSize = look.meta)
                if (found.status.values.any { it.state == "cached" }) Text(EventsText.CACHED, color = colors.textMuted, fontSize = look.meta)
                Text(EventsText.REFRESH, Modifier.clickable(onClick = refresh).padding(4.dp), color = colors.text, fontSize = look.meta, fontWeight = FontWeight.Bold)
            }
            found.status.filterValues { it.state == "error" || it.state == "needs-key" || it.state == "blocked" }.forEach { (id, s) ->
                Text("${look.cfg.sourceLabel(id)}: ${s.message}", color = colors.errorText, fontSize = look.meta)
            }
        }
    }
}

@Composable
private fun Note(look: EventsLook, text: String) {
    Text(text, Modifier.fillMaxWidth().padding(vertical = 18.dp), color = look.colors.textMuted, fontSize = look.body, textAlign = TextAlign.Center)
}

@Composable
private fun picture(look: EventsLook, url: String): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, url, look.images) {
        value = if (look.images && url.isNotEmpty()) runCatching { look.host.image(secureImageUrl(url)) }.getOrNull() else null
    }
    return image
}

@Composable
private fun EventRow(look: EventsLook, e: FoundEvent, saved: Boolean, toggle: () -> Unit) {
    val colors = look.colors
    Row(
        Modifier.fillMaxWidth().clickable { if (e.url.isNotEmpty()) look.host.openExternal(e.url) }.padding(vertical = look.space(8)),
        horizontalArrangement = Arrangement.spacedBy(look.space(12)), verticalAlignment = Alignment.CenterVertically,
    ) {
        val image = picture(look, e.image)
        val thumb = Modifier.size(look.space(64)).clip(RoundedCornerShape(8.dp))
        if (image != null) Image(image, null, thumb, contentScale = ContentScale.Crop)
        else Box(thumb.background(Color(eventColor(e.color))), contentAlignment = Alignment.Center) {
            Text(e.title.ifEmpty { "?" }.take(1).uppercase(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            Text(e.title, color = colors.text, fontSize = look.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(timeLine(e, look.zone), color = colors.textSecondary, fontSize = look.meta)
            Text(placeAndPrice(e), color = colors.textMuted, fontSize = look.caption)
            Row {
                Text(look.cfg.sourceLabel(e.source), color = Color(eventColor(e.color)), fontSize = look.caption, fontWeight = FontWeight.Bold)
                Text(" · ${look.cfg.categoryLabel(e.category)}", color = colors.textMuted, fontSize = look.caption)
            }
        }
        Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = toggle).semantics { contentDescription = EventsText.SAVE }, contentAlignment = Alignment.Center) {
            Text(if (saved) "★" else "☆", color = if (saved) colors.text else colors.textMuted, fontSize = 20.sp)
        }
    }
}

@Composable
private fun Calendar(look: EventsLook, state: EventsState, list: List<FoundEvent>) {
    val colors = look.colors
    val month = state.month ?: return
    val today = dayOf(look.host.now(), look.zone)
    val byDay = list.groupBy { dayOf(it.start, look.zone) }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("‹", Modifier.clickable { state.month = month.plus(-1, DateTimeUnit.MONTH) }.semantics { contentDescription = SavedText.PREVIOUS }.padding(horizontal = 14.dp), color = colors.text, fontSize = 22.sp)
            Text("${SavedText.MONTHS[month.month.number - 1]} ${month.year}", color = colors.text, fontSize = look.title, fontWeight = FontWeight.SemiBold)
            Text("›", Modifier.clickable { state.month = month.plus(1, DateTimeUnit.MONTH) }.semantics { contentDescription = SavedText.NEXT }.padding(horizontal = 14.dp), color = colors.text, fontSize = 22.sp)
        }
        Row(Modifier.fillMaxWidth()) {
            SavedText.DOW.forEach { Text(it, Modifier.weight(1f), color = colors.textMuted, fontSize = look.caption, textAlign = TextAlign.Center) }
        }
        calendarCells(month.year, month.month.number).chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { cell ->
                    val selected = cell.date == state.day
                    val ink = if (selected) colors.fillText else if (cell.inMonth) colors.text else colors.textMuted.copy(alpha = 0.4f)
                    Column(
                        Modifier.weight(1f).height(40.dp).padding(2.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (selected) colors.fill else Color.Transparent)
                            .border(1.5.dp, if (cell.date == today) colors.textMuted else Color.Transparent, RoundedCornerShape(8.dp))
                            .clickable { state.day = cell.date },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text("${cell.date.day}", color = ink, fontSize = look.body)
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            byDay[cell.date].orEmpty().take(4).forEach { Box(Modifier.size(5.dp).clip(CircleShape).background(Color(eventColor(it.color)))) }
                        }
                    }
                }
            }
        }
    }
}

/** One event as a card: swipe right (or Save) keeps it, left (or Skip) hides it. */
@Composable
private fun Card(look: EventsLook, e: FoundEvent, index: Int, count: Int, saved: Boolean, decide: (Boolean) -> Unit) {
    val colors = look.colors
    val threshold = with(LocalDensity.current) { 90.dp.toPx() }
    val drag = remember(e.id) { mutableFloatStateOf(0f) }
    Column {
        Text("${index + 1} of $count${EventsText.SWIPE}", Modifier.fillMaxWidth().padding(bottom = 8.dp), color = colors.textMuted, fontSize = look.meta, textAlign = TextAlign.Center)
        Column(
            Modifier.fillMaxWidth()
                .offset { IntOffset(drag.floatValue.roundToInt(), 0) }
                .graphicsLayer { rotationZ = drag.floatValue / 60f }
                .clip(RoundedCornerShape(16.dp)).background(colors.surface).border(1.dp, colors.border, RoundedCornerShape(16.dp))
                .pointerInput(e.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = { if (abs(drag.floatValue) > threshold) decide(drag.floatValue > 0); drag.floatValue = 0f },
                        onDragCancel = { drag.floatValue = 0f },
                    ) { _, x -> drag.floatValue += x }
                },
        ) {
            val image = picture(look, e.image)
            if (image != null) Image(image, null, Modifier.fillMaxWidth().height(look.space(240)), contentScale = ContentScale.Crop)
            else Box(Modifier.fillMaxWidth().height(8.dp).background(Color(eventColor(e.color))))
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${look.cfg.sourceLabel(e.source)} · ${look.cfg.categoryLabel(e.category)}", color = colors.textMuted, fontSize = look.caption)
                Text(e.title, color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(timeLine(e, look.zone), color = colors.textSecondary, fontSize = look.body)
                Text(placeAndPrice(e), color = colors.textSecondary, fontSize = look.body)
                if (abs(drag.floatValue) > threshold / 3) {
                    Text((if (drag.floatValue > 0) EventsText.SAVE else EventsText.SKIP).uppercase(), color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CardButton(look, EventsText.SKIP, false, Modifier.weight(1f)) { decide(false) }
                CardButton(look, if (saved) EventsText.SAVED else EventsText.SAVE, true, Modifier.weight(1f)) { decide(true) }
            }
        }
    }
}

@Composable
private fun CardButton(look: EventsLook, text: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = look.colors
    Text(
        text,
        modifier.clip(CircleShape).background(if (filled) colors.fill else colors.surfaceStrong).clickable(onClick = onClick).padding(vertical = 11.dp),
        color = if (filled) colors.fillText else colors.text, fontSize = look.title, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun CityPicker(look: EventsLook, current: String, close: () -> Unit, pick: (String) -> Unit) {
    val colors = look.colors
    var query by remember { mutableStateOf("") }
    val rows = searchCities(look.cfg.cities, query)
    Column(Modifier.fillMaxSize().background(colors.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BasicTextField(
                query, { query = it },
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(colors.surfaceStrong).padding(12.dp),
                singleLine = true, textStyle = TextStyle(color = colors.text, fontSize = 14.sp), cursorBrush = SolidColor(colors.text),
                decorationBox = { field ->
                    if (query.isEmpty()) Text(EventsText.SEARCH, color = colors.textMuted, fontSize = 14.sp)
                    field()
                },
            )
            Text(EventsText.CLOSE, Modifier.clickable(onClick = close).padding(6.dp), color = colors.text, fontSize = look.title, fontWeight = FontWeight.SemiBold)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            if (rows.isEmpty()) item { Note(look, EventsText.NO_CITY + query + "”.") }
            items(rows, key = { it.id }) { c ->
                Row(Modifier.fillMaxWidth().clickable { pick(c.id) }.padding(vertical = 11.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(c.name, color = colors.text, fontSize = 14.sp, fontWeight = if (c.id == current) FontWeight.Bold else FontWeight.Normal)
                    Text(c.countryName, color = colors.textMuted, fontSize = 13.sp)
                }
            }
        }
    }
}
