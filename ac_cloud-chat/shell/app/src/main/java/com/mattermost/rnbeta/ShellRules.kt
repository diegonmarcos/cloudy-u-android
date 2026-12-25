package com.mattermost.rnbeta

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** #2339 every decision the shell takes, as pure functions (ShellRulesTest runs them on the JVM). */
object ShellRules {
    /** A typed or pushed server address as an origin ("chat.x.com/a" -> "https://chat.x.com"), or null when it is none. */
    fun serverUrl(input: String?): String? {
        val t = input?.trim().orEmpty()
        if (t.isEmpty()) return null
        val u = runCatching { URI(if ("://" in t) t else "https://$t") }.getOrNull() ?: return null
        val scheme = u.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") return null
        val host = u.host ?: return null
        return "$scheme://${host.lowercase()}" + (if (u.port > 0) ":${u.port}" else "")
    }

    private fun host(url: String): String = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()

    /** Pages that stay in the WebView: the server itself, and https pages of the fleet's domain (the sign-in in front of it). */
    fun staysInApp(url: String, server: String, domain: String): Boolean {
        val h = host(url)
        if (h.isEmpty()) return false
        if (serverUrl(url) == server) return true
        return url.startsWith("https://") && (h == domain || h.endsWith(".$domain"))
    }

    /** mattermost://<host>/<team>/... (deep links, the SuperApp's unread rows) as the same page on the route [active], when the host
     *  is one of the current server's [urls]; else null. */
    fun deepLink(link: String?, urls: List<String>, active: String): String? {
        if (link == null || !link.startsWith("mattermost://")) return null
        val rest = link.removePrefix("mattermost://")
        val slash = rest.indexOf('/')
        if (slash <= 0) return null
        val wanted = rest.substring(0, slash).lowercase()
        if (urls.none { it.substringAfter("://") == wanted }) return null
        return active + rest.substring(slash)
    }

    /** Lock on a cold start and after [afterSeconds] in the background, when the lock is on. */
    fun mustLock(enabled: Boolean, backgroundedAt: Long, now: Long, afterSeconds: Int): Boolean =
        enabled && (backgroundedAt == 0L || now - backgroundedAt >= afterSeconds * 1000L)

    fun isLoginPage(url: String?, server: String): Boolean =
        url != null && serverUrl(url) == server && runCatching { URI(url).path }.getOrNull()?.trimEnd('/') == "/login"

    /** #2163 the self-healing sign-in: the vault's login posted from the server's own page, then the app loads. */
    fun loginScript(login: String, password: String): String {
        val body = JSONObject().put("login_id", login).put("password", password).toString()
        return "fetch('/api/v4/users/login',{method:'POST',credentials:'include',headers:{'X-Requested-With':'XMLHttpRequest'}," +
            "body:${JSONObject.quote(body)}}).then(function(r){if(r.ok)location.assign('/')});"
    }

    /** The id the server files this phone under: the prefix the React Native app registered, so the push proxy routes the same. */
    fun deviceId(token: String): String = "android_rn-v2:$token"

    enum class Push { SHOW, CLEAR, IGNORE }

    fun pushAction(data: Map<String, String>): Push = when (data["type"]) {
        "message", "session" -> Push.SHOW
        "clear" -> Push.CLEAR
        else -> Push.IGNORE
    }

    /** One notification per thread or channel, so a later message updates it and a "clear" push removes it. */
    fun notificationKey(data: Map<String, String>): String =
        data["root_id"]?.takeIf { it.isNotEmpty() && data["is_crt_enabled"] == "true" } ?: data["channel_id"].orEmpty()

    fun pushLink(server: String, data: Map<String, String>): String {
        val post = data["post_id"].orEmpty()
        val team = data["team_name"].orEmpty()
        return if (post.isEmpty()) server else "$server/${team.ifEmpty { "_redirect" }}/pl/$post"
    }

    fun postBody(channelId: String, message: String, rootId: String = "", fileIds: List<String> = emptyList()): JSONObject =
        JSONObject().put("channel_id", channelId).put("message", message).put("root_id", rootId).put("file_ids", JSONArray(fileIds))

    private fun objects(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }

    /** #2093 the REST answers of one server as the rows ChatUnreadRows groups. [members] are the user's channel memberships. */
    fun unreadServer(server: String, me: String, teams: JSONArray, channels: JSONArray, members: JSONArray, users: JSONArray): ChatUnreadRows.Server {
        val names = objects(users).associate { it.getString("id") to it.getString("username") }
        val mine = objects(members).associateBy { it.getString("channel_id") }
        val rows = objects(channels).filter { it.optLong("delete_at") == 0L }.distinctBy { it.getString("id") }.mapNotNull { c ->
            val m = mine[c.getString("id")] ?: return@mapNotNull null
            val unread = (c.optInt("total_msg_count") - m.optInt("msg_count")).coerceAtLeast(0)
            val other = c.optString("name").split("__").firstOrNull { it != me }.orEmpty()
            ChatUnreadRows.Channel(
                c.getString("id"), c.optString("team_id"), c.optString("type"), c.optString("name"), c.optString("display_name"),
                if (c.optString("type") == "D") names[other].orEmpty() else "", (m.optJSONObject("notify_props") ?: JSONObject()).toString(),
                unread, m.optInt("mention_count"), unread > 0, c.optLong("last_post_at"),
            )
        }
        val host = server.substringAfter("://")
        return ChatUnreadRows.Server(host, host, objects(teams).map { ChatUnreadRows.Team(it.getString("id"), it.getString("name"), it.optString("display_name")) }, rows)
    }
}
