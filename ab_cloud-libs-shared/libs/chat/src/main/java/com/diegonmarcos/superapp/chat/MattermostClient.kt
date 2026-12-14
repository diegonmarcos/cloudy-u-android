package com.diegonmarcos.superapp.chat

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Minimal Mattermost REST API v4 client — enough to drive the
 * Comms/Mattermost page (login + list categories + list channels +
 * derive unread counts). Plain [HttpURLConnection] + [org.json] —
 * no OkHttp / Retrofit deps, the SuperApp already pulls org.json
 * via the Android framework.
 *
 * Threading: every method blocks. Callers MUST run on a background
 * thread (we use a plain Thread inside MattermostFragment;
 * libs/mail follows the same pattern with JmapClient).
 *
 * Source of truth for endpoints: https://api.mattermost.com (v4).
 */
class MattermostClient(private val serverUrl: String, private val token: String) {

    /** POST /api/v4/users/login.
     *  Returns the user object on success + populates `token` via the
     *  outer [LoginResult] (Mattermost returns the session token in
     *  the `Token` response header, NOT the JSON body). Throws on
     *  HTTP non-2xx or unparseable JSON. */
    fun login(loginId: String, password: String): LoginResult {
        val body = JSONObject().apply {
            put("login_id", loginId)
            put("password", password)
        }.toString()
        val conn = open("POST", "/api/v4/users/login", body, includeAuth = false)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                throw IOException("login failed: HTTP $code · $err")
            }
            val tk = conn.getHeaderField("Token")
                ?: throw IOException("login response missing Token header")
            val resp = JSONObject(conn.inputStream.bufferedReader().readText())
            return LoginResult(
                token = tk,
                user = MattermostUser(
                    id = resp.optString("id"),
                    username = resp.optString("username"),
                    email = resp.optString("email"),
                ),
            )
        } finally { conn.disconnect() }
    }

    /** GET /api/v4/users/me/teams — list every team the user is a
     *  member of. Most personal users have exactly one team. */
    fun listMyTeams(): List<MattermostTeam> {
        val arr = JSONArray(getJson("/api/v4/users/me/teams"))
        val out = mutableListOf<MattermostTeam>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out += MattermostTeam(
                id = o.optString("id"),
                displayName = o.optString("display_name"),
                name = o.optString("name"),
            )
        }
        return out
    }

    /** GET /api/v4/users/{user_id}/teams/{team_id}/channels/categories
     *  — user-defined category groupings (Favorites / Channels / DMs /
     *  custom). The `categories` array is wrapped in an outer object
     *  with `order` and `categories` keys. */
    fun listCategories(userId: String, teamId: String): List<MattermostCategory> {
        val resp = JSONObject(getJson("/api/v4/users/$userId/teams/$teamId/channels/categories"))
        val arr = resp.optJSONArray("categories") ?: return emptyList()
        val out = mutableListOf<MattermostCategory>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val chIds = o.optJSONArray("channel_ids")
            val ids = mutableListOf<String>()
            if (chIds != null) {
                for (j in 0 until chIds.length()) ids += chIds.optString(j)
            }
            out += MattermostCategory(
                id = o.optString("id"),
                displayName = o.optString("display_name"),
                type = o.optString("type"),
                channelIds = ids,
            )
        }
        return out
    }

    /** GET /api/v4/users/{user_id}/teams/{team_id}/channels — all
     *  channels the user is a member of in this team. */
    fun listChannels(userId: String, teamId: String): List<MattermostChannel> {
        return MattermostJson.channels(getJson("/api/v4/users/$userId/teams/$teamId/channels"))
    }

    /** GET /api/v4/users/{user_id}/teams/{team_id}/channels/members
     *  — per-channel membership view state (msg_count + mention_count
     *  drive the unread badge). */
    fun listChannelMembers(userId: String, teamId: String): List<MattermostMember> {
        val arr = JSONArray(getJson("/api/v4/users/$userId/teams/$teamId/channels/members"))
        val out = mutableListOf<MattermostMember>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out += MattermostMember(
                channelId = o.optString("channel_id"),
                userId = o.optString("user_id"),
                msgCount = o.optLong("msg_count"),
                mentionCount = o.optLong("mention_count"),
            )
        }
        return out
    }

    // ─────────────── #2083 Cloud SI: public channels, posts, direct chats ───────────────

    /** GET /api/v4/teams/{team_id}/channels — the team's PUBLIC channels, joined or not (their purpose carries Cloud SI's group marker). */
    fun listPublicChannels(teamId: String): List<MattermostChannel> {
        val out = mutableListOf<MattermostChannel>()
        for (page in 0 until 10) {
            val chunk = MattermostJson.channels(getJson("/api/v4/teams/$teamId/channels?page=$page&per_page=200"))
            out += chunk
            if (chunk.size < 200) break
        }
        return out
    }

    /** POST /api/v4/channels/{id}/members — join a public channel (idempotent). */
    fun joinChannel(channelId: String, userId: String) {
        sendJson("POST", "/api/v4/channels/$channelId/members", JSONObject().put("user_id", userId).toString())
    }

    /** GET /api/v4/users/me. */
    fun me(): MattermostUser = MattermostJson.user(getJson("/api/v4/users/me"))

    /** GET /api/v4/users/username/{name}. */
    fun userByUsername(username: String): MattermostUser = MattermostJson.user(getJson("/api/v4/users/username/$username"))

    /** POST /api/v4/channels/direct — the direct channel between two users (created when missing). */
    fun directChannel(userId: String, otherUserId: String): MattermostChannel =
        MattermostJson.channel(JSONObject(sendJson("POST", "/api/v4/channels/direct", JSONArray().put(userId).put(otherUserId).toString())))

    /** GET /api/v4/channels/{id}/posts — the newest [perPage] posts, oldest first. */
    fun channelPosts(channelId: String, perPage: Int = 60): List<MattermostPost> =
        MattermostJson.posts(getJson("/api/v4/channels/$channelId/posts?page=0&per_page=$perPage"))

    /** GET /api/v4/channels/{id}/posts?since= — the posts created or changed after [sinceMs], oldest first. */
    fun postsSince(channelId: String, sinceMs: Long): List<MattermostPost> =
        MattermostJson.posts(getJson("/api/v4/channels/$channelId/posts?since=$sinceMs"))

    /** POST /api/v4/posts. #2103 P9 [props] (the end-to-end envelope, a device-link bundle) ride the post's props. */
    fun createPost(channelId: String, message: String, rootId: String = "", fileIds: List<String> = emptyList(), props: JSONObject? = null): MattermostPost =
        MattermostJson.post(JSONObject(sendJson("POST", "/api/v4/posts", JSONObject().put("channel_id", channelId).put("message", message).apply {
            if (rootId.isNotEmpty()) put("root_id", rootId)   // #2092 a reply
            if (fileIds.isNotEmpty()) put("file_ids", JSONArray(fileIds))   // #2092 attachments uploaded with [uploadFile]
            if (props != null) put("props", props)
        }.toString())))

    /** #2103 P6 PUT /api/v4/posts/{id}/patch — edit my post's text; returns the post as the server now has it. #2103 P9 an encrypted
     *  post's edit carries a NEW envelope in [props]. */
    fun patchPost(postId: String, message: String, props: JSONObject? = null): MattermostPost =
        MattermostJson.post(JSONObject(sendJson("PUT", "/api/v4/posts/$postId/patch", JSONObject().put("message", message).apply { if (props != null) put("props", props) }.toString())))

    /** #2103 P9 GET /api/v4/posts/{id} — one post (an edit needs its chat). */
    fun post(postId: String): MattermostPost = MattermostJson.post(JSONObject(getJson("/api/v4/posts/$postId")))

    /** #2103 P9 GET /api/v4/channels/{id} — one channel (its type decides whether it may be end-to-end encrypted). */
    fun channel(channelId: String): MattermostChannel = MattermostJson.channel(JSONObject(getJson("/api/v4/channels/$channelId")))

    /** #2103 P9 GET /api/v4/channels/{id}/members — the user ids of a channel's members (up to 200, a person-to-person chat has far fewer). */
    fun channelMemberIds(channelId: String): List<String> {
        val a = JSONArray(getJson("/api/v4/channels/$channelId/members?page=0&per_page=200"))
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("user_id")?.takeIf { s -> s.isNotEmpty() } }
    }

    /** #2103 P9 POST /api/v4/users/ids — the users with their bot flag and props (their published device keys). */
    fun users(ids: Collection<String>): List<MattermostUser> =
        if (ids.isEmpty()) emptyList() else MattermostJson.users(sendJson("POST", "/api/v4/users/ids", JSONArray(ids.toList()).toString()))

    /** #2103 P9 PUT /api/v4/users/me/patch — sets one of my user props, keeping the others (the patch replaces the whole props map). */
    fun setMyProp(key: String, value: String) {
        val props = JSONObject(); me().props.forEach { (k, v) -> props.put(k, v) }; props.put(key, value)
        sendJson("PUT", "/api/v4/users/me/patch", JSONObject().put("props", props).toString())
    }

    /** #2103 P6 DELETE /api/v4/posts/{id} — delete my post. */
    fun deletePost(postId: String) {
        sendJson("DELETE", "/api/v4/posts/$postId", "")
    }

    /** #2103 P8 POST /api/v4/teams/{team}/posts/search — the server's search over the whole history of the team, newest first. */
    fun searchPosts(teamId: String, terms: String, perPage: Int = 60): List<MattermostPost> =
        MattermostJson.posts(sendJson("POST", "/api/v4/teams/$teamId/posts/search", JSONObject().put("terms", terms).put("is_or_search", false).put("page", 0).put("per_page", perPage).toString()))
            .sortedByDescending { it.createAt }

    /** #2092 POST /api/v4/reactions — react to a post as [userId]. */
    fun addReaction(userId: String, postId: String, emoji: String) {
        sendJson("POST", "/api/v4/reactions", JSONObject().put("user_id", userId).put("post_id", postId).put("emoji_name", emoji).toString())
    }

    /** #2092 DELETE /api/v4/users/{user}/posts/{post}/reactions/{emoji} — take my reaction back. */
    fun removeReaction(userId: String, postId: String, emoji: String) {
        sendJson("DELETE", "/api/v4/users/$userId/posts/$postId/reactions/$emoji", "")
    }

    /** #2092 POST /api/v4/files?channel_id=&filename= (the raw body is the file) — returns the new file's id. */
    fun uploadFile(channelId: String, filename: String, bytes: ByteArray): String {
        val q = "channel_id=" + java.net.URLEncoder.encode(channelId, "UTF-8") + "&filename=" + java.net.URLEncoder.encode(filename, "UTF-8")
        val conn = open("POST", "/api/v4/files?$q", null, includeAuth = true)
        try {
            conn.doOutput = true; conn.setRequestProperty("Content-Type", "application/octet-stream")
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("POST /api/v4/files failed: HTTP $code")
            return JSONObject(conn.inputStream.bufferedReader().readText()).getJSONArray("file_infos").getJSONObject(0).getString("id")
        } finally { conn.disconnect() }
    }

    /** #2092 GET /api/v4/files/{id} — an attachment's bytes. */
    fun fileBytes(fileId: String): ByteArray {
        val conn = open("GET", "/api/v4/files/$fileId", null, includeAuth = true)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("GET /api/v4/files failed: HTTP $code")
            return conn.inputStream.use { it.readBytes() }
        } finally { conn.disconnect() }
    }

    /** #2087 POST /api/v4/posts/{post_id}/actions/{action_id} — press an interactive button as the signed-in user (a poll vote: one action per option). */
    fun doPostAction(postId: String, actionId: String) {
        sendJson("POST", "/api/v4/posts/$postId/actions/$actionId", "{}")
    }

    /** POST /api/v4/users/ids — user id to username. */
    fun usernames(ids: Collection<String>): Map<String, String> =
        if (ids.isEmpty()) emptyMap() else MattermostJson.usernames(sendJson("POST", "/api/v4/users/ids", JSONArray(ids.toList()).toString()))

    /** POST /api/v4/channels/members/me/view — mark the channel read. */
    fun markViewed(channelId: String) {
        sendJson("POST", "/api/v4/channels/members/me/view", JSONObject().put("channel_id", channelId).toString())
    }

    // ─────────────────────────── internals ───────────────────────────

    private fun sendJson(method: String, path: String, body: String): String {
        val conn = open(method, path, body, includeAuth = true)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                throw IOException("$method $path failed: HTTP $code · $err")
            }
            return conn.inputStream.bufferedReader().readText()
        } finally { conn.disconnect() }
    }

    private fun getJson(path: String): String {
        val conn = open("GET", path, null, includeAuth = true)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                throw IOException("GET $path failed: HTTP $code · $err")
            }
            return conn.inputStream.bufferedReader().readText()
        } finally { conn.disconnect() }
    }

    private fun open(method: String, path: String, body: String?, includeAuth: Boolean): HttpURLConnection {
        val base = serverUrl.trimEnd('/')
        val conn = URL("$base$path").openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("Accept", "application/json")
        if (includeAuth && token.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer $token")
        }
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        return conn
    }

    /** Login return type — carries both the session token (header) and
     *  the user payload (body), since the caller wants to persist both
     *  to [MattermostPrefs]. */
    data class LoginResult(val token: String, val user: MattermostUser)
}
