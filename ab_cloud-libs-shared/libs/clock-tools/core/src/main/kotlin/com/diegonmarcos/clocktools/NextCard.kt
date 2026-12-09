package com.diegonmarcos.clocktools

import java.time.Instant
import java.time.ZoneId

/**
 * #2055 the persistent next-alarm card, as pure rules. While at least one alarm or Do Not Disturb entry is switched on, a quiet
 * card sits in the notification centre with the soonest of them: its title, its time and day, how it rings (Sound, Vibration,
 * Hybrid) or what it does (Do Not Disturb on / off), and the time left (the card's header counts down to [Next.at]). Its
 * buttons are Skip next ([skip]) and Open alarms. The bedtime reminder is not an alarm here (it never rings). With nothing on,
 * the card is removed. Its channel is its own, low importance and silent, never the ringing channel ([CHANNEL] vs
 * AlarmAlert.CHANNEL), so it never pops up or sounds.
 */
object NextCard {
    /** The card's channel: low importance, no sound, no vibration, no badge. */
    const val CHANNEL = "clock_next"
    const val TAG = "clock_next"
    const val ID = 770
    /** The card's Skip next button (ClockEngine.control). */
    const val OP_SKIP = "skip_next"
    /**
     * #2060 the card's delete intent (ClockEngine.control). Since Android 14 an ongoing card (setOngoing, FLAG_ONGOING_EVENT)
     * can be swiped away by the user on every app, a foreground service's card included (only a locked screen and Clear all
     * keep it); a swipe sends this, and the card is posted again while [restores] holds.
     */
    const val OP_REPOST = "next_repost"

    /** #2060 why the card was put back without a Clock write. */
    enum class Restore(val id: String) {
        /** swiped away (its delete intent) */
        DISMISSED("dismissed"),
        /** a new process found it missing: a force-stop, an app update or a system kill removed it */
        PROCESS_START("process_start");

        companion object { fun of(id: String): Restore? = values().firstOrNull { it.id == id } }
    }

    /** #2060 a put-back shows the card only while a Clock write would ([shown] and [of]); with nothing on it stays gone. */
    fun restores(d: ClockData, now: Long, zone: ZoneId): Boolean = shown(d) && of(d, now, zone) != null

    /**
     * #2060 the card's persistence record, kept in the Clock's store and shown on the Alarms page: how often a swipe
     * ([dismissed]) and a new process ([restarts]) found it gone and put it back, and the last time and reason.
     */
    data class Guard(val dismissed: Int = 0, val restarts: Int = 0, val lastAt: Long = 0, val lastReason: String = "") {
        fun after(r: Restore, now: Long): Guard = when (r) {
            Restore.DISMISSED -> copy(dismissed = dismissed + 1, lastAt = now, lastReason = r.id)
            Restore.PROCESS_START -> copy(restarts = restarts + 1, lastAt = now, lastReason = r.id)
        }

        fun encode(): String = org.json.JSONObject().put("dismissed", dismissed).put("restarts", restarts)
            .put("last_at", lastAt).put("last_reason", lastReason).toString()

        companion object {
            fun decode(s: String?): Guard = runCatching {
                val o = org.json.JSONObject(s ?: return Guard())
                Guard(o.optInt("dismissed"), o.optInt("restarts"), o.optLong("last_at"), o.optString("last_reason"))
            }.getOrDefault(Guard())
        }
    }

    /** An entry the card counts: switched on, and an alarm that rings or a Do Not Disturb entry. */
    fun counts(a: Alarm): Boolean = a.enabled && (a.rings || a.dnd != DndAction.NONE)

    /** Whether the card is shown at all. */
    fun shown(d: ClockData): Boolean = d.alarms.any { counts(it) } || d.alarms.any { it.dndOffAt > 0 }

    /** What the card says. [kind] is the alarm's mode id, or "dnd_on" / "dnd_off" for a Do Not Disturb entry. */
    data class Next(
        val id: Long,
        val title: String,
        val at: Long,
        val minuteOfDay: Int,
        val epochDay: Long,
        val kind: String,
        val leftMs: Long,
    )

    const val KIND_DND_ON = "dnd_on"
    const val KIND_DND_OFF = "dnd_off"

    fun kind(a: Alarm): String = when (a.dnd) {
        DndAction.ON -> KIND_DND_ON
        DndAction.OFF -> KIND_DND_OFF
        DndAction.NONE -> a.mode.id
    }

    /** #2056 when [a] next acts: its next start, or the end of its running Do Not Disturb range when that comes first. */
    fun moment(a: Alarm, now: Long, zone: ZoneId): Long? {
        val start = if (counts(a)) ClockLogic.alarmAt(a, now, zone) else null
        val end = a.dndOffAt.takeIf { it > now }
        return listOfNotNull(start, end).minOrNull()
    }

    /** #2056 what [a] does at [at]: a running range's end turns Do Not Disturb off; else [kind]. */
    fun kindAt(a: Alarm, at: Long): String = if (a.dndOffAt > 0 && at == a.dndOffAt) KIND_DND_OFF else kind(a)

    /** The soonest counted entry at [now] (ties: the lower id), or null when none is on. */
    fun of(d: ClockData, now: Long, zone: ZoneId): Next? =
        d.alarms.filter { counts(it) || it.dndOffAt > now }
            .mapNotNull { a -> moment(a, now, zone)?.let { a to it } }
            .minWithOrNull(compareBy<Pair<Alarm, Long>>({ it.second }, { it.first.id }))
            ?.let { (a, at) ->
                val z = Instant.ofEpochMilli(at).atZone(zone)
                Next(a.id, a.label, at, z.hour * 60 + z.minute, z.toLocalDate().toEpochDay(), kindAt(a, at), (at - now).coerceAtLeast(0))
            }

    /** How far [n]'s day is from today at [now]: 0 today, 1 tomorrow, more a later day (the card writes its weekday and date). */
    fun dayOffset(n: Next, now: Long, zone: ZoneId): Long = n.epochDay - Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()

    /**
     * Skip next: entry [id]'s next ring (or action) does not happen; the one after does. A pending snooze is that next ring,
     * so it is dropped; a one-off entry has no "one after", so it switches off; a repeating one remembers the skipped moment
     * ([Alarm.skipUntil]) and [ClockLogic.alarmAt] looks past it. Pressed again, it skips the one after too.
     */
    fun skip(d: ClockData, id: Long, now: Long, zone: ZoneId): ClockData = d.copy(alarms = d.alarms.map { a ->
        when {
            a.id != id || !a.enabled -> a
            a.snoozedUntil > now -> a.copy(snoozedUntil = 0, snoozeCount = 0)
            a.days and ClockLogic.ALL_DAYS == 0 -> a.copy(enabled = false, skipUntil = 0)
            else -> a.copy(skipUntil = ClockLogic.alarmAt(a, now, zone) ?: 0)
        }
    })
}
