package com.diegonmarcos.superapp.core

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * THE two kinds of persistent notification a fleet app may post. Android files a notification under
 * "Background activities / app is running in the background" exactly when it is the notification of a
 * foreground service, so the split is the whole point:
 *
 *  1. [keepAliveNotification] is the notification of an app that IS being kept alive (a service holding the
 *     process: the web server's servers, the terminals' sessions and sshd, Mail's push connection, the Store's
 *     update queue). It is ongoing, cannot be swiped while the service lives, carries live data (a title and
 *     lines) and a Stop action, and goes to [startKeepAlive] (startForeground with the right type). It lives on
 *     the "Background service" channel (#1965: MIN, silent; was "Running / Keep-alive", LOW), and its card is mirrored to
 *     the hub's one "Background Apps" group (BackgroundApps).
 *
 *  2. [dataWidgetNotification] is a standing information card (Weather, Health, Battery). It is ongoing and
 *     pinned, on its own channel, but it is posted with plain NotificationManager.notify ([post]) and is never
 *     handed to startForeground, so it is NOT a foreground-service notification and Android does not list the
 *     app as "kept alive" for it. Nothing here starts or needs a service; the owner schedules its refreshes.
 *
 * Guard: FleetNotifyTest (JVM/Robolectric).
 */
object FleetNotify {
    const val CHANNEL_KEEP_ALIVE = "fleet_keep_alive"
    const val CHANNEL_KEEP_ALIVE_NAME = "Running / Keep-alive"
    const val CHANNEL_DATA_WIDGET = "fleet_data_widget"
    const val CHANNEL_DATA_WIDGET_NAME = "Info widgets"
    const val STOP_LABEL = "Stop"

    /**
     * #1965 The channel every keep-alive (foreground-service) card is posted on now: MIN importance, silent, collapsed below the
     * shade's "Background Apps" group that the hub (BackgroundApps) posts with the rich cards. A NEW id: an existing channel's
     * importance cannot be lowered by the app, so the old [CHANNEL_KEEP_ALIVE] (LOW) is left as it was and no longer posted on.
     * Legal on Android 14/15: the service still calls startForeground with its declared type; only the channel changed.
     */
    const val CHANNEL_BACKGROUND_SERVICE = "fleet_background_service"
    const val CHANNEL_BACKGROUND_SERVICE_NAME = "Background service"

    /**
     * #1944 THE one group of every "running in the background" card (Cloud Store, Cloud Mail, Cloud Nav): the shared group key,
     * declared once. Android groups per posting package, so each app's own cards sit under this key and one summary card
     * ([backgroundSummary], id [SUMMARY_ID]); the SuperApp Notify centre mirrors them all through its phone-notification listener.
     * The channel is the shared [CHANNEL_KEEP_ALIVE] one. Opt-in: a card joins by passing [GROUP_RUNNING] as `groupKey`.
     */
    const val GROUP_RUNNING = "fleet_running_in_background"
    const val SUMMARY_ID = 0x6C60
    const val SUMMARY_TITLE = "Running in the background"

    /** An extra button (the terminals' wake-lock toggle). */
    class Action(val icon: Int, val label: String, val intent: PendingIntent)

    /**
     * The shared channels are made through [SilentChannels.ensure] like every channel of the fleet (Cloud Store's
     * notifications are silent: there it is a `_silent_v2` id, and the id returned is the one to post on). Idempotent: a
     * channel that exists is never touched, so what the user set in Android's settings is kept. LOW importance, no sound.
     */
    @JvmStatic
    fun keepAliveChannel(ctx: Context): String =
        SilentChannels.ensure(ctx, CHANNEL_BACKGROUND_SERVICE, CHANNEL_BACKGROUND_SERVICE_NAME, NotificationManager.IMPORTANCE_MIN) {
            description = "An app that is kept running in the background, with what it is doing. The same card, with buttons, " +
                "is in the Background Apps group."
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
        }

    /**
     * #2101 RETIRED. This was a blocked (importance none) channel meant to hide Cloud Mail's and Cloud Store's foreground-service
     * notifications. It never worked: Android raises the channel of a foreground-service notification to LOW when it is NONE or MIN
     * (NotificationManagerService.enqueueNotificationInternal, "Increase the importance of fgs/uij notifications", Android 15 line
     * ~7473), so the card was drawn anyway. Cloud Mail and Cloud Store now post nothing of their own: the SuperApp keeps their process
     * alive by binding it ([FleetHost]) and shows their card. The id is kept only so [retireOwnNotifications] deletes it.
     */
    const val CHANNEL_BACKGROUND_HIDDEN = "fleet_background_hidden"

    /**
     * #2101 The card of a background app as the SuperApp shows it (the "Background Apps" hub card), WITHOUT a notification of the app's
     * own: the same fields and buttons [keepAliveNotification] puts on its card, for an app that posts no notification at all (Cloud
     * Mail, Cloud Store). Publish it with [publishCard].
     */
    @JvmStatic
    @JvmOverloads
    fun keepAliveCard(
        ctx: Context,
        title: String,
        lines: List<String>,
        stop: PendingIntent,
        contentIntent: PendingIntent? = null,
        extraActions: List<Action> = emptyList(),
        stopLabel: String = STOP_LABEL,
        cardKind: String = BackgroundCards.OTHER,
        cardFields: List<BackgroundApps.Field>? = null,
        cardButtons: List<BackgroundApps.Button>? = null,
        cardApp: String? = null,
        id: Int = 0,
    ): BackgroundApps.Card {
        val buttons = cardButtons ?: (listOf(BackgroundApps.Button(BackgroundCards.STOP, stopLabel, stop)) +
            listOfNotNull(contentIntent?.let { BackgroundApps.Button(BackgroundCards.OPEN, "Open", it) }) +
            extraActions.map { BackgroundApps.Button(BackgroundCards.OTHER, it.label, it.intent) })
        return BackgroundApps.Card(ctx.packageName, id, cardKind, cardApp ?: appLabel(ctx), title,
            cardFields ?: BackgroundApps.freeFields(lines), buttons, contentIntent)
    }

    /** #2101 Send [card] to the SuperApp's hub under [id] (no notification of this app is posted). */
    @JvmStatic
    fun publishCard(ctx: Context, id: Int, card: BackgroundApps.Card) = BackgroundApps.publish(ctx, card.copy(id = id))

    /**
     * #2101 First start of a version that posts no notification of its own: cancel every notification this app left in the shade (the
     * old keep-alive, progress and group-summary cards survive an upgrade) and delete the channels they rode, legacy and `_silent_v2`
     * ids alike. Once per [versionCode] (a later new-mail alert is not cancelled by the next start). Returns true when it ran.
     */
    @JvmStatic
    fun retireOwnNotifications(ctx: Context, versionCode: Long, channels: List<String>): Boolean {
        val prefs = ctx.getSharedPreferences("fleet_notify_retire", Context.MODE_PRIVATE)
        if (prefs.getLong("done", -1L) == versionCode) return false
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.cancelAll() }
        channels.flatMap { listOf(it, it + SilentChannels.SUFFIX) }.distinct().forEach { runCatching { nm.deleteNotificationChannel(it) } }
        prefs.edit().putLong("done", versionCode).apply()
        return true
    }

    /** #2101 The channels Cloud Mail and Cloud Store posted their own keep-alive, progress and summary cards on (all retired). */
    val RETIRED_OWN_CHANNELS = listOf(CHANNEL_KEEP_ALIVE, CHANNEL_BACKGROUND_SERVICE, CHANNEL_BACKGROUND_HIDDEN)

    private fun dataWidgetChannel(ctx: Context): String =
        SilentChannels.ensure(ctx, CHANNEL_DATA_WIDGET, CHANNEL_DATA_WIDGET_NAME, NotificationManager.IMPORTANCE_LOW) {
            description = "Standing information cards (weather, health, battery)."
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
        }

    // #2088 the text rule is NotifyCardModel: the collapsed row is the content text, at most 13 rows are the big style.

    // ── 1. keep-alive (foreground service) ───────────────────────────────

    /**
     * The notification of a service that keeps the app alive. [stop] is the Stop action's intent (the service's
     * own ACTION_STOP, labelled [stopLabel] so an app may localise it); [extraActions] are further buttons. Pass it to [startKeepAlive], then refresh it with
     * [post] under the same id as the data changes.
     */
    @JvmStatic
    @JvmOverloads
    fun keepAliveNotification(
        ctx: Context,
        smallIcon: Int,
        title: String,
        lines: List<String>,
        stop: PendingIntent,
        contentIntent: PendingIntent? = null,
        extraActions: List<Action> = emptyList(),
        channelId: String? = null,
        color: Int = 0,
        stopLabel: String = STOP_LABEL,
        groupKey: String? = null,
        cardKind: String = BackgroundCards.OTHER,
        cardFields: List<BackgroundApps.Field>? = null,
        cardButtons: List<BackgroundApps.Button>? = null,
        cardApp: String? = null,
    ): Notification {
        val channel = channelId ?: keepAliveChannel(ctx)
        val b = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(smallIcon)
            .setContentTitle(title)
            .setContentText(NotifyCardModel.collapsed(lines))
            .setStyle(NotificationCompat.BigTextStyle().bigText(NotifyCardModel.bigText(lines)))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (color != 0) b.setColor(color)
        if (groupKey != null) b.setGroup(groupKey).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
        if (contentIntent != null) b.setContentIntent(contentIntent)
        b.addAction(0, stopLabel, stop)
        extraActions.forEach { b.addAction(it.icon, it.label, it.intent) }
        // #1965 the card the hub's "Background Apps" group shows for this app: the declared fields (else these lines) and buttons
        // (else Stop, Open and the extra actions), published by [startKeepAlive] / [post] under the id the card is posted with.
        val card = keepAliveCard(ctx, title, lines, stop, contentIntent, extraActions, stopLabel, cardKind, cardFields, cardButtons, cardApp)
        b.addExtras(android.os.Bundle().apply { putBundle(BackgroundApps.X_MARK, BackgroundApps.toBundle(card)) })
        // Android 14 made foreground-service notifications swipeable; NO_CLEAR keeps it for the service's life.
        return b.build().apply { flags = flags or Notification.FLAG_NO_CLEAR or Notification.FLAG_ONGOING_EVENT }
    }

    /** #1944 The group summary card of [GROUP_RUNNING]: ongoing, silent, naming the app and what runs. Post it with [postBackgroundSummary]. */
    @JvmStatic
    @JvmOverloads
    fun backgroundSummary(ctx: Context, smallIcon: Int, appName: String, lines: List<String> = emptyList(), contentIntent: PendingIntent? = null): Notification {
        val b = NotificationCompat.Builder(ctx, keepAliveChannel(ctx))
            .setSmallIcon(smallIcon)
            .setContentTitle(SUMMARY_TITLE)
            .setContentText(NotifyCardModel.collapsed(lines).ifEmpty { appName })
            .setStyle(NotificationCompat.InboxStyle().also { st -> NotifyCardModel.expanded1(lines).forEach { st.addLine(it) } }.setSummaryText(appName))
            .setGroup(GROUP_RUNNING).setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
        if (contentIntent != null) b.setContentIntent(contentIntent)
        return b.build().apply { flags = flags or Notification.FLAG_NO_CLEAR or Notification.FLAG_ONGOING_EVENT }
    }

    /** #1944 Post (or refresh) the group summary. Call when the app starts running in the background. */
    @JvmStatic
    @JvmOverloads
    fun postBackgroundSummary(ctx: Context, smallIcon: Int, appName: String, lines: List<String> = emptyList(), contentIntent: PendingIntent? = null) {
        post(ctx, SUMMARY_ID, backgroundSummary(ctx, smallIcon, appName, lines, contentIntent))
    }

    /** #1944 Remove the group summary. Call when the app stops running in the background. #1965: its hub cards go with it. */
    @JvmStatic
    fun cancelBackgroundSummary(ctx: Context) {
        (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(SUMMARY_ID)
        BackgroundApps.retract(ctx)
    }

    /** #1965 Take this app's card [id] out of the hub's "Background Apps" group (a keep-alive that stops without the #1944 summary). */
    @JvmStatic
    fun retractCard(ctx: Context, id: Int) = BackgroundApps.retract(ctx, id)

    /** #1965 Put [card] on a keep-alive built without [keepAliveNotification] (Nav's tracker card), so [startKeepAlive] / [post] publish it. */
    @JvmStatic
    fun attachCard(n: Notification, card: BackgroundApps.Card): Notification =
        n.apply { extras.putBundle(BackgroundApps.X_MARK, BackgroundApps.toBundle(card)) }

    private fun appLabel(ctx: Context): String =
        runCatching { ctx.applicationInfo.loadLabel(ctx.packageManager).toString() }.getOrDefault(ctx.packageName)

    /** startForeground with a type; [type] 0 means none (below the API that has types). */
    @JvmStatic
    @JvmOverloads
    fun startKeepAlive(service: Service, id: Int, notification: Notification, type: Int = specialUseType()) {
        ServiceCompat.startForeground(service, id, notification, type)
        BackgroundApps.fromNotification(notification, id)?.let { BackgroundApps.publish(service, it) }   // #1965
    }

    /** specialUse where the platform has it (API 34), else 0: the type of a keep-alive that fits no predefined one. */
    @JvmStatic
    fun specialUseType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0

    /** dataSync where the platform has it (API 29), else 0. */
    @JvmStatic
    fun dataSyncType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0

    // ── 2. data widget (NOT a foreground service) ────────────────────────

    /**
     * The builder of a standing info card, for an owner that adds its own touches (group, actions) before build().
     * [pinned] false lets the user swipe it. It sets no foreground-service behaviour and starts nothing.
     */
    @JvmStatic
    @JvmOverloads
    fun dataWidgetBuilder(
        ctx: Context,
        smallIcon: Int,
        title: String,
        lines: List<String>,
        contentIntent: PendingIntent? = null,
        channelId: String? = null,
        pinned: Boolean = true,
        color: Int = 0,
        subText: String? = null,
    ): NotificationCompat.Builder {
        val channel = channelId ?: dataWidgetChannel(ctx)
        val b = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(smallIcon)
            .setContentTitle(title)
            .setContentText(NotifyCardModel.collapsed(lines))
            .setOngoing(pinned)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
        if (lines.size > 1) b.setStyle(NotificationCompat.BigTextStyle().bigText(NotifyCardModel.bigText(lines)))
        if (color != 0) b.setColor(color)
        if (subText != null) b.setSubText(subText)
        if (contentIntent != null) b.setContentIntent(contentIntent)
        return b
    }

    @JvmStatic
    @JvmOverloads
    fun dataWidgetNotification(
        ctx: Context,
        smallIcon: Int,
        title: String,
        lines: List<String>,
        contentIntent: PendingIntent? = null,
        channelId: String? = null,
        pinned: Boolean = true,
        color: Int = 0,
        subText: String? = null,
    ): Notification {
        val n = dataWidgetBuilder(ctx, smallIcon, title, lines, contentIntent, channelId, pinned, color, subText).build()
        return if (pinned) n.apply { flags = flags or Notification.FLAG_NO_CLEAR or Notification.FLAG_ONGOING_EVENT } else n
    }

    /** Plain notify: how a data widget (and a keep-alive refresh) is posted. Never startForeground. */
    @JvmStatic
    fun post(ctx: Context, id: Int, notification: Notification) {
        (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(id, notification)
        BackgroundApps.fromNotification(notification, id)?.let { BackgroundApps.publish(ctx, it) }   // #1965 a keep-alive refresh
    }
}
