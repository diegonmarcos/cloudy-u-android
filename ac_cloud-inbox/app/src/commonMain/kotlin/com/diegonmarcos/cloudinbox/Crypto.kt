package com.diegonmarcos.cloudinbox

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * #2498 end-to-end encryption. Every cryptographic step (device keys, Olm, Megolm, the key backup's encryption) is done by
 * matrix-sdk-crypto behind [CryptoEngine]; this file only carries what the library asks for to the homeserver and back.
 */

/** One request the library wants sent. [body] is the JSON it built; the other fields address it. */
data class CryptoRequest(
    val id: String,
    val kind: Kind,
    val body: String = "",
    val type: String = "",
    val room: String = "",
    val version: String = "",
    val users: List<String> = emptyList(),
) {
    enum class Kind { KEYS_UPLOAD, KEYS_QUERY, KEYS_CLAIM, TO_DEVICE, SIGNATURE_UPLOAD, KEYS_BACKUP, ROOM_MESSAGE }

    override fun toString(): String = "CryptoRequest($kind)"
}

/** The recovery key of a key backup and the version it opens. */
data class RecoveryKey(val key: String, val version: String = "") {
    override fun toString(): String = "RecoveryKey($version)"
}

/** The library's side: one device of one account, its keys kept in its own encrypted store. */
interface CryptoEngine {
    suspend fun receive(toDevice: String, changed: List<String>, left: List<String>, keyCounts: Map<String, Int>, fallbackKeys: List<String>?, nextBatch: String)
    suspend fun requests(): List<CryptoRequest>
    suspend fun sent(request: CryptoRequest, response: String)
    suspend fun track(users: List<String>)
    suspend fun missingSessions(users: List<String>): CryptoRequest?
    suspend fun shareRoomKey(room: String, users: List<String>, rotationMs: Long, rotationMessages: Long, history: String): List<CryptoRequest>
    suspend fun encrypt(room: String, type: String, content: String): String

    /** The clear {type, content} of an encrypted event; null while its key is not here. */
    suspend fun decrypt(room: String, event: String): String?

    /** The backup key this device holds, with its version. */
    suspend fun savedBackup(): RecoveryKey?
    suspend fun newRecoveryKey(): String

    /** The public half of [key]; null when it is not a recovery key. */
    suspend fun publicKey(key: String): String?

    /** This device's signatures over [message], as the JSON object a server keeps beside it. */
    suspend fun sign(message: String): String
    suspend fun enableBackup(key: RecoveryKey)
    suspend fun disableBackup()
    suspend fun backupRequest(): CryptoRequest?

    /** Room keys backed up, and held. */
    suspend fun keyCounts(): Pair<Long, Long>
    suspend fun openBackup(key: String, ephemeral: String, mac: String, ciphertext: String): String?
    suspend fun importBackup(keys: String, version: String): Long

    /** Verification and cross-signing; null where there is none. */
    val trust: TrustEngine? get() = null
}

/** Opens the engine of one device, and forgets its store. None on the web. */
interface CryptoDoor {
    fun open(userId: String, deviceId: String): CryptoEngine
    fun forget(userId: String, deviceId: String)

    /** The secret-storage and attachment formats; null where there are none. */
    val cipher: MatrixCipher? get() = null
}

/** What the key backup is doing. */
sealed class Backup {
    object Unknown : Backup()
    data class On(val backedUp: Long, val total: Long) : Backup()

    /** The server holds a backup this device has no key for: its recovery key opens it. */
    object Locked : Backup()
}

private const val BACKUP_ALGORITHM = "m.megolm_backup.v1.curve25519-aes-sha2"
private const val BATCHES = 20

/** The library's requests and the homeserver: [call] is one authorized client-server call under /_matrix/client/v3. */
class MatrixCrypto(private val engine: CryptoEngine, private val call: suspend (String, String, String?) -> JsonElement) {
    private val turn = Mutex()
    private var backupKnown = false
    var backup: Backup = Backup.Unknown
        private set
    private var version = ""
    private var counts: Map<String, Int> = emptyMap()
    private var fallbacks: List<String>? = null
    private var batch = ""

    val trust: TrustEngine? get() = engine.trust

    /** The key part of one sync: to-device messages (room keys), device changes and how many one-time keys the server holds. */
    suspend fun receive(sync: JsonElement, alsoChanged: List<String> = emptyList()) = turn.withLock {
        val lists = sync["device_lists"]
        counts = sync["device_one_time_keys_count"].obj.mapValues { it.value.long.toInt() }
        fallbacks = sync["device_unused_fallback_key_types"]?.arr?.map { it.str }
        batch = sync["next_batch"].str
        engine.receive(
            sync["to_device"]?.toString() ?: """{"events":[]}""",
            (lists["changed"].arr.map { it.str } + alsoChanged).distinct(),
            lists["left"].arr.map { it.str },
            counts,
            fallbacks,
            batch,
        )
    }

    /** Asks the server again for [user]'s devices and identity, and takes the answer. */
    suspend fun refresh(user: String) = turn.withLock {
        engine.track(listOf(user))
        engine.receive("""{"events":[]}""", listOf(user), emptyList(), counts, fallbacks, batch)
        flush()
    }

    suspend fun perform(requests: List<CryptoRequest>) = turn.withLock { requests.forEach { perform(it) } }

    /** A request the client posted itself, as an event of a room. */
    suspend fun sentToRoom(request: CryptoRequest, eventId: String) = turn.withLock { engine.sent(request, json("event_id" to eventId)) }

    suspend fun newRecoveryKey(): String = engine.newRecoveryKey()

    suspend fun publicKey(key: String): String? = engine.publicKey(key)

