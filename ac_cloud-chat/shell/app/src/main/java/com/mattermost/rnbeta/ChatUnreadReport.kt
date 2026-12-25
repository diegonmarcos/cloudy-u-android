package com.mattermost.rnbeta

import com.diegonmarcos.superapp.devtools.UnreadReport

/** #2093 ChatUnreadRows' groups as the fleet's report. */
object ChatUnreadReport {
    fun build(servers: List<ChatUnreadRows.Server>, now: Long): UnreadReport.Report {
        val groups = ChatUnreadRows.build(servers).map { g ->
            UnreadReport.Group(g.name, g.kind, g.rows.map { UnreadReport.Row(it.name, it.unread, it.newest, it.kind, it.target) }, g.target)
        }
        return UnreadReport.Report("cloud-chat", "Cloud Chat: the server's unread counts (per team, channel, DM and group message)", now, groups,
            if (servers.isEmpty()) "No server is signed in: open Cloud Chat and log in." else "")
    }
}
