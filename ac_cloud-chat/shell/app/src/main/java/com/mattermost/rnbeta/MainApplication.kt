package com.mattermost.rnbeta

import android.app.Application
import com.diegonmarcos.superapp.devtools.UnreadReport
import org.json.JSONArray
import org.json.JSONObject

class MainApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.channel(this)
        // #2093 the fleet unread report (`unread/report`), asked of the server with the WebView's session
        UnreadReport.producer = { c -> unreadReport(Api.server(c)) }
    }

    /** Null when the server cannot be asked (the door then falls back to the last published report or says so). */
    private fun unreadReport(server: String): UnreadReport.Report? = runCatching {
        if (!Api.signedIn(server)) return ChatUnreadReport.build(emptyList(), System.currentTimeMillis())
        fun get(path: String) = JSONArray(Api.call(server, "GET", path))
        val me = JSONObject(Api.call(server, "GET", "/users/me")).getString("id")
        val teams = get("/users/me/teams")
        val channels = JSONArray()
        val members = JSONArray()
        for (i in 0 until teams.length()) {
            val team = teams.getJSONObject(i).getString("id")
            val c = get("/users/me/teams/$team/channels")
            val m = get("/users/me/teams/$team/channels/members")
            for (j in 0 until c.length()) channels.put(c.get(j))
            for (j in 0 until m.length()) members.put(m.get(j))
        }
        val others = (0 until channels.length()).map { channels.getJSONObject(it) }.filter { it.optString("type") == "D" }
            .mapNotNull { c -> c.getString("name").split("__").firstOrNull { it != me } }.distinct()
        val users = if (others.isEmpty()) JSONArray() else JSONArray(Api.call(server, "POST", "/users/ids", JSONArray(others).toString()))
        ChatUnreadReport.build(listOf(ShellRules.unreadServer(server, me, teams, channels, members, users)), System.currentTimeMillis())
    }.getOrNull()
}
