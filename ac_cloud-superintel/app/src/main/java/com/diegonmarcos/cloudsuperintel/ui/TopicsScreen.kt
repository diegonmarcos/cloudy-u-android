package com.diegonmarcos.cloudsuperintel.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.diegonmarcos.cloudsuperintel.SiOpen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudsuperintel.ChatFile
import com.diegonmarcos.cloudsuperintel.ChatGroup
import com.diegonmarcos.cloudsuperintel.MessageHit
import com.diegonmarcos.cloudsuperintel.Sources
import com.diegonmarcos.cloudsuperintel.ChatRow
import com.diegonmarcos.cloudsuperintel.GroupTopic
import com.diegonmarcos.cloudsuperintel.SiColors
import com.diegonmarcos.cloudsuperintel.TopicMessage
import com.diegonmarcos.cloudsuperintel.TopicsData
import com.diegonmarcos.cloudsuperintel.TopicsView
import com.diegonmarcos.cloudsuperintel.dayLabel
import com.diegonmarcos.cloudsuperintel.timeLabel
import com.diegonmarcos.cloudsuperintel.TopicsMedia
import java.time.ZoneId
import com.diegonmarcos.cloudsuperintel.res.Res
import com.diegonmarcos.cloudsuperintel.res.topics_all
import com.diegonmarcos.cloudsuperintel.res.topics_attach
import com.diegonmarcos.cloudsuperintel.res.topics_back
import com.diegonmarcos.cloudsuperintel.res.topics_cancel
import com.diegonmarcos.cloudsuperintel.res.topics_close
import com.diegonmarcos.cloudsuperintel.res.topics_copy
import com.diegonmarcos.cloudsuperintel.res.topics_delete
import com.diegonmarcos.cloudsuperintel.res.topics_discard
import com.diegonmarcos.cloudsuperintel.res.topics_download_failed
import com.diegonmarcos.cloudsuperintel.res.topics_e2e_link_code
import com.diegonmarcos.cloudsuperintel.res.topics_e2e_link_other
import com.diegonmarcos.cloudsuperintel.res.topics_e2e_link_scan
import com.diegonmarcos.cloudsuperintel.res.topics_e2e_link_send
import com.diegonmarcos.cloudsuperintel.res.topics_e2e_link_this
import com.diegonmarcos.cloudsuperintel.res.topics_e2e_loading
import com.diegonmarcos.cloudsuperintel.res.topics_e2e_safety
import com.diegonmarcos.cloudsuperintel.res.topics_e2e_switch
import com.diegonmarcos.cloudsuperintel.res.topics_e2e_title
import com.diegonmarcos.cloudsuperintel.res.topics_e2e_unavailable
import com.diegonmarcos.cloudsuperintel.res.topics_edit
import com.diegonmarcos.cloudsuperintel.res.topics_edited
import com.diegonmarcos.cloudsuperintel.res.topics_emoji
import com.diegonmarcos.cloudsuperintel.res.topics_empty
import com.diegonmarcos.cloudsuperintel.res.topics_file_expired
import com.diegonmarcos.cloudsuperintel.res.topics_forward
import com.diegonmarcos.cloudsuperintel.res.topics_layout
import com.diegonmarcos.cloudsuperintel.res.topics_load_older
import com.diegonmarcos.cloudsuperintel.res.topics_message
import com.diegonmarcos.cloudsuperintel.res.topics_messages
import com.diegonmarcos.cloudsuperintel.res.topics_more
import com.diegonmarcos.cloudsuperintel.res.topics_new
import com.diegonmarcos.cloudsuperintel.res.topics_new_dm
import com.diegonmarcos.cloudsuperintel.res.topics_new_dm_open
import com.diegonmarcos.cloudsuperintel.res.topics_new_dm_who
import com.diegonmarcos.cloudsuperintel.res.topics_new_note
import com.diegonmarcos.cloudsuperintel.res.topics_no_chats
import com.diegonmarcos.cloudsuperintel.res.topics_not_sent
import com.diegonmarcos.cloudsuperintel.res.topics_offline
import com.diegonmarcos.cloudsuperintel.res.topics_pick
import com.diegonmarcos.cloudsuperintel.res.topics_preview_loading
import com.diegonmarcos.cloudsuperintel.res.topics_preview_open
import com.diegonmarcos.cloudsuperintel.res.topics_replies
import com.diegonmarcos.cloudsuperintel.res.topics_reply
import com.diegonmarcos.cloudsuperintel.res.topics_reply_one
import com.diegonmarcos.cloudsuperintel.res.topics_reply_to
import com.diegonmarcos.cloudsuperintel.res.topics_retry
import com.diegonmarcos.cloudsuperintel.res.topics_save
import com.diegonmarcos.cloudsuperintel.res.topics_search
import com.diegonmarcos.cloudsuperintel.res.topics_send
import com.diegonmarcos.cloudsuperintel.res.topics_sending
import com.diegonmarcos.cloudsuperintel.res.topics_server_search
import com.diegonmarcos.cloudsuperintel.res.topics_source_chat
import com.diegonmarcos.cloudsuperintel.res.topics_source_feed
import com.diegonmarcos.cloudsuperintel.res.topics_thread
import com.diegonmarcos.cloudsuperintel.res.topics_thread_close
import com.diegonmarcos.cloudsuperintel.res.topics_today
import com.diegonmarcos.cloudsuperintel.res.topics_voice
import com.diegonmarcos.cloudsuperintel.res.topics_waiting
import com.diegonmarcos.cloudsuperintel.res.topics_waiting_short

