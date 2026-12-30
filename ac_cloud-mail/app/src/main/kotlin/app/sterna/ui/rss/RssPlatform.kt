package app.sterna.ui.rss

import app.sterna.BuildConfig
import app.sterna.core.data.rss.RssFeedParser
import app.sterna.core.data.rss.RssParseResult
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.PlatformTarget
import com.diegonmarcos.superapp.fleetendpoints.FleetHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.StringReader

// The phone's half of the News screen's platform seams (#2355, RssSeam.kt); the browser's is in src/wasmJsMain.

internal actual fun platformParseFeed(body: String): RssParseResult = RssFeedParser().parse(StringReader(body))

internal actual fun platformIsFeedAddress(raw: String): Boolean = isFeedAddress(raw)

internal actual fun platformResolveArticleUrl(feedUrl: String, link: String): String? = resolveArticleUrl(feedUrl, link)

internal actual fun platformRssBase(): String = "https://${BuildConfig.RSS_HOST}"

/** The fleet transport on a phone; the parity run keeps its recorded replies. */
internal actual suspend fun platformFeedGet(platform: AppPlatform, url: String, accept: String): FleetReply {
    if (platform.target == PlatformTarget.FIXTURE) return platform.http.send(FleetRequest(url, accept = accept))
    return withContext(Dispatchers.IO) {
        runCatching { FleetHttp.call(FleetHttp.shared, "GET", url, mapOf("Accept" to accept), null) }
            .map { (code, body) -> FleetReply(code, body) }
            .getOrElse { FleetReply(-1, it.javaClass.simpleName) }
    }
}
