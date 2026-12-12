package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import com.diegonmarcos.superapp.uikit.KitAppRowColors
import com.diegonmarcos.superapp.uikit.KitChatChannelRow
import com.diegonmarcos.superapp.uikit.KitChatRow
import com.diegonmarcos.superapp.uikit.KitDialerRecentRow
import com.diegonmarcos.superapp.uikit.KitMailFolderRow
import com.diegonmarcos.superapp.uikit.KitMessengerRoomRow
import com.diegonmarcos.superapp.uikit.KitChatRowColors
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
import com.diegonmarcos.superapp.boards.InboxesReport
import com.diegonmarcos.superapp.rss.NtfyCatalog
import androidx.compose.runtime.remember
import com.diegonmarcos.superapp.boards.MeBoard
import com.diegonmarcos.superapp.boards.Read
import com.diegonmarcos.superapp.health.ui.BarsChart
import com.diegonmarcos.superapp.health.ui.BigNumber
import com.diegonmarcos.superapp.health.ui.GoalRings
import com.diegonmarcos.superapp.health.ui.MetricColor
import com.diegonmarcos.superapp.health.ui.MetricHead
import com.diegonmarcos.superapp.health.ui.MiniMap
import com.diegonmarcos.superapp.health.ui.MiniRing
import com.diegonmarcos.superapp.health.ui.MockBadge
import com.diegonmarcos.superapp.health.ui.RingSpec
import com.diegonmarcos.superapp.health.ui.SegmentBar
import com.diegonmarcos.superapp.health.ui.Sparkline
import com.diegonmarcos.superapp.health.ui.TrackerCard
import com.diegonmarcos.superapp.health.ui.TrackerPalette
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.sp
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
    /** #2093 one account / team / group heading inside an app's table. */
    fun group(extId: String, name: String) = "board:unread-report:group:$extId:$name"
    /** #2093 one row of a group (a folder / channel / conversation): the group is in the tag because two accounts both have an Inbox. */
    fun row(extId: String, group: String, label: String) = "board:unread-report:row:$extId:$group:$label"
    const val EMPTY = "board:empty"
}

/** "3m ago" style age of [ts] (0 = none) for the newest unread. */
internal fun unreadAge(ts: Long, now: Long): String = if (ts <= 0L) "-" else AggregatorModel.ago((now - ts).coerceAtLeast(0))

/**
 * #2093 Inboxes: one table per communication app ([InboxesBoard.APPS]) plus a fifth for the RSS notify channels, each read from the APP over the fleet
 * IPC door (`unread/report`, [InboxesReport]): its own accounts / teams / groups and folders / channels / conversations by name, exact counts, no
 * notification-shade counting and no message window. The RSS table is the ntfy channels of the Notify page communication/my-rss (polled through the
 * page's own seam) plus what Cloud News publishes. A tap on a header opens the app, a tap on a row opens the app at that folder / channel.
 */
@Composable
internal fun BoardUnreadReportBody(state: AggregatorState, @Suppress("UNUSED_PARAMETER") limit: Int, onOpen: (String) -> Unit) {
    val topics = remember { AggregatorModel.ntfyTopicsOf(emptyList()) { true } }
    val tables = rememberBoardRead(state.epoch, "unread-ipc") { s ->
        val five = InboxesBoard.APPS.map { a ->
            InboxesReport.fromRead(a.extId, a.label, a.root, s.fleetJson(InboxesReport.DOOR.getValue(a.extId), a.label, "unread/report", emptyMap()))
        }
        val news = s.fleetJson(InboxesReport.NEWS_PKG, "Cloud News", "unread/report", emptyMap())
        val cached = state.ntfyCache.toMap()
        val results = if (topics.isNotEmpty() && cached.keys.containsAll(topics)) cached else AggregatorModel.ntfyPoller(topics)
        val channels = topics.map { t ->
            val r = results[t]
            if (r == null || !r.ok) InboxesReport.Channel(t, NtfyCatalog.labelOf(t), null, 0L, r?.error.orEmpty())
            else r.rows.filter { state.isUnread(it) }.let { un -> InboxesReport.Channel(t, NtfyCatalog.labelOf(t), un.size, un.maxOfOrNull { it.ts } ?: 0L) }
        }
        five + InboxesReport.rss(channels, news, "RSS notify channels")
    }
    Column(Modifier.fillMaxWidth().testTag(BoardReportTags.REPORT)) {
        if (tables == null) { BoardLoading(); return@Column }
        InboxesDashView(tables, System.currentTimeMillis(), onOpen)
    }
}