/** Test tags of the Topics screen (Robolectric/Compose tests and the nav walk read them). */
object TopicsTags {
    const val SCREEN = "topics_screen"
    /** #2103 P3/P5 load older, the outbox, the in-app media preview. */
    const val LOAD_OLDER = "topics_load_older"
    const val PREVIEW = "topics_preview"
    const val PREVIEW_OPEN = "topics_preview_open"
    const val PREVIEW_CLOSE = "topics_preview_close"
    fun pending(id: String) = "topics_pending_$id"
    fun retry(id: String) = "topics_retry_$id"
    fun discard(id: String) = "topics_discard_$id"
    fun expired(id: String) = "topics_expired_$id"
    /** #2103 P9 the header's More (the chat info), the encryption sheet, its switch, the link code, the pasted code and its send button. */
    const val MORE = "topics_more"
    const val E2E_SHEET = "topics_e2e_sheet"
    const val E2E_SWITCH = "topics_e2e_switch"
    const val E2E_SAFETY = "topics_e2e_safety"
    const val E2E_LINK_QR = "topics_e2e_link_qr"
    const val E2E_LINK_INPUT = "topics_e2e_link_input"
    const val E2E_LINK_SEND = "topics_e2e_link_send"
    const val E2E_LINK_SCAN = "topics_e2e_link_scan"
    /** #2103 P6 the "edited" mark of a message. */
    fun edited(id: String) = "topics_edited_$id"
    fun thumb(id: String) = "topics_thumb_$id"
    /** #2103 P6-P8 edit, delete, forward, start a direct chat, the server search. */
    fun menuEdit(id: String) = "topics_menu_edit_$id"
    fun menuDelete(id: String) = "topics_menu_delete_$id"
    fun menuForward(id: String) = "topics_menu_forward_$id"
    fun forwardTo(channelId: String) = "topics_forward_to_$channelId"
    const val EDIT_INPUT = "topics_edit_input"
    const val EDIT_SAVE = "topics_edit_save"
    /** #2103 P6 the thread view of a reply chain: its dialog, the "N replies" chip, the menu entry, its reply field and send. */
    const val THREAD = "topics_thread"
    const val THREAD_INPUT = "topics_thread_input"
    const val THREAD_SEND = "topics_thread_send"
    const val THREAD_CLOSE = "topics_thread_close"
    fun threadChip(id: String) = "topics_thread_chip_$id"
    fun menuThread(id: String) = "topics_menu_thread_$id"
    const val NEW_DM = "topics_new_dm"
    const val NEW_DM_INPUT = "topics_new_dm_input"
    const val NEW_DM_OPEN = "topics_new_dm_open"
    const val SERVER_SEARCH = "topics_server_search"
    const val SEARCH = "topics_search"
    const val NOTE = "topics_note"
    const val RAIL = "topics_rail"
    const val RAIL_LAYOUT = "topics_rail_layout"
    const val RAIL_ALL = "topics_rail_all"
    const val RAIL_NEW = "topics_rail_new"
    const val HEADER = "topics_header"
    const val HEADER_TITLE = "topics_header_title"
    const val HEADER_COUNT = "topics_header_count"
    const val BACK = "topics_back"
    const val PANE = "topics_pane"
    const val INPUT = "topics_input"
    const val SEND = "topics_send"
    const val MIC = "topics_mic"
    /** #2092 per-source notes (a source that is down says so on ITS entries only), the offline-copy banner, message-search hits, the reply bar. */
    const val OFFLINE = "topics_offline"
    const val REPLY_BAR = "topics_reply_bar"
    const val REPLY_CLOSE = "topics_reply_close"
    const val ATTACH = "topics_attach"
    fun sourceNote(source: String) = "topics_note_$source"
    fun hit(id: String) = "topics_hit_$id"
    fun quote(id: String) = "topics_quote_$id"
    fun reaction(id: String, emoji: String) = "topics_reaction_${id}_$emoji"
    fun file(id: String) = "topics_file_$id"
    fun menuReply(id: String) = "topics_menu_reply_$id"
    fun menuReact(id: String, emoji: String) = "topics_menu_react_${id}_$emoji"
    fun menuCopy(id: String) = "topics_menu_copy_$id"
    fun folder(id: String) = "topics_folder_$id"
    fun folderBadge(id: String) = "topics_folder_badge_$id"
    fun row(key: String) = "topics_row_$key"
    fun rowBadge(key: String) = "topics_row_badge_$key"
    fun railTopic(t: String) = "topics_rail_topic_$t"
    fun accent(t: String) = "topics_accent_$t"
    fun pin(t: String) = "topics_pin_$t"
    fun bubble(id: String) = "topics_bubble_$id"
}

/**
 * #2083 Cloud SI's Topics section, Telegram's UI: the chat list under a row of folder tabs; a group opens with the LEFT topic rail
 * (layout toggle, All, the pinned topic with a pin glyph, one icon + label per topic, New Topic; the selected one has an accent bar),
 * a header pill ("# Topic", "N messages") and the chat pane with its composer on the right; the direct chat is the pane alone.
 * Stateless over [data]: the live source (TopicsModel) or a test fills it; [onSend] posts, [onOpen] tells which channel is on screen.
 */
