package com.diegonmarcos.cloudnews

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.news.core.GdeltArticle
import com.diegonmarcos.superapp.news.core.SavedEvent
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** #2490 the Saved tab: the saved events' month calendar with its day list, then the saved articles, newest first. */
@Composable
fun SavedScreen(host: NewsHost, dark: Boolean, images: Boolean, modifier: Modifier = Modifier) {
    val colors = remember(dark) { NewsColors(dark) }
    val scope = rememberCoroutineScope()
    val zone = remember { TimeZone.currentSystemDefault() }
    val today = remember { dayOf(host.now(), zone) }
    var events by remember { mutableStateOf(emptyList<SavedEvent>()) }
    var articles by remember { mutableStateOf<List<GdeltArticle>?>(null) }
    var tone by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var year by remember { mutableStateOf(today.year) }
    var month by remember { mutableStateOf(today.month.number) }
    var selected by remember { mutableStateOf<LocalDate?>(null) }

    suspend fun load() {
        runCatching {
            tone = hasTone(host.call("sources"), host.call("activeSource"))
            articles = savedArticlesOf(host.call("saved"))
            events = savedEventsOf(host.call("savedEvents"))
        }.onSuccess { error = null }.onFailure { error = SavedText.LOAD_FAILED + it.message }
    }
    LaunchedEffect(host) { load() }

    val byDay = remember(events) { events.groupBy { dayOf(it.startUtcMillis, zone) } }
    val now = host.now()

    LazyColumn(modifier.fillMaxSize().background(colors.page), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 96.dp)) {
        item {
            Text(SavedText.TITLE, Modifier.padding(top = 18.dp, bottom = 12.dp), color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            error?.let { Text(it, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.errorBg).padding(12.dp), color = colors.errorText, fontSize = 13.sp) }
            Heading(SavedText.EVENTS, colors)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                MonthStep("‹", SavedText.PREVIOUS, colors) { if (month == 1) { month = 12; year-- } else month-- }
                Text("${SavedText.MONTHS[month - 1]} $year", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                MonthStep("›", SavedText.NEXT, colors) { if (month == 12) { month = 1; year++ } else month++ }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                SavedText.DOW.forEach { Text(it, Modifier.weight(1f), color = colors.textMuted, fontSize = 11.sp, textAlign = TextAlign.Center) }
            }
            calendarCells(year, month).chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    week.forEach { cell -> Day(cell, byDay[cell.date].orEmpty(), cell.date == today, cell.date == selected, colors, Modifier.weight(1f)) { selected = cell.date } }
                }
            }
            val day = selected
            val dayEvents = day?.let { byDay[it] }.orEmpty().sortedBy { it.startUtcMillis }
            if (day == null) Empty(SavedText.PICK_DAY, colors)
            else if (dayEvents.isEmpty()) Empty(SavedText.NO_EVENTS, colors)
            else {
                Text(dayHeading(day), Modifier.padding(top = 12.dp, bottom = 6.dp), color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                dayEvents.forEach { e ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(4.dp).height(34.dp).clip(RoundedCornerShape(2.dp)).background(Color(eventColor(e.color))))
                        Column(Modifier.weight(1f)) {
                            Text(e.title, color = colors.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(eventTime(e, zone) + if (e.location.isNotEmpty()) " · ${e.location}" else "", color = colors.textMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
            Heading(SavedText.ARTICLES, colors)
            if (articles?.isEmpty() == true) Empty(SavedText.NO_ARTICLES, colors)
        }
        items(articles.orEmpty()) { a ->
            ArticleRow(a, saved = true, showTone = tone || a.tone != null, images = images, now = now, colors = colors, host = host) {
                scope.launch {
                    runCatching {
                        val answer = bridgeAnswer(host.call("toggleSaved", a.toJsonElement().toString())) as? JsonObject
                        check((answer?.get("ok") as? JsonPrimitive)?.content != "false")
                    }.onSuccess { host.savedChanged(); load() }
                        .onFailure { error = SavedText.TOGGLE_FAILED + it.message?.let { why -> ": $why" }.orEmpty() }
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String, colors: NewsColors) {
    Text(text.uppercase(), Modifier.padding(top = 18.dp, bottom = 10.dp), color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Empty(text: String, colors: NewsColors) {
    Text(text, Modifier.fillMaxWidth().padding(vertical = 18.dp), color = colors.textMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
}

@Composable
private fun MonthStep(glyph: String, label: String, colors: NewsColors, onClick: () -> Unit) {
    Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Text(glyph, color = colors.text, fontSize = 22.sp)
    }
}

/** One calendar day, with up to four dots in the colours of its saved events. */
@Composable
private fun Day(cell: CalendarCell, events: List<SavedEvent>, today: Boolean, selected: Boolean, colors: NewsColors, modifier: Modifier, onClick: () -> Unit) {
    val ink = if (selected) colors.fillText else if (cell.inMonth) colors.text else colors.textMuted.copy(alpha = 0.4f)
    Column(
        modifier.height(40.dp).padding(2.dp).clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.fill else Color.Transparent)
            .border(1.5.dp, if (today) colors.textMuted else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text("${cell.date.day}", color = ink, fontSize = 12.sp, fontWeight = if (today) FontWeight.ExtraBold else FontWeight.Normal)
        if (events.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            events.take(4).forEach { Box(Modifier.size(5.dp).clip(CircleShape).background(Color(eventColor(it.color)))) }
        }
    }
}
