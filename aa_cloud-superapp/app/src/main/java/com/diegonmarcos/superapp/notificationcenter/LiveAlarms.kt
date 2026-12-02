package com.diegonmarcos.superapp.notificationcenter

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import com.diegonmarcos.clocktools.AlarmAlert
import com.diegonmarcos.clocktools.ClockEngine
import com.diegonmarcos.clocktools.ClockNotifications
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * #2036 the alarms that ring or wait on a snooze RIGHT NOW, for the live card on top of the Notify page. Two sources, no
 * list of apps: this app's own clock store (libs:clock-tools, when an alarm rings here), and every notification in the
 * shade that carries the clock lib's mark (AlarmAlert.MARK / MARK_SNOOZED: Cloud Tasks' ring card, read through the
 * notification listener when the user granted it). The card's buttons are the notification's own (Stop, Snooze, +5 min,
 * +10 min, Dismiss), sent as that notification would send them, so the app that rings stays the one that owns the alarm.
 */
object LiveAlarms {
    class Button(val label: String, val intent: PendingIntent)

    data class Card(val id: String, val pkg: String, val app: String, val title: String, val text: String, val snoozed: Boolean, val since: Long, val buttons: List<Button>)

    /** One marked notification as the listener hands it over. */
    class Posted(val pkg: String, val app: String, val notification: Notification)

    /** Bumped by the notification listener when a marked notification is posted or leaves the shade. */
    val epoch = MutableStateFlow(0L)

    fun changed() { epoch.value = epoch.value + 1 }

    fun marked(n: Notification?): Boolean {
        val x = n?.extras ?: return false
        return x.containsKey(AlarmAlert.MARK) || x.containsKey(AlarmAlert.MARK_SNOOZED)
    }

    /** How many of a card's buttons are drawn: all of a ring; of another app's snoozed card only the first (Dismiss). */
    fun shownButtons(ringing: Boolean, own: Boolean, count: Int): Int = if (ringing || own) count else minOf(count, 1)

    /**
     * The card of one marked notification, or null when it carries no mark. Ring now on ANOTHER app's snoozed card is left
     * out: it would make that app start its ring service from the background, which Android refuses.
     */
    fun card(pkg: String, app: String, own: Boolean, n: Notification): Card? {
        val x = n.extras ?: return null
        val ring = x.getString(AlarmAlert.MARK)
        val key = ring ?: x.getString(AlarmAlert.MARK_SNOOZED) ?: return null
        val actions = n.actions.orEmpty().filter { it.actionIntent != null && !it.title.isNullOrBlank() }
        return Card(
            id = "$pkg/$key", pkg = pkg, app = app,
            title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            text = x.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
            snoozed = ring == null, since = n.`when`,
            buttons = actions.take(shownButtons(ring != null, own, actions.size)).map { Button(it.title.toString(), it.actionIntent) },
        )
    }

    /** Ringing first, then snoozed, each oldest first; one card per alarm even when both sources see it. */
    fun order(cards: List<Card>): List<Card> = cards.distinctBy { it.id }.sortedWith(compareBy({ it.snoozed }, { it.since }))

    fun cards(ctx: Context, appLabel: String): List<Card> {
        val out = mutableListOf<Card>()
        // This app's own store: an alarm that rings here is shown even without the notification-listener grant.
        runCatching {
            val d = ClockEngine.load(ctx)
            if (d.ringing.isNotEmpty()) card(ctx.packageName, appLabel, true, ClockNotifications.ongoing(ctx, d, ClockEngine.now()))?.let { out += it }
        }
        runCatching {
            PhoneNotificationListenerService.liveAlarms().orEmpty().forEach { p -> card(p.pkg, p.app, p.pkg == ctx.packageName, p.notification)?.let { out += it } }
        }
        return order(out)
    }
}
