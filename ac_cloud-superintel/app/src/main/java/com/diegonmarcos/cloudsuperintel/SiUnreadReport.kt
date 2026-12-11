package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.devtools.PageLink
import com.diegonmarcos.superapp.devtools.UnreadReport

/**
 * #2093 Cloud SI's unread report for the fleet door (`unread/report`): the C3-bot direct chat and every group, with each topic's unread, by name.
 * Built from the data the Topics screen draws ([TopicsData], the Cloud Chat server's own read counters), so the count is the one the chat list shows.
 * Published (UnreadReport.publish) whenever the Topics data changes: the report carries its time, and the board says when it was last read.
 */
object SiUnreadReport {
    fun build(d: TopicsData, now: Long): UnreadReport.Report {
        val groups = ArrayList<UnreadReport.Group>()
        d.dm?.let { dm ->
            val id = dm.channelId
            val unread = id?.let { d.unread[it] } ?: 0
            groups += UnreadReport.Group("Direct", "dm", listOf(UnreadReport.Row(dm.label, unread, id?.let { d.last[it]?.atMs } ?: 0L, "dm", PageLink.target(SiOpen.DM))), PageLink.target(SiOpen.DM))
        }
        for (g in d.groups) {
            val rows = g.topics.filter { it.bound }.map { t ->
                UnreadReport.Row(t.marker.l.ifBlank { t.marker.t }, t.channelId?.let { d.unread[it] } ?: 0, t.channelId?.let { d.last[it]?.atMs } ?: 0L, "topic", PageLink.target(SiOpen.TOPIC, g.g, t.marker.t))
            }.sortedWith(compareByDescending<UnreadReport.Row> { it.unread }.thenBy { it.name })
            groups += UnreadReport.Group(g.gn, "group", rows, PageLink.target(SiOpen.GROUP, g.g))
        }
        // the other conversations the Topics list shows (Cloud Chat DMs, group messages, channels): each opens its own thread
        if (d.others.isNotEmpty()) groups += UnreadReport.Group("Other chats", "chat", d.others.map { o ->
            UnreadReport.Row(o.title, d.unread[o.channelId] ?: 0, d.last[o.channelId]?.atMs ?: 0L, if (o.kind == "dm") "dm" else "chat", PageLink.target(SiOpen.CHAT, o.channelId))
        }.sortedWith(compareByDescending<UnreadReport.Row> { it.unread }.thenBy { it.name }), PageLink.target(SiOpen.TOPICS))
        return UnreadReport.Report("cloud-superintel", "Cloud SI: the Topics chat list (Cloud Chat server read counters)", now, groups)
    }
}
