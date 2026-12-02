package com.diegonmarcos.clocktools

/**
 * #2036 what a ringing alarm shows, decided without Android so the JVM suite (AlarmAlertTest) and its planted mutants hold
 * every rule: the channel a ring is posted on (a new id, with the old ones retired), the card's buttons (Stop, Snooze with
 * the alarm's own minutes, Snooze for +5 / +10 minutes, Dismiss), what is left of its snoozes, the snoozed card (Dismiss,
 * Ring now), and what the phone will really show for the grants it holds ([plan]): the card is ALWAYS posted, the
 * full-screen alert is asked for every alarm that has not switched it off, and each missing grant is a banner.
 */
object AlarmAlert {
    /**
     * The channel of a ring. A NEW id: an existing channel keeps what the phone holds for it (its importance cannot be
     * raised by the app once it was lowered or blocked), so the ring moves to a channel created high and [OLD_CHANNELS]
     * are deleted.
     */
    const val CHANNEL = "clock_alarm_v2"
    val OLD_CHANNELS: List<String> = listOf("clock_ring")

    /** Snoozed alarms wait on a quiet channel: the card is in the shade, it does not pop up. */
    const val CHANNEL_SNOOZED = "clock_snoozed"

    /** NotificationManager.IMPORTANCE_NONE / IMPORTANCE_HIGH, as plain numbers. */
    const val IMPORTANCE_NONE = 0
    const val IMPORTANCE_HIGH = 4

    /** The fixed snoozes beside the alarm's own, in minutes. */
    val EXTRA_SNOOZES: List<Int> = listOf(5, 10)

    /** A fixed snooze's label id ("snooze_plus:5") and its ClockEngine.control op ("snooze_5"). */
    const val SNOOZE_PLUS = "snooze_plus"
    const val OP_SNOOZE = "snooze_"

    /** The ring card was swiped away while it still rings: post it again. */
    const val OP_RESHOW = "ring_reshow"

    /** The snoozed card's buttons. */
    const val OP_UNSNOOZE = "snooze_dismiss"
    const val OP_RING_NOW = "ring_now"
    const val RING_NOW = "ring_now"

    /** The extra every ring notification carries (its ring key): a notification listener knows a live alarm card by it. */
    const val MARK = "com.diegonmarcos.clocktools.RING"
    /** The same for a snoozed card (its alarm key). */
    const val MARK_SNOOZED = "com.diegonmarcos.clocktools.SNOOZED"

    /** The stock notification template draws this many buttons; the rest go to the card's own second row. */
    const val TEMPLATE_BUTTONS = 3

    fun stale(existing: Collection<String>): List<String> = OLD_CHANNELS.filter { it in existing }

    /**
     * The ring card's buttons, in the order they are drawn: [card]'s own (RingCard.of) with the fixed snoozes right after
     * the alarm's own Snooze. A fixed snooze equal to the alarm's own minutes is left out (it would be the same button);
     * an alarm that cannot be snoozed (switched off, or its count used up) and anything that is not an alarm get none.
     */
    fun actions(card: RingCard.Card, key: String, snoozable: Boolean, ownMinutes: Int): List<RingCard.Action> {
        val at = card.actions.indexOfFirst { it.op == "snooze" }
        if (!card.alarm || !snoozable || at < 0) return card.actions
        val extra = EXTRA_SNOOZES.filter { it != ownMinutes }.map { RingCard.Action(OP_SNOOZE + it, key, "$SNOOZE_PLUS:$it") }
        return card.actions.take(at + 1) + extra + card.actions.drop(at + 1)
    }

    /** The minutes of a fixed-snooze op ("snooze_5" is 5); null for any other op. */
    fun snoozeMinutes(op: String): Int? =
        if (op.startsWith(OP_SNOOZE)) op.removePrefix(OP_SNOOZE).toIntOrNull()?.takeIf { it > 0 } else null

    /** How many snoozes [a]'s ring still allows: null is unlimited, 0 none (snooze off or the count used up). */
    fun snoozesLeft(a: Alarm): Int? = when {
        !a.snoozeOn -> 0
        a.snoozeTimes <= 0 -> null
        else -> (a.snoozeTimes - a.snoozeCount).coerceAtLeast(0)
    }

    /** Whole minutes a ring that started at [since] has been sounding at [now]. */
    fun ringingMinutes(since: Long, now: Long): Long = (now - since).coerceAtLeast(0) / ClockLogic.MINUTE_MS