@Composable
fun TopicsScreen(
    data: TopicsData,
    onSend: (channelId: String, text: String) -> Unit,
    modifier: Modifier = Modifier,
    onOpen: (channelIds: List<String>) -> Unit = {},
    onVote: (postId: String, choices: List<Int>) -> Unit = { _, _ -> },
    nowMs: Long = remember { System.currentTimeMillis() },
    zone: ZoneId = ZoneId.systemDefault(),
    /** #2092 the messenger's actions: a reply (the id answered), a reaction toggle, the attach button (the host opens the picker for the channel), an attachment tap. */
    onReply: (channelId: String, text: String, replyTo: String) -> Unit = { c, t, _ -> onSend(c, t) },
    onReact: (postId: String, emoji: String) -> Unit = { _, _ -> },
    onAttach: (channelId: String) -> Unit = {},
    onOpenFile: (ChatFile) -> Unit = {},
    /** #2103 P3 show older messages of these chats; send the outbox again; drop a message that was not sent. */
    onLoadOlder: (channelIds: List<String>) -> Unit = {},
    onRetry: () -> Unit = {},
    onDiscard: (outboxId: String) -> Unit = {},
    /** #2103 P5 the bytes of an attachment for the in-app preview ([done] gets null when they cannot be fetched). */
    onFileBytes: (file: ChatFile, done: (ByteArray?) -> Unit) -> Unit = { _, done -> done(null) },
    /** #2103 P6 edit / delete my message, forward a message to another chat; P7 open a direct chat by username; P8 search the server. */
    onEdit: (postId: String, text: String) -> Unit = { _, _ -> },
    onDelete: (postId: String) -> Unit = {},
    onForward: (postId: String, toChannelId: String) -> Unit = { _, _ -> },
    onStartDm: (username: String) -> Unit = {},
    onServerSearch: (query: String, done: (List<MessageHit>) -> Unit) -> Unit = { _, done -> done(emptyList()) },
    /** #2103 P9 a chat's end-to-end state, its switch, the device link (send the history keys to a new device's code) and the code scanner. */
    onE2e: (channelId: String, done: (com.diegonmarcos.cloudsuperintel.E2eInfo?) -> Unit) -> Unit = { _, done -> done(null) },
    onSetE2e: (channelId: String, on: Boolean, done: (com.diegonmarcos.cloudsuperintel.E2eInfo?) -> Unit) -> Unit = { _, _, done -> done(null) },
    onLinkDevice: (code: String, done: (String) -> Unit) -> Unit = { _, done -> done("") },
    onScanLink: (done: (String?) -> Unit) -> Unit = { done -> done(null) },
) {
    var openKey by rememberSaveable { mutableStateOf<String?>(null) }
    // #2093 a row tap of the SuperApp's Inboxes board: open that chat / group (and its topic) once, then forget the ask
    var ask by remember { mutableStateOf<SiOpen.Row?>(null) }
    val asked = SiOpen.row
    LaunchedEffect(asked) { if (asked != null) { ask = asked; openKey = asked.key.ifBlank { null }; SiOpen.row = null } }
    BackHandler(enabled = openKey != null) { openKey = null }
    val group = data.groups.firstOrNull { it.g == openKey }
    val dm = if (openKey == TopicsView.DM_KEY) data.dm else null
    val other = data.others.firstOrNull { TopicsView.OTHER_PREFIX + it.channelId == openKey }
    LaunchedEffect(openKey, data.groups, data.dm, data.others) {
        onOpen(when {
            group != null -> group.topics.mapNotNull { it.channelId }
            dm != null -> listOfNotNull(dm.channelId)
            other != null -> listOf(other.channelId)
            else -> emptyList()
        })
    }
    val acts = ThreadActions(onReply, onReact, onAttach, onOpenFile, onLoadOlder, onRetry, onDiscard, onFileBytes, onEdit, onDelete, onForward, messengerTargets(data),
        onE2e, onSetE2e, onLinkDevice, onScanLink)
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag(TopicsTags.SCREEN)) {
        when {
            group != null -> GroupScreen(data, group, onSend, onVote, { openKey = null }, nowMs, zone, acts, startTopic = ask?.takeIf { it.key == group.g }?.topic)
            dm != null -> DirectScreen(data, onSend, onVote, { openKey = null }, nowMs, zone, acts)
            other != null -> OtherScreen(data, other, onSend, onVote, { openKey = null }, nowMs, zone, acts)
            else -> ChatListScreen(data, { openKey = it }, nowMs, zone, onStartDm, onServerSearch)
        }
    }
}

/** #2092 What a thread can do beyond reading and sending: reply, react, attach, open an attachment. */
private class ThreadActions(
    val reply: (channelId: String, text: String, replyTo: String) -> Unit, val react: (postId: String, emoji: String) -> Unit,
    val attach: (channelId: String) -> Unit, val openFile: (ChatFile) -> Unit,
    val loadOlder: (List<String>) -> Unit = {}, val retry: () -> Unit = {}, val discard: (String) -> Unit = {},
    val fileBytes: (ChatFile, (ByteArray?) -> Unit) -> Unit = { _, d -> d(null) },
    val edit: (String, String) -> Unit = { _, _ -> }, val delete: (String) -> Unit = {}, val forward: (String, String) -> Unit = { _, _ -> },
    val targets: List<Pair<String, String>> = emptyList(),
    val e2e: (String, (com.diegonmarcos.cloudsuperintel.E2eInfo?) -> Unit) -> Unit = { _, d -> d(null) },
    val setE2e: (String, Boolean, (com.diegonmarcos.cloudsuperintel.E2eInfo?) -> Unit) -> Unit = { _, _, d -> d(null) },
    val linkDevice: (String, (String) -> Unit) -> Unit = { _, d -> d("") },
    val scanLink: ((String?) -> Unit) -> Unit = { d -> d(null) },
)

/** #2103 P6 the chats a message can be forwarded to (pure, [com.diegonmarcos.cloudsuperintel.TopicsMessenger.targets]). */
private fun messengerTargets(d: TopicsData): List<Pair<String, String>> = com.diegonmarcos.cloudsuperintel.TopicsMessenger.targets(d)

// ───────────────────────────── chat list ─────────────────────────────

