package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.boards.Boards
import com.diegonmarcos.superapp.boards.InboxesBoard
import com.diegonmarcos.superapp.boards.Read
import com.diegonmarcos.superapp.boards.UnreadReport

/** #2017 Test tags of the Inboxes report and the empty board. */
internal object BoardReportTags {
    const val REPORT = "board:unread-report"
    const val TOTAL = "board:unread-report:total"
    /** One communication app's table, its header row (the app's total, opens the app) and one child row (opens that child). */
    fun table(extId: String) = "board:unread-report:table:$extId"
    fun header(extId: String) = "board:unread-report:header:$extId"
    fun child(extId: String, label: String) = "board:unread-report:child:$extId:$label"
    fun note(extId: String) = "board:unread-report:note:$extId"
    const val EMPTY = "board:empty"
}

/** "3m ago" style age of [ts] (0 = none) for the newest unread. */
internal fun unreadAge(ts: Long, now: Long): String = if (ts <= 0L) "-" else AggregatorModel.ago((now - ts).coerceAtLeast(0))

/**
 * #2017 (owner order 2026-12-11) Inboxes: a dense REPORT, one table per communication app ([InboxesBoard.APPS]: Cloud Mail,
 * Cloud Chat, Messenger, Cloud Dialer, Cloud SI) and nothing else: no cards, no other app. Mail is the newest [limit] messages
 * Cloud Mail shares (build.json: the panel's `limit`), grouped by account and mailbox; every other app is what is still in the
 * shade, grouped by conversation or channel. A tap on a table's header opens the app; a tap on a row opens the app at that child.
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
        // Cloud Mail's own notifications are the same messages: dropped when its provider answered.
        val others = (phone as? Read.Ok)?.value.orEmpty().filter { !(mail is Read.Ok && it.pkg == Boards.MAIL_PKG) }
        val windowed = if (UnreadReport.windowed(mailItems.size, limit)) setOf(Boards.MAIL_PKG) else emptySet()
        InboxesReportView(InboxesBoard.tables(mailItems + others, windowed, stringResource(R.string.board_unread_no_folder_name)),
            System.currentTimeMillis(), limit, mail is Read.Ok, onOpen)
    }
}

private val GRID = Color(0x33FFFFFF)
private val LINK = Color(0xFF8AB4F8)

/** The report drawn from built [InboxesBoard.Table]s (pure input: Compose tests feed it a fake). [mailFromProvider]: Cloud Mail's rows came from its provider. */
@Composable
internal fun InboxesReportView(tables: List<InboxesBoard.Table>, now: Long, limit: Int = 0, mailFromProvider: Boolean = false, onOpen: (String) -> Unit = {}) {
    @Composable fun count(unread: Int, ts: Long, atLeast: Boolean) =
        stringResource(if (atLeast) R.string.board_unread_row_min else R.string.board_unread_row, unread, unreadAge(ts, now))
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val total = tables.sumOf { it.unread }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).testTag(BoardReportTags.TOTAL), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.board_unread_total), color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            Text(count(total, tables.maxOfOrNull { it.newestUnreadTs } ?: 0L, tables.any { it.atLeast }), color = NotifCard.body, fontSize = NotifCard.metaSp)
        }
        for (t in tables) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).border(1.dp, GRID, RoundedCornerShape(6.dp))
                .testTag(BoardReportTags.table(t.app.extId))) {
                // the header row: the app and its total unread; a tap opens the app
                Row(Modifier.fillMaxWidth().clickable { onOpen(t.target) }.padding(horizontal = 8.dp, vertical = 8.dp)
                    .testTag(BoardReportTags.header(t.app.extId)), verticalAlignment = Alignment.CenterVertically) {
                    Text(t.app.label, color = LINK, fontSize = NotifCard.bodySp, fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(count(t.unread, t.newestUnreadTs, t.atLeast), color = NotifCard.title, fontSize = NotifCard.metaSp, textAlign = TextAlign.End, maxLines = 1)
                }
                val note = when {
                    t.app.extId == "cloud-mail" && mailFromProvider -> stringResource(R.string.board_unread_mail_source, limit) +
                        (if (t.atLeast) " " + stringResource(R.string.board_unread_windowed, limit) else "")
                    else -> stringResource(R.string.board_unread_shade_source)
                }
                Text(note, color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 6.dp)
                    .testTag(BoardReportTags.note(t.app.extId)))
                // one row per child (folder, channel, room, conversation, group / topic); a tap opens the app at that child
                for (r in t.rows) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(GRID))
                    Row(Modifier.fillMaxWidth().clickable { onOpen(r.target) }.padding(start = 20.dp, end = 8.dp, top = 7.dp, bottom = 7.dp)
                        .testTag(BoardReportTags.child(t.app.extId, r.label)), verticalAlignment = Alignment.CenterVertically) {
                        Text(r.label, color = NotifCard.title, fontSize = NotifCard.metaSp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f))
                        Text(count(r.unread, r.newestUnreadTs, t.atLeast), color = NotifCard.body, fontSize = NotifCard.metaSp, textAlign = TextAlign.End, maxLines = 1)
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
