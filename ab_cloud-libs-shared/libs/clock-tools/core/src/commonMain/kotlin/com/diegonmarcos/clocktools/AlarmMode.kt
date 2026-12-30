package com.diegonmarcos.clocktools

/**
 * #2054 how an alarm rings, chosen per alarm in the editor: [SOUND] (the sound, with vibration when the alarm's own Vibration
 * switch is on: every alarm stored before #2054 loads as this, the behaviour it had), [VIBRATION] (vibrates only, never a
 * sound) and [HYBRID] (vibrates for [RingPlan.HYBRID_ESCALATE_MS]; unless it is stopped or snoozed first, the sound then
 * starts and the vibration goes on). [id] is the stored form (the clock's JSON, so Auto Backup and any export of the store
 * carry it); an unknown or missing id reads as [SOUND].
 */
enum class AlarmMode(val id: String) {
    SOUND("sound"), VIBRATION("vibration"), HYBRID("hybrid");

    companion object {
        val DEFAULT = SOUND
        fun of(id: String?): AlarmMode = entries.firstOrNull { it.id == id } ?: DEFAULT

        /**
         * #2056 the editor's three switch rows (Sound, Vibration, Hybrid), exactly one on: switching a row on picks its mode,
         * switching the one that is on off leaves it on (one must be).
         */
        fun toggled(current: AlarmMode, row: AlarmMode, on: Boolean): AlarmMode = if (on) row else current
    }
}

/**
 * #2054 what a ringing alarm does at each moment, as pure rules over a clock the caller hands in (the service reads
 * ClockEngine.now, the suites a fake one): whether it vibrates, whether the sound plays, and the sound's level.
 *
 * #2054 (3b) the sound always fades in: in [AlarmMode.SOUND] and in [AlarmMode.HYBRID]'s sound phase it starts at
 * [RAMP_START] of the alarm's maximum and rises linearly to exactly that maximum over [RAMP_MS], never above it. The level is
 * the player's own gain (MediaPlayer.setVolume) on the alarm stream, never the stream's volume, so the ramp never moves a
 * stream and the #2036 Volume Down watch (a stream stepping down) can never take one of the ramp's steps for a key press.
 */
object RingPlan {
    /** Hybrid: how long it only vibrates before the sound joins. */
    const val HYBRID_ESCALATE_MS = 60_000L
    /** The fade-in: from [RAMP_START] of the maximum to the maximum, linearly, over this long. */
    const val RAMP_MS = 30_000L
    /** Where the fade-in starts, as a share of the alarm's maximum. */
    const val RAMP_START = 0.05f
    /** How often the service re-reads the plan while the level still rises or the sound is still to come. */
    const val STEP_MS = 500L
    /** The alarm's maximum volume, in percent of the alarm stream's level (100: the level the phone's alarm volume is at). */
    const val VOLUME_MIN = 10
    const val VOLUME_MAX = 100
    const val VOLUME_DEFAULT = 100

    data class Output(
        val vibrate: Boolean,
        val sound: Boolean,
        /** The player's gain, 0..1 (0 while there is no sound). */
        val level: Float,
    )

    /** A stored maximum brought into range. */
    fun volumeOf(percent: Int): Int = percent.coerceIn(VOLUME_MIN, VOLUME_MAX)

    /** When the sound of a ring that started at [since] begins, or null when this mode never plays one. */
    fun soundStartsAt(mode: AlarmMode, silent: Boolean, since: Long): Long? = when {
        silent || mode == AlarmMode.VIBRATION -> null
        mode == AlarmMode.HYBRID -> since + HYBRID_ESCALATE_MS
        else -> since
    }

    /** Whether the ring vibrates: always in Vibration and Hybrid (vibration is all they have at first), else the alarm's switch. */
    fun vibrates(mode: AlarmMode, vibrateSwitch: Boolean): Boolean = mode != AlarmMode.SOUND || vibrateSwitch

    /** The fade-in's gain [elapsed] ms after the sound started, for a maximum of [maxPercent]: low at 0, exactly the maximum from [RAMP_MS] on. */
    fun ramp(maxPercent: Int, elapsed: Long): Float {
        val max = volumeOf(maxPercent) / 100f
        if (elapsed < 0) return 0f
        if (elapsed >= RAMP_MS) return max
        val share = RAMP_START + (1f - RAMP_START) * (elapsed.toFloat() / RAMP_MS)
        return (max * share).coerceAtMost(max)
    }

    /** The ring of [alarm] that started at [since], at [now]. */
    fun at(alarm: Alarm, since: Long, now: Long): Output = at(alarm.mode, alarm.vibrate, alarm.sound == Alarm.SILENT, alarm.volume, since, now)

    fun at(mode: AlarmMode, vibrateSwitch: Boolean, silent: Boolean, maxPercent: Int, since: Long, now: Long): Output {
        val start = soundStartsAt(mode, silent, since)
        val sound = start != null && now >= start
        return Output(vibrates(mode, vibrateSwitch), sound, if (sound) ramp(maxPercent, now - start!!) else 0f)
    }

    /** When the plan changes next (the sound joins, or the level takes its next step), or null when it is settled. */
    fun nextChange(mode: AlarmMode, silent: Boolean, since: Long, now: Long): Long? {
        val start = soundStartsAt(mode, silent, since) ?: return null
        if (now < start) return start
        return if (now - start < RAMP_MS) now + STEP_MS else null
    }
}

/**
 * #2054 one ring as it runs, driven by a clock: [tick] says what to do now and remembers when the sound really started, [stop]
 * ends it (Stop, Snooze, Volume Down, the ring timing out), after which every [tick] is silent and still. The service keeps one
 * per ring; the suites drive it with a fake clock to prove the sequence (Hybrid vibrates first, a stop before the escalation
 * never plays a sound, the fade-in reaches exactly the maximum).
 */
class RingRun(
    val mode: AlarmMode,
    private val vibrateSwitch: Boolean,
    private val silent: Boolean,
    val maxPercent: Int,
    val since: Long,
) {
    constructor(alarm: Alarm, since: Long) : this(alarm.mode, alarm.vibrate, alarm.sound == Alarm.SILENT, alarm.volume, since)

    /** When the sound started (the first tick that played it); 0 until then. */
    var soundAt: Long = 0
        private set
    var stoppedAt: Long = 0
        private set
    val stopped: Boolean get() = stoppedAt > 0

    fun tick(now: Long): RingPlan.Output {
        if (stopped) return SILENT
        val o = RingPlan.at(mode, vibrateSwitch, silent, maxPercent, since, now)
        if (o.sound && soundAt == 0L) soundAt = now
        return o
    }

    /** When to tick again, or null (stopped, or nothing more changes). */
    fun next(now: Long): Long? = if (stopped) null else RingPlan.nextChange(mode, silent, since, now)

    fun stop(now: Long) { if (!stopped) stoppedAt = now.coerceAtLeast(1) }

    companion object {
        val SILENT = RingPlan.Output(vibrate = false, sound = false, level = 0f)
    }
}