private val INBOX_SURFACE = Color(0xFF1B1B22)
private val INBOX_OUTLINE = Color(0xFF34343F)
private val INBOX_ACCENT = mapOf("cloud-mail" to Color(0xFF8AB4F8), "cloud-chat" to Color(0xFF4DB6AC), "cloud-matrix" to Color(0xFFB794F6),
    "cloud-dialer" to Color(0xFF81C784), "cloud-superintel" to Color(0xFFFFB74D), "rss" to Color(0xFFF06292))

private fun glyphOf(kind: String): String = when (kind) {
    "dm", "contact" -> "@"; "channel", "feed", "team" -> "#"; "topic" -> "T"; "folder", "inbox", "account" -> "F"
    "missed", "voicemail", "call" -> "C"; "room", "conversation", "group" -> "R"; else -> "-"
}

/**
 * #2093 The five app tables and the RSS table, drawn as lists in the apps' own style: a card per app (the app's accent on its header), a group
 * heading per account / team / group, and a row per folder / channel / conversation with a kind glyph, its name, the age of its newest unread and
 * the unread badge. Pure input (Compose tests feed it fixtures).
 */
@Composable
internal fun InboxesDashView(tables: List<InboxesReport.Table>, now: Long, onOpen: (String) -> Unit = {}) {
    @Composable fun count(unread: Int, ts: Long) = stringResource(R.string.board_unread_row, unread, unreadAge(ts, now))
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).testTag(BoardReportTags.TOTAL), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.board_unread_total), color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(count(tables.sumOf { it.unread }, tables.maxOfOrNull { it.newestTs } ?: 0L), color = NotifCard.body, fontSize = NotifCard.metaSp)
        }
        for (t in tables) {
            val accent = INBOX_ACCENT[t.id] ?: LINK
            val shape = RoundedCornerShape(14.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(INBOX_SURFACE).border(1.dp, INBOX_OUTLINE, shape).testTag(BoardReportTags.table(t.id))) {
                Row(Modifier.fillMaxWidth().clickable { onOpen(t.root) }.padding(horizontal = 12.dp, vertical = 10.dp).testTag(BoardReportTags.header(t.id)),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
                    Text(t.label, color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp).weight(1f))
                    if (t.available) Text(count(t.unread, t.newestTs), color = NotifCard.title, fontSize = NotifCard.metaSp, textAlign = TextAlign.End, maxLines = 1)
                }
                if (t.note.isNotBlank()) Text(t.note, color = NotifCard.meta, fontSize = NotifCard.metaSp,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).testTag(BoardReportTags.note(t.id)))
                for (g in t.groups) {
                    if (t.groups.size > 1 || g.name.isNotBlank()) Row(Modifier.fillMaxWidth().background(Color(0x14FFFFFF)).clickable { onOpen(g.target) }
                        .padding(horizontal = 12.dp, vertical = 6.dp).testTag(BoardReportTags.group(t.id, g.name)), verticalAlignment = Alignment.CenterVertically) {
                        Text(g.name, color = NotifCard.body, fontSize = NotifCard.metaSp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("${g.unread}", color = NotifCard.body, fontSize = NotifCard.metaSp, maxLines = 1)
                    }
                    val unread = g.rows.filter { it.unread > 0 }
                    if (unread.isEmpty()) Text("no unread", color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                    for (r in unread) {
                        val tag = Modifier.testTag(BoardReportTags.row(t.id, g.name, r.label))
                        val age = if (r.newestTs > 0L) unreadAge(r.newestTs, now) else ""
                        val rc = KitAppRowColors(title = NotifCard.title, meta = NotifCard.meta, badge = accent, onBadge = Color(0xFF0B0B10), accent = accent)
                        // #2093 each app's OWN row (libs:ui-kit KitAppRows, metrics pinned to the app's source): Cloud Mail's folder row, Cloud Dialer's Recents row,
                        // Messenger's (Element X) room row, Cloud Chat's channel row; Cloud SI keeps KitChatRow, the very row its Topics list draws
                        when (t.id) {
                            "cloud-mail" -> KitMailFolderRow(r.label, r.unread, 0, { onOpen(r.target) }, rc, tag, age)
                            "cloud-dialer" -> KitDialerRecentRow(r.label, g.name, age, r.unread, { onOpen(r.target) }, rc, tag)
                            "cloud-matrix" -> KitMessengerRoomRow(r.label, age, g.name, r.unread, { onOpen(r.target) }, rc, tag)
                            "cloud-chat" -> KitChatChannelRow(r.label, glyphOf(r.kind), r.unread, { onOpen(r.target) }, rc, tag, time = age)
                            else -> KitChatRow(
                                name = r.label, avatar = glyphOf(r.kind), avatarColor = accent.copy(alpha = 0.18f), time = age,
                                line = "", unread = r.unread, onClick = { onOpen(r.target) }, modifier = tag,
                                colors = KitChatRowColors(title = NotifCard.title, meta = NotifCard.meta, badge = accent, onBadge = Color(0xFF0B0B10), avatarText = accent),
                            )
                        }
                    }
                }
            }
        }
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

