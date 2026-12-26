package app.sterna.ui.rss

import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.sterna.R
import app.sterna.ui.browser.MiniBrowserActivity
import app.sterna.ui.rememberLeaveOnce
import java.net.URI

/** The phone's host of the News screen ([RssPage], src/commonMain): the view model's state, the toasts and the mini-browser. */
@Composable
fun RssScreen(
    onBack: () -> Unit,
    viewModel: RssViewModel = viewModel(),
) {
    val subscriptions by viewModel.subscriptions.collectAsStateWithLifecycle()
    val feeds by viewModel.feeds.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Resolved here, in the composable's own scope — stringResource must not run inside a tap
    // callback, so the subscribe outcome sentences are read once per draw and handed to the toast.
    val invalidUrlMessage = stringResource(R.string.rss_invalid_url)
    val subscribedMessage = stringResource(R.string.rss_subscribed)
    // The sanctioned hand-off guard for opening an article in the min-browser — a hand-off out of
    // the app must not double-fire (NavGuard). Resolved here, driven from the article tap.
    val leaveOnce = rememberLeaveOnce()

    // Load the current subscriptions on entry, and again if the set changes on disk.
    LaunchedEffect(subscriptions) { viewModel.refresh() }

    RssPage(
        subscriptions = subscriptions,
        feeds = feeds,
        onBack = onBack,
        onSubscribe = { address ->
            // The address gate's verdict is said, never dropped: a non-http(s) string
            // gets its own sentence instead of cleaning the field in silence.
            when (viewModel.subscribe(address)) {
                RssSubscribeOutcome.INVALID -> Toast.makeText(context, invalidUrlMessage, Toast.LENGTH_SHORT).show()
                RssSubscribeOutcome.ADDED -> Toast.makeText(context, subscribedMessage, Toast.LENGTH_SHORT).show()
            }
        },
        onUnsubscribe = viewModel::unsubscribe,
        onOpen = { feedUrl, link -> openInMiniBrowser(context, resolveArticleUrl(feedUrl, link), leaveOnce) },
    )
}

/** Open [uri] in the app's own browser; if MiniBrowserActivity says it could not, say so. Handing
 *  off to another app goes through the room-re-entry guard (leaveOnce), exactly like every other
 *  hand-off in the app — a double tap must not push two browsers. */
private fun openInMiniBrowser(
    context: android.content.Context,
    uri: String?,
    leaveOnce: (() -> Boolean) -> Unit,
) {
    if (uri.isNullOrBlank()) return
    var opened = false
    leaveOnce { MiniBrowserActivity.openMiniBrowser(context, Uri.parse(uri)).also { opened = it } }
    if (!opened) {
        android.widget.Toast.makeText(context, R.string.rss_open_failed, android.widget.Toast.LENGTH_SHORT).show()
    }
}

/** A feed item's link may be relative; resolve it against the feed's own address so it opens where
 *  the author meant, keeping the app's browser inside the article's site. Only http(s) survives;
 *  a feed pointing at any other scheme (mailto:, tel:, intent:…) is left unopened rather than
 *  handed to a browser that cannot render it. */
internal fun resolveArticleUrl(feedUrl: String, link: String): String? = runCatching {
    val base = URI(feedUrl)
    if (inputIsHttp(link)) {
        link
    } else {
        val resolved = base.resolve(link)
        if (inputIsHttp(resolved.toString())) resolved.toString() else null
    }
}.getOrNull()

/** Whether [s] names an http(s) resource — the only web pages this browser renders. */
private fun inputIsHttp(s: String): Boolean =
    s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true)
