package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.PickedFile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

data class MattermostSession(val server: String, val userId: String, val token: String) {
    override fun toString(): String = "MattermostSession($userId)"
}

/** The Mattermost REST API (v4) of one account. */
class Mattermost(private val http: FleetHttpEngine, val session: MattermostSession, private val bytes: Transfer = ::transfer) {
    private val users = HashMap<String, String>()
    private var teams: List<Workspace> = emptyList()
    private var channels: List<Conversation> = emptyList()

    private fun url(path: String) = session.server.trimEnd('/') + "/api/v4" + path
    private suspend fun get(path: String) = parseJson(http.call("GET", url(path), session.token).body)
    private suspend fun post(path: String, body: String) = parseJson(http.call("POST", url(path), session.token, body).body)

    private suspend fun names(ids: List<String>) {
        val missing = ids.distinct().filter { it.isNotEmpty() && it !in users }
        if (missing.isEmpty()) return
        post("/users/ids", JsonArray(missing.map { JsonPrimitive(it) }).toString()).arr.forEach { users[it["id"].str] = it["username"].str }
    }

    /** Teams, their channels and the direct and group messages, with the unread count of each. */
    suspend fun sync() {
        val raw = get("/users/me/teams").arr
        val found = LinkedHashMap<String, Conversation>()
        teams = raw.map { t ->
            val team = t["id"].str
            val read = get("/users/me/teams/$team/channels/members").arr.associateBy { it["channel_id"].str }
            val mine = get("/users/me/teams/$team/channels").arr
            val others = mine.filter { it["type"].str == "D" }.map { c -> c["name"].str.split("__").firstOrNull { it != session.userId }.orEmpty() }
            names(others)
            mine.forEach { c ->
                val id = c["id"].str
                val direct = c["type"].str == "D"
                val other = if (direct) c["name"].str.split("__").firstOrNull { it != session.userId } ?: session.userId else ""
                val unread = (c["total_msg_count"].long - read[id]["msg_count"].long).coerceAtLeast(0).toInt()
                found[id] = Conversation(
                    "mattermost", id, if (direct) users[other] ?: "Note to self" else c["display_name"].str, "mattermost",
                    preview = c["header"].str, time = c["last_post_at"].long, unread = unread, direct = direct,
                    workspace = if (c["type"].str == "D" || c["type"].str == "G") "" else team,
                )
            }
            Workspace("mattermost", team, t["display_name"].str, "mattermost", mine.count { it["type"].str != "D" && it["type"].str != "G" })
        }
        channels = found.values.toList()
    }

    fun conversations(): List<Conversation> = channels
    fun workspaces(): List<Workspace> = teams

    /** A Mattermost post list ({order, posts}) as messages, oldest first. */
    internal fun messages(list: JsonElement): List<Message> {
        val posts = list["posts"].obj
        return posts.values.map { p ->
            val files = p["metadata"]["files"].arr
            val image = files.firstOrNull { it["mime_type"].str.startsWith("image/") }
            Message(
                p["id"].str, users[p["user_id"].str] ?: p["user_id"].str, p["message"].str, p["create_at"].long, p["user_id"].str == session.userId,
                replyTo = posts[p["root_id"].str]["message"].str,
                image = image?.let { url("/files/${it["id"].str}/preview") }.orEmpty(),
                file = files.joinToString { it["name"].str },
                reactions = p["metadata"]["reactions"].arr.groupingBy { it["emoji_name"].str }.eachCount(),
                files = files.map { Attachment(it["id"].str, it["name"].str, it["mime_type"].str) },
                myReactions = p["metadata"]["reactions"].arr.filter { it["user_id"].str == session.userId }.map { it["emoji_name"].str }.toSet(),
            )
        }.sortedBy { it.time }
    }

    private suspend fun resolved(list: JsonElement): List<Message> {
        names(list["posts"].obj.values.map { it["user_id"].str })
        return messages(list)
    }

    suspend fun history(channel: String): List<Message> = resolved(get("/channels/$channel/posts?per_page=60"))

    suspend fun thread(post: String): List<Message> = resolved(get("/posts/$post/thread"))

    /** [root] makes it a thread reply. */
    suspend fun send(channel: String, text: String, root: String = "") {
        post("/posts", json("channel_id" to channel, "message" to text, "root_id" to root))
    }

    /** Uploads [file] to the channel, then posts it with [text]. */
    suspend fun sendFile(channel: String, file: PickedFile, text: String, root: String = "") {
        val reply = bytes(url("/files?channel_id=${encode(channel)}&filename=${encode(file.name)}"), session.token, file.bytes, file.mime)
            ?: throw ApiError(-1, "the server did not take ${file.name}")
        val id = parseJson(reply.decodeToString())["file_infos"].arr.firstOrNull()["id"].str
        post("/posts", json("channel_id" to channel, "message" to text, "root_id" to root, "file_ids" to listOf(id)))
    }

    suspend fun download(file: Attachment): PickedFile =
        PickedFile(file.name, file.mime, bytes(url("/files/${encode(file.id)}"), session.token, null, "") ?: throw ApiError(-1, "${file.name} could not be downloaded"))

    suspend fun react(post: String, emoji: String, on: Boolean) {
        if (on) {
            post("/reactions", json("user_id" to session.userId, "post_id" to post, "emoji_name" to emoji))
        } else {
            http.call("DELETE", url("/users/me/posts/${encode(post)}/reactions/${encode(emoji)}"), session.token)
        }
    }

    suspend fun edit(post: String, text: String) {
        http.call("PUT", url("/posts/${encode(post)}/patch"), session.token, json("message" to text))
    }

    suspend fun delete(post: String) {
        http.call("DELETE", url("/posts/${encode(post)}"), session.token)
    }

    /** Files this session's pushes under [deviceId] ("platform:token"); the server posts them to its push proxy. */
    suspend fun registerDevice(deviceId: String) {
        http.call("PUT", url("/users/sessions/device"), session.token, json("device_id" to deviceId))
    }

    suspend fun search(team: String, words: String): List<Message> = resolved(post("/teams/$team/posts/search", json("terms" to words, "is_or_search" to false)))

    suspend fun markRead(channel: String) {
        post("/channels/members/me/view", json("channel_id" to channel))
        channels = channels.map { if (it.id == channel) it.copy(unread = 0) else it }
    }

    companion object {
        /** With a password the session token comes back in the Token header; a personal access token is used as it is. */
        suspend fun login(http: FleetHttpEngine, server: String, user: String, secret: String): MattermostSession {
            val base = server.trimEnd('/') + "/api/v4"
            if (user.isBlank()) {
                val me = parseJson(http.call("GET", "$base/users/me", secret).body)
                return MattermostSession(server, me["id"].str, secret)
            }
            val r = http.call("POST", "$base/users/login", null, json("login_id" to user, "password" to secret))
            val token = r.headers["token"] ?: throw ApiError(r.code, "the server sent no session token; use a personal access token")
            return MattermostSession(server, parseJson(r.body)["id"].str, token)
        }
    }
}

/** What the Mattermost fork does, and how far this app has it. The fork stays installed while anything here is false. */
val MATTERMOST_PARITY: Map<String, Boolean> = linkedMapOf(
    "teams" to true, "channels" to true, "direct and group messages" to true, "read and send messages" to true,
    "threads" to true, "search" to true, "unread counts and mark read" to true, "view images and file names" to true,
    "upload files" to true, "download files" to true, "add reactions" to true, "edit and delete messages" to true,
    "push notifications" to false, "calls" to false,
)
