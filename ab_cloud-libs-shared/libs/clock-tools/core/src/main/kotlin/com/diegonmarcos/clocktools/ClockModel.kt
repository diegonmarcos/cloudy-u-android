package com.diegonmarcos.clocktools

import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything the Clock section holds, as plain values. Times are wall-clock epoch milliseconds
 * (System.currentTimeMillis), the clock AlarmManager's RTC_WAKEUP alarms run on, so a value read
 * back after process death or a reboot still means the same instant.
 * ponytail: wall clock, so a manual clock change shifts a running timer; elapsedRealtime would
 * not, but it restarts at zero on every boot and a timer must outlive one.
 */
data class Alarm(
    val id: Long,
    val minuteOfDay: Int,
    /** Bit 0 = Monday … bit 6 = Sunday ([ClockLogic.dayBit]); 0 rings once and then switches off. */
    val days: Int = 0,
    val enabled: Boolean = true,
    val label: String = "",
    val vibrate: Boolean = true,
    /** A ringtone URI; "" is the system alarm sound, [SILENT] none. */
    val sound: String = "",
    val snoozeMinutes: Int = 10,
    /** A reminder (bedtime): it posts a notification and never rings. */
    val quiet: Boolean = false,
    val snoozedUntil: Long = 0,
    // #1970 the alarm editor's sheet
    /** Snooze switched off: a ring has Dismiss only. */
    val snoozeOn: Boolean = true,
    /** How many snoozes a ring allows; 0 is unlimited (every alarm stored before #1970). */
    val snoozeTimes: Int = 0,
    /** Snoozes used since the last dismiss. */
    val snoozeCount: Int = 0,
    /** The vibration pattern's id ([ClockDesign.VIBRATIONS]). */
    val vibration: String = ClockDesign.VIBRATION_DEFAULT,
    /** The alarm group; "" is Unassigned. */
    val group: String = "",
    /** The ring screen's background ([ClockDesign.BACKGROUNDS]). */
    val background: String = ClockDesign.BACKGROUND_DEFAULT,
    /** A one-off alarm on this date (epoch day); -1 is the next time it comes round. Only with [days] 0. */
    val date: Long = -1,
    /** "Add to calendar": the alarm and its repeats are an event in the device calendar ([ClockCalendar]). */
    val calendar: Boolean = false,
    /** The calendar event this alarm wrote; 0 is none. */
    val calendarEventId: Long = 0,
    /** #2036 the ring opens the full-screen alert (over the lock screen, screen on); off keeps the card alone. */
    val fullScreen: Boolean = true,
    /** #2054 how it rings: Sound (every alarm stored before #2054), Vibration, or Hybrid ([AlarmMode], [RingPlan]). */
    val mode: AlarmMode = AlarmMode.DEFAULT,
    /** #2054 (3b) the maximum the sound fades in to, in percent of the alarm stream's level ([RingPlan.ramp]); 100 before #2054. */
    val volume: Int = RingPlan.VOLUME_DEFAULT,
    /** #2054 (6) a Do Not Disturb entry: it turns Do Not Disturb on or off at its time and never rings; NONE is an ordinary alarm. */
    val dnd: DndAction = DndAction.NONE,
    /** #2055 Skip next: the occurrence skipped (epoch ms); it and every occurrence before it do not ring. 0 is none. */
    val skipUntil: Long = 0,
    /** #2056 a Do Not Disturb range's end (minute of day; [DndRange]); -1 is a #2054 single-time entry or an ordinary alarm. */
    val dndEnd: Int = -1,
    /** #2056 when the running range's Do Not Disturb turns off (epoch ms, set when its start fires); 0 is none pending. */
    val dndOffAt: Long = 0,
) {
    /** #2054 an alarm that rings (not the bedtime reminder, not a Do Not Disturb entry). */
    val rings: Boolean get() = !quiet && dnd == DndAction.NONE

    companion object { const val SILENT = "silent" }
}

enum class TimerState { IDLE, RUNNING, PAUSED, RINGING }

