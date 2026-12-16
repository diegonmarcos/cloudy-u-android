package com.diegonmarcos.superapp.appstore

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * The Cloud page's two feeds, "Commits" and "CI-CD": a button each beside the page's action buttons (Check all / Install all /
 * Update all / Download all), above the status row, and a full page of its own behind each button. They were the Store's Feed destination; Feed moved into Cloud, so this is the same declared
 * feeds ([FeedViewer.feeds], assets/appstore-feeds.json), the same proxy-first loader and the same rate-limit wording, in two
 * collapsible data-dense panels instead of a page of their own. Nothing of the old page is dropped: every row still carries
 * its ref, title, subtitle and state colour and opens the link the feed supplied; the Configs > Sources switches still turn a
 * feed off; a failed read says why and is never an empty list.
 *
 * Each panel adds a tally line over the loaded rows (for CI-CD: passed / failed / running; for Commits: authors and the last
 * date) and shows [ROWS] rows with a "show all" toggle. Loads are cached for [TTL_MS] so switching the Cloud page's group tabs
 * does not re-read GitHub each time.
 */
object StoreFeedPanels {
    /** Rows a panel shows before "show all". */
    const val ROWS = 8
    private const val TTL_MS = 60_000L

    fun tag(feedId: String) = "store-cloud:feed-panel:$feedId"
    fun rowTag(feedId: String, i: Int) = "store-cloud:feed-row:$feedId:$i"
    fun moreTag(feedId: String) = "store-cloud:feed-more:$feedId"
    const val TAG_PANELS = "store-cloud:feed-buttons"
    const val BACK_TAG = "store-cloud:feed-back"
    fun buttonTag(feedId: String) = "store-cloud:feed-button:$feedId"
    fun pageTag(feedId: String) = "store-cloud:feed-page:$feedId"

    private class Loaded(val entries: List<FeedViewer.Entry>, val error: String?, val at: Long = System.currentTimeMillis())
    private val cache = ConcurrentHashMap<String, Loaded>()

    /** The tally over a feed's rows: how many are ok / bad / neither (a run still going is neither, never red). */
    class Tally(val ok: Int, val bad: Int, val other: Int)

    /** A row's verdict from its state word. A state in neither the feed's ok nor its bad list falls to the NEUTRAL
     *  branch — an in-flight run is neither passed nor failed, and must never be coloured or counted as a failure. */
    enum class Verdict { OK, BAD, NEUTRAL }

    fun verdict(feed: FeedViewer.Feed, state: String): Verdict = when (state) {
        in feed.ok -> Verdict.OK
        in feed.bad -> Verdict.BAD
        else -> Verdict.NEUTRAL
    }

    fun tally(feed: FeedViewer.Feed, entries: List<FeedViewer.Entry>): Tally {
        val by = entries.groupingBy { verdict(feed, it.state) }.eachCount()
        return Tally(by[Verdict.OK] ?: 0, by[Verdict.BAD] ?: 0, by[Verdict.NEUTRAL] ?: 0)
    }

    /** One line of facts over a feed's rows, in the feed's own terms. */
    fun summary(feed: FeedViewer.Feed, entries: List<FeedViewer.Entry>): String {
        if (entries.isEmpty()) return "0 entries"
        val t = tally(feed, entries)
        if ("open" in feed.ok) return "${entries.size} PRs · ${t.ok} open · ${t.other} closed"
        return if (feed.state != null) "${entries.size} runs · ${t.ok} passed · ${t.bad} failed · ${t.other} running or other"
        else {
            val authors = entries.mapNotNull { it.subtitle.substringBefore("  ·  ").takeIf { a -> a.isNotBlank() } }.distinct().size
            "${entries.size} commits · $authors authors · latest ${entries.first().ref.take(7)}"
        }
    }

    /** Reads [feed] off the main thread (cached for a minute). Never throws: a failure is the answer's [Loaded.error]. */
    private suspend fun read(feed: FeedViewer.Feed, force: Boolean): Loaded {
        val now = System.currentTimeMillis()
        cache[feed.id]?.takeIf { !force && it.error == null && now - it.at < TTL_MS }?.let { return it }
        val l = withContext(Dispatchers.IO) {
            // #2141 stale-while-revalidate: the last good rows (this run's, else the copy on disk) stay on screen beside the real error of a failed refresh
            val last = cache[feed.id]?.takeIf { it.entries.isNotEmpty() } ?: stored(feed.id)
            runCatching { FeedViewer.load(feed) }
                .fold({ Loaded(it, null).also { ok -> store(feed.id, ok) } }, { Loaded(emptyList(), FeedViewer.explain(it)) })
                .let { r -> if (r.error != null && last != null) Loaded(last.entries, r.error, last.at) else r }
        }
        cache[feed.id] = l
        return l
    }

    private fun store(id: String, l: Loaded) {
        val a = org.json.JSONArray()
        for (e in l.entries) a.put(org.json.JSONObject().put("r", e.ref).put("t", e.title).put("s", e.subtitle).put("l", e.link).put("x", e.state))
        RemoteCache.put("feed-$id", null, a.toString(), l.at / 1000)
    }

