package com.diegonmarcos.superapp.core

/**
 * #2088 (owner order 2026-12-11) THE card model: the SuperApp's Notify card states are the source of truth for the Android
 * notification-centre card of the same data.
 *  - COLLAPSED = Android's collapsed notification: the title and at most [COLLAPSED_ROWS] row ([collapsed]: the content text).
 *  - EXPANDED-1 = Android's expanded big style: at most [EXPANDED_1_ROWS] rows ([expanded1]: the BigText / Inbox lines).
 *  - EXPANDED-2 = this app's extra, unlimited: only the in-app NotifyCard draws it (the hub reads every row from the card's
 *    [BackgroundApps.Card] extras, never from the capped big style).
 * The in-app NotifyCard (aa_cloud-superapp launcher/ShadeCard.kt CardStage) and the shared builders ([FleetNotify] keep-alive,
 * data widget, background summary; [BackgroundApps] hub child and summary) all read these, so the two cannot drift.
 */
object NotifyCardModel {
    const val COLLAPSED_ROWS = 1
    const val EXPANDED_1_ROWS = 13

    /** The rows a card has: its non-blank lines. */
    fun rows(lines: List<String>): List<String> = lines.filter { it.isNotBlank() }

    /** The collapsed row (Android content text): the first row, or "". */
    fun collapsed(lines: List<String>): String = rows(lines).take(COLLAPSED_ROWS).joinToString("\n")

    /** The expanded-1 rows (Android big style): the first [EXPANDED_1_ROWS] rows. */
    fun expanded1(lines: List<String>): List<String> = rows(lines).take(EXPANDED_1_ROWS)

    /** [expanded1] as one BigTextStyle text. */
    fun bigText(lines: List<String>): String = expanded1(lines).joinToString("\n")
}
