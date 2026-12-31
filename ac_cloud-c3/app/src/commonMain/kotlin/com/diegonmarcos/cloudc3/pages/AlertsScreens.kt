package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.ops.charts.OpsBar
import com.diegonmarcos.superapp.ops.charts.OpsBarList
import com.diegonmarcos.superapp.ops.charts.OpsKpiCard
import com.diegonmarcos.superapp.ops.charts.OpsPanel
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitSearchBar
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetString

/** Test tags of the Alerts pages (one place, read by AlertsRenderTest). */
object AlertsTags {
    const val HEADER = "alerts_header"
    const val KPIS = "alerts_kpis"
    const val GROUPS = "alerts_groups"
    const val LIST = "alerts_list"
    const val SEARCH = "alerts_search"
    const val GROUP_FILTER = "alerts_group_filter"
    const val MARK_ALL = "alerts_mark_all"
    const val SKIPPED = "alerts_skipped"
    const val CHANNEL = "alerts_channel"
    const val BACK = "alerts_back"
    const val LOAD_MORE = "alerts_load_more"
    const val POST = "alerts_post"
    fun row(id: String) = "alerts_row:$id"
    fun postRow(id: String) = "alerts_post_row:$id"
    fun field(f: String) = "alerts_field:$f"
}

/** The detail views of the reader, held as one saveable string: "" = the channel list, "c|<channel id>", "p|<channel id>|<post id>". */
object AlertsView {
    const val LIST = ""
    fun channel(id: String) = "c|$id"
    fun post(channelId: String, postId: String) = "p|$channelId|$postId"
    fun channelOf(v: String): String? = v.split('|', limit = 3).takeIf { it.size >= 2 && (it[0] == "c" || it[0] == "p") }?.get(1)
    fun postOf(v: String): String? = v.split('|', limit = 3).takeIf { it.size >= 3 && it[0] == "p" }?.get(2)
}

/** "yyyy-MM-dd HH:mm" in the device zone ([C3Clock.offsetMs]). */
fun alertsStamp(epochS: Long): String = C3Clock.ymdHms(epochS * 1000).dropLast(3)

/**
 * The reader: the channel list, a channel's posts, one post. The three are detail views of one page (an in-page stack with Back, as the
 * Routes and Mail detail views), declared in build.json (ui.sections[ops] pages[alerts].views) and never a tab row; the page itself, and the
 * section it lists, are the declared pages the shared nav draws.
 */
@Composable
fun AlertsBody(
    section: String, snap: Alerts.Snapshot, cache: AlertsFeed.Cache, reads: Map<String, Long>, nowS: Long, error: String?,
    onOpenChannel: (Alerts.Channel) -> Unit, onMarkAllRead: () -> Unit, onRefresh: () -> Unit,
) {
    var view by rememberSaveable { mutableStateOf(AlertsView.LIST) }
    var unreadSince by rememberSaveable { mutableStateOf(0L) }
    val chans = Alerts.inSection(snap, section)
    val channel = AlertsView.channelOf(view)?.let { id -> chans.firstOrNull { it.id == id } }
    PlatformBackHandler(channel != null) { view = if (AlertsView.postOf(view) != null && channel != null) AlertsView.channel(channel.id) else AlertsView.LIST }
    if (channel == null) {
        ChannelList(section, snap, chans, cache, reads, nowS, error, onMarkAllRead, onRefresh) { c ->
            unreadSince = reads[c.id] ?: 0L
            onOpenChannel(c)
            view = AlertsView.channel(c.id)
        }
        return
    }
    val post = AlertsView.postOf(view)?.let { id -> AlertsReader.postsOf(channel, cache).firstOrNull { it.id == id } }
    if (post == null) ChannelPosts(channel, cache, unreadSince, nowS, error, onBack = { view = AlertsView.LIST }, onPost = { view = AlertsView.post(channel.id, it.id) })
    else PostView(channel, post, nowS, onBack = { view = AlertsView.channel(channel.id) })
}