data class Timer(
    val id: Long,
    val label: String,
    val durationMs: Long,
    val state: TimerState = TimerState.IDLE,
    /** When a RUNNING timer reaches zero. */
    val endsAt: Long = 0,
    /** What is left while IDLE or PAUSED. */
    val remainingMs: Long = durationMs,
)

/** [startedAt] is 0 while stopped; [laps] are the running totals at each lap press. */
data class Stopwatch(val startedAt: Long = 0, val accumulatedMs: Long = 0, val laps: List<Long> = emptyList()) {
    val running: Boolean get() = startedAt > 0
}

/** An interval (Pomodoro) session: [rounds] of work, a rest between them, a long rest every [longEvery]. */
data class Interval(
    val label: String,
    val workMs: Long,
    val restMs: Long,
    val rounds: Int,
    val longRestMs: Long = 0,
    val longEvery: Int = 0,
    val startedAt: Long,
)

/** Something sounding now: [key] is the wakeup that started it ("alarm:3", "timer:7", "interval"). */
data class Ring(val key: String, val label: String, val since: Long)

data class ClockData(
    val alarms: List<Alarm> = emptyList(),
    val timers: List<Timer> = emptyList(),
    val stopwatch: Stopwatch = Stopwatch(),
    val interval: Interval? = null,
    /** When the sleep timer stops playback; 0 when none is set. */
    val sleepUntil: Long = 0,
    /** The world clock's cities; null until the user edits them, which shows the declared defaults. */
    val zones: List<String>? = null,
    /** #1667 the world clock's default city (an IANA zone id); null is the device's zone, as before #1667. */
    val home: String? = null,
    val ringing: List<Ring> = emptyList(),
    /** #1970 the Pomodoro subpage: its settings, cycle state and today's count. */
    val pomodoro: Pomodoro = Pomodoro(),
    /** #1970 the timer wheel's preset chips in seconds; null until the user edits one, which shows the declared ones. */
    val wheelPresets: List<Long>? = null,
    /** The last id handed out; ids are never reused, so a stale wakeup cannot hit a newer item. */
    val seq: Long = 0,
)

/** ClockData ⇄ JSON, the one persisted form (SharedPreferences on the phone). */
object ClockCodec {
    fun encode(d: ClockData): String = JSONObject()
        .put("alarms", JSONArray(d.alarms.map { a ->
            JSONObject().put("id", a.id).put("minute", a.minuteOfDay).put("days", a.days).put("enabled", a.enabled)
                .put("label", a.label).put("vibrate", a.vibrate).put("sound", a.sound).put("snooze", a.snoozeMinutes)
                .put("quiet", a.quiet).put("snoozed_until", a.snoozedUntil)
                .put("snooze_on", a.snoozeOn).put("snooze_times", a.snoozeTimes).put("snooze_count", a.snoozeCount)
                .put("vibration", a.vibration).put("group", a.group).put("background", a.background).put("date", a.date)
                .put("calendar", a.calendar).put("calendar_event", a.calendarEventId).put("full_screen", a.fullScreen)
                .put("mode", a.mode.id).put("volume", a.volume).put("dnd", a.dnd.id).put("skip_until", a.skipUntil)
                .put("dnd_end", a.dndEnd).put("dnd_off_at", a.dndOffAt)
        }))
        .put("timers", JSONArray(d.timers.map { t ->
            JSONObject().put("id", t.id).put("label", t.label).put("duration", t.durationMs).put("state", t.state.name)
                .put("ends_at", t.endsAt).put("remaining", t.remainingMs)
        }))
        .put("stopwatch", JSONObject().put("started_at", d.stopwatch.startedAt).put("accumulated", d.stopwatch.accumulatedMs)
            .put("laps", JSONArray(d.stopwatch.laps)))
        .put("interval", d.interval?.let { i ->
            JSONObject().put("label", i.label).put("work", i.workMs).put("rest", i.restMs).put("rounds", i.rounds)
                .put("long_rest", i.longRestMs).put("long_every", i.longEvery).put("started_at", i.startedAt)
        } ?: JSONObject.NULL)
        .put("sleep_until", d.sleepUntil)
        .put("zones", d.zones?.let { JSONArray(it) } ?: JSONObject.NULL)
        .put("home", d.home ?: JSONObject.NULL)
        .put("ringing", JSONArray(d.ringing.map { JSONObject().put("key", it.key).put("label", it.label).put("since", it.since) }))
        .put("pomodoro", PomodoroCodec.encode(d.pomodoro))
        .put("wheel_presets", d.wheelPresets?.let { JSONArray(it) } ?: JSONObject.NULL)
        .put("seq", d.seq)
        .toString()