    /**
     * Snooze [key]'s ring for [minutes] instead of the alarm's own: the same rule as ClockLogic.snooze (it counts as one
     * snooze; a ring that may not be snoozed, or that is not an alarm, is dismissed).
     */
    fun snoozeFor(d: ClockData, key: String, now: Long, minutes: Int): ClockData {
        val a = d.alarms.firstOrNull { ClockLogic.alarmKey(it.id) == key } ?: return ClockLogic.dismiss(d, key)
        if (!ClockLogic.canSnooze(a)) return ClockLogic.dismiss(d, key)
        if (minutes <= 0) return ClockLogic.snooze(d, key, now)
        val alarms = d.alarms.map {
            if (it.id == a.id) it.copy(enabled = true, snoozedUntil = now + minutes * ClockLogic.MINUTE_MS, snoozeCount = a.snoozeCount + 1) else it
        }
        return d.copy(alarms = alarms, ringing = d.ringing.filter { it.key != key })
    }

    /** The alarms waiting on a snooze at [now] (not ringing, not switched off), the soonest first: each has a snoozed card. */
    fun snoozed(d: ClockData, now: Long): List<Alarm> =
        d.alarms.filter { a -> !a.quiet && a.enabled && a.snoozedUntil > now && d.ringing.none { it.key == ClockLogic.alarmKey(a.id) } }
            .sortedBy { it.snoozedUntil }

    /**
     * Dismiss on the snoozed card: the snooze is dropped and its count starts again, exactly as a Stop while it rang; an
     * alarm that rings once is done (off), a repeating one keeps its next day.
     */
    fun unsnooze(d: ClockData, key: String): ClockData = d.copy(alarms = d.alarms.map {
        if (ClockLogic.alarmKey(it.id) == key && it.snoozedUntil > 0) it.copy(snoozedUntil = 0, snoozeCount = 0, enabled = it.days and ClockLogic.ALL_DAYS != 0) else it
    })

    /** Ring now on the snoozed card: the snooze ends at [now] and the alarm rings, as the snooze's own wakeup would do. */
    fun ringNow(d: ClockData, key: String, now: Long): ClockData {
        val a = d.alarms.firstOrNull { ClockLogic.alarmKey(it.id) == key && it.snoozedUntil > 0 } ?: return d
        val alarms = d.alarms.map { if (it.id == a.id) it.copy(snoozedUntil = 0, enabled = a.days and ClockLogic.ALL_DAYS != 0) else it }
        return d.copy(alarms = alarms, ringing = d.ringing.filter { it.key != key } + Ring(key, a.label, now))
    }

    /** The snoozed card's buttons: Dismiss and Ring now. */
    fun snoozedActions(key: String): List<RingCard.Action> =
        listOf(RingCard.Action(OP_UNSNOOZE, key, RingCard.DISMISS), RingCard.Action(OP_RING_NOW, key, RING_NOW))

    // ── what the phone will show ────────────────────────────────────────────────────────────

    /**
     * The grants a ring depends on, as the phone reports them now: [notifications] (the app may post at all),
     * [channelImportance] of [CHANNEL] (the user can lower or block it), [fullScreenAllowed] (Android 14+ special access).
     */
    data class State(val notifications: Boolean, val channelImportance: Int, val fullScreenAllowed: Boolean)

    enum class Banner { NOTIFICATIONS_OFF, CHANNEL_OFF, CHANNEL_QUIET, FULL_SCREEN_OFF }

    /** What the user sees when an alarm rings. */
    enum class Shows { FULL_SCREEN, HEADS_UP, SHADE_ONLY, NOTHING }

    /**
     * [post]: the card is posted, always (a ring is never silent in the shade by the app's own choice). [fullScreen]: the
     * card carries the full-screen intent, for every alarm unless that alarm switched it off; when the phone does not
     * allow it the same card still pops up as a heads-up. [banners]: one per thing the user has to allow.
     */
    data class Plan(val post: Boolean, val fullScreen: Boolean, val shows: Shows, val banners: List<Banner>)

    fun plan(s: State, alarmFullScreen: Boolean = true): Plan {
        val banners = buildList {
            when {
                !s.notifications -> add(Banner.NOTIFICATIONS_OFF)
                s.channelImportance <= IMPORTANCE_NONE -> add(Banner.CHANNEL_OFF)
                s.channelImportance < IMPORTANCE_HIGH -> add(Banner.CHANNEL_QUIET)
            }
            if (!s.fullScreenAllowed) add(Banner.FULL_SCREEN_OFF)
        }
        val shows = when {
            !s.notifications || s.channelImportance <= IMPORTANCE_NONE -> Shows.NOTHING
            s.channelImportance < IMPORTANCE_HIGH -> Shows.SHADE_ONLY
            alarmFullScreen && s.fullScreenAllowed -> Shows.FULL_SCREEN
            else -> Shows.HEADS_UP
        }
        return Plan(post = true, fullScreen = alarmFullScreen, shows = shows, banners = banners)
    }
}