@Composable
private fun ChatListScreen(
    d: TopicsData, onOpen: (String) -> Unit, nowMs: Long, zone: ZoneId,
    onStartDm: (String) -> Unit = {}, onServerSearch: (String, (List<MessageHit>) -> Unit) -> Unit = { _, done -> done(emptyList()) },
) {
    var folder by rememberSaveable { mutableStateOf(TopicsView.FOLDER_ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember(d) { TopicsView.rows(d) }
    val shown = TopicsView.inFolder(all, folder).filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
    // #2103 P8 the server's hits for the query (asked on demand), after the local ones, without repeating a message
    var serverHits by remember(query) { mutableStateOf<List<MessageHit>?>(null) }
    val local = remember(d, query) { TopicsView.searchMessages(d, query) }
    val hits = local + serverHits.orEmpty().filter { h -> local.none { it.message.id == h.message.id } }
    var newDm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        SearchField(query) { query = it }
        FolderTabs(d, all, folder) { folder = it }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(Res.string.topics_new_dm), Modifier.clickable { newDm = true }.padding(vertical = 6.dp).testTag(TopicsTags.NEW_DM), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
            if (query.trim().length >= 2) Text(stringResource(Res.string.topics_server_search), Modifier.clickable { onServerSearch(query) { serverHits = it } }.padding(vertical = 6.dp).testTag(TopicsTags.SERVER_SEARCH), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
        }
        if (newDm) {
            var who by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { newDm = false },
                confirmButton = { TextButton({ newDm = false; onStartDm(who) }, Modifier.testTag(TopicsTags.NEW_DM_OPEN)) { Text(stringResource(Res.string.topics_new_dm_open)) } },
                dismissButton = { TextButton({ newDm = false }) { Text(stringResource(Res.string.topics_cancel)) } },
                title = { Text(stringResource(Res.string.topics_new_dm)) },
                text = { androidx.compose.material3.OutlinedTextField(who, { who = it }, Modifier.testTag(TopicsTags.NEW_DM_INPUT), singleLine = true, label = { Text(stringResource(Res.string.topics_new_dm_who)) }) },
            )
        }
        if (d.note.isNotEmpty()) Text(d.note, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag(TopicsTags.NOTE), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        // #2092 a source that is down says so here, next to its own chats: the Cloud Chat login note never sits on the C3 Bot entries.
        for ((src, line) in d.sourceNotes) if (line != d.note) Text(
            stringResource(if (src == Sources.CHAT) Res.string.topics_source_chat else Res.string.topics_source_feed) + ": " + line,
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag(TopicsTags.sourceNote(src)), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp,
        )
        if (d.offline) Text(stringResource(Res.string.topics_offline), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag(TopicsTags.OFFLINE), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        if (shown.isEmpty() && hits.isEmpty()) Text(stringResource(Res.string.topics_no_chats), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.key }) { ChatRowItem(it, nowMs, zone) { onOpen(it.key) } }
            if (hits.isNotEmpty()) {
                item(key = "hits-title") { Text(stringResource(Res.string.topics_messages), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
                items(hits, key = { "hit-" + it.message.id }) { HitItem(it, nowMs, zone) { onOpen(it.rowKey) } }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.padding(start = 10.dp).weight(1f)) {
            if (query.isEmpty()) Text(stringResource(Res.string.topics_search), color = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(query, onChange, Modifier.fillMaxWidth().testTag(TopicsTags.SEARCH), singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
        }
    }
}

/** The folder tabs: All, AI, Bots, Unread, DM, ... as declared in build.json::topics, a count badge on the ones with unread chats. */
@Composable
private fun FolderTabs(d: TopicsData, rows: List<ChatRow>, selected: String, onPick: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface).horizontalScroll(rememberScrollState()).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (f in d.decl.folders) {
            val on = f.id == selected
            val badge = TopicsView.tabBadge(rows, f.id)
            Row(
                Modifier.clip(RoundedCornerShape(20.dp)).background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Transparent)
                    .clickable { onPick(f.id) }.padding(horizontal = 14.dp, vertical = 8.dp).testTag(TopicsTags.folder(f.id)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(f.label, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Medium, maxLines = 1)
                if (badge > 0) Badge(badge, Modifier.padding(start = 6.dp).testTag(TopicsTags.folderBadge(f.id)), muted = !on)
            }
        }
    }
}

@Composable
private fun Badge(n: Int, modifier: Modifier = Modifier, muted: Boolean = false) {
    Box(modifier.clip(CircleShape).background(if (muted) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary).padding(horizontal = 7.dp, vertical = 1.dp), contentAlignment = Alignment.Center) {
        Text(n.toString(), color = if (muted) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

/** A chat row: avatar, name and time, the topic line of a group, then "sender: last message" and the unread badge. Drawn by the fleet's one chat row (libs:ui-kit KitChatRow, #2093), which the SuperApp's Inboxes board draws too. */
@Composable
private fun ChatRowItem(r: ChatRow, nowMs: Long, zone: ZoneId, onClick: () -> Unit) {
    val line = when {
        r.preview.isNotEmpty() -> (if (r.sender.isNotEmpty()) r.sender + ": " else "") + r.preview.replace('\n', ' ')
        r.waiting -> stringResource(Res.string.topics_waiting_short)
        else -> ""
    }
    com.diegonmarcos.superapp.uikit.KitChatRow(
        name = r.name, avatar = r.avatar, avatarColor = Color(TopicsView.avatarColor(r.name)), time = TopicsView.timeLabel(r.atMs, nowMs, zone), line = line, unread = r.unread,
        onClick = onClick, modifier = Modifier.testTag(TopicsTags.row(r.key)), topicLine = r.topicLine, badgeModifier = Modifier.testTag(TopicsTags.rowBadge(r.key)),
    )
}

/** #2092 A message found by the search: the chat's name and time, then the message. */
@Composable
private fun HitItem(h: MessageHit, nowMs: Long, zone: ZoneId, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp).testTag(TopicsTags.hit(h.message.id))) {
        Row {
            Text(h.chat, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(TopicsView.timeLabel(h.message.atMs, nowMs, zone), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
        Text(h.message.sender + ": " + h.message.text.ifEmpty { h.message.files.firstOrNull()?.name.orEmpty() }.replace('\n', ' '), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A round avatar: the emoji or letter on a stable colour. */
@Composable
private fun Avatar(text: String, name: String, size: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Color(TopicsView.avatarColor(name))), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp)
    }
}

// ───────────────────────────── group: rail + pane ─────────────────────────────

@Composable
private fun GroupScreen(d: TopicsData, g: ChatGroup, onSend: (String, String) -> Unit, onVote: (String, List<Int>) -> Unit, onBack: () -> Unit, nowMs: Long, zone: ZoneId, acts: ThreadActions, startTopic: String? = null) {
    var topic by rememberSaveable(g.g, startTopic) { mutableStateOf<String?>(startTopic) }   // null = the virtual All
    var compact by rememberSaveable { mutableStateOf(false) }
    var newTopic by remember { mutableStateOf(false) }
    val current = g.topics.firstOrNull { it.marker.t == topic }
    Column(Modifier.fillMaxSize()) {
        HeaderPill(title = if (current != null) (if (current.marker.i.isEmpty() || current.marker.i == "#") "# " else current.marker.i + " ") + current.marker.l else g.gn, count = TopicsView.countLabel(d, g, topic), onBack = onBack)
        if (g.waiting) Text(stringResource(Res.string.topics_waiting), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag(TopicsTags.NOTE), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        Row(Modifier.fillMaxSize().padding(top = 6.dp)) {
            TopicRail(g, topic, compact, onToggle = { compact = !compact }, onPick = { topic = it }, onNew = { newTopic = true })
            Pane(d, g, topic, onSend, onVote, nowMs, zone, acts, Modifier.weight(1f))
        }
    }
    if (newTopic) AlertDialog(onDismissRequest = { newTopic = false }, confirmButton = { TextButton({ newTopic = false }) { Text("OK") } }, text = { Text(stringResource(Res.string.topics_new_note)) })
}

/** The header pill: back, the "# Topic" title with "N messages" under it, and the menu. */
@Composable
private fun HeaderPill(title: String, count: String, onBack: () -> Unit, onMore: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).testTag(TopicsTags.HEADER), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack, Modifier.testTag(TopicsTags.BACK)) { Icon(Icons.Outlined.ChevronLeft, stringResource(Res.string.topics_back)) }
        Row(Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text(title, Modifier.testTag(TopicsTags.HEADER_TITLE), color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(count, Modifier.testTag(TopicsTags.HEADER_COUNT), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            }
        }
        IconButton(onMore, Modifier.padding(start = 4.dp).testTag(TopicsTags.MORE)) { Icon(Icons.Outlined.MoreVert, stringResource(Res.string.topics_more)) }
    }
}

/** The LEFT rail: layout toggle, All, the pinned topic (pin glyph), one icon and label per topic, New Topic; the selected one has an accent bar. */
@Composable
private fun TopicRail(g: ChatGroup, selected: String?, compact: Boolean, onToggle: () -> Unit, onPick: (String?) -> Unit, onNew: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        Modifier.padding(start = 8.dp).width(if (compact) 56.dp else 78.dp).fillMaxHeight().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState()).padding(vertical = 8.dp).testTag(TopicsTags.RAIL),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconButton(onToggle, Modifier.testTag(TopicsTags.RAIL_LAYOUT)) { Icon(Icons.Outlined.ViewAgenda, stringResource(Res.string.topics_layout), tint = accent) }
        RailItem(selected == null, TopicsTags.RAIL_ALL, null, TopicsTags.accent("all"), compact, stringResource(Res.string.topics_all), { Icon(Icons.Outlined.Forum, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }) { onPick(null) }
        for (gt in g.rail()) RailTopic(gt, selected == gt.marker.t, compact) { onPick(gt.marker.t) }
        RailItem(false, TopicsTags.RAIL_NEW, null, "", compact, stringResource(Res.string.topics_new), { Icon(Icons.Outlined.AddCircleOutline, null, Modifier.size(30.dp), tint = accent) }, labelColor = accent, onClick = onNew)
    }
}

@Composable
private fun RailTopic(gt: GroupTopic, on: Boolean, compact: Boolean, onClick: () -> Unit) {
    val m = gt.marker
    RailItem(on, TopicsTags.railTopic(m.t), if (m.pin) TopicsTags.pin(m.t) else null, TopicsTags.accent(m.t), compact, m.l, {
        when {
            m.i == "#" -> Text("#", color = MaterialTheme.colorScheme.primary, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            m.i.isNotEmpty() -> Text(m.i, fontSize = 28.sp)
            else -> Avatar(TopicsView.initial(m.l), m.l, 36.dp)   // the default bubble with the topic's initial
        }
    }, onClick = onClick)
}

@Composable
private fun RailItem(
    on: Boolean, tag: String, pinTag: String?, accentTag: String, compact: Boolean, label: String, icon: @Composable () -> Unit,
    labelColor: Color = Color.Unspecified, onClick: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(tag).semantics { contentDescription = label }) {
        if (on) Box(Modifier.align(Alignment.CenterStart).width(4.dp).height(44.dp).clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp)).background(MaterialTheme.colorScheme.primary).testTag(accentTag))
        if (pinTag != null) Text("📌", Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 2.dp).testTag(pinTag), fontSize = 10.sp)
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(36.dp), contentAlignment = Alignment.Center) { icon() }
            if (!compact) Text(
                label, color = if (labelColor != Color.Unspecified) labelColor else if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

// ───────────────────────────── chat pane ─────────────────────────────

/** The group's pane: the thread of the selected topic (All = every topic's) and the composer, which writes to that topic. */
@Composable
private fun Pane(d: TopicsData, g: ChatGroup, topic: String?, onSend: (String, String) -> Unit, onVote: (String, List<Int>) -> Unit, nowMs: Long, zone: ZoneId, acts: ThreadActions, modifier: Modifier) {
    val msgs = TopicsView.thread(d, g, topic)
    val target = (if (topic == null) g.general else g.topics.firstOrNull { it.marker.t == topic })?.channelId
    val tagOf = if (topic == null) g.topics.filter { it.bound }.associate { it.channelId!! to TopicsView.topicTag(it.marker) } else emptyMap()
    ThreadPane(msgs, tagOf, target, { t, r -> target?.let { c -> if (r.isEmpty()) onSend(c, t) else acts.reply(c, t, r) } }, d.meName, onVote, nowMs, zone, acts, modifier, d)
}

@Composable
private fun DirectScreen(d: TopicsData, onSend: (String, String) -> Unit, onVote: (String, List<Int>) -> Unit, onBack: () -> Unit, nowMs: Long, zone: ZoneId, acts: ThreadActions) {
    val dm = d.dm ?: return
    val msgs = dm.channelId?.let { d.messages[it] }.orEmpty()
    Column(Modifier.fillMaxSize()) {
        HeaderPill(dm.label, if (msgs.size == 1) "1 message" else "${d.totals[dm.channelId] ?: msgs.size} messages", onBack)
        ThreadPane(msgs, emptyMap(), dm.channelId, { t, r -> dm.channelId?.let { c -> if (r.isEmpty()) onSend(c, t) else acts.reply(c, t, r) } }, d.meName, onVote, nowMs, zone, acts, Modifier.weight(1f), d)
    }
}

/** #2092 A plain Cloud Chat conversation (a direct chat, a group DM, a private or public channel): the thread pane under its header. */
@Composable
private fun OtherScreen(d: TopicsData, o: com.diegonmarcos.cloudsuperintel.OtherChat, onSend: (String, String) -> Unit, onVote: (String, List<Int>) -> Unit, onBack: () -> Unit, nowMs: Long, zone: ZoneId, acts: ThreadActions) {
    val msgs = d.messages[o.channelId].orEmpty()
    var info by remember(o.channelId) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        // #2103 P9 the header's More opens the chat info: end-to-end encryption (opt-in per chat), the safety number, the device link
        HeaderPill(o.title, if (msgs.size == 1) "1 message" else "${d.totals[o.channelId] ?: msgs.size} messages", onBack, onMore = { info = true })
        if (info) E2eSheet(o.channelId, acts) { info = false }
        ThreadPane(msgs, emptyMap(), o.channelId, { t, r -> if (r.isEmpty()) onSend(o.channelId, t) else acts.reply(o.channelId, t, r) }, d.meName, onVote, nowMs, zone, acts, Modifier.weight(1f), d)
    }
}

@Composable
private fun ThreadPane(msgs: List<TopicMessage>, tags: Map<String, String>, target: String?, send: (text: String, replyTo: String) -> Unit, me: String, onVote: (String, List<Int>) -> Unit, nowMs: Long, zone: ZoneId, acts: ThreadActions, modifier: Modifier, data: TopicsData) {
    val state = rememberLazyListState()
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) state.scrollToItem(msgs.size) }
    val today = stringResource(Res.string.topics_today)
    var replying by remember { mutableStateOf<TopicMessage?>(null) }
    var threadOf by remember { mutableStateOf<TopicMessage?>(null) }
    Column(modifier.fillMaxSize().testTag(TopicsTags.PANE)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), state = state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (msgs.isEmpty()) item { Text(stringResource(Res.string.topics_empty), Modifier.fillMaxWidth().padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            // #2103 P3 the chats of this pane that may have older messages: one row loads the next page of each
            val olderOf = (msgs.map { it.channelId } + listOfNotNull(target)).distinct().filter { it in data.older }
            if (olderOf.isNotEmpty()) item(key = "load-older") {
                Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(Res.string.topics_load_older), Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
                        .clickable { acts.loadOlder(olderOf) }.padding(horizontal = 14.dp, vertical = 6.dp).testTag(TopicsTags.LOAD_OLDER), color = MaterialTheme.colorScheme.primary, fontSize = 14.sp)
                }
            }
            var lastDay = ""
            for (m in msgs) {
                val day = TopicsView.dayLabel(m.atMs, nowMs, zone, today = today)
                if (day != lastDay) { lastDay = day; item(key = "day-$day-${m.id}") { DayChip(day) } }
                item(key = m.id) { Bubble(m, tags[m.channelId], zone, me, onVote, TopicsView.repliedTo(data, m), acts, { replying = m }, TopicsView.replyCount(data, m), { threadOf = m }) }
            }
            item { Spacer(Modifier.height(4.dp)) }
        }
        replying?.let { r ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp, vertical = 6.dp).testTag(TopicsTags.REPLY_BAR), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.topics_reply_to, r.sender), color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(r.text.ifEmpty { r.files.firstOrNull()?.name.orEmpty() }.replace('\n', ' '), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("\u2715", Modifier.clickable { replying = null }.padding(8.dp).testTag(TopicsTags.REPLY_CLOSE), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Composer(target != null, { t -> send(t, replying?.id.orEmpty()); replying = null }, { target?.let(acts.attach) })
    }
    // #2103 P6 the thread view: the root and every answer to it, oldest first, with a field that answers the thread
    threadOf?.let { t ->
        val chain = TopicsView.replyThread(data, t)
        var text by remember(t.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { threadOf = null },
            modifier = Modifier.testTag(TopicsTags.THREAD),
            confirmButton = { TextButton({ threadOf = null }, Modifier.testTag(TopicsTags.THREAD_CLOSE)) { Text(stringResource(Res.string.topics_thread_close)) } },
            title = { Text(stringResource(Res.string.topics_thread)) },
            text = {
                Column {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (m in chain) Bubble(m, null, zone, me, onVote, TopicsView.repliedTo(data, m), acts, {}, 0, { threadOf = m })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.OutlinedTextField(text, { text = it }, Modifier.weight(1f).testTag(TopicsTags.THREAD_INPUT))
                        TextButton({ if (text.isNotBlank()) { send(text, chain.last().id); text = "" } }, Modifier.testTag(TopicsTags.THREAD_SEND)) { Text(stringResource(Res.string.topics_send)) }
                    }
                }
            },
        )
    }
}