/** #2090 Test tags of the Me board: the board, one table, its header (opens its Trackers page), a row, the mock label, the note. */
internal object MeBoardTags {
    const val BOARD = "board:me"
    fun table(id: String) = "board:me:table:$id"
    fun header(id: String) = "board:me:header:$id"
    fun row(id: String, i: Int) = "board:me:row:$id:$i"
    fun mock(id: String) = "board:me:mock:$id"
    fun note(id: String) = "board:me:note:$id"
    const val rings = "board:me:health:rings"
    /** #2094 Cloud Me's Tracked screen sections as tags (Cloud Me: me:tracked:rings / goals / ring:<id> / browse:<page>), drawn by the board under board:me:health:*. */
    const val goals = "board:me:health:goals"
    const val browseLabel = "board:me:health:browse-label"
    fun browse(page: String) = "board:me:health:browse:$page"
    fun metric(id: String) = "board:me:health:metric:$id"
    fun noData(id: String) = "board:me:health:nodata:$id"
    const val navPlace = "board:me:nav:place"
    const val navMap = "board:me:nav:map"
    fun category(name: String) = "board:me:money:category:$name"
    /** #2094 Cloud Me's Money > Statements as a section of the board (Cloud Me: the table money-statement-<month>). */
    const val statement = "board:me:money:statement"
    fun statementRow(i: Int) = "board:me:money:statement:$i"
    fun recent(name: String) = "board:me:media:recent:$name"
    fun thumb(name: String) = "board:me:media:thumb:$name"
}

/**
 * #2090 (owner order 2026-12-11) Me: exactly the four declared Trackers tables (build.json::ui.me_board: Nav, Health, Money,
 * Media) read from Cloud Me's fleet door ([MeBoard.tables]), and nothing else.
 */
@Composable
internal fun BoardMeTrackersBody(state: AggregatorState, onOpen: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tables = rememberBoardRead(state.epoch, "me-trackers") { s -> MeBoard.tables(MeBoard.declared(ctx), s::fleetJson) }
    Column(Modifier.fillMaxWidth().testTag(MeBoardTags.BOARD)) {
        if (tables == null) { BoardLoading(); return@Column }
        MeTrackersView(tables, onOpen)
    }
}

private val ME_LINK = Color(0xFFB794F6)

/**
 * The four tables drawn from built [MeBoard.Table]s (pure input: Compose tests feed it a fake). #2094 each table is a Cloud Me card (libs:health's
 * TrackerCard, the same one Cloud Me's Health pages draw) holding a dashboard drawn with the same rings, sparklines, bars and segment bar:
 * Health as Tracked's goal rings, mini rings and 7-day tiles; Nav as a route map with moves / stops / sleeps and distance and sleep trends; Money as
 * daily bars and the category split; Media as counts, the last 7 days and the newest items. A table without live data says why and from which source.
 */
