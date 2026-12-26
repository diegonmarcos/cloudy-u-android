package app.sterna.ui.rss

import app.sterna.core.data.rss.RssFeedParser
import app.sterna.core.data.rss.RssParseResult
import java.io.StringReader

// The phone's half of the News screen's platform twins (#2355); the browser's is in src/wasmJsMain.

internal fun platformParseFeed(body: String): RssParseResult = RssFeedParser().parse(StringReader(body))

internal fun platformIsFeedAddress(raw: String): Boolean = isFeedAddress(raw)

internal fun platformResolveArticleUrl(feedUrl: String, link: String): String? = resolveArticleUrl(feedUrl, link)
