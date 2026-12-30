package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FleetHttpEngine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement

data class MatrixSession(
    val server: String,
    val userId: String,
    val token: String,
    /** A browser sign-in's refresh token and where it is exchanged; empty for a password session, whose token does not expire. */
    val refresh: String = "",
    val client: String = "",
    val tokenEndpoint: String = "",
    val revokeEndpoint: String = "",
) {
    override fun toString(): String = "MatrixSession($userId)"
}

private const val ARCHIVE_TAG = "com.diegonmarcos.archive"

/** The Matrix client-server API (v3) of one account. End-to-end encryption is not done: an encrypted event says so. */
class Matrix(private val http: FleetHttpEngine, session: MatrixSession, private val renewed: (MatrixSession) -> Unit = {}) {
    var session = session
        private set
    private val renewing = Mutex()

    private class Room(val id: String) {
        val state = LinkedHashMap<String, JsonElement>()
        var timeline: List<JsonElement> = emptyList()
        var unread = 0
        var tags: Set<String> = emptySet()
        var members = 0
        var heroes: List<String> = emptyList()
    }

    private val rooms = LinkedHashMap<String, Room>()
    private var direct: Set<String> = emptySet()
    private var since = ""
    private var txn = 0L

    private fun url(path: String) = session.server.trimEnd('/') + "/_matrix/client/v3" + path
    private fun room(id: String) = "/rooms/" + encode(id)
    private suspend fun get(path: String) = request("GET", path)
    private suspend fun send(method: String, path: String, body: String) = request(method, path, body)

    /** One authorized call; an expired browser sign-in is refreshed once and the call repeated. */
    private suspend fun request(method: String, path: String, body: String? = null): JsonElement {
        val used = session.token
        return try {
            parseJson(http.call(method, url(path), used, body).body)
        } catch (e: ApiError) {
            if (e.code != 401 || session.refresh.isEmpty()) throw e
            renewing.withLock {
                if (session.token == used) {
                    session = matrixRefresh(http, session)
                    renewed(session)
                }
            }
            parseJson(http.call(method, url(path), session.token, body).body)
        }
    }

    /** One sync: the first is the whole account, the next ones what changed since. */
    suspend fun sync() {
        val filter = encode("""{"room":{"timeline":{"limit":20},"state":{"lazy_load_members":true}}}""")
        apply(get("/sync?timeout=0&filter=$filter" + if (since.isEmpty()) "" else "&since=" + encode(since)))
    }

    internal fun apply(sync: JsonElement) {
        since = sync["next_batch"].str
        sync["account_data"]["events"].arr.firstOrNull { it["type"].str == "m.direct" }?.let { d ->
            direct = d["content"].obj.values.flatMap { it.arr }.map { it.str }.toSet()
        }
        sync["rooms"]["leave"].obj.keys.forEach { rooms.remove(it) }
        sync["rooms"]["join"].obj.forEach { (id, data) ->
            val r = rooms.getOrPut(id) { Room(id) }
            val timeline = data["timeline"]["events"].arr
            (data["state"]["events"].arr + timeline.filter { it["state_key"] != null }).forEach {
                r.state[it["type"].str + " " + it["state_key"].str] = it
            }
            r.timeline = (r.timeline + timeline).takeLast(50)
            data["unread_notifications"]["notification_count"]?.let { r.unread = it.long.toInt() }
            data["account_data"]["events"].arr.firstOrNull { it["type"].str == "m.tag" }?.let { r.tags = it["content"]["tags"].obj.keys }
            data["summary"]["m.joined_member_count"]?.let { r.members = it.long.toInt() }
            data["summary"]["m.heroes"]?.let { h -> r.heroes = h.arr.map { it.str } }
        }
    }

    private fun Room.content(type: String) = state["$type "]?.get("content")
    private val Room.isSpace get() = content("m.room.create")["type"].str == "m.space"
    private fun Room.children() = state.values.filter { it["type"].str == "m.space.child" && it["content"].obj.isNotEmpty() }.map { it["state_key"].str }

    /** A bridged room names its network in its bridge state; else its ghost members do. */
    private fun Room.network(known: List<Network>): String {
        val protocol = state.values.firstOrNull { it["type"].str == "m.bridge" || it["type"].str == "uk.half-shot.bridge" }
            ?.get("content")?.get("protocol")?.get("id").str
        val ids = heroes + timeline.map { it["sender"].str }
        return known.firstOrNull { !it.direct && (protocol.startsWith(it.id) || ids.any { u -> u.startsWith("@${it.id}_") || u.startsWith("@${it.bot}:") }) }?.id ?: "matrix"
    }

    private fun localpart(user: String) = user.removePrefix("@").substringBefore(':')

    private fun Room.name() = content("m.room.name")["name"].str.ifEmpty {
        content("m.room.canonical_alias")["alias"].str.ifEmpty {
            heroes.filter { it != session.userId }.joinToString { localpart(it) }.ifEmpty { "Note to self" }
        }
    }

