package com.diegonmarcos.cloudinbox

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.fleetconfigs.FleetHomeTags
import com.diegonmarcos.superapp.fleetconfigs.homeSections
import com.diegonmarcos.superapp.homegrid.HomeGridBody
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun Heading(text: String, action: String = "", onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (action.isNotEmpty()) TextButton(onAction) { Text(action) }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(24.dp), color = Muted, textAlign = TextAlign.Center)
}

/** The avatar with the network's badge on it. */
@Composable
private fun Avatar(name: String, network: Network?, size: Int = 46) {
    Box(Modifier.size(size.dp)) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(Panel), contentAlignment = Alignment.Center) {
            Text(name.trimStart('#', '@', ' ').take(2).uppercase())
        }
        if (network != null) {
            Box(Modifier.align(Alignment.BottomEnd).size(18.dp).clip(RoundedCornerShape(6.dp)).background(Color(network.color)), Alignment.Center) {
                Text(network.badge, color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun Inbox.network(id: String) = known.firstOrNull { it.id == id }

@Composable
internal fun MessagesScreen(model: Inbox, screen: Screen) {
    val all = model.all()
    val shown = inbox(all, screen.archive, screen.filter, screen.query, screen.workspace)
    val space = model.spaces.firstOrNull { it.id == screen.workspace }?.name ?: model.workspaces.firstOrNull { it.id == screen.workspace }?.name
    Column(Modifier.fillMaxSize().testTag("screen_messages")) {
        Heading((space ?: if (screen.archive) "Archive" else "Inbox") + " ▾", "✎") { screen.go("accounts") }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(10.dp)).background(Panel)) {
            listOf("Inbox" to false, "Archive" to true).forEach { (label, archive) ->
                Text(
                    label,
                    Modifier.weight(1f).clickable { screen.archive = archive }.testTag("tab_${label.lowercase()}").padding(8.dp),
                    color = if (screen.archive == archive) Accent else Muted, textAlign = TextAlign.Center,
                )
            }
        }
        if (screen.searching) {
            OutlinedTextField(
                screen.query, { screen.query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
                label = { Text("Search") },
                trailingIcon = {
                    TextButton({
                        screen.query = ""
                        screen.searching = false
                    }) { Text("✕") }
                },
            )
        }
        if (screen.filter != Filter.ALL) {
            TextButton({ screen.filter = Filter.ALL }) { Text(screen.filter.label + "  ✕") }
        }
        if (model.problem.isNotEmpty()) Note(model.problem)
        val pinned = all.filter { it.direct && !it.archived }.sortedByDescending { it.time }.take(8)
        if (!screen.archive && pinned.isNotEmpty()) {
            LazyRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                item { Spacer(Modifier.width(0.dp)) }
                items(pinned) { c ->
                    Column(Modifier.clickable { screen.open = c }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(c.name, model.network(c.network), 56)
                        Text(c.name.take(10), color = Muted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (all.isEmpty() && model.linked().isEmpty()) {
            Note("No account connected.")
            TextButton({ screen.go("accounts") }, Modifier.align(Alignment.CenterHorizontally)) { Text("Connect an account") }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(shown) { c -> ConversationRow(model, c) { screen.open = c } }
        }
    }
}

@Composable
private fun ConversationRow(model: Inbox, c: Conversation, onOpen: () -> Unit) {
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Avatar(c.name, model.network(c.network))
        Column(Modifier.weight(1f)) {
            Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            val preview = if (c.sender.isEmpty()) c.preview else "${c.sender}: ${c.preview}"
            Text(preview, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (c.time > 0) Text(whenText(c.time), color = Muted, style = MaterialTheme.typography.labelSmall)
            if (c.unread > 0) {
                Box(Modifier.clip(CircleShape).background(Accent).padding(horizontal = 7.dp, vertical = 2.dp)) {
                    Text(c.unread.toString(), color = Color.Black, style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(
                if (c.archived) "unarchive" else "archive",
                Modifier.clickable { scope.launch { model.archive(c, !c.archived) } }.padding(top = 4.dp),
                color = Muted, style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

/** The time today, else the date. */
private fun whenText(time: Long): String {
    val day = FleetDate.ofEpochDay((time + FleetClock.offsetMs(time)).floorDiv(86_400_000L))
    return if (day == FleetDate.now()) FleetClock.hm(time) else day.toString()
}

@Composable
internal fun ConversationScreen(model: Inbox, screen: Screen, c: Conversation) {
    val scope = rememberCoroutineScope()
    var messages by remember(c.id) { mutableStateOf(emptyList<Message>()) }
    var draft by remember(c.id) { mutableStateOf(model.draft(c)) }
    var thread by remember(c.id) { mutableStateOf("") }
    var menu by remember(c.id) { mutableStateOf<Message?>(null) }
    var editing by remember(c.id) { mutableStateOf<Message?>(null) }
    val mattermost = c.account == "mattermost"
    val list = rememberLazyListState()
    suspend fun load() {
        model.run { messages = model.history(c) }
    }
    LaunchedEffect(c.id) {
        load()
        messages.lastOrNull()?.let { model.run { model.markRead(c, it.id) } }
        while (true) {
            delay(4_000)
            load()
        }
    }
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.scrollToItem(messages.size - 1) }
    Column(Modifier.fillMaxSize().testTag("screen_conversation")) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ screen.open = null }, Modifier.testTag("conversation_back")) { Text("←") }
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.titleMedium)
                Text("via " + (model.network(c.network)?.label ?: c.network), color = Muted, style = MaterialTheme.typography.labelSmall)
            }
            // A bridged contact cannot take a Matrix call: only a direct Matrix room offers one.
            val calls = model.calls
            if (calls != null && c.account == "matrix" && c.network == "matrix" && c.direct) {
                TextButton({ scope.launch { calls.start(c.id, c.name) } }, Modifier.testTag("call")) { Text("Call") }
            }
            if (c.account == "matrix" && c.network == "matrix" && c.direct && model.matrix?.encryption == true) VerifyPerson(model, c)
        }
        if (model.problem.isNotEmpty()) Note(model.problem)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list) {
            items(messages) { m ->
                val download: (() -> Unit)? = m.files.firstOrNull()?.takeIf { !mattermost }?.let { f -> { scope.launch { model.download(f, m.sealed) } } }
                Bubble(model, m, model.token(c), if (mattermost) { { menu = m } } else null, download) { if (mattermost) thread = m.id }
            }
        }
        if (thread.isNotEmpty()) TextButton({ thread = "" }) { Text("Replying in a thread  ✕") }
        if (editing != null) {
            TextButton({
                editing = null
                draft = model.draft(c)
            }) { Text("Editing a message  ✕") }
        }
        fun sent() {
            draft = ""
            model.keepDraft(c, "")
            thread = ""
        }
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if ((mattermost || c.account == "matrix") && editing == null) {
                TextButton({
                    scope.launch {
                        if (model.attach(c, draft.trim(), thread)) {
                            sent()
                            load()
                        }
                    }
                }, Modifier.testTag("attach")) { Text("📎") }
            }
            OutlinedTextField(
                draft,
                {
                    draft = it
                    if (editing == null) model.keepDraft(c, it)
                }, Modifier.weight(1f).testTag("compose"), label = { Text("Message") })
            TextButton({
                val text = draft.trim()
                val edited = editing
                if (text.isNotEmpty()) {
                    scope.launch {
                        if (edited != null) {
                            if (model.run { model.mattermost?.edit(edited.id, text) }) {
                                editing = null
                                draft = model.draft(c)
                                load()
                            }
                        } else if (model.run { model.send(c, text, thread) }) {
                            sent()
                            load()
                        }
                    }
                }
            }, Modifier.testTag("send")) { Text(if (editing == null) "Send" else "Save") }
        }
    }
    menu?.let { m ->
        MessageMenu(
            m,
            onClose = { menu = null },
            onReact = { emoji ->
                scope.launch {
                    if (model.run { model.mattermost?.react(m.id, emoji, emoji !in m.myReactions) }) load()
                }
            },
            onReply = { thread = m.id },
            onEdit = {
                editing = m
                draft = m.text
            },
            onDelete = { scope.launch { if (model.run { model.mattermost?.delete(m.id) }) load() } },
            onDownload = { scope.launch { model.download(it) } },
        )
    }
}

/** What can be done with one Mattermost message. */
@Composable
private fun MessageMenu(
    m: Message,
    onClose: () -> Unit,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDownload: (Attachment) -> Unit,
) {
    var confirming by remember { mutableStateOf(false) }
    fun done(action: () -> Unit) {
        action()
        onClose()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Message") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag("message_menu")) {
                LazyRow {
                    items(REACTIONS) { e ->
                        TextButton({ done { onReact(e) } }, Modifier.testTag("react_$e")) { Text(if (e in m.myReactions) "$e ✓" else e) }
                    }
                }
                TextButton({ done(onReply) }, Modifier.testTag("menu_reply")) { Text("Reply in thread") }
                m.files.forEach { f -> TextButton({ done { onDownload(f) } }, Modifier.testTag("download_${f.id}")) { Text("Download ${f.name}") } }
                if (m.mine) {
                    TextButton({ done(onEdit) }, Modifier.testTag("menu_edit")) { Text("Edit") }
                    TextButton({ if (confirming) done(onDelete) else confirming = true }, Modifier.testTag("menu_delete")) {
                        Text(if (confirming) "Tap again to delete" else "Delete")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("Close") } },
    )
}

@Composable
private fun Bubble(model: Inbox, m: Message, token: String?, onMenu: (() -> Unit)?, onDownload: (() -> Unit)?, onReply: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp), if (m.mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(14.dp)).background(if (m.mine) Color(0xFF3B2D6B) else Panel)
                .clickable(onClick = onReply).padding(10.dp),
        ) {
            if (!m.mine) Text(m.sender, color = Accent, style = MaterialTheme.typography.labelSmall)
            if (m.replyTo.isNotEmpty()) Text("│ " + m.replyTo, color = Muted, maxLines = 2, style = MaterialTheme.typography.bodySmall)
            if (m.image.isNotEmpty()) {
                val bitmap by produceState<ImageBitmap?>(null, m.image) {
                    value = if (m.sealed.isEmpty()) loadImage(m.image, token) else model.picture(m)?.let { decodeImage(it) }
                }
                bitmap?.let { Image(it, m.text, Modifier.widthIn(max = 280.dp)) }
            }
            if (m.file.isNotEmpty()) {
                Text("📎 " + m.file, if (onDownload == null) Modifier else Modifier.clickable(onClick = onDownload).testTag("save_${m.id}"))
            }
            if (m.text.isNotEmpty()) Text(m.text)
            if (m.reactions.isNotEmpty()) Text(m.reactions.entries.joinToString("  ") { "${it.key} ${it.value}" }, style = MaterialTheme.typography.labelSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(whenText(m.time), Modifier.weight(1f, fill = false), color = Muted, style = MaterialTheme.typography.labelSmall)
                if (onMenu != null) Text("⋯", Modifier.clickable(onClick = onMenu).testTag("message_actions_${m.id}").padding(horizontal = 12.dp), color = Muted)
            }
        }
    }
}

@Composable
internal fun AccountsScreen(model: Inbox, screen: Screen) {
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<Network?>(null) }
    val linked = model.linked()
    Column(Modifier.fillMaxSize().testTag("screen_accounts")) {
        Heading("Accounts")
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true, label = { Text("Search networks") })
        LazyVerticalGrid(GridCells.Adaptive(84.dp), Modifier.fillMaxSize().padding(8.dp)) {
            items(model.known.filter { it.label.contains(search, true) }) { n ->
                val state = status(n, linked)
                Column(
                    Modifier.clickable { picked = n }.testTag("network_${n.id}").padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(13.dp)).background(Color(n.color)), Alignment.Center) { Text(n.badge, color = Color.White) }
                    Text(n.label, maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    Text(state.label, color = if (state == NetworkStatus.CONNECTED) Color(0xFF34D399) else Muted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    val n = picked ?: return
    val state = status(n, linked)
    val matrix = model.matrix
    when {
        n.id == "matrix" && matrix != null -> MatrixAccount(model, matrix) { picked = null }
        n.direct && state != NetworkStatus.CONNECTED -> NetworkConnect(model, n) { picked = null }
        else -> AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text(n.label) },
            text = {
                Text(
                    when {
                        n.direct -> "Connected."
                        !n.deployed -> "No bridge for ${n.label} runs on the server yet."
                        "matrix" !in linked -> "Connect the Matrix account first: the bridge signs in through it."
                        else -> "The bridge bot sends the ${n.login} sign-in in its own conversation."
                    },
                )
            },
            confirmButton = {
                if (n.direct) {
                    TextButton({
                        picked = null
                        scope.launch { model.disconnect(n.id) }
                    }) { Text("Disconnect") }
                } else if (n.deployed && "matrix" in linked) {
                    TextButton({
                        picked = null
                        scope.launch {
                            var room = ""
                            model.run { room = model.matrix?.bridgeLogin(n).orEmpty() }
                            if (room.isNotEmpty()) screen.open = Conversation("matrix", room, "${n.label} bridge", n.id)
                        }
                    }) { Text("Sign in") }
                }
            },
            dismissButton = { TextButton({ picked = null }) { Text("Close") } },
        )
    }
}

/** A dialog that shows keys: its window is left out of screenshots and the recent-apps picture. */
internal expect fun secureDialog(): DialogProperties

/** The person shows the new key was written down: its last four characters, typed back. */
internal fun confirmsKey(key: String, typed: String): Boolean {
    val whole = key.filterNot { it.isWhitespace() }
    return whole.length >= 4 && typed.filterNot { it.isWhitespace() } == whole.takeLast(4)
}

/** The connected Matrix account: its encryption, cross-signing and recovery key, the key backup's key, and Disconnect. */
@Composable
private fun MatrixAccount(model: Inbox, matrix: Matrix, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var backupKey by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    var said by remember { mutableStateOf("") }
    // A new recovery key that is shown and not yet sent anywhere.
    var fresh by remember { mutableStateOf("") }
    var replacing by remember { mutableStateOf(false) }
    var proof by remember { mutableStateOf("") }
    val backup = matrix.backup
    if (matrix.encryption) LaunchedEffect(matrix) { model.lookAtSigning() }
    fun offerKey(replace: Boolean) {
        scope.launch {
            val made = model.newRecoveryKey()
            if (made == null) said = model.problem
            fresh = made.orEmpty()
            replacing = replace
            proof = ""
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        properties = secureDialog(),
        title = { Text("Matrix") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag("matrix_account")) {
                Text("Connected as " + matrix.session.userId)
                if (!matrix.encryption) {
                    Note("Encrypted rooms are read and written by the Android app only.")
                } else {
                    Note("This device: " + matrix.deviceId.ifEmpty { "not known yet" })
                    Note(
                        when (backup) {
                            is Backup.On -> "Key backup on the server: ${backup.backedUp} of ${backup.total} room keys."
                            Backup.Locked -> "The account already has a key backup. The recovery key, or the backup's own key, opens it here."
                            Backup.Unknown -> "Key backup: not checked yet."
                        },
                    )
                    if (backup is Backup.On) {
                        TextButton({ scope.launch { backupKey = model.backupKey().orEmpty() } }, Modifier.testTag("backup_key_show")) { Text("Show key backup key") }
                        if (backupKey.isNotEmpty()) {
                            SelectionContainer { Text(backupKey, Modifier.testTag("backup_key")) }
                            Note("It restores the backed-up room keys only. It is not the account's recovery key.")
                        }
                    }
                    val signing = model.signing
                    Note(
                        when (signing) {
                            Signing.HERE -> "Cross-signing: this device is verified by your account."
                            Signing.UNSTORED -> "Cross-signing: the keys are published but not yet kept in secret storage. Finish the setup."
                            Signing.ELSEWHERE -> "Cross-signing: this device is not verified yet. Compare emoji with another device, or enter the recovery key."
                            Signing.NONE -> "Cross-signing is not set up for this account."
                            Signing.UNKNOWN -> "Cross-signing: not checked yet."
                        },
                    )
                    val toSetUp = signing == Signing.NONE || signing == Signing.UNSTORED
                    val locked = backup == Backup.Locked || signing == Signing.ELSEWHERE
                    if (fresh.isNotEmpty()) {
                        Note("Your new recovery key. Write it down and keep it safe: nothing is sent until you confirm it.")
                        SelectionContainer { Text(fresh, Modifier.testTag("recovery_key")) }
                        SecretField(proof, { proof = it }, "Its last four characters", "recovery_confirm_input")
                        TextButton(
                            {
                                val key = fresh
                                val replace = replacing
                                scope.launch {
                                    model.setUpSigning(key, replace).join()
                                    if (model.problem.isEmpty()) fresh = ""
                                }
                            },
                            Modifier.testTag("recovery_confirm"),
                            enabled = confirmsKey(fresh, proof) && !model.settingUp,
                        ) { Text("I wrote it down") }
                        TextButton({ fresh = "" }, Modifier.testTag("recovery_cancel")) { Text("Cancel the new key") }
                    } else if (locked || (toSetUp && model.secretStored)) {
                        SecretField(typed, { typed = it }, "Recovery key or security phrase", "recovery_input")
                    }
                    if (locked) {
                        TextButton({
                            scope.launch {
                                val done = model.unlock(typed)
                                said = done ?: model.problem
                                if (done != null) typed = ""
                            }
                        }, Modifier.testTag("recovery_restore")) { Text("Unlock") }
                    }
                    if (toSetUp) {
                        TextButton(
                            {
                                said = ""
                                if (model.secretStored) model.setUpSigning(typed) else offerKey(false)
                            },
                            Modifier.testTag("signing_set_up"),
                            enabled = !model.settingUp,
                        ) { Text(if (signing == Signing.NONE) "Set up cross-signing" else "Finish setting up") }
                    }
                    if (model.secretStored && (toSetUp || signing == Signing.HERE)) {
                        TextButton({ offerKey(true) }, Modifier.testTag("recovery_rekey"), enabled = !model.settingUp) { Text("Make a new recovery key") }
                    }
                    if (signing != Signing.NONE) {
                        TextButton({
                            onClose()
                            scope.launch { model.verifyOwnDevices() }
                        }, Modifier.testTag("verify_devices")) { Text("Verify with another device") }
                    }
                    if (model.settingUp) Note("Setting up cross-signing.")
                    if (model.setUpSaid.isNotEmpty()) Note(model.setUpSaid)
                    if (said.isNotEmpty()) Note(said)
                }
            }
        },
        confirmButton = {
            TextButton({
                onClose()
                scope.launch { model.disconnect("matrix") }
            }) { Text("Disconnect") }
        },
        dismissButton = { TextButton(onClose) { Text("Close") } },
    )
}

/** A dot for every character: the key is not read off the screen. The dialog that holds it is secure ([secureDialog]). */
private object Dots : VisualTransformation {
    override fun filter(text: AnnotatedString) = TransformedText(AnnotatedString("\u2022".repeat(text.length)), OffsetMapping.Identity)
}

/** The keyboard neither learns what is typed inside [content] nor suggests it. */
@Composable
internal expect fun Unlearned(content: @Composable () -> Unit)

/** An account key typed in (it opens what is already on the server, it is no credential of a session): dotted, never autocorrected. */
@Composable
internal fun SecretField(value: String, onChange: (String) -> Unit, label: String, tag: String) {
    Unlearned {
        OutlinedTextField(
            value, onChange, Modifier.testTag(tag), label = { Text(label) }, singleLine = true,
            visualTransformation = Dots,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
        )
    }
}

@Composable
private fun WorkspaceRow(model: Inbox, w: Workspace, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(w.name, model.network(w.network), 40)
        Column {
            Text(w.name)
            Text("${w.rooms} rooms", color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun Screen.openWorkspace(w: Workspace) {
    workspace = w.id
    archive = false
    go("messages")
}

/** Communities and groups across networks, one heading per network. */
@Composable
internal fun WorkspacesScreen(model: Inbox, screen: Screen) {
    LazyColumn(Modifier.fillMaxSize().testTag("screen_workspaces")) {
        item { Heading("Workspaces") }
        if (model.workspaces.isEmpty()) item { Note("No team or community yet.") }
        model.workspaces.groupBy { it.network }.forEach { (network, list) ->
            item { Text(model.network(network)?.label ?: network, Modifier.padding(start = 16.dp, top = 8.dp), color = Muted) }
            items(list) { w -> WorkspaceRow(model, w) { screen.openWorkspace(w) } }
        }
    }
}

/** The Matrix spaces, and the folders: the lists the filters make. */
@Composable
internal fun SpacesScreen(model: Inbox, screen: Screen) {
    val scope = rememberCoroutineScope()
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().testTag("screen_spaces").verticalScroll(rememberScrollState())) {
        Heading("Spaces", if (model.matrix != null) "+ New" else "") { naming = true }
        if (model.spaces.isEmpty()) Note(if (model.matrix == null) "Connect the Matrix account to make spaces." else "No space yet.")
        model.spaces.forEach { w -> WorkspaceRow(model, w) { screen.openWorkspace(w) } }
        Text("Folders", Modifier.padding(start = 16.dp, top = 12.dp), color = Muted)
        val all = model.all()
        Filter.entries.forEach { f ->
            Text(
                "${f.label}  (${inbox(all, false, f).size})",
                Modifier.fillMaxWidth().clickable {
                    screen.filter = f
                    screen.go("messages")
                }.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
    }
    if (naming) {
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("New space") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = {
                TextButton({
                    naming = false
                    if (name.isNotBlank()) scope.launch { model.run { model.matrix?.createSpace(name.trim()) } }
                }) { Text("Create") }
            },
            dismissButton = { TextButton({ naming = false }) { Text("Cancel") } },
        )
    }
}

/** The fleet's generated Home grid (#2484) over the declared sections. */
@Composable
internal fun HomeScreen(decl: NavDecl, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().testTag("screen_home").verticalScroll(rememberScrollState()).padding(12.dp)) {
        HomeGridBody(homeSections(decl.bottomSections().filter { it.id != "home" }), FleetHomeTags, Accent, Color.White) { onOpen(it.section) }
    }
}
