package com.diegonmarcos.superapp.chat

import org.json.JSONArray
import org.json.JSONObject

/** #2083 Pure parsers of the REST v4 and websocket shapes Cloud SI reads (no network, no Android: JVM tests hold them). */
object MattermostJson {
    fun channel(o: JSONObject): MattermostChannel = MattermostChannel(
        id = o.optString("id"), teamId = o.optString("team_id"), type = o.optString("type"),
        displayName = o.optString("display_name"), name = o.optString("name"),
        totalMsgCount = o.optLong("total_msg_count"), purpose = o.optString("purpose"), lastPostAt = o.optLong("last_post_at"),
    )

    fun channels(json: String): List<MattermostChannel> {
        val a = JSONArray(json)
        return (0 until a.length()).map { channel(a.getJSONObject(it)) }
    }

    fun post(o: JSONObject): MattermostPost = MattermostPost(
        id = o.optString("id"), channelId = o.optString("channel_id"), userId = o.optString("user_id"),
        message = o.optString("message"), createAt = o.optLong("create_at"), type = o.optString("type"),
        poll = MattermostPolls.parse(o.optJSONObject("props")),
        rootId = o.optString("root_id"),
        reactions = o.optJSONObject("metadata")?.optJSONArray("reactions")?.let { r ->
            (0 until r.length()).mapNotNull { r.optJSONObject(it) }.map { MattermostReaction(it.optString("user_id"), it.optString("emoji_name")) }.filter { it.emoji.isNotEmpty() }
        }.orEmpty(),
        files = o.optJSONObject("metadata")?.optJSONArray("files")?.let { f ->
            (0 until f.length()).mapNotNull { f.optJSONObject(it) }.map { MattermostFile(it.optString("id"), it.optString("name"), it.optLong("size"), it.optString("mime_type")) }.filter { it.id.isNotEmpty() }
        }.orEmpty(),
    )

    /** The `{order:[ids], posts:{id:post}}` of a posts listing, oldest first (the server sends newest first). */
    fun posts(json: String): List<MattermostPost> {
        val o = JSONObject(json)
        val byId = o.optJSONObject("posts") ?: return emptyList()
        return (o.optJSONArray("order")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: byId.keys().asSequence().toList())
            .mapNotNull { byId.optJSONObject(it) }.map { post(it) }.sortedBy { it.createAt }
    }

    fun user(json: String): MattermostUser = JSONObject(json).let { MattermostUser(it.optString("id"), it.optString("username"), it.optString("email")) }

    /** `POST /users/ids` answer: user id to username. */
    fun usernames(json: String): Map<String, String> {
        val a = JSONArray(json)
        return (0 until a.length()).map { a.getJSONObject(it) }.associate { it.optString("id") to it.optString("username") }
    }

    /**
     * A websocket frame: `posted` (its `data.post` is a JSON STRING) becomes [MattermostEvent.Posted], `post_edited` (same shape; a poll's votes) [MattermostEvent.Edited]; a channel created, updated or
     * joined becomes [MattermostEvent.ChannelsChanged]; everything else (typing, status, hello, replies) is null.
     */
    fun event(text: String): MattermostEvent? = runCatching {
        val o = JSONObject(text)
        when (o.optString("event")) {
            "posted" -> o.optJSONObject("data")?.optString("post")?.takeIf { it.isNotBlank() }?.let { MattermostEvent.Posted(post(JSONObject(it))) }
            "post_edited" -> o.optJSONObject("data")?.optString("post")?.takeIf { it.isNotBlank() }?.let { MattermostEvent.Edited(post(JSONObject(it))) }
            "channel_created", "channel_updated", "user_added", "channel_converted" -> MattermostEvent.ChannelsChanged
            else -> null
        }
    }.getOrNull()

    /** The websocket address of a server URL: http to ws, https to wss. */
    fun websocketUrl(serverUrl: String): String {
        val base = serverUrl.trim().trimEnd('/')
        val ws = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> base
        }
        return "$ws/api/v4/websocket"
    }
}