@Composable
private fun Badge(n: Int) {
    val p = LocalKitPalette.current
    Box(Modifier.clip(RoundedCornerShape(10.dp)).background(p.accent).padding(horizontal = 7.dp, vertical = 1.dp)) {
        Text("$n", color = p.surface, fontSize = KitDensity.caption, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun Rule() { Box(Modifier.fillMaxWidth().height(1.dp).background(LocalKitPalette.current.hairline)) }

/** The channel list: header (as of, unread, posts per group), search and group filter, then one row per channel, latest activity first. */
@Composable
private fun ChannelList(
    section: String, snap: Alerts.Snapshot, chans: List<Alerts.Channel>, cache: AlertsFeed.Cache, reads: Map<String, Long>, nowS: Long, error: String?,
    onMarkAllRead: () -> Unit, onRefresh: () -> Unit, onOpen: (Alerts.Channel) -> Unit,
) {
    val p = LocalKitPalette.current
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val rows = AlertsReader.rows(chans, cache, reads, nowS)
    val unreadTotal = AlertsReader.totalUnread(rows)
    val shown = AlertsReader.sorted(AlertsReader.filtered(rows, query, group))
    val asOf = AlertsReader.asOf(cache.asOfS)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val sub = listOf(
            asOf?.let { fleetString("alerts_as_of").fleetFormat(it) } ?: fleetString("alerts_never_read"),
            fleetString("alerts_unread_total").fleetFormat(unreadTotal),
        ).joinToString(" · ")
        OpsPanel(fleetString("alerts_title").fleetFormat(chans.size), subtitle = sub, error = error, retryLabel = fleetString("alerts_retry"), onRetry = onRefresh,
            trailing = { TextButton(onClick = onMarkAllRead, modifier = Modifier.testTag(AlertsTags.MARK_ALL)) { Text(fleetString("alerts_mark_all"), color = p.accent, fontSize = KitDensity.caption) } },
            tag = AlertsTags.HEADER) {
            Row(Modifier.fillMaxWidth().testTag(AlertsTags.KPIS), horizontalArrangement = Arrangement.spacedBy(KitDensity.small)) {
                val times = rows.flatMap { r -> AlertsReader.postsOf(r.channel, cache).map { it.time } }
                OpsKpiCard(fleetString("alerts_kpi_channels"), "${chans.size}", null, emptyList(), Modifier.weight(1f))
                OpsKpiCard(fleetString("alerts_kpi_unread"), "$unreadTotal", null, emptyList(), Modifier.weight(1f), lowerIsBetter = true)
                OpsKpiCard(fleetString("alerts_kpi_posts"), "${rows.sumOf { it.posts7d }}", null, Alerts.perDay(times, nowS), Modifier.weight(1f))
            }
        }
        val stats = AlertsReader.groupStats(rows)
        val top = stats.maxOfOrNull { it.posts }?.takeIf { it > 0 } ?: 1
        OpsPanel(fleetString("alerts_groups"), tag = AlertsTags.GROUPS) {
            OpsBarList(stats.map { OpsBar(it.group + if (it.unread > 0) "  ·  ${fleetString("alerts_group_unread").fleetFormat(it.unread)}" else "", "${it.posts}", it.posts.toDouble() / top) }, tag = "${AlertsTags.GROUPS}:bars")
        }
        OpsPanel(fleetString("alerts_table"), subtitle = fleetString("alerts_table_hint"), tag = AlertsTags.LIST) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                KitSearchBar(query, { query = it }, {}, Modifier.weight(1f).testTag(AlertsTags.SEARCH), placeholder = fleetString("alerts_search"))
                Box {
                    TextButton(onClick = { menu = true }, modifier = Modifier.testTag(AlertsTags.GROUP_FILTER)) {
                        Text(fleetString("alerts_group_filter").fleetFormat(group.ifEmpty { fleetString("alerts_group_all") }), color = p.accent, fontSize = KitDensity.caption)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(fleetString("alerts_group_all")) }, onClick = { group = ""; menu = false })
                        AlertsReader.groups(rows).forEach { g -> DropdownMenuItem(text = { Text(g) }, onClick = { group = g; menu = false }) }
                    }
                }
            }
            if (shown.isEmpty()) Text(fleetString("alerts_empty"), color = p.textSecondary, fontSize = KitDensity.body, modifier = Modifier.padding(vertical = 4.dp))
            shown.forEach { r ->
                Column(Modifier.fillMaxWidth().clickable { onOpen(r.channel) }.padding(vertical = 6.dp).testTag(AlertsTags.row(r.channel.id))) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(r.channel.label, color = p.textPrimary, fontSize = KitDensity.body, fontWeight = if (r.unread > 0) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).testTag(AlertsTags.field("name")))
                        if (r.unread > 0) Box(Modifier.testTag(AlertsTags.field("unread"))) { Badge(r.unread) }
                        Text(Alerts.age(nowS, r.lastTime), color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.testTag(AlertsTags.field("last_time")))
                    }
                    Text(AlertsReader.groupOf(r.channel), color = p.textSecondary, fontSize = KitDensity.caption, maxLines = 1, modifier = Modifier.testTag(AlertsTags.field("group")))
                    Text(r.lastTitle ?: fleetString("alerts_no_posts"), color = if (r.lastTitle == null) p.textSecondary else p.textPrimary, fontSize = KitDensity.caption,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag(AlertsTags.field("last_title")))
                }
                Rule()
            }
        }
        if (snap.skipped.isNotEmpty() && section == "websites") {
            OpsPanel(fleetString("alerts_skipped").fleetFormat(snap.skipped.size), tag = AlertsTags.SKIPPED) {
                snap.skipped.forEach { k -> Text("${k.id} · ${k.why} · ${k.source}", color = p.textSecondary, fontSize = KitDensity.caption) }
            }
        }
    }
}

