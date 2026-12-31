package com.diegonmarcos.cloudme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.FleetClock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

// ── events ───────────────────────────────────────────────────────

@Composable
internal fun AgendaEvents(events: JsonArray) {
    if (events.isEmpty()) {
        AgendaNotice("No events yet",
            "Agenda renders from the calendar engine's cache, never from the network, so the " +
            "tab opens instantly. On a fresh install that cache is empty until the engine has " +
            "fetched its subscriptions once — that first fetch is running now if this is the " +
            "first time you have opened the tab.")
        return
    }

    var lastDay = ""
    for (e in events.filterIsInstance<JsonObject>()) {
        val start = e.str("start").toLongOrNull() ?: 0L
        // One heading per day rather than a date on every row: a day with
        // four events reads as a block, which is what an agenda is for.
        val day = localDateText(start, DateText.DAY)
        if (day != lastDay) { AgendaHeading(day); lastDay = day }
        AgendaRow(
            title = e.str("title").ifBlank { "(untitled)" },
            detail = e.str("location"),
            trailing = if (e.str("allDay").toBoolean()) "all day" else localDateText(start, DateText.TIME),
            accent = Color(0xFF7E57C2),
        )
    }
}

// ── todos ────────────────────────────────────────────────────────

@Composable
internal fun AgendaTodos(todos: JsonArray, nowMs: Long = FleetClock.nowMs()) {
    // COMPLETED and CANCELLED are history; an open list that shows them is
    // a list you stop reading.
    val open = todos.filterIsInstance<JsonObject>()
        .filter { it.str("status") != "COMPLETED" && it.str("status") != "CANCELLED" }
        .sortedWith(compareBy({ TasksModel.due(it) ?: Long.MAX_VALUE }, { it.str("summary") }))

    if (open.isEmpty()) {
        AgendaNotice("No open tasks",
            "Tasks are the CalDAV VTODOs the calendar engine mirrors locally. Buro paperwork and health " +
            "follow-ups both land here as long as they are filed in the same account — the " +
            "split the user asked for is a category on the task, not a second list.")
        return
    }

    val overdue = open.filter { (TasksModel.due(it) ?: Long.MAX_VALUE) < nowMs }
    if (overdue.isNotEmpty()) {
        AgendaHeading("Overdue")
        overdue.forEach { TodoRow(it, Color(0xFFEF5350)) }
    }
    val rest = open - overdue.toSet()
    if (rest.isNotEmpty()) {
        AgendaHeading("Open")
        rest.forEach { TodoRow(it, Color(0xFF26A69A)) }
    }
}

@Composable
private fun TodoRow(t: JsonObject, accent: Color) = AgendaRow(
    title = t.str("summary").ifBlank { "(untitled)" },
    detail = t.str("description").lineSequence().firstOrNull().orEmpty(),
    trailing = TasksModel.due(t)?.let { localDateText(it, DateText.DAY) } ?: "",
    accent = accent,
    progress = t.str("percentComplete").toIntOrNull()?.takeIf { it >= 0 },
)

// ── composables ──────────────────────────────────────────────────

@Composable
private fun AgendaRow(title: String, detail: String, trailing: String, accent: Color, progress: Int? = null) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(shape).background(MeColors.surface)
            .border(1.dp, MeColors.outline, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(end = 10.dp).size(10.dp).clip(CircleShape).background(accent))
            Text(title, color = MeColors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            if (trailing.isNotBlank()) Text(trailing, color = MeColors.textDim, fontSize = 12.sp)
        }
        if (detail.isNotBlank()) {
            Text(detail, color = MeColors.textDim, fontSize = 13.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
        }
        if (progress != null && progress > 0) {
            Text("$progress% done", color = accent, fontSize = 12.sp, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
        }
    }
}

@Composable
private fun AgendaHeading(text: String) = Text(
    text, color = MeColors.text, fontSize = 16.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.padding(top = 16.dp, bottom = 2.dp),
)

@Composable
internal fun AgendaNotice(title: String, body: String) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(shape).background(MeColors.surface)
            .border(1.dp, MeColors.outline, shape).padding(14.dp),
    ) {
        Text(title, color = MeColors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(body, color = MeColors.textDim, fontSize = 13.sp, lineHeight = 19.sp,
            modifier = Modifier.padding(top = 6.dp))
    }
}
