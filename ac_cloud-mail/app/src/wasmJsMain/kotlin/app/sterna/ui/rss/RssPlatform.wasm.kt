package app.sterna.ui.rss

import app.sterna.BuildConfig
import app.sterna.core.data.rss.RssFeed
import app.sterna.core.data.rss.RssItem
import app.sterna.core.data.rss.RssParseFailure
import app.sterna.core.data.rss.RssParseResult
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// The browser's half of the News screen's platform twins (#2355): the DOM's XML and URL parsers.

/** RSS 2.0 or Atom through DOMParser, the fields RssFeedParser reads on the phone; "" when the body is neither. */
private fun feedJson(body: String): String = js(
    """(() => {
        const doc = new DOMParser().parseFromString(body.trim(), 'application/xml');
        if (doc.getElementsByTagName('parsererror').length) return '';
        const root = doc.documentElement, kind = root.nodeName.toLowerCase();
        const kids = (e, ...names) => Array.from(e.children).filter(c => names.includes(c.nodeName.toLowerCase()));
        const text = (e, ...names) => { const c = kids(e, ...names)[0]; return c ? c.textContent.trim() : ''; };
        const href = e => { const c = kids(e, 'link')[0]; return c ? (c.getAttribute('href') || '') : ''; };
        if (kind === 'rss') {
            const ch = kids(root, 'channel')[0];
            if (!ch) return '';
            return JSON.stringify({title: text(ch, 'title'), link: text(ch, 'link'), description: text(ch, 'description'),
                items: kids(ch, 'item').map(i => ({title: text(i, 'title'), link: text(i, 'link'), published: text(i, 'pubdate'), summary: text(i, 'description')}))});
        }
        if (kind !== 'feed') return '';
        return JSON.stringify({title: text(root, 'title'), link: href(root), description: text(root, 'subtitle', 'tagline'),
            items: kids(root, 'entry').map(i => ({title: text(i, 'title'), link: href(i), published: text(i, 'published') || text(i, 'updated'), summary: text(i, 'summary', 'content')}))});
    })()""",
)

private fun resolved(feedUrl: String, link: String): String = js(
    "(() => { try { const u = new URL(link, feedUrl); return (u.protocol === 'http:' || u.protocol === 'https:') ? u.href : ''; } catch (e) { return ''; } })()",
)

internal fun platformParseFeed(body: String): RssParseResult {
    val json = feedJson(body)
    if (json.isEmpty()) return RssParseResult.Failed(RssParseFailure.NOT_A_FEED)
    val feed = Json.parseToJsonElement(json).jsonObject
    fun kotlinx.serialization.json.JsonObject.field(name: String) = getValue(name).jsonPrimitive.content
    val items = feed.getValue("items").jsonArray.map { it.jsonObject }
        .map { RssItem(it.field("title"), it.field("link"), it.field("published"), it.field("summary")) }
    if (items.isEmpty()) return RssParseResult.Failed(RssParseFailure.EMPTY)
    return RssParseResult.Ok(RssFeed(feed.field("title"), feed.field("link"), feed.field("description"), items))
}

internal fun platformIsFeedAddress(raw: String): Boolean =
    (raw.trim().startsWith("http://", ignoreCase = true) || raw.trim().startsWith("https://", ignoreCase = true)) &&
        resolved(raw.trim(), "").isNotEmpty()

internal fun platformResolveArticleUrl(feedUrl: String, link: String): String? = resolved(feedUrl, link).ifEmpty { null }

internal fun platformRssBase(): String = "https://${BuildConfig.RSS_HOST}"

internal suspend fun platformFeedGet(platform: AppPlatform, url: String, accept: String): FleetReply =
    platform.http.send(FleetRequest(url, accept = accept, anonymous = true))
