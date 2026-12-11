package com.mattermost.rnbeta

import android.content.Context
import com.diegonmarcos.superapp.devtools.UnreadReport
import com.mattermost.helpers.DatabaseHelper
import com.mattermost.helpers.database_extension.getDatabaseForServer
import com.mattermost.helpers.database_extension.queryCurrentUserId

/**
 * #2093 Cloud Chat's unread report for the fleet door (`unread/report`, libs:devtools UnreadReport): the app's OWN database (WatermelonDB, the file the
 * push-notification code already opens natively) read when the door is asked, per server team and per channel / DM / group message, exact. No
 * notification shade and no React Native bridge: the report works while the app is not running. The grouping is [ChatUnreadRows] (plain Java, javac-tested
 * by test/test-chat-unread-2093.sh); this file only fetches rows with the columns declared in app/database/schema/server (the same tester checks them).
 */
object ChatUnreadReport {
    const val TEAMS = "SELECT t.id, t.name, t.display_name FROM Team t JOIN MyTeam m ON m.id = t.id ORDER BY t.display_name"
    const val CHANNELS = "SELECT c.id, c.team_id, c.type, c.name, c.display_name, mc.message_count, mc.mentions_count, mc.is_unread, mc.last_post_at, s.notify_props, " +
        "(SELECT u.username FROM ChannelMembership cm JOIN User u ON u.id = cm.user_id WHERE cm.channel_id = c.id AND cm.user_id != ? LIMIT 1) " +
        "FROM MyChannel mc JOIN Channel c ON c.id = mc.id LEFT JOIN MyChannelSettings s ON s.id = mc.id " +
        "WHERE c.delete_at = 0 AND (mc.is_unread = 1 OR mc.mentions_count > 0)"
    const val SERVERS = "SELECT url, display_name FROM Servers WHERE last_active_at != 0 AND identifier != ''"

    fun host(url: String): String = url.replaceFirst(Regex("^[a-zA-Z]+://"), "").trimEnd('/')

    fun build(servers: List<ChatUnreadRows.Server>, now: Long): UnreadReport.Report {
        val groups = ChatUnreadRows.build(servers).map { g ->
            UnreadReport.Group(g.name, g.kind, g.rows.map { UnreadReport.Row(it.name, it.unread, it.newest, it.kind, it.target) }, g.target)
        }
        return UnreadReport.Report("cloud-chat", "Cloud Chat: the app's own database (unread per team, channel, DM and group message)", now, groups,
            if (servers.isEmpty()) "No server is signed in: open Cloud Chat and log in." else "")
    }

    /** Null when the app database cannot be read (the door then falls back to the last published report or says so). */
    fun read(ctx: Context): UnreadReport.Report? {
        val helper = DatabaseHelper.instance ?: return null
        helper.init(ctx)
        val app = helper.defaultDatabase ?: return null
        val servers = ArrayList<ChatUnreadRows.Server>()
        val known = ArrayList<Pair<String, String>>()
        app.rawQuery(SERVERS).use { c -> while (c.moveToNext()) known += Pair(c.getString(0).orEmpty(), c.getString(1).orEmpty()) }
        for ((url, title) in known) servers += readServer(ctx, helper, url, title) ?: ChatUnreadRows.Server(host(url), title.ifBlank { host(url) }, emptyList(), emptyList())
        return build(servers, System.currentTimeMillis())
    }

    private fun readServer(ctx: Context, helper: DatabaseHelper, url: String, title: String): ChatUnreadRows.Server? {
        val db = helper.getDatabaseForServer(ctx, url) ?: return null
        try {
            val me = queryCurrentUserId(db).orEmpty()
            val teams = ArrayList<ChatUnreadRows.Team>()
            db.rawQuery(TEAMS).use { c -> while (c.moveToNext()) teams += ChatUnreadRows.Team(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getString(2).orEmpty()) }
            val channels = ArrayList<ChatUnreadRows.Channel>()
            db.rawQuery(CHANNELS, arrayOf<Any?>(me)).use { c ->
                while (c.moveToNext()) channels += ChatUnreadRows.Channel(
                    c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getString(4).orEmpty(), c.getString(10).orEmpty(),
                    c.getString(9).orEmpty(), c.getInt(5), c.getInt(6), c.getInt(7) != 0, c.getLong(8),
                )
            }
            return ChatUnreadRows.Server(host(url), title.ifBlank { host(url) }, teams, channels)
        } finally {
            runCatching { db.close() }
        }
    }
}
