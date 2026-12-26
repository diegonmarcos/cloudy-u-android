package app.sterna.ui.rss

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.style.TextOverflow
import app.sterna.ui.components.EmptyArt
import app.sterna.ui.components.EmptyState
import app.sterna.ui.components.Icon
import app.sterna.ui.components.IconButton
import app.sterna.ui.settings.DetailScaffold
import app.sterna.ui.theme.MailMetrics
import com.diegonmarcos.fleet.platform.fleetString

// Material's filled rss_feed, close and open_in_new: the extended icon set is not a wasm dependency.
private fun glyph(vararg paths: String): ImageVector =
    ImageVector.Builder(name = "rss", defaultWidth = MailMetrics.icon, defaultHeight = MailMetrics.icon, viewportWidth = 24f, viewportHeight = 24f)
        .apply { paths.forEach { addPath(pathData = addPathNodes(it), fill = SolidColor(Color.Black)) } }
        .build()

private val FeedGlyph = glyph(
    "M4,17.82a2.18,2.18 0 1,0 4.36,0a2.18,2.18 0 1,0 -4.36,0z",
    "M4 4.44v2.83c7.03 0 12.73 5.7 12.73 12.73h2.83c0-8.59-6.97-15.56-15.56-15.56zm0 5.66v2.83c3.9 0 7.07 3.17 7.07 7.07h2.83c0-5.47-4.43-9.9-9.9-9.9z",
)
private val CloseGlyph = glyph("M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z")
private val OpenGlyph = glyph("M19 19H5V5h7V3H5c-1.11 0-2 .9-2 2v14c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2v-7h-2v7zM14 3v2h3.59l-9.83 9.83 1.41 1.41L19 6.41V10h2V3h-7z")

/**
 * The News screen (#465), one source for the phone and the web page: subscribe to feed addresses, see each one's latest articles,
 * open an article, or remove a subscription. It must SAY what is wrong — no subscriptions yet, a fetch that failed, a host that
 * could not be reached, an address that is not a feed, a feed that is empty — so an empty list is never drawn as a box with
 * nothing in it. The host owns the data: [onSubscribe] answers the address gate's verdict, [notice] is a sentence a host without
 * toasts shows under the field.
 */
@Composable
internal fun RssPage(
    subscriptions: Set<String>,
    feeds: List<RssFeedUi>,
    onBack: () -> Unit,
    onSubscribe: (String) -> Unit,
    onUnsubscribe: (String) -> Unit,
    onOpen: (feedUrl: String, link: String) -> Unit,
    notice: String? = null,
) {
    var address by remember { mutableStateOf("") }

    DetailScaffold(title = fleetString("rss_title"), onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            // The subscribe row: an address field and an Add button beside it.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MailMetrics.s16, vertical = MailMetrics.s8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MailMetrics.s8),
            ) {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text(fleetString("rss_add_hint")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        onSubscribe(address)
                        address = ""
                    },
                    enabled = address.isNotBlank(),
                ) {
                    Text(fleetString("rss_add"))
                }
            }

            if (notice != null) {
                Text(notice, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = MailMetrics.s16))
            }

            if (subscriptions.isEmpty() && feeds.isEmpty()) {
                EmptyState(
                    art = EmptyArt.FOLDER,
                    title = fleetString("rss_no_subscriptions_title"),
                    body = fleetString("rss_no_subscriptions_body"),
                    modifier = Modifier.fillMaxSize(),
                )
                return@Column
            }

            LazyColumn(Modifier.fillMaxSize()) {
                items(feeds, key = { it.url }) { ui ->
                    when (ui) {
                        is RssFeedUi.Fetched -> FeedSection(
                            feed = ui.feed,
                            url = ui.url,
                            onOpen = { articleUrl -> onOpen(ui.url, articleUrl) },
                            onRemove = { onUnsubscribe(ui.url) },
                        )
                        is RssFeedUi.Unavailable -> FeedUnavailableRow(
                            url = ui.url,
                            message = when (ui.messageKey) {
                                RssMessage.FETCH_FAILED -> fleetString("rss_fetch_failed")
                                RssMessage.HOST_UNREACHABLE -> fleetString("rss_host_unreachable")
                                RssMessage.NOT_A_FEED -> fleetString("rss_not_a_feed")
                                RssMessage.EMPTY -> fleetString("rss_empty")
                                RssMessage.NEEDS_MESH -> fleetString("rss_needs_mesh")
                            },
                            onRemove = { onUnsubscribe(ui.url) },
                        )
                    }
                }
            }
        }
    }
}

/** One subscribed feed that loaded: its title and articles. */
@Composable
private fun FeedSection(
    feed: app.sterna.core.data.rss.RssFeed,
    url: String,
    onOpen: (String) -> Unit,
    onRemove: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MailMetrics.s16, end = MailMetrics.s8, top = MailMetrics.s12, bottom = MailMetrics.s4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                FeedGlyph,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(MailMetrics.s12))
            Text(
                feed.title.ifBlank { url },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onRemove) {
                Icon(CloseGlyph, contentDescription = fleetString("rss_unsubscribe"))
            }
        }
        feed.items.forEach { item ->
            ArticleRow(
                title = item.title.ifBlank { fleetString("message_no_subject") },
                summary = item.summary,
                published = item.published,
                onClick = { if (item.link.isNotBlank()) onOpen(item.link) },
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

/** One article: title over a short summary, tappable to open. */
@Composable
private fun ArticleRow(title: String, summary: String, published: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = MailMetrics.s16, vertical = MailMetrics.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary.isNotBlank()) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (published.isNotBlank()) {
                Text(
                    published,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Spacer(Modifier.width(MailMetrics.s8))
        Icon(OpenGlyph, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A subscription that could not be read, with the specific sentence and a remove action. */
@Composable
private fun FeedUnavailableRow(url: String, message: String, onRemove: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MailMetrics.s16, vertical = MailMetrics.s10),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(url, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        IconButton(onClick = onRemove) {
            Icon(CloseGlyph, contentDescription = fleetString("rss_unsubscribe"))
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
