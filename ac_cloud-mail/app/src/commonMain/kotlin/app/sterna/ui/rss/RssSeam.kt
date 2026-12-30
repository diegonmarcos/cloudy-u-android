package app.sterna.ui.rss

import app.sterna.core.data.rss.RssParseResult
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetReply

// The News screen's platform seams (#2355): the XML and URL parsers, the feed host and the feed transport.

internal expect fun platformParseFeed(body: String): RssParseResult

internal expect fun platformIsFeedAddress(raw: String): Boolean

internal expect fun platformResolveArticleUrl(feedUrl: String, link: String): String?

internal expect fun platformRssBase(): String

internal expect suspend fun platformFeedGet(platform: AppPlatform, url: String, accept: String): FleetReply
