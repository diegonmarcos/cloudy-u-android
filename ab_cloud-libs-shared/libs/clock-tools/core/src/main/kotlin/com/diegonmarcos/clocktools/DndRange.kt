package com.diegonmarcos.clocktools

import java.time.Instant
import java.time.ZoneId

/**
 * #2056 a Do Not Disturb entry is a time RANGE, not an alarm: at its start ([Alarm.minuteOfDay], on its days) Do Not Disturb
 * turns on, at its end ([Alarm.dndEnd]) it turns off. A range is stored as an ON entry with an end; when its start fires, the
 * moment of its end is kept ([Alarm.dndOffAt]) and planned as its own wakeup ([KEY] + id), so a one-off range (which switches
 * off at its start, as every one-off entry does) and a range over midnight still end. An end equal to the start is a whole
 * day. #2054 entries (one time, ON or OFF) are migrated by [migrate]: an ON entry takes the matching OFF entry as its end (the
 * OFF entry becomes that end, nothing is lost), else [DEFAULT_END], which the owner can edit. An OFF entry with no ON entry to
 * pair with stays as it was (it still turns Do Not Disturb off at its time) until it is edited.
 */
object DndRange {
    /** The wakeup key of a range's end ("dndend:3"). */
    const val KEY = "dndend:"
    /** The end a migrated #2054 ON entry gets when no OFF entry matches it (07:00). */
    const val DEFAULT_END = 7 * 60
    /** A new range: 22:00 to 07:00, every day. */
    const val NEW_START = 22 * 60
    const val NEW_END = DEFAULT_END
    private const val DAY_MIN = 24 * 60

    fun key(id: Long): String = KEY + id

    /** Whether [a] is a range (an ON entry with an end). */
    fun isRange(a: Alarm): Boolean = a.dnd == DndAction.ON && a.dndEnd >= 0

    /** How long a range from [start] to [end] lasts, in minutes (over midnight when [end] is earlier; equal = a whole day). */
    fun minutes(start: Int, end: Int): Int = Math.floorMod(end - start, DAY_MIN).let { if (it == 0) DAY_MIN else it }

    /** The moment a range that started at [startAt] ends (wall-clock minutes in [zone], so a DST change keeps the end's time). */
    fun endAt(a: Alarm, startAt: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(startAt).atZone(zone).toLocalDateTime().plusMinutes(minutes(a.minuteOfDay, a.dndEnd).toLong()).atZone(zone).toInstant().toEpochMilli()

    /**
     * #2054 entries to ranges. Each ON entry without an end takes an OFF entry as its end: one on the same days first, else
     * any OFF entry left; that OFF entry is folded into the range (its time is the range's end, its title fills a blank one).
     * No OFF entry left: the end is [DEFAULT_END]. OFF entries no ON entry took are kept as they are. Ranges already stored
     * and ordinary alarms are untouched.
     */
    fun migrate(alarms: List<Alarm>): List<Alarm> {
        if (alarms.none { it.dnd == DndAction.ON && it.dndEnd < 0 }) return alarms
        val offs = alarms.filter { it.dnd == DndAction.OFF }.toMutableList()
        val ons = alarms.filter { it.dnd == DndAction.ON && it.dndEnd < 0 }
        val pairs = mutableMapOf<Long, Alarm>()
        // the same days first (every ON entry), then any OFF entry left, in the order they are stored
        for (sameDays in listOf(true, false)) for (on in ons) {
            if (on.id in pairs) continue
            val off = offs.firstOrNull { !sameDays || it.days == on.days } ?: continue
            offs.remove(off); pairs[on.id] = off
        }
        val folded = pairs.values.map { it.id }.toSet()
        return alarms.filter { it.id !in folded }.map { a ->
            if (a.dnd != DndAction.ON || a.dndEnd >= 0) a
            else pairs[a.id]?.let { off -> a.copy(dndEnd = off.minuteOfDay, label = a.label.ifBlank { off.label }) } ?: a.copy(dndEnd = DEFAULT_END)
        }
    }
}

/**
 * #2056 every alarm has a title: the editor's name field is required and starts as "Alarm 07:30" (the owner can change it); a
 * title left blank (an alarm stored before #2056) reads as that default on the row, the card, the ring screen and the report.
 * [prefix] is the localised word ("Alarm", "Alarma"; "DND" for a Do Not Disturb entry).
 */
object AlarmTitle {
    fun default(prefix: String, minuteOfDay: Int): String = prefix + " " + ClockLogic.timeText(minuteOfDay)

    /** [a]'s title, or the default for its time. */
    fun of(a: Alarm, prefix: String): String = a.label.trim().ifBlank { default(prefix, a.minuteOfDay) }

    /** Whether a typed title may be saved (blank may not). */
    fun valid(typed: String): Boolean = typed.isNotBlank()

    /**
     * The name field while the time wheels move: a title that is still the default of the time it was made for follows the
     * new time ("Alarm 07:30" -> "Alarm 08:00"); one the owner typed is kept.
     */
    fun follow(typed: String, prefix: String, oldMinute: Int, newMinute: Int): String =
        if (typed.isBlank() || typed == default(prefix, oldMinute)) default(prefix, newMinute) else typed
}
