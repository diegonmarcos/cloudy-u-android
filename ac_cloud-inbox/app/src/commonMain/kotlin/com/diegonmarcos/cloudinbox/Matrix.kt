package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.KvStore
import com.diegonmarcos.fleet.platform.PickedFile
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
    /** The server's device of this session: end-to-end keys belong to it. */
    val device: String = "",
) {
    override fun toString(): String = "MatrixSession($userId)"
}

private const val ARCHIVE_TAG = "com.diegonmarcos.archive"

/** The Matrix client-server API (v3) of one account. Encrypted rooms need [keys]; without one an encrypted event says so. */
class Matrix(
    private val http: FleetHttpEngine,
    session: MatrixSession,
    private val keys: CryptoDoor? = null,
    /** Where the last sync ended, kept across starts so that no device change of another member is missed. */
    private val kept: KvStore? = null,
    /** Told of a renewed session, to keep it. Last, so that a caller may give it as a block. */
    private val renewed: (MatrixSession) -> Unit = {},
) : CallLine {
    var session = session
        private set
    private val renewing = Mutex()
    private var crypto: MatrixCrypto? = null
    private val syncing = Mutex()
    private val opening = Mutex()
    private var caughtUp = false
    /** Where attachments go and come from. */
    internal var bytes: Transfer = ::transfer
    private val verifiers = mutableSetOf<String>()
    private val fed = mutableSetOf<String>()
    private var trustOf: MatrixTrust? = null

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

    /** One authorized call; an expired browser session is refreshed once and the call repeated. */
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
    override suspend fun sync() = syncing.withLock {
        val engine = engine()
        val filter = encode("""{"room":{"timeline":{"limit":20},"state":{"lazy_load_members":true}}}""")
        val got = get("/sync?timeout=0&filter=$filter" + if (since.isEmpty()) "" else "&since=" + encode(since))
        // The keys first: a to-device message is gone from the server once the next sync starts after it.
        engine?.receive(got, missed(got["next_batch"].str))
        verifiers += got["to_device"]["events"].arr.filter { it["type"].str == "m.key.verification.request" }.map { it["sender"].str }
        apply(got)
        if (engine != null) {
            kept?.putString(SYNCED, since)
            // After the rooms are applied: a request the server refuses is shown, and never stops the list from loading.
            engine.send()
            decryptTimelines(engine)
            feedVerification(engine)
            engine.keepBackup()
        }
    }

    /** The encryption of this session, opened once its device is known. */
    private suspend fun engine(): MatrixCrypto? {
        return opening.withLock { crypto ?: openKeys() }
    }

    private suspend fun openKeys(): MatrixCrypto? {
        val door = keys ?: return null
        if (session.device.isEmpty()) {
            val device = get("/account/whoami")["device_id"].str
            if (device.isEmpty()) return null
            session = session.copy(device = device)
            renewed(session)
        }
        return MatrixCrypto(door.open(session.userId, session.device)) { method, path, body -> request(method, path, body) }.also { crypto = it }
    }

    /** Whose devices changed while the app was not running: a first sync does not say. */
    private suspend fun missed(now: String): List<String> {
        if (caughtUp) return emptyList()
        val from = kept?.getString(SYNCED).orEmpty()
        val changed = if (from.isEmpty()) {
            emptyList()
        } else {
            try {
                get("/keys/changes?from=" + encode(from) + "&to=" + encode(now))["changed"].arr.map { it.str }
            } catch (e: ApiError) {
                if (e.code !in 400..499) throw e
                emptyList()
            }
        }
        caughtUp = true
        return changed
    }

    private suspend fun decryptTimelines(engine: MatrixCrypto) = rooms.values.toList().forEach { r ->
        r.timeline = r.timeline.map { engine.decrypt(r.id, it) }
    }

    /** The verification events that arrived in rooms, each given to the library once while they are fresh. */
    private suspend fun feedVerification(crypto: MatrixCrypto) {
        val trust = crypto.trust ?: return
        rooms.values.toList().forEach { r ->
            r.timeline.forEach { e ->
                val request = e["type"].str == "m.room.message" && e["content"]["msgtype"].str == "m.key.verification.request"
                if (!request && !e["type"].str.startsWith("m.key.verification.")) return@forEach
                if (FleetClock.nowMs() - e["origin_server_ts"].long > VERIFY_MS || !fed.add(e["event_id"].str)) return@forEach
                if (request && e["sender"].str != session.userId) verifiers += e["sender"].str
                trust.roomEvent(r.id, e.toString())
            }
        }
    }

    /** Cross-signing, verification and secret storage of this session; null where there is no encryption. */
    suspend fun trust(): MatrixTrust? {
        val crypto = engine() ?: return null
        val engine = crypto.trust ?: return null
        return trustOf ?: MatrixTrust(crypto, engine, keys?.cipher, session.userId, verifiers, ::restoreKeys, ::request, ::raw, ::post)
            .also { trustOf = it }
    }

    /** One call whose refusal is read, not thrown: the server asks more of the person in its body. */
    private suspend fun raw(path: String, body: String): Pair<Int, String> {
        val reply = http.send(FleetRequest(url(path), "POST", session.token, "application/json", body, "application/json", anonymous = true))
        return reply.code to reply.body
    }

    /** The other member of a direct room of two; empty when there is not exactly one. */
    fun partner(roomId: String): String = rooms[roomId]?.heroes?.filter { it != session.userId }?.singleOrNull().orEmpty()

    val encryption: Boolean get() = keys != null
    val deviceId: String get() = session.device
    val backup: Backup get() = crypto?.backup ?: Backup.Unknown

    /** The key of the key backup this device holds. */
    suspend fun backupKey(): String? = engine()?.backupKey()

    /** Takes the room keys of the account's backup with its recovery key; the number taken. */
    suspend fun restoreKeys(key: String): Long {
        val engine = engine() ?: throw ApiError(-1, "encryption is not available here")
        val taken = engine.restore(key)
        syncing.withLock { decryptTimelines(engine) }
        return taken
    }

    /** Ends the session's encryption: its keys leave this device. */
    fun forgetKeys() {
        crypto = null
        trustOf = null
        if (session.device.isNotEmpty()) keys?.forget(session.userId, session.device)
        kept?.remove(SYNCED)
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
        e["type"].str == "m.room.encrypted" ->
            if (keys == null) "Encrypted message (this app cannot decrypt it)" else "Encrypted message (its key is not on this device)"
        else -> e["content"]["body"].str
    }

    /** The events of one page as messages, oldest first, reactions folded into their target. */
    internal fun messages(events: List<JsonElement>): List<Message> {
        val reactions = events.filter { it["type"].str == "m.reaction" }.groupBy { it["content"]["m.relates_to"]["event_id"].str }
        val byId = events.associateBy { it["event_id"].str }
        return events.filter { (it["type"].str == "m.room.message" || it["type"].str == "m.room.encrypted") && it["content"].obj.isNotEmpty() }.map { e ->
            val content = e["content"]
            val type = content["msgtype"].str
            // An encrypted attachment's address is beside the key that opens it.
            val sealed = content["file"]?.toString().orEmpty()
            val mxc = content["file"]?.get("url").str.ifEmpty { content["url"].str }
            val attached = type == "m.image" || type == "m.file" || type == "m.audio" || type == "m.video"
            val reply = content["m.relates_to"]["m.in_reply_to"]["event_id"].str
            Message(
                e["event_id"].str, localpart(e["sender"].str), text(e), e["origin_server_ts"].long, e["sender"].str == session.userId,
                replyTo = byId[reply]?.let { text(it) }.orEmpty(),
                image = if (type == "m.image") media(mxc) else "",
                file = if (attached && type != "m.image") content["body"].str else "",
                files = if (attached && mxc.isNotEmpty()) listOf(Attachment(mxc, content["body"].str, content["info"]["mimetype"].str)) else emptyList(),
                sealed = sealed,
                reactions = reactions[e["event_id"].str].orEmpty().groupingBy { it["content"]["m.relates_to"]["key"].str }.eachCount(),
            )
        }.sortedBy { it.time }
    }

    fun media(mxc: String): String = if (!mxc.startsWith("mxc://")) "" else session.server.trimEnd('/') + "/_matrix/client/v1/media/download/" + mxc.removePrefix("mxc://")

    suspend fun history(roomId: String): List<Message> {
        val events = get(room(roomId) + "/messages?dir=b&limit=60")["chunk"].arr.reversed()
        val engine = engine()
        return messages(if (engine == null) events else events.map { engine.decrypt(roomId, it) })
    }

    /** The room's m.room.encryption content; null for a room in clear. */
    private suspend fun sealing(roomId: String): JsonElement? {
        rooms[roomId]?.let { return it.content("m.room.encryption") }
        return try {
            get(room(roomId) + "/state/m.room.encryption")
        } catch (e: ApiError) {
            if (e.code != 404) throw e
            null
        }
    }

    /** The call events of the direct rooms, as the last sync left them. */
    override fun callEvents(): List<CallEvent> = rooms.values.filter { it.id in direct || it.members == 2 }.flatMap { r ->
        r.timeline.filter { it["type"].str.startsWith("m.call.") }.map { e ->
            val age = e["unsigned"]["age"]?.long ?: (FleetClock.nowMs() - e["origin_server_ts"].long)
            CallEvent(r.id, e["event_id"].str, e["type"].str, e["sender"].str == session.userId, age, e["content"] ?: parseJson("{}"))
        }
    }

    override fun roomName(roomId: String): String = rooms[roomId]?.name().orEmpty()

    suspend fun send(roomId: String, text: String) = sendEvent(roomId, "m.room.message", json("msgtype" to "m.text", "body" to text))

    /** Sends in clear only to a room in clear: an encrypted room gets an encrypted event or nothing. */
    override suspend fun sendEvent(roomId: String, type: String, content: String) {
        post(roomId, type, content)
    }

    /** [sendEvent], with the id the server gave the event. */
    private suspend fun post(roomId: String, type: String, content: String): String {
        txn++
        val id = "ci${since.hashCode()}x${content.hashCode()}x$txn"
        val sealing = sealing(roomId)
        if (sealing == null) return send("PUT", room(roomId) + "/send/$type/$id", content)["event_id"].str
        val engine = engine() ?: throw ApiError(-1, "this room is end-to-end encrypted: send from the Android app")
        val listed = get(room(roomId) + "/members")["chunk"].arr
            .filter { it["content"]["membership"].str.let { m -> m == "join" || m == "invite" } }
        val members = listed.map { it["state_key"].str }
        val sealed = engine.encrypt(
            roomId, members,
            sealing["rotation_period_ms"].long, sealing["rotation_period_msgs"].long,
            rooms[roomId]?.content("m.room.history_visibility")?.get("history_visibility").str,
            type, content,
        )
        return send("PUT", room(roomId) + "/send/m.room.encrypted/$id", sealed)["event_id"].str
    }

    /** Uploads [file] and posts it; in an encrypted room the server gets the ciphertext and never the name. */
    suspend fun sendFile(roomId: String, file: PickedFile) {
        val sealed = if (sealing(roomId) == null) {
            null
        } else {
            (keys?.cipher ?: throw ApiError(-1, "this room is end-to-end encrypted: send from the Android app")).sealFile(file.bytes)
        }
        val base = session.server.trimEnd('/') + "/_matrix/media/v3/upload"
        val reply = if (sealed == null) {
            bytes(base + "?filename=" + encode(file.name), session.token, file.bytes, file.mime)
        } else {
            bytes(base, session.token, sealed.bytes, "application/octet-stream")
        } ?: throw ApiError(-1, "the server did not take ${file.name}")
        val uri = parseJson(reply.decodeToString())["content_uri"].str.ifEmpty { throw ApiError(-1, "the server did not take ${file.name}") }
        val kind = listOf("image", "audio", "video").firstOrNull { file.mime.startsWith("$it/") } ?: "file"
        val address: Pair<String, Any?> = if (sealed == null) {
            "url" to uri
        } else {
            "file" to mapOf(
                "v" to "v2", "url" to uri, "iv" to sealed.iv, "hashes" to mapOf("sha256" to sealed.sha256),
                "key" to mapOf("kty" to "oct", "alg" to "A256CTR", "ext" to true, "k" to sealed.key, "key_ops" to listOf("encrypt", "decrypt")),
            )
        }
        val info = mapOf("mimetype" to file.mime, "size" to file.bytes.size)
        sendEvent(roomId, "m.room.message", json("msgtype" to "m.$kind", "body" to file.name, "info" to info, address))
    }

    /** The bytes of a message's attachment, opened when it was sealed. */
    suspend fun attachment(file: Attachment, sealed: String): PickedFile {
        val got = bytes(media(file.id), session.token, null, "") ?: throw ApiError(-1, "${file.name} could not be downloaded")
        if (sealed.isEmpty()) return PickedFile(file.name, file.mime, got)
        val info = parseJson(sealed)
        val cipher = keys?.cipher ?: throw ApiError(-1, "an encrypted file opens in the Android app")
        if (info["v"].str != "v2" || info["key"]["alg"].str != "A256CTR") {
            throw ApiError(-1, "${file.name} is encrypted in a way this app does not know: it was not opened")
        }
        val clear = cipher.openFile(got, info["key"]["k"].str, info["iv"].str, info["hashes"]["sha256"].str)
            ?: throw ApiError(-1, "${file.name} is not the file that was sent: it was not opened")
        return PickedFile(file.name, file.mime, clear)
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
        private const val SYNCED = "synced"
        private const val VERIFY_MS = 600_000L

        suspend fun login(http: FleetHttpEngine, server: String, user: String, password: String): MatrixSession {
            val body = json(
                "type" to "m.login.password", "identifier" to mapOf("type" to "m.id.user", "user" to user), "password" to password,
                "initial_device_display_name" to "Cloud Inbox",
            )
            val r = parseJson(http.call("POST", server.trimEnd('/') + "/_matrix/client/v3/login", null, body).body)
            return MatrixSession(server, r["user_id"].str, r["access_token"].str, device = r["device_id"].str)
        }
    }
}
