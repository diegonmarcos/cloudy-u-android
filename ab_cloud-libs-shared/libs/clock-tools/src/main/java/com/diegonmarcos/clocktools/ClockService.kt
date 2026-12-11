package com.diegonmarcos.clocktools

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.diegonmarcos.superapp.core.NotifyCardModel
import java.time.Instant


/**
 * The foreground service that keeps the Clock alive with the app closed: while a timer, the
 * stopwatch, an interval session or the sleep timer runs, or anything rings. It holds no state —
 * every [refresh] re-reads ClockEngine's store — so START_STICKY's restart after the process is
 * killed draws the same notification the dead process did. It plays the ring; it never decides
 * WHAT rings (ClockLogic.fire does) or WHEN (AlarmManager does).
 */
class ClockService : Service() {
    private var player: MediaPlayer? = null
    private var wake: PowerManager.WakeLock? = null
    private var playing: String? = null
    /** #2036 the ring whose card is up, and whether this service has a foreground notification at all. */
    private var shownRing: String? = null
    private var foregrounded = false
    /**
     * #2056 the ring whose card the app posted again on its own ([ClockNotifications.RING_TAG]) because the card handed to
     * the system with startForeground was not among the notifications at the first look (the Samsung A37 report: every grant
     * given, the card never there, the ring screen never opened). While it is set, that card is the one visible ring card and
     * the service's own notification is minimal (no ring mark, no full screen), so the two never show as duplicates.
     */
    private var fallbackRing: String? = null
    /** The ring posted again on its own, for the Robolectric suites. */
    val fallbackKey: String? get() = fallbackRing
    /**
     * #2036 (reopened) Volume Down stops the ring, screen on, off or locked. While something rings this service holds an
     * active, playing media session whose playback is LOCAL on the alarm stream: MediaSessionService then hands the volume
     * keys to it wherever they are pressed (its default volume session, also with the screen off, where a key otherwise only
     * moves a music stream that is playing), so a key moves the ALARM stream. [volumeWatch] sees that stream step down,
     * undoes the step and stops the ring. (A REMOTE volume session was tried first: since Android 12 the system gives the
     * keys to a remote session only when it has a MediaRouter2 routing session, so the walk's Volume Down never reached it.)
     * RingActivity also takes the key itself while it is in front.
     */
    private var session: MediaSession? = null
    /** The ring's media session while something rings (the Robolectric suites read it). */
    val volumeSession: MediaSession? get() = session
    private var volumes: MutableMap<Int, Int> = mutableMapOf()
    /**
     * #2036 (reopened) the screen is on while something rings, as an alarm clock's is: a ring whose card cannot open the ring
     * screen (full-screen access refused, notifications off) would otherwise sound on a dark phone, and a volume key pressed
     * with the screen off reaches only music that plays (the emulator walk 47476371140: no volume event at all), so Volume
     * Down could not stop it. A screen wake lock that turns the screen on is held for the ring and taken again when the
     * screen is switched off while it still rings ([screenWatch]).
     */
    private var screenWake: PowerManager.WakeLock? = null
    /** The screen wake lock while something rings (the Robolectric suites read it). */
    val screenWakeLock: PowerManager.WakeLock? get() = screenWake
    private var screenWatch: BroadcastReceiver? = null
    private var volumeWatch: BroadcastReceiver? = null
    private val main = Handler(Looper.getMainLooper())
    /**
     * #2054 the ringing alarm's mode as it runs ([RingRun] over ClockEngine.now): Sound plays at once, Vibration never plays,
     * Hybrid vibrates for a minute and then plays; the sound always fades in to the alarm's maximum ([RingPlan.ramp]). The level
     * is the player's own gain (MediaPlayer.setVolume), never a stream's volume, so [volumeChanged] (a stream stepping down = a
     * Volume Down press) can never see one of the ramp's steps.
     */
    private var run: RingRun? = null
    private var vibrating = false
    private var soundTried = false
    private var ringSound = ""
    private val tickRun = Runnable { tick() }
    /** #2054 the ring as it runs, its player's gain, and whether it vibrates (the Robolectric suites read them). */
    val ringRun: RingRun? get() = run
    var level: Float = 0f
        private set
    val isVibrating: Boolean get() = vibrating
    val soundPlaying: Boolean get() = player != null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        live = this
        ClockNotifications.channels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        refresh()
        return START_STICKY
    }

    override fun onDestroy() {
        live = null
        if (fallbackRing != null) { ClockNotifications.cancelRingFallback(this); fallbackRing = null }
        quiet()
        volumeOff()
        screenOff()
        super.onDestroy()
    }

    fun refresh() {
        val d = ClockEngine.load(this)
        val now = ClockEngine.now()
        // First, always: a service started with startForegroundService that does not call
        // startForeground within seconds takes the whole app down, even if it is about to stop.
        // #2036 a ring that starts while the service already shows something (a running timer, the stopwatch, another ring)
        // would only UPDATE that notification, and an update neither pops up nor opens the full-screen alert: the old one is
        // taken down first, so every new ring is posted as a new card.
        val ringNow = d.ringing.lastOrNull()?.key
        if (foregrounded && ringNow != null && ringNow != shownRing) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // #2056 a card posted again on its own lasts as long as its ring
        if (fallbackRing != null && fallbackRing != ringNow) { ClockNotifications.cancelRingFallback(this); fallbackRing = null }
        val card = ClockNotifications.ongoing(this, d, now)
        val fallback = fallbackRing != null
        ServiceCompat.startForeground(this, ClockNotifications.ONGOING_ID, if (fallback) ClockNotifications.ringService(this, d) else card,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        foregrounded = true
        if (fallback) ClockNotifications.ringFallback(this, card)
        val newRing = ringNow != null && ringNow != shownRing
        shownRing = ringNow
        if (newRing) d.ringing.lastOrNull()?.let { reportRing(it, card.fullScreenIntent != null) }
        ClockNotifications.timers(this, d, now)
        if (d.ringing.isEmpty()) quiet() else ring(d)
        if (!needed(d)) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /**
     * #2036 (reopened) a ring's card was just handed to the system: its report is written (the grants as they are now, the
     * app and build), the ring screen is started directly when the card cannot open it (notifications off, the channel
     * blocked or low, the full-screen access refused: Android may refuse a start from the background, the report says), and
     * a few seconds later the card is looked for among the active notifications.
     */
    private fun reportRing(ring: Ring, fullScreenAttached: Boolean) {
        val r = runCatching { ClockRingReports.begin(this, ring, fullScreenAttached) }.getOrNull() ?: return
        if (ring.key.startsWith("alarm:") && RingReport.startDirectly(r, inFront = false)) {
            runCatching {
                startActivity(Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION))
                ClockRingReports.tried(this, ring.key)
            }
        }
        main.postDelayed({ runCatching { firstLook(ring) } }, RingReport.CHECK_FIRST_MS)
        main.postDelayed({ runCatching { ClockRingReports.check(this, ring.key, ring.since) } }, ClockRingReports.CHECK_AFTER_MS)
    }

    /**
     * #2056 the first look at the card ([RingReport.CHECK_FIRST_MS] into the ring). The phone's report showed a card handed to
     * the system by startForeground that was never among the notifications, with every grant given, so nothing else (the
     * full-screen intent rides on that card) could show the ring. When the look misses it and the app may post, the card is
     * posted again on its own ([ClockNotifications.ringFallback], the ordinary notify path, which the system does not handle as
     * a service's notification) and the ring screen is started directly; the report keeps the look either way.
     */
    private fun firstLook(ring: Ring) {
        // only the ring on top has the card (two alarms at one minute: the card is the newest's; the walk 47635536360 saw the
        // lower one's look miss its own mark and post again); a lower ring is looked at again when it comes on top
        if (ClockEngine.load(this).ringing.lastOrNull()?.key != ring.key) return
        @Suppress("NewApi")
        val fg = android.os.Build.VERSION.SDK_INT < 29 || runCatching { foregroundServiceType != 0 }.getOrDefault(true)
        val shown = ClockRingReports.firstLook(this, ring.key, ring.since, fg)
        val s = ClockAlerts.state(this)
        if (RingReport.repostNeeded(shown, s.notifications, s.channelImportance)) {
            fallbackRing = ring.key
            refresh()
            ClockRingReports.reposted(this, ring.key, ring.since)
        }
        val attached = ClockRingReports.all(this).firstOrNull { it.key == ring.key && it.at == ring.since }?.fullScreenAttached ?: true
        if (ring.key.startsWith("alarm:") && RingReport.startAfterLook(shown, attached, RingActivity.showing)) runCatching {
            startActivity(Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION))
            ClockRingReports.tried(this, ring.key)
        }
    }

    /** #2036 (reopened) the volume keys stop the ring while it sounds (see [session]). */
    private fun volumeOn() {
        if (session == null) runCatching {
            session = MediaSession(this, "clocktools-ring").apply {
                setPlaybackToLocal(ClockEngine.alarmAudio)
                setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).setActions(PlaybackState.ACTION_STOP).build())
                isActive = true
            }
        }
        if (volumeWatch == null) runCatching {
            volumes = snapshot()
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) { volumeChanged() }
            }
            ContextCompat.registerReceiver(this, r, IntentFilter(VOLUME_CHANGED), ContextCompat.RECEIVER_EXPORTED)
            volumeWatch = r
        }
    }

    @Suppress("DEPRECATION")
    fun screenOn() {
        screenWake?.let { w -> runCatching { if (w.isHeld) w.release() } }
        screenWake = runCatching {
            getSystemService(PowerManager::class.java)?.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, SCREEN_WAKE_TAG,
            )?.apply { acquire(ClockTools.config(this@ClockService).ringMs + ClockLogic.MINUTE_MS) }
        }.getOrNull()
        if (screenWatch == null) runCatching {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) { if (playing != null) screenOn() }
            }
            ContextCompat.registerReceiver(this, r, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
            screenWatch = r
        }
    }

    private fun screenOff() {
        screenWake?.let { w -> runCatching { if (w.isHeld) w.release() } }
        screenWake = null
        screenWatch?.let { r -> runCatching { unregisterReceiver(r) } }
        screenWatch = null
    }

    private fun volumeOff() {
        session?.let { s -> runCatching { s.isActive = false; s.release() } }
        session = null
        volumeWatch?.let { r -> runCatching { unregisterReceiver(r) } }
        volumeWatch = null
    }

    /** A volume key reached the ring (its stream stepped): down stops the ring, up does nothing. */
    fun volumeKey(direction: Int) {
        if (direction < 0) main.post { ClockEngine.volumeDown(this) }
    }

    private fun snapshot(): MutableMap<Int, Int> {
        val am = getSystemService(AudioManager::class.java) ?: return mutableMapOf()
        return STREAMS.associateWith { s -> runCatching { am.getStreamVolume(s) }.getOrDefault(0) }.toMutableMap()
    }

    /** A stream's volume moved while ringing: a step down is a Volume Down (the step is undone and the ring stops). */
    fun volumeChanged() {
        val am = getSystemService(AudioManager::class.java) ?: return
        val now = snapshot()
        val down = STREAMS.firstOrNull { s -> RingReport.isVolumeDown(volumes[s] ?: return@firstOrNull false, now[s] ?: return@firstOrNull false) }
        if (down == null) { volumes = now; return }
        runCatching { am.setStreamVolume(down, volumes.getValue(down), 0) }
        volumeKey(-1)
    }

    private fun ring(d: ClockData) {
        val top = d.ringing.last()
        if (playing == top.key) return
        quiet()
        playing = top.key
        volumeOn()
        screenOn()
        val alarm = d.alarms.firstOrNull { ClockLogic.alarmKey(it.id) == top.key }
        // Bounded: a ring the user never answers is silenced by the SILENCE wakeup at ringMs.
        wake = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "clocktools:ring")
            ?.apply { acquire(ClockTools.config(this@ClockService).ringMs + ClockLogic.MINUTE_MS) }
        if (alarm == null) {
            // a timer, an interval or a Pomodoro phase: as before #2054 (the alarm modes and the fade-in are an alarm's)
            player = play("")
            level = 1f
            if (ClockTools.config(this@ClockService).vibrateDefault) vibrate(ClockDesign.VIBRATION_DEFAULT)
            return
        }
        // #2054 the alarm's mode drives the ring from here on ([tick])
        ringSound = alarm.sound
        run = RingRun(alarm, top.since.takeIf { it > 0 } ?: ClockEngine.now())
        vibrationId = alarm.vibration
        tick()
    }

    private var vibrationId = ClockDesign.VIBRATION_DEFAULT

    private fun vibrate(id: String) {
        vibrator(this)?.vibrate(VibrationEffect.createWaveform(ClockDesign.vibrationPattern(id), 0), ClockEngine.alarmAudio)
        vibrating = true
    }

    /**
     * #2054 one step of the ringing alarm: the vibration starts when its mode says, the sound joins when its mode says (Hybrid:
     * a minute in), and the player's gain follows the fade-in. Re-posted until nothing more changes; a stop cancels it.
     */
    private fun tick() {
        main.removeCallbacks(tickRun)
        val r = run ?: return
        val now = ClockEngine.now()
        val o = r.tick(now)
        if (o.vibrate && !vibrating) vibrate(vibrationId)
        if (o.sound) {
            if (!soundTried) {
                soundTried = true
                player = play(ringSound, o.level) ?: play("", o.level)
                val key = playing
                if (key != null) runCatching { ClockRingReports.soundStarted(this, key, r.since, r.soundAt) }
            }
            level = o.level
            player?.let { p -> runCatching { p.setVolume(o.level, o.level) } }
        }
        r.next(now)?.let { at -> main.postDelayed(tickRun, (at - now).coerceAtLeast(1)) }
    }

    /** [sound] "" is the system alarm sound (the user's choice in Settings); a URI that no longer plays falls back to it. */
    private fun play(sound: String, gain: Float = 1f): MediaPlayer? = runCatching {
        val uri: Uri = if (sound.isBlank()) {
            RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM) ?: Settings.System.DEFAULT_ALARM_ALERT_URI
        } else Uri.parse(sound)
        MediaPlayer().apply {
            setAudioAttributes(ClockEngine.alarmAudio)
            setDataSource(this@ClockService, uri)
            isLooping = true
            prepare()
            // #2054 (3b) the fade-in starts low: the gain is set before the first sample plays
            setVolume(gain, gain)
            start()
        }
    }.getOrNull()

    /** Stops the ring, and only the ring: an interval's short buzz is not this service's to cancel. */
    private fun quiet() {
        if (playing == null) return
        volumeOff()
        // #2054 the ring's run ends: no later step can start a sound (Hybrid stopped or snoozed before its minute)
        main.removeCallbacks(tickRun)
        run?.stop(ClockEngine.now())
        run = null
        soundTried = false
        vibrating = false
        level = 0f
        screenOff()
        player?.let { p -> runCatching { p.stop() }; p.release() }
        player = null
        vibrator(this)?.cancel()
        wake?.takeIf { it.isHeld }?.release()
        wake = null
        playing = null
    }

    companion object {
        @Volatile private var live: ClockService? = null

        /** The system's volume-changed broadcast (AudioManager.VOLUME_CHANGED_ACTION, not in the public API). */
        const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"

        /** The wake lock that keeps the screen on while something rings. */
        const val SCREEN_WAKE_TAG = "clocktools:ring-screen"

        /** The streams a volume key may move while an alarm rings. */
        val STREAMS = listOf(AudioManager.STREAM_ALARM, AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION,
            AudioManager.STREAM_SYSTEM)

        /** The live service, for the Robolectric suites. */
        fun current(): ClockService? = live

        /** Whether anything needs the service: something rings, runs, or waits paused. */
        fun needed(d: ClockData): Boolean = d.ringing.isNotEmpty() ||
            d.timers.any { it.state == TimerState.RUNNING || it.state == TimerState.PAUSED } ||
            d.stopwatch.running || d.interval != null || d.sleepUntil > 0 || d.pomodoro.running || d.pomodoro.remainingMs >= 0

        fun running(): Boolean = live != null

        /** After every Clock write: refresh the live service, or start one if [d] needs it. */
        fun sync(ctx: Context, d: ClockData) {
            val s = live
            if (s != null) {
                Handler(Looper.getMainLooper()).post { s.refresh() }
                return
            }
            if (!needed(d)) return
            // From the background this is allowed when the call comes from an exact alarm or a
            // notification button; from anywhere else it may be refused, and the next wakeup or
            // the app's own screen starts it instead. The state is already saved either way.
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, ClockService::class.java)) }
        }

        @Suppress("DEPRECATION")
        private fun vibrator(ctx: Context): Vibrator? = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

        /** A short pattern on the alarm usage (an interval phase change). */
        fun buzz(ctx: Context, pattern: LongArray) {
            runCatching { vibrator(ctx)?.vibrate(VibrationEffect.createWaveform(pattern, -1), ClockEngine.alarmAudio) }
        }
    }
}

