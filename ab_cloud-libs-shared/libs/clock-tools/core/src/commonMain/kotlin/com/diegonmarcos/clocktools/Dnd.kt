package com.diegonmarcos.clocktools

/**
 * #2054 (6) a Do Not Disturb entry on the Alarms page: at its time and on its repeat days it turns Do Not Disturb ON or OFF
 * (chosen per entry) and posts a short notification; it never rings. [NONE] is every ordinary alarm (and every alarm stored
 * before #2054). [id] is the stored form.
 */
enum class DndAction(val id: String) {
    NONE(""), ON("on"), OFF("off");

    companion object {
        fun of(id: String?): DndAction = entries.firstOrNull { it.id == id && it != NONE } ?: NONE
    }
}

/**
 * #2054 (6) what a Do Not Disturb entry does to the phone, as pure rules (the numbers are the platform's NotificationManager
 * constants, so the JVM suites hold them without Android). Turning it ON sets the PRIORITY filter (the system's own "Do Not
 * Disturb on") and makes sure the policy lets alarms through, so a ringing alarm still rings while it is on; OFF goes back to
 * ALL. Without the notification-policy access nothing is changed and the entry says why.
 */
object DndRule {
    /** NotificationManager.INTERRUPTION_FILTER_* */
    const val FILTER_ALL = 1
    const val FILTER_PRIORITY = 2
    const val FILTER_NONE = 3
    const val FILTER_ALARMS = 4
    /** NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS (API 28). */
    const val CATEGORY_ALARMS = 1 shl 5

    enum class Outcome { APPLIED, NO_ACCESS, NOTHING }

    /** The interruption filter [a] sets, or null for an ordinary alarm. */
    fun filterFor(a: DndAction): Int? = when (a) {
        DndAction.ON -> FILTER_PRIORITY
        DndAction.OFF -> FILTER_ALL
        DndAction.NONE -> null
    }

    /** The policy's priority categories once [a] has acted: ON adds alarms (never removes anything the user allowed). */
    fun categoriesAfter(a: DndAction, categories: Int): Int = if (a == DndAction.ON) categories or CATEGORY_ALARMS else categories

    /** What firing [a] does with or without the access. */
    fun outcome(a: DndAction, granted: Boolean): Outcome = when {
        a == DndAction.NONE -> Outcome.NOTHING
        !granted -> Outcome.NO_ACCESS
        else -> Outcome.APPLIED
    }

    /** Whether an alarm (USAGE_ALARM, CATEGORY_ALARM) gets through [filter] with the policy's [categories]. */
    fun alarmsRing(filter: Int, categories: Int): Boolean = when (filter) {
        FILTER_ALL, FILTER_ALARMS -> true
        FILTER_PRIORITY -> categories and CATEGORY_ALARMS != 0
        else -> false
    }
}