    /** Sends what the library is waiting to send: device and one-time keys, key queries, to-device messages. */
    suspend fun send() = turn.withLock { flush() }

    private suspend fun flush() = engine.requests().forEach { perform(it) }

    private suspend fun perform(r: CryptoRequest) {
        val reply = when (r.kind) {
            CryptoRequest.Kind.KEYS_UPLOAD -> call("POST", "/keys/upload", r.body)
            CryptoRequest.Kind.KEYS_QUERY -> call("POST", "/keys/query", json("device_keys" to r.users.associateWith { emptyList<String>() }))
            CryptoRequest.Kind.KEYS_CLAIM -> call("POST", "/keys/claim", json("one_time_keys" to parseJson(r.body)))
            CryptoRequest.Kind.TO_DEVICE -> call("PUT", "/sendToDevice/${encode(r.type)}/${encode(r.id)}", json("messages" to parseJson(r.body)))
            CryptoRequest.Kind.SIGNATURE_UPLOAD -> call("POST", "/keys/signatures/upload", r.body)
            CryptoRequest.Kind.KEYS_BACKUP -> call("PUT", "/room_keys/keys?version=" + encode(r.version), json("rooms" to parseJson(r.body)))
            CryptoRequest.Kind.ROOM_MESSAGE -> call("PUT", "/rooms/${encode(r.room)}/send/${encode(r.type)}/${encode(r.id)}", r.body)
        }
        engine.sent(r, reply.toString())
    }

    /** [content] as an m.room.encrypted content, after every device of [members] has this room's key. */
    suspend fun encrypt(room: String, members: List<String>, rotationMs: Long, rotationMessages: Long, history: String, type: String, content: String): String =
        turn.withLock {
            engine.track(members)
            flush()
            engine.missingSessions(members)?.let { perform(it) }
            engine.shareRoomKey(room, members, rotationMs, rotationMessages, history).forEach { perform(it) }
            engine.encrypt(room, type, content)
        }

    /** [event] with the clear type and content, or as it came while its key is not here. */
    suspend fun decrypt(room: String, event: JsonElement): JsonElement {
        if (event["type"].str != "m.room.encrypted" || event["content"].obj.isEmpty()) return event
        val clear = parseJson(engine.decrypt(room, event.toString()) ?: return event)
        val type = clear["type"] ?: return event
        return JsonObject(event.obj + ("type" to type) + ("content" to (clear["content"] ?: JsonObject(emptyMap()))) + ("decrypted" to JsonPrimitive(true)))
    }

    private suspend fun serverBackup(): JsonElement? = try {
        call("GET", "/room_keys/version", null)
    } catch (e: ApiError) {
        if (e.code != 404) throw e
        null
    }

    /** Keeps the fleet copy of the room keys: opens the backup this device holds, makes one when the account has none, uploads new keys. */
    suspend fun keepBackup() = turn.withLock {
        if (!backupKnown) {
            val server = serverBackup()
            val saved = engine.savedBackup()
            val current = server?.get("version").str
            when {
                saved != null && saved.version == current -> {
                    engine.enableBackup(saved)
                    version = saved.version
                    backup = Backup.On(0, 0)
                }
                server == null -> create()
                else -> {
                    engine.disableBackup()
                    backup = Backup.Locked
                }
            }
            backupKnown = true
        }
        if (backup !is Backup.On) return@withLock
        try {
            var batches = 0
            while (batches++ < BATCHES) perform(engine.backupRequest() ?: break)
        } catch (e: ApiError) {
            // The server's backup was replaced or deleted: look again at the next sync.
            backupKnown = false
            throw e
        }
        val (done, total) = engine.keyCounts()
        backup = Backup.On(done, total)
    }

    private suspend fun create() {
        val key = engine.newRecoveryKey()
        val public = requireNotNull(engine.publicKey(key))
        val signatures = engine.sign(json("public_key" to public))
        val made = call(
            "POST", "/room_keys/version",
            json("algorithm" to BACKUP_ALGORITHM, "auth_data" to mapOf("public_key" to public, "signatures" to parseJson(signatures))),
        )
        version = made["version"].str
        engine.enableBackup(RecoveryKey(key, version))
        backup = Backup.On(0, 0)
    }

    /** The key of the key backup this device holds; null without one. */
    suspend fun backupKey(): String? = turn.withLock { engine.savedBackup()?.key }

    /** Opens the server's backup with [key], takes every room key in it and backs up to it from now on. The number taken. */
    suspend fun restore(key: String): Long = turn.withLock {
        val server = serverBackup() ?: throw ApiError(404, "this account has no key backup")
        val clean = key.filterNot { it.isWhitespace() }
        val public = engine.publicKey(clean) ?: throw ApiError(-1, "that is not a recovery key")
        if (server["algorithm"].str != BACKUP_ALGORITHM || server["auth_data"]["public_key"].str != public) {
            throw ApiError(-1, "that recovery key does not open this account's backup")
        }
        val found = server["version"].str
        val keys = mutableListOf<JsonElement>()
        call("GET", "/room_keys/keys?version=" + encode(found), null)["rooms"].obj.forEach { (room, held) ->
            held["sessions"].obj.forEach { (session, entry) ->
                val data = entry["session_data"]
                engine.openBackup(clean, data["ephemeral"].str, data["mac"].str, data["ciphertext"].str)?.let {
                    keys += JsonObject(parseJson(it).obj + ("room_id" to JsonPrimitive(room)) + ("session_id" to JsonPrimitive(session)))
                }
            }
        }
        val taken = engine.importBackup(kotlinx.serialization.json.JsonArray(keys).toString(), found)
        engine.enableBackup(RecoveryKey(clean, found))
        version = found
        backup = Backup.On(0, 0)
        backupKnown = true
        taken
    }
}
