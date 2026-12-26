package app.sterna.ui.rss

import app.sterna.core.data.rss.RssFeed

/** What the News screen can show for one subscribed feed. [url] is declared on the interface so
 *  list-keying and identity never depend on which variant is underneath. */
sealed interface RssFeedUi {
    val url: String

    data class Fetched(override val url: String, val feed: RssFeed) : RssFeedUi

    /** The fetch did not produce articles. Each reason maps to its own honest sentence. */
    data class Unavailable(override val url: String, val messageKey: RssMessage) : RssFeedUi
}

/** The user-facing reason a feed could not be shown; each maps to one string on screen. */
enum class RssMessage { FETCH_FAILED, HOST_UNREACHABLE, NOT_A_FEED, EMPTY, NEEDS_MESH }

/** Whether a subscribe request dropped a usable address. */
enum class RssSubscribeOutcome { ADDED, INVALID }
