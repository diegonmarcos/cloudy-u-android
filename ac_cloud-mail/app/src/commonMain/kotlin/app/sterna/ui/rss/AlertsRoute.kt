package app.sterna.ui.rss

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.sterna.core.data.rss.RssParseFailure
import app.sterna.core.data.rss.RssParseResult
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.fleetString

/**
 * The News screen over the platform seams alone: what the web page runs. The feeds the user adds are kept in this platform's
 * own "rss" store (the browser's: not the phone's settings), beside the fleet's channels.
 */
@Composable
internal fun AlertsRoute(platform: AppPlatform, modifier: Modifier) {
    val store = remember { platform.kv("rss") }
    var added by remember { mutableStateOf(store.keys()) }
    var channels by remember { mutableStateOf(emptyList<String>()) }
    var feeds by remember { mutableStateOf(emptyList<RssFeedUi>()) }
    var rejected by remember { mutableStateOf(false) }
    val subscriptions = channels.ifEmpty { listOf(AlertRssRegistry.ALL_FEED) }.toSet() + added
    val invalid = fleetString("rss_invalid_url")

    LaunchedEffect(added) {
        val registry = platform.http.send(FleetRequest(AlertRssRegistry.CHANNELS_URL, accept = "application/json", anonymous = true))
        channels = AlertRssRegistry.channels(registry.body.takeIf { registry.ok }).map { it.url }
        feeds = (channels.toSet() + added).sorted().map { load(platform, it) }
    }

    Box(modifier) {
        RssPage(
            subscriptions = subscriptions,
            feeds = feeds,
            onBack = {},
            onSubscribe = { raw ->
                rejected = !platformIsFeedAddress(raw)
                if (!rejected) {
                    store.putString(raw.trim(), "")
                    added = store.keys()
                }
            },
            onUnsubscribe = { url ->
                store.remove(url)
                added = store.keys()
                feeds = feeds.filter { it !is RssFeedUi.Unavailable || it.url != url }
            },
            onOpen = { feedUrl, link -> platformResolveArticleUrl(feedUrl, link)?.let { platform.actions.openUrl(it) } },
            notice = invalid.takeIf { rejected },
        )
    }
}

/** One subscribed feed for display: its articles, or the honest reason there are none. */
private suspend fun load(platform: AppPlatform, url: String): RssFeedUi {
    val reply = platform.http.send(
        FleetRequest(url, accept = "application/rss+xml, application/atom+xml, application/xml, text/xml", anonymous = true),
    )
    return when {
        reply.code < 0 -> RssFeedUi.Unavailable(url, RssMessage.HOST_UNREACHABLE)
        !reply.ok -> RssFeedUi.Unavailable(url, RssMessage.FETCH_FAILED)
        else -> when (val parsed = platformParseFeed(reply.body)) {
            is RssParseResult.Ok -> RssFeedUi.Fetched(url, parsed.feed)
            is RssParseResult.Failed -> RssFeedUi.Unavailable(
                url,
                if (parsed.reason == RssParseFailure.EMPTY) RssMessage.EMPTY else RssMessage.NOT_A_FEED,
            )
        }
    }
}