    /** Anything unreadable is an empty clock, never a crash: a corrupt store must not take alarms' UI down. */
    fun decode(json: String?): ClockData = runCatching {
        val o = JSONObject(json ?: return ClockData())
        ClockData(
            alarms = o.optJSONArray("alarms").objects().map { a ->
                Alarm(
                    a.getLong("id"), a.getInt("minute"), a.optInt("days"), a.optBoolean("enabled", true), a.optString("label"),
                    a.optBoolean("vibrate", true), a.optString("sound"), a.optInt("snooze", 10), a.optBoolean("quiet"),
                    a.optLong("snoozed_until"), a.optBoolean("snooze_on", true), a.optInt("snooze_times"), a.optInt("snooze_count"),
                    a.optString("vibration", ClockDesign.VIBRATION_DEFAULT), a.optString("group"),
                    a.optString("background", ClockDesign.BACKGROUND_DEFAULT), a.optLong("date", -1),
                    a.optBoolean("calendar"), a.optLong("calendar_event"), a.optBoolean("full_screen", true),
                    // #2054 an alarm stored before the modes rings as it did: Sound, at the full alarm level
                    AlarmMode.of(a.optString("mode", AlarmMode.DEFAULT.id)), RingPlan.volumeOf(a.optInt("volume", RingPlan.VOLUME_DEFAULT)),
                    DndAction.of(a.optString("dnd")),
                    // #2055 an alarm stored before Skip next skips nothing
                    a.optLong("skip_until"),
                    // #2056 a range's end and its pending off; an entry stored before #2056 has neither (migrated below)
                    a.optInt("dnd_end", -1), a.optLong("dnd_off_at"),
                )
            }.let(DndRange::migrate),
            timers = o.optJSONArray("timers").objects().map { t ->
                Timer(
                    t.getLong("id"), t.optString("label"), t.getLong("duration"),
                    TimerState.valueOf(t.optString("state", TimerState.IDLE.name)), t.optLong("ends_at"), t.optLong("remaining"),
                )
            },
            stopwatch = o.optJSONObject("stopwatch")?.let { s ->
                Stopwatch(s.optLong("started_at"), s.optLong("accumulated"), s.optJSONArray("laps").longs())
            } ?: Stopwatch(),
            interval = o.optJSONObject("interval")?.let { i ->
                Interval(
                    i.optString("label"), i.getLong("work"), i.getLong("rest"), i.getInt("rounds"),
                    i.optLong("long_rest"), i.optInt("long_every"), i.getLong("started_at"),
                )
            },
            sleepUntil = o.optLong("sleep_until"),
            zones = o.optJSONArray("zones")?.let { z -> (0 until z.length()).map { z.getString(it) } },
            home = if (o.isNull("home")) null else o.optString("home").ifBlank { null },
            ringing = o.optJSONArray("ringing").objects().map { Ring(it.getString("key"), it.optString("label"), it.getLong("since")) },
            pomodoro = PomodoroCodec.decode(o.optJSONObject("pomodoro")),
            wheelPresets = o.optJSONArray("wheel_presets").let { if (it == null) null else it.longs() },
            seq = o.optLong("seq"),
        )
    }.getOrDefault(ClockData())

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
    private fun JSONArray?.longs(): List<Long> = if (this == null) emptyList() else (0 until length()).map { getLong(it) }
}