    fun conversations(known: List<Network>): List<Conversation> {
        val spaces = rooms.values.filter { it.isSpace }
        return rooms.values.filter { !it.isSpace }.map { r ->
            val last = r.timeline.lastOrNull { it["type"].str == "m.room.message" || it["type"].str == "m.room.encrypted" }
            Conversation(
                "matrix", r.id, r.name(), r.network(known),
                preview = last?.let { text(it) }.orEmpty(),
                sender = last?.let { localpart(it["sender"].str) }.orEmpty(),
                time = last?.get("origin_server_ts").long,
                unread = r.unread,
                direct = r.id in direct || r.members in 1..2,
                answered = last != null && last["sender"].str == session.userId,
                archived = ARCHIVE_TAG in r.tags,
                workspace = spaces.firstOrNull { r.id in it.children() }?.id.orEmpty(),
            )
        }
    }

    fun spaces(known: List<Network>): List<Workspace> = rooms.values.filter { it.isSpace }.map {
        Workspace("matrix", it.id, it.name(), it.network(known), it.children().size)
    }

    private fun text(e: JsonElement): String = when {
        e["type"].str == "m.room.encrypted" -> "Encrypted message (this app cannot decrypt it)"
        else -> e["content"]["body"].str
    }

    /** The events of one page as messages, oldest first, reactions folded into their target. */
    internal fun messages(events: List<JsonElement>): List<Message> {
        val reactions = events.filter { it["type"].str == "m.reaction" }.groupBy { it["content"]["m.relates_to"]["event_id"].str }
        val byId = events.associateBy { it["event_id"].str }
        return events.filter { (it["type"].str == "m.room.message" || it["type"].str == "m.room.encrypted") && it["content"].obj.isNotEmpty() }.map { e ->
            val content = e["content"]
            val type = content["msgtype"].str
            val reply = content["m.relates_to"]["m.in_reply_to"]["event_id"].str
            Message(
                e["event_id"].str, localpart(e["sender"].str), text(e), e["origin_server_ts"].long, e["sender"].str == session.userId,
                replyTo = byId[reply]?.let { text(it) }.orEmpty(),
                image = if (type == "m.image") media(content["url"].str) else "",
                file = if (type == "m.file" || type == "m.audio" || type == "m.video") content["body"].str else "",
                reactions = reactions[e["event_id"].str].orEmpty().groupingBy { it["content"]["m.relates_to"]["key"].str }.eachCount(),
            )
        }.sortedBy { it.time }
    }

    fun media(mxc: String): String = if (!mxc.startsWith("mxc://")) "" else session.server.trimEnd('/') + "/_matrix/client/v1/media/download/" + mxc.removePrefix("mxc://")

    suspend fun history(roomId: String): List<Message> = messages(get(room(roomId) + "/messages?dir=b&limit=60")["chunk"].arr.reversed())

    suspend fun send(roomId: String, text: String) {
        txn++
        send("PUT", room(roomId) + "/send/m.room.message/ci${since.hashCode()}x${text.hashCode()}x$txn", json("msgtype" to "m.text", "body" to text))
    }

    suspend fun markRead(roomId: String, eventId: String) {
        send("POST", room(roomId) + "/receipt/m.read/" + encode(eventId), "{}")
        rooms[roomId]?.unread = 0
    }

    suspend fun archive(roomId: String, on: Boolean) {
        val path = "/user/" + encode(session.userId) + room(roomId) + "/tags/" + ARCHIVE_TAG
        if (on) send("PUT", path, "{}") else send("DELETE", path, "{}")
        rooms[roomId]?.let { it.tags = if (on) it.tags + ARCHIVE_TAG else it.tags - ARCHIVE_TAG }
    }

    /** The HTTP pusher of this install: ids only, so no message text passes the gateway. [on] false removes it. */
    suspend fun pusher(pushKey: String, gateway: String, on: Boolean) {
        val body = json(
            "app_id" to "com.diegonmarcos.cloudinbox", "pushkey" to pushKey, "kind" to if (on) "http" else null,
            "app_display_name" to "Cloud Inbox", "device_display_name" to "Cloud Inbox", "lang" to "en",
            "data" to mapOf("url" to gateway, "format" to "event_id_only"),
        )
        send("POST", "/pushers/set", body)
    }

    /** The direct room with the bridge's bot (made on first use), with the login command sent to it. */
    suspend fun bridgeLogin(n: Network): String {
        val bot = "@${n.bot}:" + session.userId.substringAfter(':')
        sync()
        val roomId = rooms.values.firstOrNull { r -> r.members <= 2 && r.heroes == listOf(bot) }?.id
            ?: send("POST", "/createRoom", json("invite" to listOf(bot), "is_direct" to true, "preset" to "trusted_private_chat"))["room_id"].str
        send(roomId, n.loginCommand)
        return roomId
    }

    suspend fun createSpace(name: String) {
        send("POST", "/createRoom", json("name" to name, "preset" to "private_chat", "creation_content" to mapOf("type" to "m.space")))
        sync()
    }

    companion object {
        suspend fun login(http: FleetHttpEngine, server: String, user: String, password: String): MatrixSession {
            val body = json(
                "type" to "m.login.password", "identifier" to mapOf("type" to "m.id.user", "user" to user), "password" to password,
                "initial_device_display_name" to "Cloud Inbox",
            )
            val r = parseJson(http.call("POST", server.trimEnd('/') + "/_matrix/client/v3/login", null, body).body)
            return MatrixSession(server, r["user_id"].str, r["access_token"].str)
        }
    }
}
