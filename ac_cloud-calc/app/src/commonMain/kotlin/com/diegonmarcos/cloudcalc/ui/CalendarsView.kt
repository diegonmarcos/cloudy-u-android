package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudcalc.DateForms
import com.diegonmarcos.cloudcalc.calcChinese
import com.diegonmarcos.cloudcalc.tools.Calendars
import kotlinx.datetime.LocalDate

object CalendarTags {
    const val CALENDARS = "tools_calendars"
    fun calendar(id: String) = "tools_calendar_$id"
}

// ── Time & Date ▸ Calendars ─────────────────────────────────────────────────────────────────

@Composable
internal fun CalendarsView() {
    var text by rememberSaveable { mutableStateOf(DateForms.today().toString()) }
    val date = runCatching { LocalDate.parse(text.trim()) }.getOrNull()
    val entries = remember(date) { date?.let { Calendars.all(it, calcChinese(it)) }.orEmpty() }
    LazyColumn(Modifier.fillMaxSize().probed(CalendarTags.CALENDARS), contentPadding = PaddingValues(CalcMetrics.gutter)) {
        item {
            DateField(
                label = "Date", text = text, onText = { text = it }, tag = CalcTags.INPUT + "_calendar",
                rangeEnd = null, onEndText = {}, endTag = "", open = false, calendar = { false to null },
            )
            if (date == null) Text("Not a date: use YYYY-MM-DD", color = MaterialTheme.colorScheme.error)
        }
        items(entries, key = { it.id }) { e ->
            Column(Modifier.fillMaxWidth().padding(vertical = CalcMetrics.small).probed(CalendarTags.calendar(e.id))) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(e.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                Text(e.value, style = MaterialTheme.typography.bodyLarge)
                Text(e.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
        }
    }
}
