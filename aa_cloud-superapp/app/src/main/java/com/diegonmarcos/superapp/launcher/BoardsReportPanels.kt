package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.boards.Boards
import com.diegonmarcos.superapp.boards.Read
import com.diegonmarcos.superapp.boards.UnreadReport
import com.diegonmarcos.superapp.uikit.KitListRow

/** #2017 Test tags of the Inboxes report and the empty board. */
internal object BoardReportTags {
    const val REPORT = "board:unread-report"
    const val TOTAL = "board:unread-report:total"
    fun app(pkg: String) = "board:unread-report:app:$pkg"
    fun account(pkg: String, acc: String) = "board:unread-report:account:$pkg:$acc"
    fun folder(pkg: String, acc: String, f: String) = "board:unread-report:folder:$pkg:$acc:$f"
    fun detail(pkg: String) = "board:unread-report:detail:$pkg"
    const val EMPTY = "board:empty"
}

/** "3m ago" style age of [ts] (0 = none) for the newest unread. */
internal fun unreadAge(ts: Long, now: Long): String = if (ts <= 0L) "-" else AggregatorModel.ago((now - ts).coerceAtLeast(0))

/**
 * #2017 Inboxes as a report: application > account > folder, unread counts with totals per level and the age of the newest
 * unread. Mail is the newest [limit] messages Cloud Mail shares (build.json: the card's `limit`), any age, grouped by its
 * account and mailbox ids; every other app is what is still in the shade, grouped by conversation or channel. A tap on an
 * application row expands its accounts and folders; a source that cannot name an account or a folder, or that answered only a
 * window, says so on its row. The per-message cards stay below it (the same page's other panels), so no message detail is lost.
 */
@Composable
internal fun BoardUnreadReportBody(state: AggregatorState, limit: Int, onOpen: (String) -> Unit) {
    val reads = rememberBoardRead(state.epoch, "unread-report:$limit") { s -> s.mailWindow(limit) to s.activeNotifications() }
    Column(Modifier.fillMaxWidth().testTag(BoardReportTags.REPORT)) {
        if (reads == null) { BoardLoading(); return@Column }
        val (mail, phone) = reads
        if (mail is Read.Unavailable) BoardUnavailable("mail", mail, installFix(onOpen, mail.why, "extapp:cloud-mail", "Cloud Mail"))
        if (phone is Read.Unavailable) BoardUnavailable("phone", phone, null)
        val mailItems = (mail as? Read.Ok)?.value.orEmpty()
        // Cloud Mail's own notifications are the same messages: dropped when its provider answered (as the inbox card does).
        val others = (phone as? Read.Ok)?.value.orEmpty().filter { !(mail is Read.Ok && it.pkg == Boards.MAIL_PKG) }
        val windowed = if (UnreadReport.windowed(mailItems.size, limit)) setOf(Boards.MAIL_PKG) else emptySet()
        UnreadReportView(UnreadReport.build(mailItems + others, windowed), System.currentTimeMillis(), limit, mail is Read.Ok)
    }
}

/** The report drawn from a built [UnreadReport.Report] (pure input: Compose tests feed it a fake). [mailFromProvider]: the Cloud Mail rows came from its provider (ids), not from notifications. */
@Composable
internal fun UnreadReportView(report: UnreadReport.Report, now: Long, limit: Int = 0, mailFromProvider: Boolean = false) {
    @Composable fun count(unread: Int, ts: Long, atLeast: Boolean) =
        stringResource(if (atLeast) R.string.board_unread_row_min else R.string.board_unread_row, unread, unreadAge(ts, now))
    Column(Modifier.fillMaxWidth()) {
        KitListRow(stringResource(R.string.board_unread_total), secondary = count(report.totalUnread, report.newestUnreadTs, report.atLeast), tag = BoardReportTags.TOTAL)
        if (report.apps.isEmpty()) AggCaption(stringResource(R.string.board_unread_none))
        for (app in report.apps) {
            var open by remember(app.pkg) { mutableStateOf(false) }
            val isMail = mailFromProvider && app.pkg == Boards.MAIL_PKG
            Column(Modifier.fillMaxWidth().clickable { open = !open }) {
                KitListRow((if (app.fleet) "* " else "") + app.label, secondary = count(app.unread, app.newestUnreadTs, app.atLeast), tag = BoardReportTags.app(app.pkg))
            }
            if (open) Column(Modifier.padding(start = 16.dp).testTag(BoardReportTags.detail(app.pkg))) {
                AggCaption(if (isMail) stringResource(R.string.board_unread_mail_source, limit) else stringResource(R.string.board_unread_shade_source))
                if (app.atLeast) AggCaption(stringResource(R.string.board_unread_windowed, limit))
                if (!app.accountsKnown) AggCaption(stringResource(R.string.board_unread_no_account))
                for (acc in app.accounts) {
                    val accName = acc.name.ifBlank { stringResource(R.string.board_unread_all_accounts) }
                    KitListRow(accName, secondary = count(acc.unread, acc.newestUnreadTs, app.atLeast), tag = BoardReportTags.account(app.pkg, acc.name))
                    Column(Modifier.padding(start = 16.dp)) {
                        if (!acc.foldersKnown) AggCaption(stringResource(R.string.board_unread_no_folder))
                        else for (f in acc.folders) KitListRow(f.name.ifBlank { stringResource(R.string.board_unread_no_folder_name) },
                            secondary = count(f.unread, f.newestUnreadTs, app.atLeast), tag = BoardReportTags.folder(app.pkg, acc.name, f.name))
                    }
                }
            }
        }
    }
}

/** #2017 A board with no real source yet: says so and shows nothing else. */
@Composable
internal fun BoardEmptyBody(note: String) {
    Column(Modifier.fillMaxWidth().testTag(BoardReportTags.EMPTY)) {
        AggCaption(note.ifBlank { stringResource(R.string.board_no_source) })
    }
}