@Composable
private fun priorityLabel(n: Int): String = when (n) {
    1 -> fleetString("alerts_p1"); 2 -> fleetString("alerts_p2"); 4 -> fleetString("alerts_p4"); 5 -> fleetString("alerts_p5")
    else -> fleetString("alerts_p3")
}

/** One channel's posts, newest first; the ones newer than this phone's last read before opening carry a dot. Load more shows the next page of the cache. */
@Composable
private fun ChannelPosts(c: Alerts.Channel, cache: AlertsFeed.Cache, unreadSince: Long, nowS: Long, error: String?, onBack: () -> Unit, onPost: (AlertsFeed.Post) -> Unit) {
    val p = LocalKitPalette.current
    var shownCount by rememberSaveable(c.id) { mutableStateOf(AlertsFeed.PAGE) }
    val (page, more) = AlertsReader.page(AlertsReader.postsOf(c, cache), shownCount)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(AlertsTags.CHANNEL)) {
        OpsPanel(c.label, subtitle = listOfNotNull(AlertsReader.groupOf(c), AlertsReader.asOf(cache.asOfS)?.let { fleetString("alerts_as_of").fleetFormat(it) }).joinToString(" · "), error = error,
            trailing = { TextButton(onClick = onBack, modifier = Modifier.testTag(AlertsTags.BACK)) { Text(fleetString("alerts_back"), color = p.accent, fontSize = KitDensity.caption) } }, tag = "${AlertsTags.CHANNEL}:header") {
            if (c.desc.isNotEmpty()) Text(c.desc, color = p.textSecondary, fontSize = KitDensity.caption)
        }
        OpsPanel(fleetString("alerts_posts"), tag = "${AlertsTags.CHANNEL}:posts") {
            if (page.isEmpty()) Text(fleetString("alerts_no_posts"), color = p.textSecondary, fontSize = KitDensity.body)
            page.forEach { m ->
                Column(Modifier.fillMaxWidth().clickable { onPost(m) }.padding(vertical = 6.dp).testTag(AlertsTags.postRow(m.id))) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (m.time > unreadSince) Text("●", color = p.accent, fontSize = KitDensity.caption)
                        Text(m.title ?: m.message.lineSequence().firstOrNull().orEmpty(), color = p.textPrimary, fontSize = KitDensity.body, fontWeight = FontWeight.SemiBold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(Alerts.age(nowS, m.time), color = p.textSecondary, fontSize = KitDensity.caption)
                    }
                    val meta = listOfNotNull(if (m.priority != 3) priorityLabel(m.priority) else null, m.tags.takeIf { it.isNotEmpty() }?.joinToString(" ")).joinToString(" · ")
                    if (meta.isNotEmpty()) Text(meta, color = if (m.priority >= 4) p.bad else p.textSecondary, fontSize = KitDensity.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (m.title != null && m.message.isNotBlank()) Text(m.message, color = p.textSecondary, fontSize = KitDensity.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Rule()
            }
            if (more) TextButton(onClick = { shownCount += AlertsFeed.PAGE }, modifier = Modifier.testTag(AlertsTags.LOAD_MORE)) { Text(fleetString("alerts_load_more"), color = p.accent) }
        }
    }
}

/** One post in full: title, message, time, priority, tags, and its click and attachment addresses as links. */
@Composable
private fun PostView(c: Alerts.Channel, m: AlertsFeed.Post, nowS: Long, onBack: () -> Unit) {
    val p = LocalKitPalette.current
    val uri = LocalUriHandler.current
    fun web(u: String?) = u?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(AlertsTags.POST)) {
        OpsPanel(m.title ?: c.label, subtitle = "${c.label} · ${alertsStamp(m.time)} (${Alerts.age(nowS, m.time)})",
            trailing = { TextButton(onClick = onBack, modifier = Modifier.testTag(AlertsTags.BACK)) { Text(fleetString("alerts_back"), color = p.accent, fontSize = KitDensity.caption) } }, tag = "${AlertsTags.POST}:header") {
            SelectionContainer { Text(m.message.ifBlank { "–" }, color = p.textPrimary, fontSize = KitDensity.body, modifier = Modifier.testTag(AlertsTags.field("message"))) }
            Text("${fleetString("alerts_priority")}: ${m.priority} ${priorityLabel(m.priority)}", color = if (m.priority >= 4) p.bad else p.textSecondary, fontSize = KitDensity.caption,
                modifier = Modifier.padding(top = 6.dp).testTag(AlertsTags.field("priority")))
            if (m.tags.isNotEmpty()) Text("${fleetString("alerts_tags")}: ${m.tags.joinToString(", ")}", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.testTag(AlertsTags.field("tags")))
            listOf(Triple("alerts_link_click", web(m.click), "click"), Triple("alerts_link_attachment", web(m.attachment), "attachment")).forEach { (label, url, tag) ->
                if (url != null) Text("${fleetString(label)}: $url", color = p.accent, fontSize = KitDensity.caption, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp).clickable { runCatching { uri.openUri(url) } }.testTag(AlertsTags.field(tag)))
            }
        }
    }
}
