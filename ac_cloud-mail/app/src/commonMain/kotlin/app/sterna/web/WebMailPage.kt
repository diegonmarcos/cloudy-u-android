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

@Composable
internal fun WebMailPage(
    platform: AppPlatform,
    pageId: String,
    mailbox: WebMailbox,
    server: String,
    onFolders: (List<SenderFolder>) -> Unit,
) {
    val client = remember(server) { WebJmap(platform, server) }
    var folders by remember(client) { mutableStateOf(emptyList<Mailbox>()) }
    var messages by remember(pageId) { mutableStateOf<List<WebMessage>?>(null) }
    var folder by remember(pageId) { mutableStateOf<String?>(null) }
    var opened by remember(pageId) { mutableStateOf<Pair<WebMessage, String>?>(null) }
    var failure by remember(pageId) { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(client, pageId, mailbox, folder, reload) {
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
        TextButton(onClick = { reload++ }, modifier = Modifier.padding(horizontal = MailMetrics.s16)) { Text("Refresh") }
        failure?.let {
            // #1693 only Cloud Me starts a sign-in: this page sends the reader there and reads with the fleet session
            Column(Modifier.padding(MailMetrics.s16), verticalArrangement = Arrangement.spacedBy(MailMetrics.s8)) {
                Text("This page shows ${mailbox.selects}. It reads mail with your fleet session.")
                Text(it, color = MaterialTheme.colorScheme.error)
                Button(onClick = { platform.actions.openFleetApp("cloud-me") }) { Text("Open Cloud Me to sign in") }
            }
        }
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