@Composable
internal fun MeTrackersView(tables: List<MeBoard.Table>, onOpen: (String) -> Unit = {}) {
    val pal = TrackerPalette.Me
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (t in tables) {
            val id = t.decl.id
            TrackerCard(Modifier.testTag(MeBoardTags.table(id)), pal) {
                // the header row: the table and, while the data is mock, the mock label; a tap opens its Trackers page in Cloud Me
                Row(Modifier.fillMaxWidth().clickable { onOpen(t.decl.link) }.testTag(MeBoardTags.header(id)), verticalAlignment = Alignment.CenterVertically) {
                    Text(t.decl.label, color = ME_LINK, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (t.mock) MockBadge(t.decl.mockLabel.ifBlank { "Mock data" }, Modifier.testTag(MeBoardTags.mock(id)), pal)
                }
                if (t.note.isNotBlank()) Text(t.note, color = pal.dim, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 6.dp).testTag(MeBoardTags.note(id)))
                when (val d = t.dash) {
                    is MeBoard.HealthDash -> HealthDashView(d, pal, onOpen)
                    is MeBoard.NavDash -> NavDashView(d, pal)
                    is MeBoard.MoneyDash -> MoneyDashView(d, pal)
                    is MeBoard.MediaDash -> MediaDashView(d, pal)
                    null -> Unit
                }
                t.rows.forEachIndexed { i, r ->
                    Row(Modifier.fillMaxWidth().let { m -> if (r.target.isNotBlank()) m.clickable { onOpen(r.target) } else m }
                        .padding(top = 8.dp).testTag(MeBoardTags.row(id, i)), verticalAlignment = Alignment.CenterVertically) {
                        Text(r.label, color = pal.ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(r.value, color = if (r.target.isNotBlank()) ME_LINK else pal.dim, fontSize = 13.sp, textAlign = TextAlign.End, maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun metricNum(m: MeBoard.HealthMetric, v: Double?): String = if (v == null) "" else m.fmt(v)

/** Health > Tracked as Cloud Me draws it: goal rings, mini rings, then a tile per metric with its 7-day sparkline. */
@Composable
private fun HealthDashView(h: MeBoard.HealthDash, pal: TrackerPalette, onOpen: (String) -> Unit) {
    val by = h.metrics.associateBy { it.id }
    val trio = listOf("steps", "active", "calories").mapNotNull { by[it] }
    if (trio.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 12.dp).testTag(MeBoardTags.rings), verticalAlignment = Alignment.CenterVertically) {
        GoalRings(trio.map { RingSpec(it.progress ?: 0f, MetricColor.of(it.id)) }, palette = pal)
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            for (m in trio) {
                Text(m.label.uppercase(), color = MetricColor.of(m.id), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                if (m.hasData) Row(verticalAlignment = Alignment.Bottom) {
                    Text(metricNum(m, m.today), color = pal.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    // the goal is the far end of the ring, never the value
                    if (m.goal > 0) Text(" / ${m.fmt(m.goal)}${if (m.id == "steps") "" else " " + m.unit}", color = pal.dim, fontSize = 12.sp, modifier = Modifier.padding(bottom = 3.dp), maxLines = 1)
                } else Text(m.noData, color = pal.dim, fontSize = 12.sp, lineHeight = 15.sp)
            }
        }
    }
    val minis = listOf("sleep", "water", "distance").mapNotNull { by[it] }.filter { it.hasData }
    if (minis.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 12.dp).testTag(MeBoardTags.goals)) {
        for (m in minis) MiniRing(m.progress, MetricColor.of(m.id), m.label, "${metricNum(m, m.today)} ${m.unit}", Modifier.weight(1f).testTag(MeBoardTags.metric("ring:" + m.id)), pal)
    }
    h.metrics.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (m in pair) HealthTile(m, pal, Modifier.weight(1f))
            if (pair.size == 1) Box(Modifier.weight(1f))
        }
    }
    // the last section of Cloud Me's Tracked screen: Browse, one card per tracker page (tap = that page in Cloud Me)
    Text("Browse", color = pal.dim, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp).testTag(MeBoardTags.browseLabel))
    MeBoard.BROWSE.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (b in pair) {
                val shape = RoundedCornerShape(14.dp)
                Column(Modifier.weight(1f).clip(shape).background(pal.track).border(1.dp, pal.outline, shape).clickable { onOpen(b.target) }.padding(12.dp).testTag(MeBoardTags.browse(b.page))) {
                    MetricHead(MetricColor.of(b.color), b.label, "", pal)
                    Text(b.what, color = pal.dim, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (pair.size == 1) Box(Modifier.weight(1f))
        }
    }
}

@Composable
private fun HealthTile(m: MeBoard.HealthMetric, pal: TrackerPalette, modifier: Modifier) {
    val color = MetricColor.of(m.id)
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.clip(shape).background(pal.track).border(1.dp, pal.outline, shape).padding(12.dp).testTag(MeBoardTags.metric(m.id))) {
        MetricHead(color, m.label, if (m.stale) "last read" else "", pal)
        if (m.hasData) {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 6.dp)) {
                Text(metricNum(m, m.today), color = pal.ink, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(" ${m.unit}", color = pal.dim, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp), maxLines = 1)
            }
            m.progress?.let { pr -> SegmentBar(listOf(color to pr.toDouble(), Color.Transparent to (1.0 - pr)), 6.dp, pal) }
            if (m.stale && m.lastDate.isNotBlank()) Text("as of ${m.lastDate}", color = pal.dim, fontSize = 10.sp)
        } else {
            val last = m.week.lastOrNull { it != null }
            Text(m.noData, color = pal.dim, fontSize = 12.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 6.dp).testTag(MeBoardTags.noData(m.id)))
            if (last != null) Text("last value ${metricNum(m, last)} ${m.unit}", color = pal.ink, fontSize = 12.sp)
        }
        Box(Modifier.padding(top = 8.dp)) { Sparkline(m.week, color) }
        Text("7 days", color = pal.dim, fontSize = 10.sp)
    }
}

