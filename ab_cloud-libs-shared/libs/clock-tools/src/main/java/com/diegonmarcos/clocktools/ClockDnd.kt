package com.diegonmarcos.clocktools

import android.app.NotificationManager
import android.content.Context
import android.util.Log

/**
 * #2054 (6) the Android half of a Do Not Disturb entry ([DndAction], [DndRule]): at its time it turns Do Not Disturb on (the
 * PRIORITY filter, with alarms allowed through so a ringing alarm still rings) or off (ALL), and posts a short notification
 * saying what it did, or, without the notification-policy access, why it could not act. The access is the user's to give in
 * the system's "Do Not Disturb access" list (asked through libs:perms, [PERM]); the Alarms page shows its real state ([granted]) and asks for it.
 */
object ClockDnd {
    const val TAG = "ClockDnd"

    private fun nm(ctx: Context): NotificationManager? = ctx.getSystemService(NotificationManager::class.java)

    /** The notification-policy access, as the phone holds it now. */
    fun granted(ctx: Context): Boolean = runCatching { nm(ctx)?.isNotificationPolicyAccessGranted == true }.getOrDefault(false)

    /** The phone's interruption filter now (DndRule.FILTER_*), 0 when unknown. */
    fun filter(ctx: Context): Int = runCatching { nm(ctx)?.currentInterruptionFilter ?: 0 }.getOrDefault(0)

    /** #2054 the libs:perms catalogue id of the access (asked through libs:perms, the one place that asks: rule #1515). */
    const val PERM = "dnd_access"

    /** The entry [id] ([action], titled [label]) fired: act on the phone, then say so. Returns what happened. */
    fun fire(ctx: Context, id: Long, action: DndAction, label: String): DndRule.Outcome {
        val nm = nm(ctx) ?: return DndRule.Outcome.NOTHING
        val outcome = DndRule.outcome(action, granted(ctx))
        if (outcome == DndRule.Outcome.APPLIED) {
            runCatching {
                // before Android 9 alarms always pass the PRIORITY filter (the alarms category is API 28)
                if (action == DndAction.ON && android.os.Build.VERSION.SDK_INT >= 28) {
                    // a ringing alarm must still ring while it is on: the policy lets alarms through (nothing else is changed)
                    val p = nm.notificationPolicy
                    val want = DndRule.categoriesAfter(action, p.priorityCategories)
                    if (want != p.priorityCategories) nm.notificationPolicy = NotificationManager.Policy(want, p.priorityCallSenders, p.priorityMessageSenders, p.suppressedVisualEffects)
                }
                DndRule.filterFor(action)?.let { nm.setInterruptionFilter(it) }
            }.onFailure { Log.w(TAG, "could not change Do Not Disturb", it) }
        }
        runCatching { Log.i(TAG, "entry=$id action=${action.id} outcome=$outcome filter=${filter(ctx)}") }
        ClockNotifications.dndNote(ctx, id, action, label, outcome)
        return outcome
    }
}