@Composable
private fun DayChip(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(text, Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).padding(horizontal = 14.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(
    m: TopicMessage, topicTag: String?, zone: ZoneId, me: String = "", onVote: (String, List<Int>) -> Unit = { _, _ -> },
    quoted: TopicMessage? = null, acts: ThreadActions? = null, onReply: () -> Unit = {},
    replies: Int = 0, onThread: () -> Unit = {},
) {
    val time = java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(java.time.Instant.ofEpochMilli(m.atMs).atZone(zone))
    var menu by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<ChatFile?>(null) }
    var editing by remember { mutableStateOf(false) }
    var forwarding by remember { mutableStateOf(false) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.fillMaxWidth(0.92f).clip(RoundedCornerShape(16.dp)).background(if (m.mine) colorUserBubble() else MaterialTheme.colorScheme.surface)
                .pointerInput(Unit) { detectTapGestures(onLongPress = { menu = true }) }.padding(horizontal = 12.dp, vertical = 8.dp).testTag(TopicsTags.bubble(m.id)),
        ) {
            if (!m.mine) Text(m.sender, color = Color(TopicsView.avatarColor(m.sender)), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (topicTag != null) Text(topicTag, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
            if (quoted != null) Column(Modifier.padding(vertical = 4.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.background.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 4.dp).testTag(TopicsTags.quote(m.id))) {
                Text(quoted.sender, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(quoted.text.ifEmpty { quoted.files.firstOrNull()?.name.orEmpty() }.replace('\n', ' '), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (m.poll != null) PollBody(m.id, m.poll, me, { onVote(m.id, it) })   // #2087 a c3-bot poll
            else Text(m.text, if (m.text.isEmpty()) Modifier.height(0.dp) else Modifier, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp)
            for (f in m.files) {
                // #2103 P5 an image small enough is shown inline; a tap previews image, video and audio in the app (Save / Open with stays there)
                if (!f.expired && TopicsMedia.kind(f.mime, f.name) == TopicsMedia.IMAGE && f.size in 1..TopicsMedia.INLINE_MAX) InlineImage(f, acts)
                Row(
                    Modifier.padding(top = 4.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.background.copy(alpha = 0.5f))
                        .clickable(enabled = !f.expired) { if (TopicsMedia.kind(f.mime, f.name) == TopicsMedia.OTHER) acts?.openFile?.invoke(f) else preview = f }
                        .padding(horizontal = 10.dp, vertical = 6.dp).testTag(TopicsTags.file(m.id)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(TopicsMedia.glyph(TopicsMedia.kind(f.mime, f.name)) + " ", fontSize = 15.sp)
                    Column {
                        Text(f.name, color = if (f.expired) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (f.expired) Text(stringResource(Res.string.topics_file_expired), Modifier.testTag(TopicsTags.expired(m.id)), color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                        else Text(fileSize(f.size), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                    }
                }
            }
            if (m.reactions.isNotEmpty()) Row(Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (r in m.reactions) Text(
                    TopicsView.emojiChar(r.emoji) + " " + r.count,
                    Modifier.clip(RoundedCornerShape(12.dp)).background(if (r.mine) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else MaterialTheme.colorScheme.background.copy(alpha = 0.5f))
                        .clickable { acts?.react?.invoke(m.id, r.emoji) }.padding(horizontal = 8.dp, vertical = 2.dp).testTag(TopicsTags.reaction(m.id, r.emoji)),
                    color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp,
                )
            }
            // #2103 P6 a message with answers says how many; a tap opens the thread view
            if (replies > 0) Text(if (replies == 1) stringResource(Res.string.topics_reply_one) else stringResource(Res.string.topics_replies, replies),
                Modifier.padding(top = 4.dp).clickable { onThread() }.padding(vertical = 4.dp).testTag(TopicsTags.threadChip(m.id)), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            // #2103 P3 an outbox message says where it is: on its way, or not sent (sent again by itself; Retry now / Discard)
            if (m.pending.isNotEmpty()) Row(Modifier.align(Alignment.End).testTag(TopicsTags.pending(m.id)), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(if (m.pending == com.diegonmarcos.cloudsuperintel.TopicsOutbox.FAILED) Res.string.topics_not_sent else Res.string.topics_sending),
                    color = if (m.pending == com.diegonmarcos.cloudsuperintel.TopicsOutbox.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                if (m.pending == com.diegonmarcos.cloudsuperintel.TopicsOutbox.FAILED) {
                    Text(stringResource(Res.string.topics_retry), Modifier.clickable { acts?.retry?.invoke() }.padding(4.dp).testTag(TopicsTags.retry(m.id)), color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                    Text(stringResource(Res.string.topics_discard), Modifier.clickable { acts?.discard?.invoke(m.id) }.padding(4.dp).testTag(TopicsTags.discard(m.id)), color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                }
            }
            // #2103 P6 an edited message says so beside its time (the feed keeps every earlier text on the relay)
            Text((if (m.encrypted) "\uD83D\uDD12 " else "") + (if (m.edited) stringResource(Res.string.topics_edited) + " " + time else time), Modifier.align(Alignment.End).then(if (m.edited) Modifier.testTag(TopicsTags.edited(m.id)) else Modifier),
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            preview?.let { f -> MediaPreview(f, acts, { preview = null }) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(stringResource(Res.string.topics_reply)) }, { menu = false; onReply() }, Modifier.testTag(TopicsTags.menuReply(m.id)))
                if (replies > 0 || m.replyTo.isNotEmpty()) DropdownMenuItem({ Text(stringResource(Res.string.topics_thread)) }, { menu = false; onThread() }, Modifier.testTag(TopicsTags.menuThread(m.id)))
                Row(Modifier.padding(horizontal = 8.dp)) {
                    for ((name, ch) in TopicsView.QUICK_REACTIONS) Text(ch, Modifier.clickable { menu = false; acts?.react?.invoke(m.id, name) }.padding(6.dp).testTag(TopicsTags.menuReact(m.id, name)), fontSize = 20.sp)
                }
                DropdownMenuItem({ Text(stringResource(Res.string.topics_copy)) }, { menu = false; clipboard.setText(androidx.compose.ui.text.AnnotatedString(m.text)) }, Modifier.testTag(TopicsTags.menuCopy(m.id)))
                // #2103 P6 forward any message; edit and delete my own (the server of its chat says when it cannot)
                if (m.pending.isEmpty()) DropdownMenuItem({ Text(stringResource(Res.string.topics_forward)) }, { menu = false; forwarding = true }, Modifier.testTag(TopicsTags.menuForward(m.id)))
                if (m.mine && m.pending.isEmpty() && m.poll == null) {
                    DropdownMenuItem({ Text(stringResource(Res.string.topics_edit)) }, { menu = false; editing = true }, Modifier.testTag(TopicsTags.menuEdit(m.id)))
                    DropdownMenuItem({ Text(stringResource(Res.string.topics_delete)) }, { menu = false; acts?.delete?.invoke(m.id) }, Modifier.testTag(TopicsTags.menuDelete(m.id)))
                }
            }
            if (editing) {
                var text by remember(m.id) { mutableStateOf(m.text) }
                AlertDialog(
                    onDismissRequest = { editing = false },
                    confirmButton = { TextButton({ editing = false; if (text.isNotBlank() && text != m.text) acts?.edit?.invoke(m.id, text) }, Modifier.testTag(TopicsTags.EDIT_SAVE)) { Text(stringResource(Res.string.topics_save)) } },
                    dismissButton = { TextButton({ editing = false }) { Text(stringResource(Res.string.topics_cancel)) } },
                    title = { Text(stringResource(Res.string.topics_edit)) },
                    text = { androidx.compose.material3.OutlinedTextField(text, { text = it }, Modifier.testTag(TopicsTags.EDIT_INPUT)) },
                )
            }
            if (forwarding) AlertDialog(
                onDismissRequest = { forwarding = false },
                confirmButton = { TextButton({ forwarding = false }) { Text(stringResource(Res.string.topics_cancel)) } },
                title = { Text(stringResource(Res.string.topics_forward)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        for ((label, c) in acts?.targets.orEmpty()) Text(label, Modifier.fillMaxWidth().clickable { forwarding = false; acts?.forward?.invoke(m.id, c) }.padding(vertical = 10.dp).testTag(TopicsTags.forwardTo(c)), fontSize = 15.sp)
                    }
                },
            )
        }
    }
}

/** #2103 P5 an image attachment drawn inline (fetched once per message while it is on screen; nothing while it loads or when it cannot be read). */
@Composable
private fun InlineImage(f: ChatFile, acts: ThreadActions?) {
    var img by remember(f.id) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(f.id) { acts?.fileBytes?.invoke(f) { b -> img = b?.let { TopicsMedia.decode(it, 720)?.asImageBitmap() } } }
    img?.let { androidx.compose.foundation.Image(it, f.name, Modifier.padding(top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).testTag(TopicsTags.thumb(f.id)), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth) }
}

/**
 * #2103 P5 THE IN-APP PREVIEW of an attachment: an image full size, a video or an audio file in a player with its controls. "Save / Open
 * with" keeps the former action (saved to Downloads, opened by another app); a file that cannot be fetched says so.
 */
@Composable
private fun MediaPreview(f: ChatFile, acts: ThreadActions?, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var bytes by remember(f.id) { mutableStateOf<ByteArray?>(null) }
    var failed by remember(f.id) { mutableStateOf(false) }
    LaunchedEffect(f.id) { acts?.fileBytes?.invoke(f) { b -> if (b == null) failed = true else bytes = b } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(12.dp).testTag(TopicsTags.PREVIEW)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(f.name, Modifier.weight(1f), color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(Res.string.topics_preview_open), Modifier.clickable { acts?.openFile?.invoke(f) }.padding(8.dp).testTag(TopicsTags.PREVIEW_OPEN), color = Color.White, fontSize = 14.sp)
                Text("\u2715", Modifier.clickable { onClose() }.padding(8.dp).testTag(TopicsTags.PREVIEW_CLOSE), color = Color.White, fontSize = 18.sp)
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val b = bytes
                when {
                    failed -> Text(stringResource(Res.string.topics_download_failed), color = Color.White)
                    b == null -> Text(stringResource(Res.string.topics_preview_loading), color = Color.White)
                    TopicsMedia.kind(f.mime, f.name) == TopicsMedia.IMAGE -> {
                        val img = remember(b) { TopicsMedia.decode(b, 2048)?.asImageBitmap() }
                        if (img != null) androidx.compose.foundation.Image(img, f.name, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                        else Text(stringResource(Res.string.topics_download_failed), color = Color.White)
                    }
                    else -> {
                        val file = remember(b) { TopicsMedia.cacheFile(ctx, f, b) }
                        if (file == null) Text(stringResource(Res.string.topics_download_failed), color = Color.White)
                        else androidx.compose.ui.viewinterop.AndroidView({ c ->
                            android.widget.VideoView(c).apply {
                                setMediaController(android.widget.MediaController(c).also { it.setAnchorView(this) })
                                setVideoPath(file.path); setOnPreparedListener { it.start() }
                            }
                        }, Modifier.fillMaxWidth().height(if (TopicsMedia.kind(f.mime, f.name) == TopicsMedia.AUDIO) 120.dp else 360.dp), onRelease = { it.stopPlayback() })
                    }
                }
            }
        }
    }
}

/** #2092 "1.2 MB" for an attachment's size. */
private fun fileSize(n: Long): String = when {
    n >= 1_048_576 -> String.format(java.util.Locale.ENGLISH, "%.1f MB", n / 1_048_576.0)
    n >= 1024 -> String.format(java.util.Locale.ENGLISH, "%.0f KB", n / 1024.0)
    else -> "$n B"
}

@Composable
private fun colorUserBubble(): Color = SiColors.userBubble

/** The composer: emoji, the message field, attach, and send (mic while empty). Disabled with a hint while no topic can be written to. */
@Composable
private fun Composer(enabled: Boolean, onSend: (String) -> Unit, onAttach: () -> Unit = {}) {
    var text by rememberSaveable { mutableStateOf("") }
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(28.dp)).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton({}) { Icon(Icons.Outlined.Mood, stringResource(Res.string.topics_emoji), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            Box(Modifier.weight(1f)) {
                if (text.isEmpty()) Text(stringResource(if (enabled) Res.string.topics_message else Res.string.topics_pick), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 17.sp)
                BasicTextField(text, { text = it }, Modifier.fillMaxWidth().testTag(TopicsTags.INPUT), enabled = enabled, textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
            }
            IconButton(onAttach, Modifier.testTag(TopicsTags.ATTACH)) { Icon(Icons.Outlined.AttachFile, stringResource(Res.string.topics_attach), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        val canSend = enabled && text.isNotBlank()
        IconButton(
            { if (canSend) { onSend(text.trim()); text = "" } },
            Modifier.padding(start = 6.dp).size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).testTag(if (canSend) TopicsTags.SEND else TopicsTags.MIC),
        ) {
            if (canSend) Icon(Icons.Outlined.Send, stringResource(Res.string.topics_send), tint = MaterialTheme.colorScheme.onPrimary)
            else Icon(Icons.Outlined.Mic, stringResource(Res.string.topics_voice), tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

/**
 * #2103 P9 THE CHAT INFO SHEET of a Cloud Chat conversation: end-to-end encryption, OFF by default and switched on here per chat (only a
 * direct or group chat of people, no bot, every person with a device key; the sentence says which rule holds), the safety number to compare
 * with the other person, and the device link: this device's code as a QR (a new device shows it) and, on an existing device, the code
 * scanned or pasted to re-share the history keys. Losing every device loses the encrypted history: the switch says so.
 */
@Composable
private fun E2eSheet(channelId: String, acts: ThreadActions, onClose: () -> Unit) {
    var info by remember(channelId) { mutableStateOf<com.diegonmarcos.cloudsuperintel.E2eInfo?>(null) }
    var loaded by remember(channelId) { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var linkLine by remember { mutableStateOf("") }
    val main = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    LaunchedEffect(channelId) { acts.e2e(channelId) { i -> main.post { info = i; loaded = true } } }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text(stringResource(Res.string.topics_close)) } },
        title = { Text(stringResource(Res.string.topics_e2e_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag(TopicsTags.E2E_SHEET), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val i = info
                when {
                    !loaded -> Text(stringResource(Res.string.topics_e2e_loading))
                    i == null -> Text(stringResource(Res.string.topics_e2e_unavailable))
                    else -> {
                        Text(i.reason, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                        if (i.available) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.topics_e2e_switch), Modifier.weight(1f))
                            androidx.compose.material3.Switch(i.encrypted, { on -> acts.setE2e(channelId, on) { n -> main.post { info = n ?: i } } }, Modifier.testTag(TopicsTags.E2E_SWITCH))
                        }
                        if (i.safetyNumber.isNotEmpty()) {
                            Text(stringResource(Res.string.topics_e2e_safety), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(i.safetyNumber, Modifier.testTag(TopicsTags.E2E_SAFETY), fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 14.sp)
                        }
                        if (i.linkCode.isNotEmpty()) {
                            Text(stringResource(Res.string.topics_e2e_link_this), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            com.diegonmarcos.cloudsuperintel.TopicsQr.bitmap(i.linkCode)?.let { b ->
                                androidx.compose.foundation.Image(b.asImageBitmap(), i.linkCode, Modifier.size(180.dp).align(Alignment.CenterHorizontally).testTag(TopicsTags.E2E_LINK_QR))
                            }
                            Text(stringResource(Res.string.topics_e2e_link_other), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            androidx.compose.material3.OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth().testTag(TopicsTags.E2E_LINK_INPUT), singleLine = true,
                                label = { Text(stringResource(Res.string.topics_e2e_link_code)) })
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton({ acts.scanLink { c -> main.post { if (c != null) code = c } } }, Modifier.testTag(TopicsTags.E2E_LINK_SCAN)) { Text(stringResource(Res.string.topics_e2e_link_scan)) }
                                TextButton({ acts.linkDevice(code) { l -> main.post { linkLine = l } } }, Modifier.testTag(TopicsTags.E2E_LINK_SEND), enabled = code.isNotBlank()) { Text(stringResource(Res.string.topics_e2e_link_send)) }
                            }
                            if (linkLine.isNotEmpty()) Text(linkLine, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                        }
                    }
                }
            }
        },
    )
}