/** The Clock's notifications: channels, the service's own, one per timer, and the bedtime reminder. */
object ClockNotifications {
    const val ONGOING_ID = 768
    private const val REMINDER_ID = 769
    private const val TIMER_TAG = "clock_timer"
    /** #2054 (6) the Do Not Disturb entries' notes. */
    const val DND_TAG = "clock_dnd"
    /** #2036 the ring's channel is a NEW id (AlarmAlert.CHANNEL): the old "clock_ring" keeps whatever the phone holds for it. */
    const val CH_RING = AlarmAlert.CHANNEL
    const val CH_SNOOZED = AlarmAlert.CHANNEL_SNOOZED
    const val SNOOZED_TAG = "clock_snoozed"
    const val CH_RUNNING = "clock_running"
    const val CH_REMINDER = "clock_reminder"
    /** #2055 the persistent next-alarm card ([NextCard]). */
    const val CH_NEXT = NextCard.CHANNEL

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH_RING, ctx.getString(R.string.clock_channel_ring), NotificationManager.IMPORTANCE_HIGH).apply {
            // The service plays the sound and the vibration: a channel sound would double it.
            setSound(null, null)
            enableVibration(false)
            // #2036 a ring is shown whole on the lock screen
            description = ctx.getString(R.string.clock_channel_ring_doc)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        // #2036 the channel the ring used before: deleted once the new one exists (a channel a running ring still uses is
        // refused by the system; the next call retires it).
        runCatching { AlarmAlert.stale(nm.notificationChannels.map { it.id }).forEach { nm.deleteNotificationChannel(it) } }
        nm.createNotificationChannel(NotificationChannel(CH_SNOOZED, ctx.getString(R.string.clock_channel_snoozed), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_RUNNING, ctx.getString(R.string.clock_channel_running), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_REMINDER, ctx.getString(R.string.clock_channel_reminder), NotificationManager.IMPORTANCE_DEFAULT))
        // #2055 the next-alarm card's own channel: low importance, silent (no sound, no vibration, no badge), never the ring's
        nm.createNotificationChannel(NotificationChannel(CH_NEXT, ctx.getString(R.string.clock_channel_next), NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            description = ctx.getString(R.string.clock_channel_next_doc)
        })
    }

    private fun control(ctx: Context, op: String, key: String): PendingIntent = PendingIntent.getBroadcast(
        ctx, 0,
        Intent(ctx, ClockReceiver::class.java).setAction(ClockEngine.ACTION_CONTROL)
            .setData(Uri.parse("cloudclockctl:$op/$key")).putExtra(ClockEngine.EXTRA_OP, op).putExtra(ClockEngine.EXTRA_KEY, key),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun ringScreen(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0,
        Intent(ctx, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun base(ctx: Context, channel: String, modeKind: String): NotificationCompat.Builder =
        NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_clock)
            .setContentIntent(ClockEngine.openIntent(ctx, ClockTools.host(ctx).modeId(modeKind)))
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

    /** The service's notification: the ring (full-screen over the lock screen) or what is running. */
    fun ongoing(ctx: Context, d: ClockData, now: Long): Notification {
        if (d.ringing.isNotEmpty()) {
            val top = d.ringing.last()
            // #1986 the card: its buttons are RingCard's (core, pinned by ClockLookTest): Stop / Snooze (with the time it rings
            // again) / Dismiss for an alarm, Stop / +1 min for a timer; full screen to the ring screen, ongoing until answered.
            val alarm = d.alarms.firstOrNull { ClockLogic.alarmKey(it.id) == top.key }
            val at = Instant.ofEpochMilli(now).atZone(ClockEngine.zone())
            val snoozeAt = RingCard.snoozeAt(at.hour * 60 + at.minute, alarm?.snoozeMinutes ?: 0)
            val snoozable = alarm?.let(ClockLogic::canSnooze) != false
            // #2036 the buttons gain the fixed snoozes (+5 / +10 min) after the alarm's own; the full-screen alert is every
            // alarm's default and one alarm can switch it off (the card still pops up).
            val card = RingCard.of(top.key, snoozable, snoozeAt).let { c ->
                c.copy(fullScreen = c.fullScreen && alarm?.fullScreen != false, actions = AlarmAlert.actions(c, top.key, snoozable, alarm?.snoozeMinutes ?: 0))
            }
            val since = top.since.takeIf { it > 0 } ?: now
            val rows = ringRows(ctx, alarm, card.alarm, since, snoozeAt)
            val text = rows.joinToString(" · ")
            val b = base(ctx, CH_RING, if (top.key.startsWith("timer:")) "timers" else "alarms")
                // #2056 every alarm's card carries its title ("Alarm 07:30" for one stored without)
                .setContentTitle(alarm?.let { AlarmTitle.of(it, ctx.getString(R.string.clock_alarm)) }
                    ?: top.label.ifBlank { ctx.getString(if (card.alarm) R.string.clock_alarm else R.string.clock_times_up) })
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(card.ongoing)
                .setAutoCancel(false)
                // #2036 the header counts how long it has been ringing
                .setWhen(since).setShowWhen(true).setUsesChronometer(true)
                // a tap opens the ring screen; a card swiped away while it still rings comes back
                .setContentIntent(ringScreen(ctx))
                .setDeleteIntent(control(ctx, AlarmAlert.OP_RESHOW, top.key))
                .addExtras(android.os.Bundle().apply { putString(AlarmAlert.MARK, top.key) })
            if (card.fullScreen) b.setFullScreenIntent(ringScreen(ctx), true)
            // #2088 the text rows are NotifyCardModel's: the line is the collapsed row, each part a row of the big style
            NotifyCardModel.style(b, rows, collapsedRow = text)
            val more = mutableListOf<Pair<String, PendingIntent>>()
            card.actions.forEachIndexed { i, a ->
                val label = when {
                    a.label == RingCard.STOP -> ctx.getString(R.string.clock_stop)
                    a.label.startsWith(RingCard.SNOOZE + ":") -> ctx.getString(R.string.clock_snooze_until, a.label.substringAfter(':'))
                    a.label.startsWith(AlarmAlert.SNOOZE_PLUS + ":") -> ctx.getString(R.string.clock_snooze_plus, a.label.substringAfter(':').toIntOrNull() ?: 0)
                    a.label == RingCard.DISMISS -> ctx.getString(R.string.clock_dismiss)
                    a.label == RingCard.PLUS_MINUTE -> ctx.getString(R.string.clock_plus_minute)
                    else -> ctx.getString(R.string.clock_start)
                }
                b.addAction(0, label, control(ctx, a.op, a.key))
                if (i >= AlarmAlert.TEMPLATE_BUTTONS) more += label to control(ctx, a.op, a.key)
            }
            // The stock template draws three buttons: the rest (+10 min, Dismiss) are the expanded card's own second row.
            if (more.isNotEmpty()) runCatching {
                b.setStyle(NotificationCompat.DecoratedCustomViewStyle()).setCustomBigContentView(moreRow(ctx, rows, more))
            }
            return b.build()
        }
        val sw = d.stopwatch
        val interval = d.interval?.let { i -> ClockLogic.phaseAt(i, now)?.let { i to it } }
        return when {
            interval != null -> {
                val (i, p) = interval
                base(ctx, CH_RUNNING, "interval")
                    .setContentTitle(ctx.getString(R.string.clock_interval_phase, phaseName(ctx, p.kind), p.round, i.rounds))
                    .let { NotifyCardModel.style(it, listOf(i.label)) }
                    .setUsesChronometer(true).setChronometerCountDown(true).setWhen(p.endsAt).setShowWhen(true)
                    .addAction(0, ctx.getString(R.string.clock_stop), control(ctx, "interval_stop", ""))
            }
            // #1970 a Pomodoro phase running or paused
            d.pomodoro.running || d.pomodoro.remainingMs >= 0 -> {
                val p = d.pomodoro
                base(ctx, CH_RUNNING, "pomodoro")
                    .setContentTitle(ctx.getString(R.string.clock_pomodoro_phase, pomodoroName(ctx, p.phase), PomodoroLogic.cycleOf(p), p.longEvery))
                    .let { NotifyCardModel.style(it, listOf(if (p.running) ctx.getString(R.string.clock_tab_pomodoro)
                        else ctx.getString(R.string.clock_paused_left, ClockLogic.countdown(PomodoroLogic.remaining(p, now))))) }
                    .apply { if (p.running) setUsesChronometer(true).setChronometerCountDown(true).setWhen(p.endsAt).setShowWhen(true) }
                    .addAction(0, ctx.getString(if (p.running) R.string.clock_pause else R.string.clock_resume),
                        control(ctx, if (p.running) "pomodoro_pause" else "pomodoro_start", ""))
                    .addAction(0, ctx.getString(R.string.clock_skip), control(ctx, "pomodoro_skip", ""))
            }
            sw.running -> base(ctx, CH_RUNNING, "stopwatch")
                .setContentTitle(ctx.getString(R.string.clock_stopwatch))
                .setUsesChronometer(true).setWhen(now - ClockLogic.elapsed(sw, now)).setShowWhen(true)
                .addAction(0, ctx.getString(R.string.clock_lap), control(ctx, "stopwatch_lap", ""))
                .addAction(0, ctx.getString(R.string.clock_pause), control(ctx, "stopwatch_toggle", ""))
            d.sleepUntil > 0 -> base(ctx, CH_RUNNING, "bedtime")
                .setContentTitle(ctx.getString(R.string.clock_sleep_timer))
                .setUsesChronometer(true).setChronometerCountDown(true).setWhen(d.sleepUntil).setShowWhen(true)
                .addAction(0, ctx.getString(R.string.clock_cancel), control(ctx, "sleep_cancel", ""))
            else -> base(ctx, CH_RUNNING, "timers")
                .setContentTitle(ctx.resources.getQuantityString(R.plurals.clock_timers_running,
                    d.timers.count { it.state == TimerState.RUNNING || it.state == TimerState.PAUSED },
                    d.timers.count { it.state == TimerState.RUNNING || it.state == TimerState.PAUSED }))
        }.setOngoing(true).build()
    }

    /** #2036 the ring card's line: since when it rings and what is left of its snoozes (an alarm), or "Ringing". */
    fun ringText(ctx: Context, alarm: Alarm?, isAlarm: Boolean, since: Long, snoozeAt: String): String =
        ringRows(ctx, alarm, isAlarm, since, snoozeAt).joinToString(" · ")

    /** #2088 the ring card's rows (the parts [ringText] joins): the Notify card model draws them as its 1 / 13 rows. */
    fun ringRows(ctx: Context, alarm: Alarm?, isAlarm: Boolean, since: Long, snoozeAt: String): List<String> {
        if (!isAlarm) return listOf(ctx.getString(R.string.clock_ringing))
        val at = ClockLogic.timeText(Instant.ofEpochMilli(since).atZone(ClockEngine.zone()).let { it.hour * 60 + it.minute })
        val parts = mutableListOf(ctx.getString(R.string.clock_ringing_since, at))
        if (alarm != null) {
            // #2054 how it rings (Hybrid: when the sound joins)
            parts += modeText(ctx, alarm, since)
            parts += snoozesLeftText(ctx, alarm)
            if (ClockLogic.canSnooze(alarm)) parts += ctx.getString(R.string.clock_ring_snoozes, alarm.snoozeMinutes, snoozeAt)
        }
        return parts
    }

    /** #2054 an alarm's mode in words: "Sound", "Vibration only", "Hybrid: sound at 07:01" (with [since], a ring's start). */
    fun modeText(ctx: Context, alarm: Alarm, since: Long? = null): String = when (alarm.mode) {
        AlarmMode.SOUND -> ctx.getString(R.string.clock_mode_sound)
        AlarmMode.VIBRATION -> ctx.getString(R.string.clock_mode_vibration)
        AlarmMode.HYBRID -> if (since == null) ctx.getString(R.string.clock_mode_hybrid) else ctx.getString(R.string.clock_mode_hybrid_at,
            ClockLogic.timeText(Instant.ofEpochMilli(since + RingPlan.HYBRID_ESCALATE_MS).atZone(ClockEngine.zone()).let { it.hour * 60 + it.minute }))
    }

    /** #2054 (6) a Do Not Disturb entry fired: what it did, or why it could not act. A short card on the reminder channel. */
    fun dndNote(ctx: Context, id: Long, action: DndAction, label: String, outcome: DndRule.Outcome) {
        channels(ctx)
        val what = ctx.getString(if (action == DndAction.ON) R.string.clock_dnd_turned_on else R.string.clock_dnd_turned_off)
        val text = if (outcome == DndRule.Outcome.NO_ACCESS) ctx.getString(R.string.clock_dnd_no_access) else what
        val n = base(ctx, CH_REMINDER, "alarms")
            .setContentTitle(label.ifBlank { ctx.getString(R.string.clock_dnd_entry) })
            .let { NotifyCardModel.style(it, listOf(text)) }
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setTimeoutAfter(10 * ClockLogic.MINUTE_MS)
            .build()
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.notify(DND_TAG, id.toInt(), n) }
    }

    /** "2 snoozes left", "No snooze left", "Snooze unlimited". */
    fun snoozesLeftText(ctx: Context, alarm: Alarm): String {
        val left = AlarmAlert.snoozesLeft(alarm)
        return when {
            left == null -> ctx.getString(R.string.clock_snoozes_unlimited)
            left == 0 -> ctx.getString(R.string.clock_snoozes_none)
            else -> ctx.resources.getQuantityString(R.plurals.clock_snoozes_left, left, left)
        }
    }

    /** The expanded ring card's own row: its text and the buttons the stock template has no room for (at most two). */
    private fun moreRow(ctx: Context, rows: List<String>, more: List<Pair<String, PendingIntent>>): android.widget.RemoteViews =
        android.widget.RemoteViews(ctx.packageName, R.layout.clock_ring_card).apply {
            // #2088 a custom layout draws at most the model's 13 rows, never its own list
            setTextViewText(R.id.clock_card_text, NotifyCardModel.customRows(rows).joinToString(" · "))
            listOf(R.id.clock_card_more_1, R.id.clock_card_more_2).forEachIndexed { i, id ->
                val m = more.getOrNull(i)
                setViewVisibility(id, if (m == null) android.view.View.GONE else android.view.View.VISIBLE)
                if (m != null) { setTextViewText(id, m.first); setOnClickPendingIntent(id, m.second) }
            }
        }

    /** #2056 the ring card posted again on its own (tag + the service's id). */
    const val RING_TAG = "clock_ring_card"

    /**
     * #2056 the ring card on the ordinary notify path: posted when the one handed to the system with startForeground was not
     * among the notifications at the first look. Same card, same channel, same full-screen intent and mark.
     */
    fun ringFallback(ctx: Context, card: Notification) {
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.notify(RING_TAG, ONGOING_ID, card) }
    }

    fun cancelRingFallback(ctx: Context) {
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(RING_TAG, ONGOING_ID) }
    }

    /**
     * #2056 the service's own notification while [ringFallback]'s card is up: minimal (quiet running channel, no ring mark, no
     * full-screen intent, no buttons), so the ring is one card in the shade, never two.
     */
    fun ringService(ctx: Context, d: ClockData): Notification {
        val top = d.ringing.lastOrNull()
        return base(ctx, CH_RUNNING, "alarms")
            .setContentTitle(d.alarms.firstOrNull { ClockLogic.alarmKey(it.id) == top?.key }?.let { AlarmTitle.of(it, ctx.getString(R.string.clock_alarm)) }
                ?: top?.label?.ifBlank { null } ?: ctx.getString(R.string.clock_alarm))
            .let { NotifyCardModel.style(it, listOf(ctx.getString(R.string.clock_ring_service_text))) }
            .setOngoing(true).setSilent(true)
            .build()
    }

    @Volatile private var snoozedShown = true

    /**
     * #2036 one card per alarm waiting on a snooze: "Snoozed until HH:MM" with Dismiss and Ring now. Posted with plain
     * notify (no service is needed while nothing rings) from every Clock write, so it appears on Snooze and leaves when
     * the alarm rings again, is dismissed, edited or deleted. Quiet channel: it sits in the shade, it does not pop up.
     */
    fun alarmCards(ctx: Context, d: ClockData, now: Long) {
        val snoozed = AlarmAlert.snoozed(d, now)
        if (snoozed.isEmpty() && !snoozedShown) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        channels(ctx)
        val ids = snoozed.map { it.id.toInt() }.toSet()
        runCatching { nm.activeNotifications.filter { it.tag == SNOOZED_TAG && it.id !in ids }.forEach { nm.cancel(SNOOZED_TAG, it.id) } }
        snoozedShown = snoozed.isNotEmpty()
        snoozed.forEach { a ->
            val key = ClockLogic.alarmKey(a.id)
            val until = ClockLogic.timeText(Instant.ofEpochMilli(a.snoozedUntil).atZone(ClockEngine.zone()).let { it.hour * 60 + it.minute })
            val b = base(ctx, CH_SNOOZED, "alarms")
                .setContentTitle(AlarmTitle.of(a, ctx.getString(R.string.clock_alarm)))
                .let { NotifyCardModel.style(it, listOf(ctx.getString(R.string.clock_snoozed_card, until), snoozesLeftText(ctx, a)),
                    collapsedRow = ctx.getString(R.string.clock_snoozed_card, until) + " · " + snoozesLeftText(ctx, a)) }
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setWhen(a.snoozedUntil).setShowWhen(true)
                // the wakeup that rings it removes the card; this is the net under it
                .setTimeoutAfter((a.snoozedUntil - now).coerceAtLeast(0) + ClockLogic.MINUTE_MS)
                .addExtras(android.os.Bundle().apply { putString(AlarmAlert.MARK_SNOOZED, key) })
            AlarmAlert.snoozedActions(key).forEach { act ->
                b.addAction(0, ctx.getString(if (act.label == AlarmAlert.RING_NOW) R.string.clock_ring_now else R.string.clock_dismiss), control(ctx, act.op, act.key))
            }
            // Without the notification grant this is refused: the Alarms page says so (its banner), the snooze itself is set.
            runCatching { nm.notify(SNOOZED_TAG, a.id.toInt(), b.build()) }
        }
    }

    @Volatile private var nextShown = true

    /**
     * #2055 the persistent next-alarm card: while any alarm or Do Not Disturb entry is on, the soonest one (title, day and
     * time, mode or DND action) with the time left in its header (relative to the ring, kept current by the system), and Skip next / Open alarms. Posted with
     * plain notify from every Clock write (save, toggle, delete, skip, a ring or DND entry firing, boot, time change), so it
     * follows the alarms; removed when none is on. Its own silent low channel ([CH_NEXT]): it never pops up or sounds, and it
     * is not the ring's card (no AlarmAlert.MARK), so the ring report (#2036) never counts it. Without the notification grant
     * the post is refused and nothing else changes. Returns what it showed (null: removed).
     */
    fun nextCard(ctx: Context, d: ClockData, now: Long): NextCard.Next? {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return null
        val next = if (NextCard.shown(d)) NextCard.of(d, now, ClockEngine.zone()) else null
        if (next == null) {
            if (nextShown) runCatching { nm.cancel(NextCard.TAG, NextCard.ID) }
            nextShown = false
            return null
        }
        channels(ctx)
        val alarm = d.alarms.first { it.id == next.id }
        val n = base(ctx, CH_NEXT, "alarms")
            .setContentTitle(next.title.ifBlank { AlarmTitle.default(ctx.getString(if (alarm.dnd == DndAction.NONE) R.string.clock_alarm else R.string.clock_dnd_short), alarm.minuteOfDay) })
            .let { NotifyCardModel.style(it, listOf(nextText(ctx, alarm, next, now))) }
            .setSubText(ctx.getString(R.string.clock_next_card_sub))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)
            .setOngoing(true)
            // the time left: the header's time is the ring's moment, which the system draws relative and keeps current ("in 7h",
            // "in 58m"); a per-second chronometer would redraw the shade every second for a card that only needs minutes
            .setShowWhen(true).setWhen(next.at).setUsesChronometer(false)
            .addExtras(android.os.Bundle().apply { putLong(NextCard.TAG, next.id) })
            .addAction(0, ctx.getString(R.string.clock_skip_next), control(ctx, NextCard.OP_SKIP, ClockLogic.alarmKey(next.id)))
            .addAction(0, ctx.getString(R.string.clock_open_alarms), ClockEngine.openIntent(ctx, ClockTools.host(ctx).modeId("alarms")))
            // #2060 Android 14+ lets a swipe remove an ongoing card (FLAG_ONGOING_EVENT is dismissible on every app, a foreground
            // service's card too): the swipe sends this and the card is posted again (ClockEngine.restoreNext)
            .setDeleteIntent(control(ctx, NextCard.OP_REPOST, ClockLogic.alarmKey(next.id)))
            .build()
        nextShown = true
        runCatching { nm.notify(NextCard.TAG, NextCard.ID, n) }
        return next
    }

    /** #2060 whether the next-alarm card is among this app's active notifications right now (the real state, never a flag). */
    fun nextListed(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(NotificationManager::class.java)?.activeNotifications?.any { it.tag == NextCard.TAG && it.id == NextCard.ID } == true
    }.getOrDefault(false)

    /** #2055 the card's line: "Tomorrow 07:00 · Hybrid: 1 min vibration, then sound", "Today 22:00 · DND on", "Tue 8 Dec 07:00 · Sound". */
    fun nextText(ctx: Context, alarm: Alarm, next: NextCard.Next, now: Long): String {
        val day = when (NextCard.dayOffset(next, now, ClockEngine.zone())) {
            0L -> ctx.getString(R.string.clock_today)
            1L -> ctx.getString(R.string.clock_tomorrow)
            else -> java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.getDefault())
                .format(java.time.LocalDate.ofEpochDay(next.epochDay))
        }
        val what = when (next.kind) {
            NextCard.KIND_DND_ON -> ctx.getString(R.string.clock_dnd_on_short)
            NextCard.KIND_DND_OFF -> ctx.getString(R.string.clock_dnd_off_short)
            else -> modeText(ctx, alarm)
        }
        return ctx.getString(R.string.clock_next_card_text, day, ClockLogic.timeText(next.minuteOfDay), what)
    }

    /** One notification per running or paused timer, with its own controls; the rest are removed. */
    fun timers(ctx: Context, d: ClockData, now: Long) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val shown = d.timers.filter { it.state == TimerState.RUNNING || it.state == TimerState.PAUSED }
        val ids = shown.map { it.id.toInt() }.toSet()
        runCatching { nm.activeNotifications.filter { it.tag == TIMER_TAG && it.id !in ids }.forEach { nm.cancel(TIMER_TAG, it.id) } }
        shown.forEach { t ->
            val key = ClockLogic.timerKey(t.id)
            val running = t.state == TimerState.RUNNING
            val b = base(ctx, CH_RUNNING, "timers")
                .setContentTitle(t.label.ifBlank { ctx.getString(R.string.clock_timer) })
                .setOngoing(running)
                .addAction(0, ctx.getString(if (running) R.string.clock_pause else R.string.clock_resume), control(ctx, if (running) "timer_pause" else "timer_start", key))
                .addAction(0, ctx.getString(R.string.clock_plus_minute), control(ctx, "timer_add", key))
                .addAction(0, ctx.getString(R.string.clock_reset), control(ctx, "timer_reset", key))
            if (running) b.setUsesChronometer(true).setChronometerCountDown(true).setWhen(t.endsAt).setShowWhen(true)
            else NotifyCardModel.style(b, listOf(ctx.getString(R.string.clock_paused_left, ClockLogic.countdown(ClockLogic.remaining(t, now)))))
            runCatching { nm.notify(TIMER_TAG, t.id.toInt(), b.build()) }
        }
    }

    /** A quiet alarm (the bedtime reminder) fired. */
    fun reminder(ctx: Context, label: String) {
        channels(ctx)
        val n = base(ctx, CH_REMINDER, "bedtime")
            .setContentTitle(label.ifBlank { ctx.getString(R.string.clock_bedtime) })
            .let { NotifyCardModel.style(it, listOf(ctx.getString(R.string.clock_bedtime_text))) }
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .build()
        // Without POST_NOTIFICATIONS this is refused; the reminder is the notification, so there is nothing else to do.
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.notify(REMINDER_ID, n) }
    }

    fun pomodoroName(ctx: Context, p: PomodoroPhase): String = ctx.getString(when (p) {
        PomodoroPhase.WORK -> R.string.clock_phase_work
        PomodoroPhase.SHORT_BREAK -> R.string.clock_short_break
        PomodoroPhase.LONG_BREAK -> R.string.clock_long_break
    })

    fun phaseName(ctx: Context, k: ClockLogic.PhaseKind): String = ctx.getString(when (k) {
        ClockLogic.PhaseKind.WORK -> R.string.clock_phase_work
        ClockLogic.PhaseKind.REST -> R.string.clock_phase_rest
        ClockLogic.PhaseKind.LONG_REST -> R.string.clock_phase_long_rest
    })
}
