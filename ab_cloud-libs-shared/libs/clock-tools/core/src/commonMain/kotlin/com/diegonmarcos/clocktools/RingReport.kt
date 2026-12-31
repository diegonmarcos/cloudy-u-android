package com.diegonmarcos.clocktools

/**
 * #2036 (reopened 2026-12-05) what happened on the phone when an alarm rang, step by step, written on every ring: the app
 * and build that rang, whether the app may post at all, the alarm channel's importance, the full-screen access, whether the
 * card really reached the system, whether the ring screen opened, and how the ring ended. The Alarms page shows the last one
 * and the app's log route (/api/diagnostics/logcat) keeps each as one line, so a phone check names the step that failed
 * instead of guessing. Pure rules, JVM-tested with planted mutants (RingReportTest, test-clock-1970.yml jvm job).
 */
data class RingReport(
    val at: Long,
    val key: String,
    val label: String = "",
    /** The app that rang (its package) and its build: three apps carry this lib, and a phone may run an old one. */
    val host: String = "",
    val version: String = "",
    val versionCode: Long = 0,
    val sdk: Int = 0,
    val device: String = "",
    /** The app may post notifications at all (POST_NOTIFICATIONS on Android 13+, the app's switch before). */
    val notificationsEnabled: Boolean = true,
    /** The alarm channel's importance as the phone holds it (0 blocked, 4 high: the one that pops up). */
    val channelImportance: Int = AlarmAlert.IMPORTANCE_HIGH,
    /** NotificationManager.canUseFullScreenIntent (Android 14+; always true before). */
    val canFullScreen: Boolean = true,
    /** The card carries the full-screen intent (the alarm's own switch). */
    val fullScreenAttached: Boolean = true,
    /** The card is among the app's active notifications, with notifications and the channel on (a card the phone shows). */
    val posted: Boolean = false,
    /** The card was checked (a few seconds after the ring started). Until then [posted] is not known. */
    val checked: Boolean = false,
    /** The ring screen was started directly (the app in front, or the card unable to open it). */
    val activityTried: Boolean = false,
    /** The ring screen really opened (RingActivity created) for this ring. */
    val activityLaunched: Boolean = false,
    val screenOn: Boolean = true,
    val locked: Boolean = false,
    val exactAlarms: Boolean = true,
    val batteryUnrestricted: Boolean = true,
    /** How the ring ended: stop, snooze, volume_down, timeout; "" while it rings. */
    val stoppedBy: String = "",
    val stoppedAt: Long = 0,
    /** #2054 the alarm's mode for this ring (sound, vibration, hybrid; [AlarmMode.id]); "" for a timer or a report from before #2054. */
    val mode: String = "",
    /** #2054 when the sound really started (Sound: at once; Hybrid: after the minute of vibration); 0 while it has not (or never will). */
    val soundAt: Long = 0,
    /** #2054 (3b) the maximum the sound fades in to, percent of the alarm stream's level. */
    val volumeMax: Int = 0,
    /**
     * #2056 the phone (Samsung A37, API 37) rang with every grant given and the card was never among the notifications: the
     * first look ([CHECK_FIRST_MS]) says whether the card handed to the system was there ([firstPosted]); when it was not, the
     * card was posted again on its own ([reposted]) and the ring screen started directly. [listed] is what the app's
     * notifications were at that first look ("id/tag/channel/flags"), [zen] the interruption filter at the ring (0 unknown),
     * [foreground] whether the ring's service really ran in the foreground, [turnScreenOn] whether the app may turn the screen
     * on (Android 14+: the Turn screen on access), [screenWoke] whether the screen was on at the look.
     */
    val firstPosted: Boolean = true,
    val reposted: Boolean = false,
    val listed: String = "",
    val zen: Int = 0,
    val foreground: Boolean = true,
    val turnScreenOn: Boolean = true,
    val screenWoke: Boolean = false,
) {
    /** The first step of the ring's path that failed, in the order the phone takes them. */
    enum class Step { OK, NOTIFICATIONS_OFF, CHANNEL_OFF, CHANNEL_LOW, NOT_POSTED, FULL_SCREEN_DENIED, RING_SCREEN_NOT_OPENED, PENDING, CARD_REPOSTED }

    fun step(): Step = when {
        !notificationsEnabled -> Step.NOTIFICATIONS_OFF
        channelImportance <= AlarmAlert.IMPORTANCE_NONE -> Step.CHANNEL_OFF
        channelImportance < AlarmAlert.IMPORTANCE_HIGH -> Step.CHANNEL_LOW
        !checked -> Step.PENDING
        !posted -> Step.NOT_POSTED
        fullScreenAttached && !canFullScreen -> Step.FULL_SCREEN_DENIED
        // the system opens a full-screen intent by itself only with the screen off or locked; unlocked it is a heads-up card
        fullScreenAttached && (!screenOn || locked || activityTried) && !activityLaunched -> Step.RING_SCREEN_NOT_OPENED
        // #2056 it worked only because the card was posted again: the system had dropped the one handed to it
        reposted -> Step.CARD_REPOSTED
        else -> Step.OK
    }

    /** What the user could see: the plan's answer for the grants recorded, the card being really posted or not. */
    fun shows(): AlarmAlert.Shows {
        if (checked && !posted) return if (activityLaunched) AlarmAlert.Shows.FULL_SCREEN else AlarmAlert.Shows.NOTHING
        if (activityLaunched) return AlarmAlert.Shows.FULL_SCREEN
        return AlarmAlert.plan(AlarmAlert.State(notificationsEnabled, channelImportance, canFullScreen), fullScreenAttached).shows
    }

    /** The report as its stored JSON text; the phone's log line prints it. */
    fun toJson(): String = toJsonObject().toString()

    internal fun toJsonObject(): JSONObject = JSONObject()
        .put("at", at).put("key", key).put("label", label).put("host", host).put("version", version).put("version_code", versionCode)
        .put("sdk", sdk).put("device", device).put("notifications_enabled", notificationsEnabled).put("channel_importance", channelImportance)
        .put("can_full_screen", canFullScreen).put("full_screen_attached", fullScreenAttached).put("posted", posted).put("checked", checked)
        .put("activity_tried", activityTried).put("activity_launched", activityLaunched).put("screen_on", screenOn).put("locked", locked)
        .put("exact_alarms", exactAlarms).put("battery_unrestricted", batteryUnrestricted).put("stopped_by", stoppedBy).put("stopped_at", stoppedAt)
        .put("mode", mode).put("sound_at", soundAt).put("volume_max", volumeMax)
        .put("first_posted", firstPosted).put("reposted", reposted).put("listed", listed).put("zen", zen).put("foreground", foreground)
        .put("turn_screen_on", turnScreenOn).put("screen_woke", screenWoke)
        .put("step", step().name).put("shows", shows().name)

    companion object {
        /** The reports kept (the newest first). */
        const val KEEP = 10

        /** How a ring ended. */
        const val BY_STOP = "stop"
        const val BY_SNOOZE = "snooze"
        const val BY_VOLUME_DOWN = "volume_down"

        internal fun fromJson(o: JSONObject): RingReport = RingReport(
            at = o.optLong("at"), key = o.optString("key"), label = o.optString("label"), host = o.optString("host"),
            version = o.optString("version"), versionCode = o.optLong("version_code"), sdk = o.optInt("sdk"), device = o.optString("device"),
            notificationsEnabled = o.optBoolean("notifications_enabled", true), channelImportance = o.optInt("channel_importance", AlarmAlert.IMPORTANCE_HIGH),
            canFullScreen = o.optBoolean("can_full_screen", true), fullScreenAttached = o.optBoolean("full_screen_attached", true),
            posted = o.optBoolean("posted"), checked = o.optBoolean("checked"), activityTried = o.optBoolean("activity_tried"),
            activityLaunched = o.optBoolean("activity_launched"), screenOn = o.optBoolean("screen_on", true), locked = o.optBoolean("locked"),
            exactAlarms = o.optBoolean("exact_alarms", true), batteryUnrestricted = o.optBoolean("battery_unrestricted", true),
            stoppedBy = o.optString("stopped_by"), stoppedAt = o.optLong("stopped_at"),
            mode = o.optString("mode"), soundAt = o.optLong("sound_at"), volumeMax = o.optInt("volume_max"),
            firstPosted = o.optBoolean("first_posted", true), reposted = o.optBoolean("reposted"), listed = o.optString("listed"),
            zen = o.optInt("zen"), foreground = o.optBoolean("foreground", true), turnScreenOn = o.optBoolean("turn_screen_on", true),
            screenWoke = o.optBoolean("screen_woke"),
        )

        fun encode(list: List<RingReport>): String = JSONArray().apply { list.take(KEEP).forEach { put(it.toJsonObject()) } }.toString()

        fun decode(s: String?): List<RingReport> = runCatching {
            val a = JSONArray(s ?: return emptyList())
            (0 until a.length()).map { fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())

        /** [r] added in front (a new ring) or in place of the report of the same ring (same key and start). */
        fun put(list: List<RingReport>, r: RingReport): List<RingReport> =
            (listOf(r) + list.filterNot { it.key == r.key && it.at == r.at }).take(KEEP)

        /** The report of the ring [key] still open (not ended), the newest; with [since], only the ring that started then. */
        fun open(list: List<RingReport>, key: String, since: Long? = null): RingReport? =
            list.firstOrNull { it.key == key && it.stoppedBy.isEmpty() && (since == null || it.at == since) }

        /**
         * Whether the ring screen is to be started directly, beside the card: with the app in front (the card alone would only
         * pop up), or when the card cannot open it (notifications off, the channel blocked or low, the full-screen access
         * refused). From the background Android refuses such a start unless the app holds an exemption; the report says.
         */
        fun startDirectly(r: RingReport, inFront: Boolean): Boolean =
            r.fullScreenAttached && (inFront || !r.notificationsEnabled || r.channelImportance < AlarmAlert.IMPORTANCE_HIGH || !r.canFullScreen)

        /** #2056 the first look for the card, this long after the ring started; the report's last look is CHECK_AFTER_MS. */
        const val CHECK_FIRST_MS = 1_500L

        /**
         * #2056 the card was not among the notifications at the first look although the app may post on a channel that shows
         * it: it is posted again, on its own (not as the service's notification, which the system handles apart).
         */
        fun repostNeeded(firstLook: Boolean, notificationsEnabled: Boolean, channelImportance: Int): Boolean =
            !firstLook && notificationsEnabled && channelImportance > AlarmAlert.IMPORTANCE_NONE

        /** #2056 the ring screen is started directly when the card was missing at the first look and it has not opened yet. */
        fun startAfterLook(firstLook: Boolean, fullScreenAttached: Boolean, launched: Boolean): Boolean =
            fullScreenAttached && !firstLook && !launched

        /** The ring a Volume Down stops: the newest one (the one the card and the ring screen show on top). */
        fun volumeDownKey(d: ClockData): String? = d.ringing.lastOrNull()?.key

        /** A stream's volume moved from [before] to [after]: true only for a step down (Volume Down), never for up or equal. */
        fun isVolumeDown(before: Int, after: Int): Boolean = after < before
    }
}
