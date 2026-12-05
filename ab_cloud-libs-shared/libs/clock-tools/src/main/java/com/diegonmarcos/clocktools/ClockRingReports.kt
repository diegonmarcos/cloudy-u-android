package com.diegonmarcos.clocktools

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat

/**
 * #2036 (reopened 2026-12-05) the Android half of [RingReport]: written when a ring starts (the grants as the phone holds
 * them, the app and build that rang), checked a few seconds later (the card really among the active notifications), and
 * updated when the ring screen opens and when the ring ends. Kept in the Clock's store (the Alarms page shows the last one)
 * and logged as one line per write under [TAG], which the app's log route (/api/diagnostics/logcat) serves.
 */
object ClockRingReports {
    const val TAG = "ClockRingReport"
    private const val KEY = "ring_reports"
    /** How long after a ring starts its card is looked for among the active notifications (the post is asynchronous). */
    const val CHECK_AFTER_MS = 3_000L

    private val lock = Any()

    private fun prefs(ctx: Context) = (ctx.applicationContext ?: ctx).getSharedPreferences(ClockEngine.PREFS, Context.MODE_PRIVATE)

    fun all(ctx: Context): List<RingReport> = RingReport.decode(runCatching { prefs(ctx).getString(KEY, null) }.getOrNull())

    fun last(ctx: Context): RingReport? = all(ctx).firstOrNull()

    private fun write(ctx: Context, r: RingReport): RingReport {
        synchronized(lock) { prefs(ctx).edit().putString(KEY, RingReport.encode(RingReport.put(all(ctx), r))).commit() }
        runCatching { Log.i(TAG, r.toJson().toString()) }
        ClockEngine.changes.value = ClockEngine.changes.value + 1
        return r
    }

    /**
     * The open report of the ring [key] that started at [since] (when known: the ring in the store, else the newest open one
     * for [key]), changed by [f]. A report of an older ring of the same alarm that never ended is never the one changed.
     */
    private fun update(ctx: Context, key: String, since: Long? = sinceOf(ctx, key), f: (RingReport) -> RingReport): RingReport? {
        val r = RingReport.open(all(ctx), key, since) ?: return null
        return write(ctx, f(r))
    }

    private fun sinceOf(ctx: Context, key: String): Long? = runCatching { ClockEngine.load(ctx).ringing.firstOrNull { it.key == key }?.since }.getOrNull()

    /** The ring [ring] started and its card was handed to the system ([fullScreenAttached]: it carries the full-screen intent). */
    fun begin(ctx: Context, ring: Ring, fullScreenAttached: Boolean): RingReport {
        val s = ClockAlerts.state(ctx)
        val info = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        val pm = ctx.getSystemService(PowerManager::class.java)
        val existing = all(ctx).firstOrNull { it.key == ring.key && it.at == ring.since }
        // #2054 the alarm's mode and maximum for this ring (a timer has none)
        val alarm = runCatching { ClockEngine.load(ctx).alarms.firstOrNull { ClockLogic.alarmKey(it.id) == ring.key } }.getOrNull()
        return write(ctx, RingReport(
            at = ring.since, key = ring.key, label = ring.label,
            host = ctx.packageName, version = info?.versionName.orEmpty(), versionCode = info?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L,
            sdk = Build.VERSION.SDK_INT, device = listOfNotNull(Build.MANUFACTURER, Build.MODEL).joinToString(" "),
            notificationsEnabled = s.notifications, channelImportance = s.channelImportance, canFullScreen = s.fullScreenAllowed,
            fullScreenAttached = fullScreenAttached,
            screenOn = runCatching { pm?.isInteractive }.getOrNull() ?: true,
            locked = runCatching { ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked }.getOrNull() ?: false,
            exactAlarms = ClockEngine.canExact(ctx),
            batteryUnrestricted = runCatching { pm?.isIgnoringBatteryOptimizations(ctx.packageName) }.getOrNull() ?: false,
            // a service restarted mid-ring keeps what was already learnt about this ring
            activityTried = (existing?.activityTried ?: false) || RingActivity.showing,
            activityLaunched = (existing?.activityLaunched ?: false) || RingActivity.showing,
            mode = alarm?.mode?.id.orEmpty(), volumeMax = alarm?.volume ?: 0, soundAt = existing?.soundAt ?: 0L,
        ))
    }

    /** Whether this app's ring card for [key] is a notification the phone shows now. */
    fun posted(ctx: Context, key: String): Boolean {
        val s = ClockAlerts.state(ctx)
        if (!s.notifications || s.channelImportance <= AlarmAlert.IMPORTANCE_NONE) return false
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
        return runCatching {
            nm.activeNotifications.any { it.id == ClockNotifications.ONGOING_ID && it.notification.extras.getString(AlarmAlert.MARK) == key }
        }.getOrDefault(false)
    }

    /** A few seconds into the ring: the card looked for, and the grants read again. */
    fun check(ctx: Context, key: String, since: Long? = sinceOf(ctx, key)): RingReport? {
        val s = ClockAlerts.state(ctx)
        val shown = posted(ctx, key)
        return update(ctx, key, since) { it.copy(checked = true, posted = shown, notificationsEnabled = s.notifications,
            channelImportance = s.channelImportance, canFullScreen = s.fullScreenAllowed) }
    }

    /** #2054 the ring [key] that started at [since] began its sound at [at] (Sound: at once; Hybrid: after its minute of vibration). */
    fun soundStarted(ctx: Context, key: String, since: Long, at: Long): RingReport? =
        update(ctx, key, since) { if (it.soundAt > 0) it else it.copy(soundAt = at) }

    fun tried(ctx: Context, key: String): RingReport? = update(ctx, key) { it.copy(activityTried = true) }

    /** The ring screen opened: every ring it shows is marked. */
    fun launched(ctx: Context, d: ClockData) {
        d.ringing.forEach { r -> update(ctx, r.key, r.since) { it.copy(activityLaunched = true) } }
    }

    /** The ring [key] ended [by] Stop, Snooze or Volume Down (the first answer wins). */
    fun stopped(ctx: Context, key: String, by: String): RingReport? =
        update(ctx, key) { it.copy(stoppedBy = by, stoppedAt = ClockEngine.now()) }
}
