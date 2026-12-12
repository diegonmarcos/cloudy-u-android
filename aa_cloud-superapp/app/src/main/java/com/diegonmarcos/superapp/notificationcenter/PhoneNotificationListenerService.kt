package com.diegonmarcos.superapp.notificationcenter

import android.app.Notification
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Captures every system notification the user grants us access to and
 * funnels them into [PhoneNotificationStore]. The store is then read
 * back by the Infos/Admin "Phone Notifications" panel.
 *
 * Wiring:
 *   • Manifest declares this service with BIND_NOTIFICATION_LISTENER_SERVICE.
 *   • User opens Settings → Special access → Notification access and
 *     toggles us on (the panel CTA fires that intent directly).
 *   • Android then calls [onListenerConnected] and starts delivering
 *     onNotificationPosted callbacks. On connect we also seed the store
 *     with [getActiveNotifications] so the panel isn't empty on first
 *     grant.
 *
 * Filtered out: our own SuperApp's notifications (already shown in the
 * in-app Notifications panel right above this one) and notifications
 * with empty title AND text (those are usually FLAG_FOREGROUND_SERVICE
 * ongoing service notifications with no displayable body — Bluetooth
 * connected, VPN active, etc.).
 *
 * Not every post is recorded in full: [PhoneNotifIntake] decides per notification key. A re-post with the same title and
 * text only moves the entry's time; a burst of changes is recorded at most once per [PhoneNotifIntake.MIN_GAP_MS], the
 * last state always included. The history shows the same entries; an app that re-posts every second no longer costs a
 * PNG encode and a disk write every second.
 */
class PhoneNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = this // #1689 Super power saving unbinds through it
        runCatching {
            for (sbn in activeNotifications.orEmpty()) record(sbn)
        }
        LiveAlarms.changed() // #2036 an alarm already ringing when the listener connects gets its live card
        // #1965 a fleet app that died while this listener was away left its "Background Apps" card behind: keep only live sources.
        // #2101 a fleet app whose foreground notification is not drawn (its card is the hub's: blocked channel) is still live: its own
        // answer over its fleet door says so (BackgroundStatus), asked off the main thread; the shade alone would drop a running app's card.
        val shadeLive = activeNotifications.orEmpty()
            .filter { it.notification.extras.containsKey(com.diegonmarcos.superapp.core.BackgroundApps.X_MARK) }
            .map { it.packageName to it.id }.toSet()
        val hubSources = activeNotifications.orEmpty().filter { it.notification.channelId == BackgroundSection.HUB_CHANNEL }
            .mapNotNull { n -> n.notification.extras.getString(com.diegonmarcos.superapp.core.BackgroundApps.X_SOURCE_PKG)?.let { it to n.notification.extras.getInt(com.diegonmarcos.superapp.core.BackgroundApps.X_SOURCE_ID) } }
        val app = applicationContext
        Thread {
            runCatching {
                val answered = hubSources.filter { it !in shadeLive }.map { it.first }.distinct().mapNotNull { p ->
                    com.diegonmarcos.superapp.devtools.BackgroundStatus.ask(app, p)?.takeIf { it.running }?.let { p to it.id }
                }.toSet()
                com.diegonmarcos.superapp.core.BackgroundApps.reconcile(app, shadeLive + answered)
            }
        }.start()
    }

    /** #1965 a fleet keep-alive left the shade (its service stopped or its process died): its "Background Apps" card goes too. */
    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        // #2036 a ring or snoozed card left the shade (stopped, snoozed, rang again): the Notify page's live card follows.
        if (sbn != null && LiveAlarms.marked(sbn.notification)) LiveAlarms.changed()
        if (sbn == null || sbn.packageName == packageName) return
        if (!sbn.notification.extras.containsKey(com.diegonmarcos.superapp.core.BackgroundApps.X_MARK)) return
        runCatching { com.diegonmarcos.superapp.core.BackgroundApps.hubRetract(this, sbn.packageName, sbn.id) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null && LiveAlarms.marked(sbn.notification)) LiveAlarms.changed() // #2036 the live alarm card
        if (sbn != null) com.diegonmarcos.superapp.xray.EngineProfiler.time("notify", "intake") { record(sbn) }
    }

    override fun onListenerDisconnected() {
        if (connected === this) connected = null
        flushHeld()
        super.onListenerDisconnected()
    }

    /** #1689 the bound instance, for Super power saving's requestUnbind. */
    companion object {
        @Volatile private var connected: PhoneNotificationListenerService? = null

        /** #2017 One notification still in the shade, as the Inboxes unread report counts it. [channel] / [conversation] are blank when the app gives none. */
        data class Active(val key: String, val pkg: String, val appLabel: String, val title: String, val text: String, val ts: Long,
                          val channel: String, val conversation: String)

        /**
         * #2017 The notifications in the shade right now, read from the live listener (never from the history store): other apps'
         * only, no ongoing (persistent) ones, no group summaries, none without a title and a text. Null = the listener is not
         * connected, so nothing can be counted.
         */
        fun active(): List<Active>? {
            val c = connected ?: return null
            return runCatching {
                val ranking = c.currentRanking
                val r = NotificationListenerService.Ranking()
                c.activeNotifications.orEmpty().mapNotNull { sbn ->
                    val n = sbn.notification ?: return@mapNotNull null
                    if (sbn.packageName == c.packageName || sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return@mapNotNull null
                    val title = n.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                    val text = n.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                    if (title.isBlank() && text.isBlank()) return@mapNotNull null
                    val channel = if (ranking != null && ranking.getRanking(sbn.key, r)) r.channel?.name?.toString().orEmpty() else ""
                    val label = runCatching { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
                    Active(sbn.key, sbn.packageName, label, title, text, sbn.postTime, channel,
                        n.extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty())
                }
            }.getOrNull()
        }
        /**
         * #2036 the notifications in the shade that carry the clock lib's mark (a ringing or snoozed alarm of any fleet
         * app, this one included), with their buttons. Null = the listener is not connected.
         */
        fun liveAlarms(): List<LiveAlarms.Posted>? {
            val c = connected ?: return null
            return runCatching {
                c.activeNotifications.orEmpty().mapNotNull { sbn ->
                    val n = sbn.notification ?: return@mapNotNull null
                    if (!LiveAlarms.marked(n)) return@mapNotNull null
                    val label = runCatching { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
                    LiveAlarms.Posted(sbn.packageName, label, n)
                }
            }.getOrNull()
        }
        /**
         * #2055 other apps' background cards in the shade now (ongoing, or a foreground service's), read from the live
         * listener for Notify > Cards > Background ([BackgroundSection]). Null = the listener is not connected.
         */
        fun background(): List<StatusBarNotification>? {
            val c = connected ?: return null
            return runCatching {
                c.activeNotifications.orEmpty().filter { sbn ->
                    val n = sbn.notification
                    n != null && sbn.packageName != c.packageName && (sbn.isOngoing || n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0)
                }
            }.getOrNull()
        }
        fun unbindSelf(): Boolean = runCatching {
            val c = connected ?: return@runCatching false
            if (android.os.Build.VERSION.SDK_INT >= 24) { c.requestUnbind(); true } else false
        }.getOrDefault(false)
    }

    override fun onDestroy() {
        if (connected === this) connected = null
        flushHeld()
        super.onDestroy()
    }

    /** The posts held back by the per-key gap, newest per key. Main thread only (the listener's callbacks arrive there). */
    private val held = HashMap<String, StatusBarNotification>()
    /** Keys with a wait already queued. Main thread only. */
    private val scheduled = HashSet<String>()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** The service is going: nothing held is lost, and the history is on disk. */
    private fun flushHeld() {
        runCatching {
            val l = held.values.toList(); held.clear()
            l.forEach { recordHeld(it) }
            PhoneNotificationStore.flush(this)
        }
    }

    private fun recordHeld(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        val title = n.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text  = n.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        PhoneNotifIntake.commit(sbn.key, PhoneNotifIntake.signature(title, text), SystemClock.elapsedRealtime())
        store(sbn, n, title, text)
    }

    private fun record(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg == packageName) return
        if (!AppSwitches.pushAllowed(this, pkg)) return // Apps Push Notifications: the owner muted this app
        val n = sbn.notification ?: return
        val extras = n.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text  = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val key = sbn.key
        val sig = PhoneNotifIntake.signature(title, text)
        when (PhoneNotifIntake.decide(key, sig, SystemClock.elapsedRealtime())) {
            // RECORD and TOUCH are the newest state of this key: an older post still held must not be recorded after it.
            PhoneNotifIntake.Verdict.RECORD -> { held.remove(key); store(sbn, n, title, text) }
            PhoneNotifIntake.Verdict.TOUCH -> {
                held.remove(key)
                // Same title and text: only the time moved. The thread / reply intents are refreshed (they are in memory).
                if (PhoneNotificationStore.touch(this, key, sbn.postTime)) keepIntents(key, n)
                else { PhoneNotifIntake.commit(key, sig, SystemClock.elapsedRealtime()); store(sbn, n, title, text) }
            }
            PhoneNotifIntake.Verdict.HOLD -> {
                // Changed again inside the gap: keep the newest. When the wait ends it goes through this same door again,
                // so it is recorded only if the gap is really over (else it is held once more), never twice, never early.
                held[key] = sbn
                if (scheduled.add(key))
                    main.postDelayed({ scheduled.remove(key); held.remove(key)?.let { runCatching { record(it) } } }, PhoneNotifIntake.MIN_GAP_MS)
            }
        }
    }

    private fun keepIntents(key: String, n: Notification) {
        // Boards ▸ Inboxes opens the thread itself when the app left one.
        com.diegonmarcos.superapp.boards.ThreadIntents.put(key, n.contentIntent)
        // The inline-reply action, if the app offers one: the Reply pill of the Notify / Inbox boxes sends through it.
        ReplyActions.capture(key, n)
    }

    /** The full record: the history entry, the avatar, the thread and reply intents. */
    private fun store(sbn: StatusBarNotification, n: Notification, title: String, text: String) {
        val pkg = sbn.packageName
        val appLabel = runCatching {
            val pm = packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        PhoneNotificationStore.push(this, PhoneNotificationStore.Entry(
            key         = sbn.key,
            ts          = sbn.postTime,
            packageName = pkg,
            appLabel    = appLabel,
            title       = title,
            text        = text,
        ))
        // The sender / large-icon avatar, 40dp in the cache, drawn round on the right of the row.
        NotifAvatars.capture(this, sbn.key, n)
        keepIntents(sbn.key, n)
    }
}
