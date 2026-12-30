package app.sterna.web

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import app.sterna.core.jmap.model.Mailbox
import app.sterna.ui.tags.SenderFolder
import app.sterna.ui.tags.TagPick
import app.sterna.ui.tags.resolveTagIds
import app.sterna.ui.theme.MailMetrics
import com.diegonmarcos.fleet.platform.AppPlatform
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/** What a mail page lists: the inbox (with its folder list) or a tag page's folders. */
internal sealed interface WebMailbox {
    val selects: String

    data object Inbox : WebMailbox {
        override val selects = "the Inbox folder, with the account's folders beside it"
    }

    data class Tagged(val pick: TagPick.Tags) : WebMailbox {
        override val selects = "the folders " + pick.codes.joinToString(", ") + pick.roles.joinToString("") { " and the $it folder" }
    }
}

/** The stored sign-in, or null. */
internal fun storedSignIn(platform: AppPlatform): MailSignIn? {
    val store = platform.secure("mail")
    val server = store.getString("server") ?: return null
    return MailSignIn(server, store.getString("user").orEmpty(), store.getString("secret") ?: return null)
}

@Composable
internal fun WebMailPage(
    platform: AppPlatform,
    pageId: String,
    mailbox: WebMailbox,
    defaultServer: String,
    onFolders: (List<SenderFolder>) -> Unit,
) {
    var signIn by remember { mutableStateOf(storedSignIn(platform)) }
    val current = signIn
    if (current == null) {
        SignInForm(defaultServer, "This page shows ${mailbox.selects}.") { entered ->
            val store = platform.secure("mail")
            store.putString("server", entered.server)
            store.putString("user", entered.user)
            store.putString("secret", entered.secret)
            signIn = entered
        }
        return
    }
    val client = remember(current) { WebJmap(platform, current) }
    var folders by remember(current) { mutableStateOf(emptyList<Mailbox>()) }
    var messages by remember(current, pageId) { mutableStateOf<List<WebMessage>?>(null) }
    var folder by remember(pageId) { mutableStateOf<String?>(null) }
    var opened by remember(pageId) { mutableStateOf<Pair<WebMessage, String>?>(null) }
    var failure by remember(current, pageId) { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(current, pageId, mailbox, folder, reload) {
        try {
            failure = null
            folders = client.mailboxes()
            onFolders(folders.map { SenderFolder(it.id, it.parentId, it.name, it.unreadEmails, it.totalEmails) })
            val ids = when (mailbox) {
                WebMailbox.Inbox -> listOfNotNull(folder ?: folders.firstOrNull { it.role == "inbox" }?.id)
                is WebMailbox.Tagged -> resolveTagIds(mailbox.pick, folders)
            }
            messages = client.messages(ids)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: "the mail server could not be read"
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = MailMetrics.s16), horizontalArrangement = Arrangement.spacedBy(MailMetrics.s8)) {
            TextButton(onClick = { reload++ }) { Text("Refresh") }
            TextButton(onClick = {
                listOf("server", "user", "secret").forEach { platform.secure("mail").remove(it) }
                signIn = null
            }) { Text("Sign out") }
        }
        failure?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(MailMetrics.s16)) }
        if (mailbox == WebMailbox.Inbox) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = MailMetrics.s16)) {
                folders.sortedBy { it.sortOrder }.forEach { f ->
                    FilterChip(
                        selected = f.id == folder || (folder == null && f.role == "inbox"),
                        onClick = { folder = f.id },
                        label = { Text(if (f.unreadEmails > 0) "${f.name} ${f.unreadEmails}" else f.name) },
                    )
                }
            }
        }
        val shown = opened
        if (shown != null) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(MailMetrics.s16)) {
                TextButton(onClick = { opened = null }) { Text("Back to the list") }
                Text(shown.first.subject, style = MaterialTheme.typography.titleMedium)
                Text("${shown.first.from} · ${shown.first.received}", style = MaterialTheme.typography.labelSmall)
                Text(shown.second, style = MaterialTheme.typography.bodyMedium)
            }
            return@Column
        }
        val list = messages
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            if (list == null && failure == null) Text("Loading…", Modifier.padding(MailMetrics.s16))
            if (list != null && list.isEmpty()) Text("No messages here.", Modifier.padding(MailMetrics.s16))
            list.orEmpty().forEach { m ->
                Column(
                    Modifier.fillMaxWidth().clickable {
                        scope.launch {
                            try {
                                opened = m to client.body(m.id)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                failure = e.message ?: "the message could not be read"
                            }
                        }
                    }.padding(horizontal = MailMetrics.s16, vertical = MailMetrics.s8),
                ) {
                    Text(m.from, fontWeight = if (m.unread) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.subject, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.preview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(m.received, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun SignInForm(defaultServer: String, what: String, onSignIn: (MailSignIn) -> Unit) {
    var server by remember { mutableStateOf(defaultServer) }
    var user by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(MailMetrics.s16), verticalArrangement = Arrangement.spacedBy(MailMetrics.s8)) {
        Text(what)
        Text("Sign in to read it from your mail server. Nothing is stored after this browser session.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(server, { server = it }, label = { Text("Server") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(user, { user = it }, label = { Text("User (empty for a bearer token)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(secret, { secret = it }, label = { Text("Password or token") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        Button(onClick = { onSignIn(MailSignIn(server.trim(), user.trim(), secret)) }, enabled = server.isNotBlank() && secret.isNotEmpty()) { Text("Sign in") }
    }
}
