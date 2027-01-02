package com.diegonmarcos.cloudnews

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.news.core.GdeltArticle
import kotlin.math.abs
import kotlin.time.Instant
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** What a swipe decides: left and right only page, up saves, down asks for a date. */
enum class Swipe { NEXT, PREVIOUS, SAVE, CALENDAR }

private const val SWIPE_LOCK = 12f
const val SWIPE_THRESHOLD = 90f

/** The page's gesture rule on a drag of ([dx], [dy]) dp whose axis was locked at [horizontal]: null snaps back. */
fun swipeOf(dx: Float, dy: Float, horizontal: Boolean): Swipe? {
    val d = if (horizontal) dx else dy
    if (abs(d) <= SWIPE_THRESHOLD) return null
    return if (horizontal) {
        if (d > 0) Swipe.PREVIOUS else Swipe.NEXT
    } else {
        if (d < 0) Swipe.SAVE else Swipe.CALENDAR
    }
}

private fun stampOf(s: Swipe): String = when (s) {
    Swipe.NEXT -> FeedText.NEXT
    Swipe.PREVIOUS -> FeedText.PREVIOUS
    Swipe.SAVE -> FeedText.SAVE
    Swipe.CALENDAR -> FeedText.ADD_CALENDAR
}

/** An article waiting for its date; [then] runs once it is on the calendar. */
class CalendarRequest(val article: GdeltArticle, val then: () -> Unit)

@Composable
fun CardsView(state: FeedState, actions: FeedActions, images: Boolean, colors: NewsColors, onOpen: (GdeltArticle) -> Unit, onCalendar: (CalendarRequest) -> Unit) {
    val items = state.shown(actions.host.now())
    val total = items.size
    if (total == 0) {
        Quiet(if (state.busy) FeedText.LOADING else FeedText.EMPTY_SETTLED, colors)
        return
    }
    // the list may shrink under a deck in progress; "done" is index == total
    if (state.cardIndex > total) state.cardIndex = 0
    if (state.cardIndex >= total) {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(FeedText.ALL_DONE, color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Quiet(FeedText.DONE_LEAD + total + FeedText.DONE_TAIL, colors)
        }
        return
    }
    val a = items[state.cardIndex]
    Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
        Text(
            "${state.cardIndex + 1} of $total", Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp),
            color = colors.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        )
        key(a.url) { Card(a, state, actions, images, colors, onOpen, onCalendar) }
    }
}

@Composable
private fun Card(
    a: GdeltArticle, state: FeedState, actions: FeedActions, images: Boolean, colors: NewsColors, onOpen: (GdeltArticle) -> Unit, onCalendar: (CalendarRequest) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var pull by remember { mutableStateOf<Swipe?>(null) }
    var strength by remember { mutableStateOf(0f) }

    fun advance() { state.cardIndex++ }
    fun decide(s: Swipe) {
        when {
            // nothing sits behind the first card
            s == Swipe.PREVIOUS && state.cardIndex <= 0 -> scope.launch { offset.animateTo(Offset.Zero) }
            s == Swipe.CALENDAR -> {
                scope.launch { offset.animateTo(Offset.Zero) }
                onCalendar(CalendarRequest(a, ::advance))
            }
            else -> scope.launch {
                val away = when (s) {
                    Swipe.SAVE -> Offset(0f, -1600f)
                    Swipe.PREVIOUS -> Offset(1400f, 0f)
                    else -> Offset(-1400f, 0f)
                }
                offset.animateTo(away)
                if (s == Swipe.SAVE) actions.toggleSaved(a)
                if (s == Swipe.PREVIOUS) state.cardIndex-- else advance()
            }
        }
    }

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                translationX = offset.value.x
                translationY = offset.value.y
                rotationZ = offset.value.x / density / 14f
            }
            .clip(RoundedCornerShape(18.dp)).background(colors.surface).border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .pointerInput(a.url) {
                var total = Offset.Zero
                var horizontal: Boolean? = null
                fun reset() {
                    total = Offset.Zero
                    horizontal = null
                    pull = null
                    strength = 0f
                }
                detectDragGestures(
                    onDragStart = { reset() },
                    // a cancel aborts, it never decides
                    onDragCancel = { reset(); scope.launch { offset.animateTo(Offset.Zero) } },
                    onDragEnd = {
                        val h = horizontal
                        val decided = h?.let { swipeOf(total.x / density, total.y / density, it) }
                        reset()
                        if (decided != null) decide(decided) else scope.launch { offset.animateTo(Offset.Zero) }
                    },
                ) { change, drag ->
                    change.consume()
                    total += drag
                    val x = total.x / density
                    val y = total.y / density
                    // the first 12 dp pick the axis and the other one stays pinned
                    if (horizontal == null && maxOf(abs(x), abs(y)) >= SWIPE_LOCK) horizontal = abs(x) >= abs(y)
                    val h = horizontal ?: return@detectDragGestures
                    scope.launch { offset.snapTo(if (h) Offset(total.x, 0f) else Offset(0f, total.y)) }
                    val d = if (h) x else y
                    strength = minOf(1f, abs(d) / SWIPE_THRESHOLD)
                    pull = when {
                        h -> if (d > 0) Swipe.PREVIOUS else Swipe.NEXT
                        else -> if (d < 0) Swipe.SAVE else Swipe.CALENDAR
                    }
                }
            },
    ) {
        CardBody(a, state, actions, images, colors, { onOpen(a) }, ::decide)
        pull?.let {
            Text(
                stampOf(it).uppercase(),
                Modifier.align(Alignment.TopCenter).padding(top = 22.dp).rotate(-6f).graphicsLayer { alpha = strength }
                    .border(2.dp, colors.text, RoundedCornerShape(8.dp)).background(colors.surface).padding(horizontal = 14.dp, vertical = 6.dp),
                color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
            )
        }
    }
}

