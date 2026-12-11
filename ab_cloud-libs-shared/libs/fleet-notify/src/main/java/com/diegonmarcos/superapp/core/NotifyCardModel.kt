package com.diegonmarcos.superapp.core

import androidx.core.app.NotificationCompat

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

    // #2088 the shared builder steps: an app that builds its own notification (Cloud Store torrents, Cloud Tasks clock, SuperApp Media,
    // Cloud Mail new mail) keeps its icon, title, intents and actions and takes ONLY its text rows from here.

    /**
     * The text of a standard card: [collapsedRow] is the content text (Android's collapsed card: one row; defaults to the first row
     * of [lines]; null leaves it unset) and the first 13 [lines] are the BigTextStyle (Android's expanded card). Returns [b].
     */
    @JvmStatic
    @JvmOverloads
    fun style(b: NotificationCompat.Builder, lines: List<String>, collapsedRow: String? = collapsed(lines)): NotificationCompat.Builder {
        if (collapsedRow != null) b.setContentText(collapsedRow)
        return b.setStyle(NotificationCompat.BigTextStyle().bigText(bigText(lines)))
    }

    /** A card whose style is not a text style (MediaStyle): the collapsed row only, the style stays the caller's. Returns [b]. */
    @JvmStatic
    fun collapsedOnly(b: NotificationCompat.Builder, lines: List<String>): NotificationCompat.Builder = b.setContentText(collapsed(lines))

    /** An InboxStyle card: the first 13 [lines] (the rest is counted in the summary text, "+N"). Returns [style]. */
    @JvmStatic
    fun inbox(style: NotificationCompat.InboxStyle, lines: List<String>): NotificationCompat.InboxStyle {
        expanded1(lines).forEach { style.addLine(it) }
        val rest = rows(lines).size - EXPANDED_1_ROWS
        if (rest > 0) style.setSummaryText("+$rest")
        return style
    }

    /** The rows a custom (RemoteViews) layout may draw: the same 13 as the big style, never more. */
    @JvmStatic
    fun customRows(lines: List<String>): List<String> = expanded1(lines)
}
