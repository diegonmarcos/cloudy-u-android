package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FleetHttpEngine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

data class MattermostSession(val server: String, val userId: String, val token: String) {
    override fun toString(): String = "MattermostSession($userId)"
}

/** The Mattermost REST API (v4) of one account. */
class Mattermost(private val http: FleetHttpEngine, val session: MattermostSession) {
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
    "upload files" to false, "download files" to false, "add reactions" to false, "edit and delete messages" to false,
    "push notifications" to false, "calls" to false,
)
