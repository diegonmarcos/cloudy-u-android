package com.diegonmarcos.cloudme

import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** One row of the Tasks page: an event or a task, on a day, filed under a subject. */
data class TaskItem(val title: String, val whenMs: Long, val allDay: Boolean, val isTask: Boolean, val subject: String, val detail: String, val percent: Int)

internal const val DAY_MS = 24L * 60L * 60L * 1000L

/**
 * The pure half of the Tasks page (ticket #1150): the cal engine's rows (CalEngineClient: events with `start`, tasks with
 * `due` and `projectId`) as [TaskItem]s, and the three views over them: a Day, a Subject and a Calendar month.
 * Every function takes the day it is about; days are those of the zone [FleetClock] holds (the device's, or the browser's).
 */
object TasksModel {
    const val NO_SUBJECT = "No subject"

    /** A week's first day, numbered as java.util.Calendar does (Sunday = 1). */
    const val MONDAY = 2

    fun items(events: JsonArray, todos: JsonArray): List<TaskItem> {
        val ev = events.filterIsInstance<JsonObject>().map {
            TaskItem(it.str("title").ifBlank { "(untitled)" }, it.str("start").toLongOrNull() ?: 0L, it.str("allDay").toBoolean(), false,
                NO_SUBJECT, it.str("location"), -1)
        }
        val open = todos.filterIsInstance<JsonObject>()
            .filter { it.str("status") != "COMPLETED" && it.str("status") != "CANCELLED" }
            .map { t ->
                TaskItem(t.str("summary").ifBlank { "(untitled)" }, due(t) ?: 0L, true, true,
                    t.str("projectId").ifBlank { NO_SUBJECT }, t.str("description").lineSequence().firstOrNull().orEmpty(),
                    t.str("percentComplete").toIntOrNull() ?: -1)
            }
        return (ev + open).sortedWith(compareBy({ it.whenMs == 0L }, { it.whenMs }, { it.title }))
    }

    /** The rows of one subject: every event (the engine gives events no collection) and the tasks filed under [subject] (case-insensitive); blank keeps everything. */
    fun forSubject(items: List<TaskItem>, subject: String): List<TaskItem> =
        if (subject.isBlank()) items else items.filter { !it.isTask || it.subject.equals(subject.trim(), ignoreCase = true) }

    /** The engine's `due` is epoch millis as a string, "" when unset. */
    internal fun due(t: JsonObject): Long? = t.str("due").toLongOrNull()

    private fun local(ms: Long): Long = ms + FleetClock.offsetMs(ms)

    /**
     * The instant of the wall-clock millis [local], resolved as java.util.Calendar resolves set fields: a wall time skipped by a
     * daylight-saving change moves forward, a repeated one is the later of the two.
     */
    private fun instant(local: Long): Long {
        val both = listOf(local - FleetClock.offsetMs(local - DAY_MS), local - FleetClock.offsetMs(local + DAY_MS))
        return both.filter { local(it) == local }.ifEmpty { both }.max()
    }

    internal fun date(ms: Long): FleetDate = FleetDate.ofEpochDay(local(ms).floorDiv(DAY_MS))

    fun startOfDay(ms: Long): Long = instant(date(ms).toEpochDay * DAY_MS)

    /** The same wall time [days] later, as Calendar.add counts days: the offset of [ms] first, the new one only while it stays on that day. */
    fun addDays(ms: Long, days: Int): Long {
        val wanted = local(ms) + days * DAY_MS
        val kept = wanted - FleetClock.offsetMs(ms)
        val moved = wanted - FleetClock.offsetMs(kept)
        return if (moved != kept && local(moved).floorDiv(DAY_MS) == wanted.floorDiv(DAY_MS)) moved else kept
    }

    /** The first day of the month [n] months from [ms]'s, at the same time of day. */
    fun addMonths(ms: Long, n: Int): Long =
        instant(date(ms).withDayOfMonth(1).plusMonths(n.toLong()).toEpochDay * DAY_MS + local(ms).mod(DAY_MS))

    /** Day view: what falls on [day]; tasks with no due date and overdue tasks are shown on [today]. */
    fun day(items: List<TaskItem>, day: Long, today: Long): List<TaskItem> {
        val from = startOfDay(day)
        val to = addDays(from, 1)
        return items.filter { i ->
            when {
                i.isTask && i.whenMs == 0L -> startOfDay(day) == startOfDay(today)
                i.isTask && i.whenMs < startOfDay(today) -> startOfDay(day) == startOfDay(today)
                else -> i.whenMs in from until to
            }
        }
    }

    /** Subject view: open tasks grouped by subject (the engine's collection), subjects in name order, "No subject" last. */
    fun bySubject(items: List<TaskItem>): List<Pair<String, List<TaskItem>>> =
        items.filter { it.isTask }.groupBy { it.subject }.toList()
            .sortedWith(compareBy({ it.first == NO_SUBJECT }, { it.first.lowercase() }))

    /** Calendar view: the days of the month of [month] (a cell is the start of that day, null = padding before the 1st) and which of them have items. */
    fun month(items: List<TaskItem>, month: Long, firstDayOfWeek: Int = MONDAY): List<Pair<Long?, Boolean>> {
        val first = date(month).withDayOfMonth(1)
        val weekday = first.dayOfWeek.value % 7 + 1
        val lead = (weekday - firstDayOfWeek + 7) % 7
        val days = (first.plusMonths(1).toEpochDay - first.toEpochDay).toInt()
        val busy = items.filter { !(it.isTask && it.whenMs == 0L) }.map { startOfDay(it.whenMs) }.toSet()
        val cells = MutableList<Pair<Long?, Boolean>>(lead) { null to false }
        for (d in 0 until days) {
            val start = instant((first.toEpochDay + d) * DAY_MS)
            cells += start to (start in busy)
        }
        return cells
    }
}
