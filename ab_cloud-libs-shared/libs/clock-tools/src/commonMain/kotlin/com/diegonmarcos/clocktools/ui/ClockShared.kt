package com.diegonmarcos.clocktools.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.diegonmarcos.clocktools.ClockLogic
import com.diegonmarcos.clocktools.localAt
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone

/* #2490 what the World clock page shares with the other Clock screens, on the phone and in the browser. */

/** The dimensions the clock screens use (Cloud Calc's CalcMetrics values, #768). */
internal object ClockMetrics {
    val small: Dp = 4.dp
    val gap: Dp = 8.dp
    val gutter: Dp = 12.dp
    val plotHeight: Dp = 280.dp
    val dayBar: Dp = 14.dp
}

/** Test tags of the Clock screens. */
object ClockTags {
    const val WORLD = "clock_world"
    const val ALARMS = "clock_alarms"
    const val ADD_ALARM = "clock_add_alarm"
    const val SAVE = "clock_save"
    // #1970 the alarm editor sheet
    const val ALARM_EDITOR = "clock_alarm_editor"
    const val ALARM_HOUR = "clock_alarm_hour"
    const val ALARM_MINUTE = "clock_alarm_minute"
    const val ALARM_DATE = "clock_alarm_date"
    const val ALARM_NAME = "clock_alarm_name"
    const val ROW_SOUND = "clock_row_sound"
    const val ROW_VIBRATION = "clock_row_vibration"
    const val ROW_SNOOZE = "clock_row_snooze"
    const val ROW_GROUP = "clock_row_group"
    const val ROW_CALENDAR = "clock_row_calendar"
    // #2036 the ring's grants and the per-alarm full-screen switch
    const val ROW_FULL_SCREEN = "clock_row_full_screen"
    const val BANNER_NOTIFICATIONS = "clock_banner_notifications"
    const val BANNER_CHANNEL = "clock_banner_channel"
    const val BANNER_FULL_SCREEN = "clock_banner_full_screen"
    const val ALERT_STATUS = "clock_alert_status"
    /** #2036 (reopened) the last ring's report on the Alarms page, and its failed-step line. */
    const val RING_REPORT = "clock_ring_report"
    /** #2060 the next-alarm card's state and put-back record on the Alarms page. */
    const val NEXT_GUARD = "clock_next_guard"
    const val RING_REPORT_STEP = "clock_ring_report_step"
    const val FULL_SCREEN_ASK = "clock_full_screen_ask"
    const val FULL_SCREEN_ALLOW = "clock_full_screen_allow"
    const val BACKGROUND_PREVIEW = "clock_background_preview"
    const val CANCEL = "clock_cancel"
    // #2054 the ring mode, the fade-in's maximum, Do Not Disturb entries, the alarm rows
    const val ROW_MODE = "clock_row_mode"
    const val ROW_VOLUME = "clock_row_volume"
    const val ROW_DND = "clock_row_dnd"
    const val VOLUME_SLIDER = "clock_volume_slider"
    const val DND_ACCESS = "clock_dnd_access"
    const val DND_ALLOW = "clock_dnd_allow"
    // #2056 the links to Configs > Perms, the Turn screen on status, the required title, the mode switch rows, the DND range editor
    const val DND_PERMS_LINK = "clock_dnd_perms_link"
    const val BANNER_TURN_SCREEN_ON = "clock_banner_turn_screen_on"
    const val ALARM_NAME_ERROR = "clock_alarm_name_error"
    fun modeRow(id: String) = "clock_mode_row:$id"
    fun alarmTitle(id: Long) = "clock_alarm_title:$id"
    fun alarmTime(id: Long) = "clock_alarm_time:$id"
    const val DND_EDITOR = "clock_dnd_editor"
    const val DND_RANGE = "clock_dnd_range"
    const val DND_RANGE_SUMMARY = "clock_dnd_range_summary"
    const val DND_START_HOUR = "clock_dnd_start_hour"
    const val DND_START_MINUTE = "clock_dnd_start_minute"
    const val DND_END_HOUR = "clock_dnd_end_hour"
    const val DND_END_MINUTE = "clock_dnd_end_minute"
    const val DND_NAME = "clock_dnd_name"
    const val DND_NAME_ERROR = "clock_dnd_name_error"
    const val DND_ENABLED = "clock_dnd_enabled"
    const val DND_EDITOR_PERMS = "clock_dnd_editor_perms"
    const val DND_DELETE = "clock_dnd_delete"
    const val DND_SAVE = "clock_dnd_save"
    const val DND_CANCEL = "clock_dnd_cancel"
    fun dndDay(name: String) = "clock_dnd_day:$name"
    const val ADD_DND = "clock_add_dnd"
    fun mode(id: String) = "clock_mode:$id"
    fun dnd(id: String) = "clock_dnd:$id"
    fun alarmRow(id: Long) = "clock_alarm_row:$id"
    fun alarmDetail(id: Long) = "clock_alarm_detail:$id"
    const val DELETE_ALARM = "clock_delete_alarm"
    fun day(name: String) = "clock_day:$name"
    fun background(id: String) = "clock_background:$id"
    fun group(name: String) = "clock_group:$name"
    // #1970 timer wheels and presets, stopwatch dial, interval / bedtime wheels, Pomodoro
    const val WHEEL_H = "clock_wheel_h"
    const val WHEEL_M = "clock_wheel_m"
    const val WHEEL_S = "clock_wheel_s"
    const val PRESET_EDIT = "clock_preset_edit"
    fun preset(i: Int) = "clock_preset:$i"
    const val STOPWATCH_DIAL = "clock_stopwatch_dial"
    const val LAPS = "clock_laps"
    const val SHARE_LAPS = "clock_share_laps"
    const val LAP = "clock_lap"
    const val RESET = "clock_reset"
    const val TOGGLE = "clock_toggle"
    const val INTERVAL_RING = "clock_interval_ring"
    const val INTERVAL_WORK = "clock_interval_work"
    const val INTERVAL_REST = "clock_interval_rest"
    const val INTERVAL_ROUNDS = "clock_interval_rounds"
    const val INTERVAL_START = "clock_interval_start"
    const val SLEEP_RING = "clock_sleep_ring"
    const val BEDTIME_SWITCH = "clock_bedtime_switch"
    const val BEDTIME_HOUR = "clock_bedtime_hour"
    const val BEDTIME_MINUTE = "clock_bedtime_minute"
    const val WORLD_DIAL = "clock_world_dial"
    const val POMODORO = "clock_pomodoro"
    const val POMODORO_RING = "clock_pomodoro_ring"
    const val POMODORO_COUNTS = "clock_pomodoro_counts"
    const val POMODORO_TOGGLE = "clock_pomodoro_toggle"
    const val POMODORO_SKIP = "clock_pomodoro_skip"
    const val POMODORO_RESET = "clock_pomodoro_reset"
    const val POMODORO_WORK = "clock_pomodoro_work"
    const val POMODORO_SHORT = "clock_pomodoro_short"
    const val POMODORO_LONG = "clock_pomodoro_long"
    const val POMODORO_AUTO = "clock_pomodoro_auto"
    const val TIMERS = "clock_timers"
    const val START_TIMER = "clock_start_timer"
    const val STOPWATCH = "clock_stopwatch"
    const val INTERVAL = "clock_interval"
    const val BEDTIME = "clock_bedtime"
    // #1667 the converter, the default city and the day bars
    const val REF_NOW = "clock_ref_now"
    const val REF_DATE = "clock_ref_date"
    const val REF_TIME = "clock_ref_time"
    const val TABLE = "clock_table"
    const val ADD_CITY = "clock_add_city"
    const val EDIT_DEFAULT = "clock_edit_default"
    fun row(zone: String) = "clock_row:$zone"
    fun bar(zone: String) = "clock_day_bar:$zone"
    fun setDefault(zone: String) = "clock_set_default:$zone"
    // #1668 the full clock page and its tabs
    const val FULL = "clock_full"
    fun tab(id: String) = "clock_tab:$id"
}

