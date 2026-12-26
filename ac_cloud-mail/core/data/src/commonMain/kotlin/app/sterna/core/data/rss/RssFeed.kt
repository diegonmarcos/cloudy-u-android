package app.sterna.core.data.rss

/**
 * RSS / Atom feed models (#465). Two wire formats, one view: a channel of titled, dated entries,
 * each pointing at a page that opens in the app's own mini-browser.
 */

/** A feed as the reader lists it: the channel's identity and its articles. */
data class RssFeed(
    /** Channel (RSS) or feed (Atom) title. */
    val title: String,
    /** The channel's site, or "" when the feed said none. */
    val link: String,
    /** Channel summary/description; "" when absent. */
    val description: String,
    val items: List<RssItem>,
)

/** One article the feed published. Every field is "" when the source omitted it. */
data class RssItem(
    val title: String,
    /** Absolute or relative; resolved against the feed URL when opening it. */
    val link: String,
    /** The date the feed wrote, verbatim — the reader shows what the author published. */
    val published: String,
    /** A summary or full body, as the feed carries it. */
    val summary: String,
)

/**
 * What a subscription could not be read as. Each names the reason so the screen shows the exact
 * sentence rather than one catch-all — an RSS reader whose failures all look the same teaches the
 * user that every feed is broken.
 */
enum class RssParseFailure {
    /** The address fetched, but the body was not an RSS 2.0 or Atom document. */
    NOT_A_FEED,
    /** A valid feed, but it contained no articles. */
    EMPTY,
}

/** A feed was parsed, or the specific reason it was not. */
sealed interface RssParseResult {
    data class Ok(val feed: RssFeed) : RssParseResult
    data class Failed(val reason: RssParseFailure) : RssParseResult
}
