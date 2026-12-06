package com.diegonmarcos.clocktools

import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/**
 * #2036 the Android side of [AlarmAlert]: what the phone allows a ring to show, read live (never remembered), the system
 * pages that change it, and whether one of this app's screens is in front (then the ring screen is opened directly, the
 * system only launches a full-screen intent by itself while the phone is locked or its screen is off).
 */
object ClockAlerts {
    private const val KEY_FULL_SCREEN_ASKED = "full_screen_asked"

    /**
     * Whether the phone lets this app open a full-screen alert (Android 14+: Settings > Special access > Full-screen
     * notifications; always before). A phone that cannot be asked counts as allowed. Replaceable like ClockEngine.now: the
     * Robolectric suites set it, since no shadow answers the question.
     */
    @Volatile var canFullScreen: (Context) -> Boolean = { ctx ->
        Build.VERSION.SDK_INT < 34 || runCatching { ctx.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() ?: true }.getOrDefault(true)
    }

    /**
     * #2056 whether the app may turn the screen on (Android 14+: the app-op behind Special access > Turn screen on, which a
     * wake lock's ACQUIRE_CAUSES_WAKEUP needs for an app targeting 34+; always before). Unreadable counts as allowed.
     * Replaceable for the Robolectric suites.
     */
    @Volatile var canTurnScreenOn: (Context) -> Boolean = { ctx ->
        Build.VERSION.SDK_INT < 34 || runCatching {
            val ao = ctx.getSystemService(android.app.AppOpsManager::class.java)
            ao == null || ao.unsafeCheckOpNoThrow(TURN_SCREEN_ON_OP, android.os.Process.myUid(), ctx.packageName) == android.app.AppOpsManager.MODE_ALLOWED
        }.getOrDefault(true)
    }

    /** The app-op behind the Turn screen on access (AppOpsManager.OPSTR_TURN_SCREEN_ON). */
    const val TURN_SCREEN_ON_OP = "android:turn_screen_on"

    /** #2056 the Configs > Perms ids of what a ring needs (libs:perms catalogue): granted there, and only there. */
    val RING_PERMS: List<String> = listOf("notifications", "exact_alarm", "full_screen_intent", "turn_screen_on")

    /** The grants as they are now. A phone that cannot be read counts as allowed: a banner must never lie about a denial. */
    fun state(ctx: Context): AlarmAlert.State {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val on = runCatching { NotificationManagerCompat.from(ctx).areNotificationsEnabled() }.getOrDefault(true)
        val importance = runCatching {
            ClockNotifications.channels(ctx)
            nm?.getNotificationChannel(ClockNotifications.CH_RING)?.importance
        }.getOrNull() ?: AlarmAlert.IMPORTANCE_HIGH
        val fullScreen = canFullScreen(ctx)
        return AlarmAlert.State(on, importance, fullScreen)
    }

    /** True once: the full-screen grant is put in front of the user at the first alarm saved without it. */
    fun firstFullScreenAsk(ctx: Context): Boolean {
        val p = (ctx.applicationContext ?: ctx).getSharedPreferences(ClockEngine.PREFS, Context.MODE_PRIVATE)
        if (p.getBoolean(KEY_FULL_SCREEN_ASKED, false)) return false
        p.edit().putBoolean(KEY_FULL_SCREEN_ASKED, true).apply()
        return true
    }

    /** Android 14+ Settings > Special access > Full-screen notifications, on this app. */
    fun fullScreenSettings(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The alarm channel's own page (importance, pop-up, lock screen), or the app's notification page when [channel] is false. */
    fun notificationSettings(ctx: Context, channel: Boolean): Intent =
        (if (channel) Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, ClockNotifications.CH_RING)
        else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS))
            .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    // ── is one of this app's screens in front ───────────────────────────────────────────────

    @Volatile private var started = 0
    @Volatile private var watching = false

    /** Counts this app's started activities from now on (idempotent; called on the first Clock use of a process). */
    fun watch(ctx: Context) {
        if (watching) return
        val app = ctx.applicationContext as? Application ?: return
        synchronized(this) {
            if (watching) return
            watching = true
            // the first Clock use of a process usually comes from a screen that is already in front
            var c: Context? = ctx
            while (c is android.content.ContextWrapper) { if (c is Activity) { started = 1; break }; c = c.baseContext }
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) { started++ }
                override fun onActivityStopped(activity: Activity) { started = (started - 1).coerceAtLeast(0) }
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityResumed(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            })
        }
    }

    fun inFront(): Boolean = started > 0

    /**
     * An alarm started ringing: with one of this app's screens in front, open the ring screen now (the card alone would
     * only pop up). From the background the card's full-screen intent does it; a start from there is refused by the
     * system and is not attempted.
     */
    fun showRing(ctx: Context, d: ClockData, key: String) {
        if (!key.startsWith("alarm:") || !inFront()) return
        val alarm = d.alarms.firstOrNull { ClockLogic.alarmKey(it.id) == key }
        if (alarm?.fullScreen == false) return
        runCatching {
            ctx.startActivity(Intent(ctx, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION))
            // #2036 (reopened) the ring report: started directly (the service writes the report itself; this marks it once it is there)
            ClockRingReports.tried(ctx, key)
        }
    }
}