    /** The persisted rows of one feed (with the time they were read), or null. Read first when this run has none. */
    private fun stored(id: String): Loaded? = RemoteCache.get("feed-$id")?.let { e ->
        runCatching {
            val a = org.json.JSONArray(e.body)
            Loaded((0 until a.length()).map { i -> a.getJSONObject(i).let { o -> FeedViewer.Entry(o.optString("r"), o.optString("t"), o.optString("s"), o.optString("l"), o.optString("x")) } }, null, e.fetchedAt * 1000)
        }.getOrNull()
    }

    /** The Cloud page's feed buttons, one per declared feed (Commits, CI-CD), drawn with the action buttons above the status row.
     *  A tap hands the feed id to [onOpen], which opens that feed's page ([Page]). */
    @Composable
    fun Buttons(onOpen: (String) -> Unit) {
        val ctx = LocalContext.current
        val feeds = remember(ctx) { FeedViewer.feeds(ctx) }
        if (feeds.isEmpty()) return
        StoreRow.Actions(feeds.map { f -> StoreVerb(f.label, Ink.GREY_FILL, { onOpen(f.id) }, buttonTag(f.id)) }, Modifier.testTag(TAG_PANELS))
    }

    /** One feed as a full page of its own (opened from [Buttons]): a Back row, then the whole feed with its tally line. */
    @Composable
    fun Page(feedId: String, onBack: () -> Unit, back: Boolean = true) {
        val ctx = LocalContext.current
        val feed = remember(ctx, feedId) { FeedViewer.feeds(ctx).firstOrNull { it.id == feedId } }
        Column(Modifier.fillMaxWidth().testTag(pageTag(feedId)), verticalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S4))) {
            if (back) Text("‹ Back to Cloud", color = Ink.BLUE_FILL.ink(), fontSize = StoreDensity.T_BODY.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { onBack() }.testTag(BACK_TAG).padding(vertical = sdp(StoreDensity.S6)))
            if (feed == null) Text("No feed is declared.", color = Ink.DIM.ink(), fontSize = StoreDensity.T_CAPTION.sp)
            else {
                Text(feed.blurb, color = Ink.DIM.ink(), fontSize = StoreDensity.T_CAPTION.sp)
                Panel(feed, full = true)
            }
        }
    }

    @Composable
    private fun Panel(feed: FeedViewer.Feed, full: Boolean = false) {
        val ctx = LocalContext.current
        val on = remember(feed.id) { StoreSourcePrefs.enabled(ctx, feed.id) }
        var open by remember(feed.id) { mutableStateOf(true) }
        var loaded by remember(feed.id) { mutableStateOf<Loaded?>(cache[feed.id]) }
        var reload by remember(feed.id) { mutableStateOf(0) }
        // the stored copy is drawn at once, the live read replaces it (and a failed one keeps it, see read)
        LaunchedEffect(feed.id) { if (loaded == null) loaded = stored(feed.id) }
        LaunchedEffect(feed.id, reload, on) { if (on) loaded = read(feed, force = reload > 0) }
        val opener = remember(ctx) { FeedViewer.opener(ctx) }
        val l = loaded
        Column(Modifier.fillMaxWidth().testTag(tag(feed.id)).background(Ink.CARD.ink())) {
            Row(Modifier.fillMaxWidth().clickable(enabled = !full) { open = !open }.padding(horizontal = sdp(StoreDensity.S12), vertical = sdp(StoreDensity.S6))) {
                Text((if (full) "" else if (open) "⌄  " else "›  ") + feed.label, color = Ink.WHITE.ink(), fontSize = StoreDensity.T_TITLE.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f))
                if (on) Text("refresh", color = Ink.DIM.ink(), fontSize = StoreDensity.T_CAPTION.sp,
                    modifier = Modifier.clickable { reload++ }.testTag(tag(feed.id) + ":refresh"))
            }
            if (!open) return@Column
            val pad = sdp(StoreDensity.S12)
            when {
                !on -> Text("${feed.label} is off. Turn it on in Settings > Configs > Sources.", color = Ink.DIM.ink(),
                    fontSize = StoreDensity.T_CAPTION.sp, modifier = Modifier.padding(pad))
                l == null -> Text("loading…", color = Ink.DIM.ink(), fontSize = StoreDensity.T_CAPTION.sp, modifier = Modifier.padding(pad))
                l.error != null && l.entries.isEmpty() -> Text(l.error, color = Ink.DIM.ink(), fontSize = StoreDensity.T_CAPTION.sp, modifier = Modifier.padding(pad))
                l.entries.isEmpty() -> Text("Nothing in this feed.", color = Ink.DIM.ink(), fontSize = StoreDensity.T_CAPTION.sp, modifier = Modifier.padding(pad))
                else -> {
                    // The tally line over the table, then the sortable / groupable / filterable columns (StoreFeedTable).
                    l.error?.let { err -> Text("Showing the last good read, as of ${StoreStale.clockText(l.at / 1000)} (${GhActions.ago(System.currentTimeMillis() / 1000, l.at / 1000)}). $err", color = 0xFFED8936.toInt().ink(),
                        fontSize = StoreDensity.T_CAPTION.sp, modifier = Modifier.padding(horizontal = pad).testTag(tag(feed.id) + ":banner")) }
                    Text(summary(feed, l.entries), color = Ink.DIM.ink(), fontSize = StoreDensity.T_CAPTION.sp,
                        modifier = Modifier.padding(horizontal = pad))
                    StoreFeedTable.Table(feed, l.entries, Modifier.padding(horizontal = pad), open = opener)
                }
            }
        }
    }
}
