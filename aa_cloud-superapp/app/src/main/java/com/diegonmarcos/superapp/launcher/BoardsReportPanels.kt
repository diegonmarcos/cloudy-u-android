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
    const val EMPTY = "board:empty"
}

/** "3m ago" style age of [ts] (0 = none) for the newest unread. */
internal fun unreadAge(ts: Long, now: Long): String = if (ts <= 0L) "-" else AggregatorModel.ago((now - ts).coerceAtLeast(0))

/**
 * #2017 Inboxes as a report: application > account > folder, unread counts with totals per level and the age of the newest
 * unread. A tap on an application row expands its accounts and folders; a source that cannot name an account or a folder says so
 * on its row. The per-message cards stay below it (the same page's other panels), so no message detail is lost.
 */
@Composable
internal fun BoardUnreadReportBody(state: AggregatorState, onOpen: (String) -> Unit) {
    val reads = rememberBoardRead(state.epoch, "unread-report") { s -> s.fleetMail() to s.phoneNotifications() }
    Column(Modifier.fillMaxWidth().testTag(BoardReportTags.REPORT)) {
        if (reads == null) { BoardLoading(); return@Column }
        val (mail, phone) = reads
        if (mail is Read.Unavailable) BoardUnavailable("mail", mail, installFix(onOpen, mail.why, "extapp:cloud-mail", "Cloud Mail"))
        if (phone is Read.Unavailable) BoardUnavailable("phone", phone, null)
        val report = com.diegonmarcos.superapp.boards.Boards.group((mail as? Read.Ok)?.value.orEmpty(), (phone as? Read.Ok)?.value.orEmpty())
            .flatMap { it.items }.let(UnreadReport::build)
        UnreadReportView(report, System.currentTimeMillis(), onOpen)
    }
}

/** The report drawn from a built [UnreadReport.Report] (pure input: Compose tests feed it a fake). */
@Composable
internal fun UnreadReportView(report: UnreadReport.Report, now: Long, onOpen: (String) -> Unit = {}) {
    Column(Modifier.fillMaxWidth()) {
        KitListRow(stringResource(R.string.board_unread_total), secondary = stringResource(R.string.board_unread_total_value, report.totalUnread, unreadAge(report.newestUnreadTs, now)),
            tag = BoardReportTags.TOTAL)
        if (report.apps.isEmpty()) AggCaption(stringResource(R.string.board_unread_none))
        for (app in report.apps) {
            var open by remember(app.pkg) { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().clickable { open = !open }) {
                KitListRow((if (app.fleet) "* " else "") + app.label, secondary = stringResource(R.string.board_unread_row, app.unread, unreadAge(app.newestUnreadTs, now)),
                    tag = BoardReportTags.app(app.pkg))
            }
            if (open) Column(Modifier.padding(start = 16.dp)) {
                if (!app.accountsKnown) AggCaption(stringResource(R.string.board_unread_no_account))
                for (acc in app.accounts) {
                    val accName = acc.name.ifBlank { stringResource(R.string.board_unread_all_accounts) }
                    KitListRow(accName, secondary = stringResource(R.string.board_unread_row, acc.unread, unreadAge(acc.newestUnreadTs, now)),
                        tag = BoardReportTags.account(app.pkg, acc.name))
                    Column(Modifier.padding(start = 16.dp)) {
                        if (!acc.foldersKnown) AggCaption(stringResource(R.string.board_unread_no_folder))
                        else for (f in acc.folders) KitListRow(f.name.ifBlank { stringResource(R.string.board_unread_no_folder_name) },
                            secondary = stringResource(R.string.board_unread_row, f.unread, unreadAge(f.newestUnreadTs, now)), tag = BoardReportTags.folder(app.pkg, acc.name, f.name))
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