/** The card's picture, source, headline, tone and age, and one button per gesture. */
@Composable
private fun CardBody(a: GdeltArticle, state: FeedState, actions: FeedActions, images: Boolean, colors: NewsColors, onOpen: () -> Unit, decide: (Swipe) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        if (images && a.socialimage.isNotEmpty()) ArticlePicture(a, actions.host, Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(colors.surfaceStrong))
        Column(Modifier.weight(1f).fillMaxWidth().clickable(onClick = onOpen).padding(22.dp)) {
            Text(a.domain.uppercase(), color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(a.title, Modifier.padding(top = 10.dp), color = colors.text, fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.has("tone")) ToneChip(a.tone ?: 0.0, colors)
                Text(relTime(parseSeenDate(a.seendate), actions.host.now()), color = colors.textMuted, fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CardButton("→", FeedText.PREVIOUS, false, colors, Modifier.weight(1f)) { decide(Swipe.PREVIOUS) }
            CardButton("←", FeedText.NEXT, false, colors, Modifier.weight(1f)) { decide(Swipe.NEXT) }
            CardButton("↑", if (a.url in state.savedUrls) FeedText.SAVED else FeedText.SAVE, true, colors, Modifier.weight(1f)) { decide(Swipe.SAVE) }
            CardButton("↓", FeedText.CALENDAR, false, colors, Modifier.weight(1f)) { decide(Swipe.CALENDAR) }
        }
    }
}

@Composable
private fun CardButton(arrow: String, label: String, filled: Boolean, colors: NewsColors, modifier: Modifier, onClick: () -> Unit) {
    val ink = if (filled) colors.fillText else colors.text
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(if (filled) colors.fill else colors.surfaceStrong).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(arrow, color = ink, fontSize = 13.sp)
        Text(label, color = ink, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

private fun two(n: Int) = n.toString().padStart(2, '0')

/** The confirm step: the headline's best guess, or the publish date, corrected by the reader before anything is written. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarSheet(request: CalendarRequest, actions: FeedActions, colors: NewsColors, onClose: () -> Unit) {
    val zone = remember { TimeZone.currentSystemDefault() }
    val a = request.article
    val seen = remember(a) { parseSeenDate(a.seendate) ?: actions.host.now() }
    val guess = remember(a) { parseEventDate(a.title, seen, zone) }
    val start = remember(a) { Instant.fromEpochMilliseconds(guess?.ms ?: seen).toLocalDateTime(zone) }
    var date by remember(a) { mutableStateOf(start.date) }
    var allDay by remember(a) { mutableStateOf(guess?.allDay ?: true) }
    val time = rememberTimePickerState(start.hour, start.minute, is24Hour = true)
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }

    Sheet(FeedText.SHEET_TITLE, colors, onClose) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(a.title, color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(guess?.let { FeedText.SHEET_FOUND_LEAD + it.matched + FeedText.SHEET_FOUND_TAIL } ?: FeedText.SHEET_NOT_FOUND, color = colors.textSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(FeedText.DATE, "${date.year}-${two(date.month.number)}-${two(date.day)}", colors, Modifier.weight(1f)) { pickingDate = true }
                if (!allDay) Field(FeedText.TIME, "${two(time.hour)}:${two(time.minute)}", colors, Modifier.weight(1f)) { pickingTime = !pickingTime }
            }
            if (pickingTime && !allDay) TimePicker(time)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(allDay, { allDay = it })
                Text(FeedText.ALL_DAY, color = colors.textSecondary, fontSize = 13.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CardButton("×", FeedText.CANCEL, false, colors, Modifier.weight(1f), onClose)
                CardButton("✓", FeedText.ADD, true, colors, Modifier.weight(1f)) {
                    val (hour, minute) = if (allDay) 0 to 0 else time.hour to time.minute
                    val at = LocalDateTime(date.year, date.month, date.day, hour, minute).toInstant(zone).toEpochMilliseconds()
                    actions.addToCalendar(a, at, allDay) { request.then() }
                    onClose()
                }
            }
        }
    }
    if (pickingDate) {
        // the picker speaks UTC midnights
        val picker = rememberDatePickerState(LocalDateTime(date.year, date.month, date.day, 0, 0).toInstant(TimeZone.UTC).toEpochMilliseconds())
        val pick = {
            picker.selectedDateMillis?.let { date = Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date }
            pickingDate = false
        }
        DatePickerDialog(onDismissRequest = { pickingDate = false }, confirmButton = { Text(FeedText.ADD, Modifier.clickable { pick() }.padding(16.dp), color = Color.Unspecified) }) {
            DatePicker(picker)
        }
    }
}

@Composable
private fun Field(label: String, value: String, colors: NewsColors, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, colors.border, RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(10.dp)) {
        Text(label, color = colors.textMuted, fontSize = 11.sp)
        Text(value, color = colors.text, fontSize = 14.sp)
    }
}
