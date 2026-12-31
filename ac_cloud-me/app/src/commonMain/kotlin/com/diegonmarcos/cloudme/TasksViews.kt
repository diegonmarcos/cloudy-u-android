package com.diegonmarcos.cloudme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.FleetClock

/** The three views of the Tasks page. */
enum class TasksView(val label: String) { DAY("Day"), SUBJECT("Subject"), CALENDAR("Calendar") }

object TasksTags {
    fun view(v: TasksView) = "me:tasks:view:${v.name.lowercase()}"
    const val EMPTY = "me:tasks:empty"
    fun row(title: String) = "me:tasks:row:$title"
    const val MONTH = "me:tasks:month"
}

/** The date texts of the Tasks and Agenda pages: "EEE d MMM", "MMMM yyyy" and "HH:mm". */
internal enum class DateText { DAY, MONTH, TIME }

/** In the device's language on the phone; in English in the browser. */
internal expect fun localDateText(atMs: Long, text: DateText): String

/** The three views over [items]; [notice] says why they could not be read, and [nothing] then replaces the empty-view lines. */
@Composable
fun TasksContent(
    items: List<TaskItem>, notice: String?, modifier: Modifier = Modifier, today: Long = FleetClock.nowMs(), openTarget: String = "",
    openLabel: String = "", nothing: String? = null,
) {
    val onTarget = LocalMeTarget.current
    var view by rememberSaveable { mutableStateOf(TasksView.DAY) }
    var day by remember { mutableLongStateOf(TasksModel.startOfDay(today)) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 28.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (v in TasksView.entries) {
                val on = v == view
                Text(v.label, Modifier.weight(1f).clip(RoundedCornerShape(50))
                    .background((if (on) MeColors.surfaceHigh else MeColors.surface))
                    .clickable { view = v }.padding(vertical = 8.dp).testTag(TasksTags.view(v)),
                    color = (if (on) MeColors.primary else MeColors.textDim), fontSize = 13.sp, textAlign = TextAlign.Center)
            }
        }
        // Cloud Me reads the engine; writing an event or a task is Cloud Tasks' job (it owns the CalDAV account).
        if (openTarget.isNotBlank()) Text(openLabel, Modifier.padding(top = 10.dp).clickable { onTarget(openTarget) }.padding(vertical = 6.dp),
            color = MeColors.primary, fontSize = 13.sp)
        if (notice != null) TasksDim(notice)
        when (view) {
            TasksView.DAY -> DayView(items, day, today, nothing) { day = it }
            TasksView.SUBJECT -> SubjectView(items, nothing)
            TasksView.CALENDAR -> CalendarView(items, day, today, nothing) { day = it }
        }
    }
}

@Composable
private fun DayView(items: List<TaskItem>, day: Long, today: Long, nothing: String?, onDay: (Long) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("<", Modifier.clickable { onDay(TasksModel.addDays(day, -1)) }.padding(8.dp), color = MeColors.primary, fontSize = 18.sp)
        Text(localDateText(day, DateText.DAY), Modifier.weight(1f), color = MeColors.text, fontSize = 16.sp,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(">", Modifier.clickable { onDay(TasksModel.addDays(day, 1)) }.padding(8.dp), color = MeColors.primary, fontSize = 18.sp)
    }
    Rows(TasksModel.day(items, day, today), nothing ?: "Nothing on this day")
}

@Composable
private fun SubjectView(items: List<TaskItem>, nothing: String?) {
    val groups = TasksModel.bySubject(items)
    if (groups.isEmpty()) Empty(nothing ?: "No open tasks")
    for ((subject, rows) in groups) {
        Text(subject, Modifier.padding(top = 16.dp, bottom = 2.dp), color = MeColors.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        rows.forEach { ItemRow(it) }
    }
}

@Composable
private fun CalendarView(items: List<TaskItem>, day: Long, today: Long, nothing: String?, onDay: (Long) -> Unit) {
    var month by remember { mutableLongStateOf(day) }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("<", Modifier.clickable { month = TasksModel.addMonths(month, -1) }.padding(8.dp), color = MeColors.primary, fontSize = 18.sp)
        Text(localDateText(month, DateText.MONTH), Modifier.weight(1f), color = MeColors.text, fontSize = 16.sp,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(">", Modifier.clickable { month = TasksModel.addMonths(month, 1) }.padding(8.dp), color = MeColors.primary, fontSize = 18.sp)
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).testTag(TasksTags.MONTH)) {
        TasksModel.month(items, month).chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                for (i in 0 until 7) {
                    val cell = week.getOrNull(i)
                    val start = cell?.first
                    Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp).clip(CircleShape)
                        .background(if (start != null && start == day) MeColors.surfaceHigh else Color.Transparent)
                        .then(if (start != null) Modifier.clickable { onDay(start) } else Modifier),
                        contentAlignment = Alignment.Center) {
                        if (start != null) {
                            Text(TasksModel.date(start).dayOfMonth.toString(), color = (if (start == TasksModel.startOfDay(today)) MeColors.primary else MeColors.text), fontSize = 13.sp)
                            if (cell?.second == true) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp).size(5.dp).clip(CircleShape).background(MeColors.primary))
                        }
                    }
                }
            }
        }
    }
    Text(localDateText(day, DateText.DAY), Modifier.padding(top = 14.dp), color = MeColors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    Rows(TasksModel.day(items, day, today), nothing ?: "Nothing on this day")
}

@Composable
private fun Rows(rows: List<TaskItem>, empty: String) {
    if (rows.isEmpty()) Empty(empty) else rows.forEach { ItemRow(it) }
}

@Composable
private fun ItemRow(i: TaskItem) {
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(shape).background(MeColors.surface)
        .border(1.dp, MeColors.outline, shape).padding(horizontal = 14.dp, vertical = 12.dp).testTag(TasksTags.row(i.title))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(i.title, Modifier.weight(1f), color = MeColors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            val trailing = when { i.isTask -> "task"; i.allDay -> "all day"; else -> localDateText(i.whenMs, DateText.TIME) }
            Text(trailing, color = MeColors.textDim, fontSize = 12.sp)
        }
        if (i.detail.isNotBlank()) Text(i.detail, color = MeColors.textDim, fontSize = 13.sp, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
        if (i.percent > 0) Text("${i.percent}% done", color = MeColors.primary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun Empty(text: String) = Text(text, Modifier.padding(top = 14.dp).testTag(TasksTags.EMPTY), color = MeColors.textDim, fontSize = 13.sp)

@Composable
private fun TasksDim(text: String) = Text(text, Modifier.padding(top = 10.dp), color = MeColors.textDim, fontSize = 13.sp)