/** The value [load] returns, null until it does (retried every few seconds: a runtime dataset may not be there yet). */
@Composable
internal fun <T : Any> rememberLoaded(key: Any, load: suspend () -> T?): T? {
    var value by remember(key) { mutableStateOf<T?>(null) }
    LaunchedEffect(key) {
        while (value == null) {
            value = runCatching { load() }.getOrNull()
            if (value == null) delay(3_000)
        }
    }
    return value
}

/** "13:05" */
internal fun hhmmText(t: LocalDateTime): String = ClockLogic.timeText(t.hour * 60 + t.minute)

/** "13:05:09" */
internal fun hhmmssText(t: LocalDateTime): String = hhmmText(t) + ":" + t.second.toString().padStart(2, '0')

/** "Fri 2 Oct" (English day and month names). */
internal fun dayText(t: LocalDateTime): String = short(t.dayOfWeek.name) + " " + t.date.day + " " + short(t.month.name)

private fun short(name: String): String = name.take(3).lowercase().replaceFirstChar { it.uppercase() }

/** An analog dial of [zone]'s time at [now]: 12 hour marks, hour, minute and second hands. */
@Composable
fun AnalogDial(now: Long, zone: TimeZone, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val t = localAt(now, zone)
    Canvas(modifier.aspectRatio(1f)) {
        val r = min(size.width, size.height) / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        drawCircle(scheme.surfaceVariant, r, c)
        for (i in 0 until 12) {
            val a = i / 12.0 * 2 * PI
            drawLine(scheme.onSurfaceVariant, Offset(c.x + (r * 0.8f * sin(a)).toFloat(), c.y - (r * 0.8f * cos(a)).toFloat()),
                Offset(c.x + (r * 0.92f * sin(a)).toFloat(), c.y - (r * 0.92f * cos(a)).toFloat()), strokeWidth = if (i % 3 == 0) 5f else 2.5f)
        }
        fun hand(turns: Double, len: Float, w: Float, col: Color) {
            val a = turns * 2 * PI
            drawLine(col, c, Offset(c.x + (r * len * sin(a)).toFloat(), c.y - (r * len * cos(a)).toFloat()), strokeWidth = w, cap = StrokeCap.Round)
        }
        hand((t.hour % 12 + t.minute / 60.0) / 12.0, 0.5f, 9f, scheme.onSurface)
        hand((t.minute + t.second / 60.0) / 60.0, 0.75f, 6f, scheme.onSurface)
        hand(t.second / 60.0, 0.85f, 2.5f, scheme.primary)
        drawCircle(scheme.primary, 7f, c)
    }
}