@Composable
private fun Kpi(label: String, value: String, pal: TrackerPalette, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, color = pal.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = pal.dim, fontSize = 11.sp, maxLines = 1)
    }
}

/** Nav as MyTrips: the last place, the route on a mini map, moves / stops / sleeps, distance and steps, and the daily distance and sleep trends. */
@Composable
private fun NavDashView(n: MeBoard.NavDash, pal: TrackerPalette) {
    val color = MetricColor.distance
    Text("LAST PLACE", color = pal.dim, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
    if (n.place.isNotBlank()) {
        Text(n.place, color = pal.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag(MeBoardTags.navPlace))
        Text("here since ${unreadAge(n.sinceMs, System.currentTimeMillis())}", color = pal.dim, fontSize = 12.sp)
    } else Text("no named place in the last ${n.windowDays} days (source: ${n.source})", color = pal.dim, fontSize = 13.sp, modifier = Modifier.testTag(MeBoardTags.navPlace))
    Box(Modifier.padding(top = 10.dp).testTag(MeBoardTags.navMap)) {
        if (n.points.isNotEmpty()) MiniMap(n.points, color, palette = pal)
        else Text("no route points in the last ${n.windowDays} days (source: ${n.source})", color = pal.dim, fontSize = 12.sp)
    }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Kpi("moves", n.moves.toString(), pal, Modifier.weight(1f)); Kpi("stops", n.stops.toString(), pal, Modifier.weight(1f)); Kpi("sleeps", n.sleeps.toString(), pal, Modifier.weight(1f))
        Kpi("km, ${n.windowDays} days", "%.1f".format(java.util.Locale.US, n.distanceM / 1000.0), pal, Modifier.weight(1f))
        Kpi("steps", "%,d".format(java.util.Locale.US, n.steps), pal, Modifier.weight(1f))
    }
    if (n.dailyKm.any { it != null }) {
        Text("DISTANCE PER DAY (km)", color = pal.dim, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        Sparkline(n.dailyKm, color, Modifier.padding(top = 4.dp).fillMaxWidth().height(36.dp))
    }
    if (n.sleepH.any { it != null && it > 0.0 }) {
        Text("SLEEP PER NIGHT (h)", color = pal.dim, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
        Sparkline(n.sleepH, MetricColor.sleep, Modifier.padding(top = 4.dp).fillMaxWidth().height(36.dp))
    }
}

private val CATEGORY_COLORS = listOf(MetricColor.steps, MetricColor.calories, MetricColor.sleep, MetricColor.weight, MetricColor.heart, MetricColor.distance, MetricColor.active, MetricColor.bodyfat)

/** Money as Cloud Me's Money page: the month's total, the daily bars and the category split. */
@Composable
private fun MoneyDashView(m: MeBoard.MoneyDash, pal: TrackerPalette) {
    BigNumber("Month ${m.month}", "%.2f".format(java.util.Locale.US, m.monthTotal), m.currency, MetricColor.steps, pal)
    Text("DAILY SPENDING, last ${m.days.size} days with rows (to ${m.asOf})", color = pal.dim, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
    BarsChart(m.days.map { it.second }, m.days.map { it.first.takeLast(2) }, MetricColor.steps, height = 130.dp, palette = pal)
    Text("BY CATEGORY", color = pal.dim, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
    SegmentBar(m.categories.mapIndexed { i, c -> CATEGORY_COLORS[i % CATEGORY_COLORS.size] to c.second }, 14.dp, pal)
    m.categories.forEachIndexed { i, c ->
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).testTag(MeBoardTags.category(c.first)), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(CATEGORY_COLORS[i % CATEGORY_COLORS.size]))
            Text(c.first, color = pal.ink, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp).weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("%.2f %s".format(java.util.Locale.US, c.second, m.currency).trim(), color = pal.dim, fontSize = 13.sp, maxLines = 1)
        }
    }
    // Cloud Me's Money > Statements: the month's lines, date | merchant / category | amount | the day's total
    if (m.statement.isNotEmpty()) {
        Text("STATEMENT ${m.month} (${m.currency})", color = pal.dim, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp).testTag(MeBoardTags.statement))
        m.statement.forEachIndexed { i, r ->
            Row(Modifier.fillMaxWidth().padding(top = 4.dp).testTag(MeBoardTags.statementRow(i)), verticalAlignment = Alignment.CenterVertically) {
                Text(r.date.takeLast(5), color = pal.dim, fontSize = 12.sp, maxLines = 1, modifier = Modifier.width(44.dp))
                Text(r.merchant, color = pal.ink, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("%.2f".format(java.util.Locale.US, r.amount), color = pal.ink, fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(52.dp))
                Text("%.2f".format(java.util.Locale.US, r.dayTotal), color = pal.dim, fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(56.dp))
            }
        }
    }
}

/** Media as the Gallery's own numbers: photos and videos, the last 7 days of additions and the newest items. */
@Composable
private fun MediaDashView(m: MeBoard.MediaDash, pal: TrackerPalette) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Kpi("photos", "%,d".format(java.util.Locale.US, m.images), pal, Modifier.weight(1f)); Kpi("videos", "%,d".format(java.util.Locale.US, m.videos), pal, Modifier.weight(1f))
    }
    Text("ADDED, LAST 7 DAYS", color = pal.dim, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
    BarsChart(m.days.map { it.second.toDouble() }, m.days.map { d ->
        runCatching { java.time.LocalDate.parse(d.first).dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.US) }.getOrDefault(d.first.takeLast(2)) },
        MetricColor.of("distance"), height = 100.dp, palette = pal)
    if (m.recent.isEmpty()) Text("nothing added in the last 7 days (source: ${m.source})", color = pal.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    m.recent.forEach { (name, video, added, thumb) ->
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).testTag(MeBoardTags.recent(name)), verticalAlignment = Alignment.CenterVertically) {
            // #2094 the item's own thumbnail (made by Cloud Me from MediaStore); without one the kind is written as before
            val bmp = remember(thumb) { decodeThumb(thumb) }
            if (bmp != null) Box(Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).testTag(MeBoardTags.thumb(name))) {
                Image(bmp, name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (video) Text("\u25B6", color = Color.White, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
            }
            Text(if (video) "video" else "photo", color = if (video) MetricColor.heart else MetricColor.steps, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.width(46.dp).padding(start = if (bmp != null) 8.dp else 0.dp))
            Text(name, color = pal.ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(unreadAge(added * 1000, System.currentTimeMillis()), color = pal.dim, fontSize = 12.sp, maxLines = 1)
        }
    }
}

/** The base64 JPEG of a media thumbnail as an image, or null when blank or not an image. */
internal fun decodeThumb(b64: String): androidx.compose.ui.graphics.ImageBitmap? {
    if (b64.isBlank()) return null
    return runCatching {
        val bytes = android.util.Base64.decode(b64, android.util.Base64.NO_WRAP)
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

/** #2017 A board with no real source yet: says so and shows nothing else. */
@Composable
internal fun BoardEmptyBody(note: String) {
    Column(Modifier.fillMaxWidth().testTag(BoardReportTags.EMPTY)) {
        AggCaption(note.ifBlank { stringResource(R.string.board_no_source) })
    }
}
