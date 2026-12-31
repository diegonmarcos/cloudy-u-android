package com.diegonmarcos.cloudinbox

import kotlin.random.Random
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * #2498 who is who: cross-signing, device and user verification, and the account's secret storage (Matrix's
 * m.secret_storage.v1.aes-hmac-sha2). Signing keys, signatures and the emoji comparison are matrix-sdk-crypto's. The library has
 * no secret storage, so its format is followed here over [MatrixCipher], which is the platform's AES and HMAC and Tink's HKDF.
 */

/** A secret as account data keeps it; every field unpadded base64. */
data class SealedSecret(val iv: String, val ciphertext: String, val mac: String)

/** The ciphertext of a file and what opens it: the key in base64url, the counter block and the ciphertext's SHA-256. */
class SealedFile(val bytes: ByteArray, val key: String, val iv: String, val sha256: String)

/** The two formats Matrix specifies and the crypto library leaves to the client. None on the web. */
interface MatrixCipher {
    fun sealSecret(key: ByteArray, name: String, secret: String, iv: String = ""): SealedSecret

    /** Null when [key] did not seal it, or it was altered. */
    fun openSecret(key: ByteArray, name: String, secret: SealedSecret): String?

    /** The iv and mac a storage key is recognised by. */
    fun keyCheck(key: ByteArray, iv: String = ""): SealedSecret
    fun sealFile(bytes: ByteArray): SealedFile

    /** Null when the ciphertext is not the one announced. */
    fun openFile(bytes: ByteArray, key: String, iv: String, sha256: String): ByteArray?
}

/** The private signing keys this device holds. */
data class SigningState(val master: Boolean, val selfSigning: Boolean, val userSigning: Boolean) {
    val complete: Boolean get() = master && selfSigning && userSigning
}

/** What setting up cross-signing wants sent, in this order. */
class SigningUpload(val deviceKeys: CryptoRequest?, val signingKeys: String, val signatures: CryptoRequest)

enum class VerifyPhase(val label: String) {
    ASKED("asks to verify"),
    WAITING("Waiting for the other device"),
    READY("Starting the comparison"),
    OFFERED("Starting the comparison"),
    COMPARE("Do both screens show these, in this order?"),
    DONE("Verified"),
    CANCELLED("Verification cancelled"),
}

/** One verification in progress; [emoji] are indices into [SAS_EMOJI]. */
data class Verification(
    val flow: String,
    val user: String,
    val phase: VerifyPhase,
    val weStarted: Boolean,
    val emoji: List<Int> = emptyList(),
) {
    val over: Boolean get() = phase == VerifyPhase.DONE || phase == VerifyPhase.CANCELLED
}

/** The library's side of verification and cross-signing. */
interface TrustEngine {
    suspend fun signing(): SigningState
    suspend fun bootstrap(): SigningUpload

    /** The private signing keys by secret name, to be sealed into secret storage. */
    suspend fun signingSecrets(): Map<String, String>
    suspend fun importSigningSecrets(secrets: Map<String, String>)

    /** Signs this device and the account's own identity, once the signing keys are here. */
    suspend fun signOwnDevice(): List<CryptoRequest>

    /** The 32 bytes of a recovery key or, with [salt], of a security phrase; null when [text] is neither. */
    suspend fun keyBytes(text: String, salt: String = "", rounds: Int = 0): ByteArray?

    /** The base64 of a recovery key's bytes, and back: how the backup key is kept in secret storage. */
    suspend fun backupSecret(recoveryKey: String): String?
    suspend fun backupKey(secret: String): String?
    suspend fun isVerified(user: String): Boolean

    /** The m.room.message content that asks [user] to verify in a room. */
    suspend fun roomRequest(user: String): String
    suspend fun roomRequestSent(user: String, room: String, eventId: String)

    /** Asks this account's other devices; null when it has none to ask. */
    suspend fun requestOwn(): CryptoRequest?
    suspend fun roomEvent(room: String, event: String)
    suspend fun verifications(user: String): List<Verification>
    suspend fun accept(v: Verification): List<CryptoRequest>
    suspend fun startComparison(v: Verification): List<CryptoRequest>
    suspend fun acceptComparison(v: Verification): List<CryptoRequest>
    suspend fun confirm(v: Verification): List<CryptoRequest>
    suspend fun cancel(v: Verification): List<CryptoRequest>
}

/** The account's cross-signing as the server and this device have it. */
enum class Signing { UNKNOWN, NONE, ELSEWHERE, HERE }

private const val AES_HMAC = "m.secret_storage.v1.aes-hmac-sha2"
private const val DEFAULT_KEY = "m.secret_storage.default_key"
private const val KEY_PREFIX = "m.secret_storage.key."
internal const val BACKUP_SECRET = "m.megolm_backup.v1"
internal val SIGNING_SECRETS = listOf("m.cross_signing.master", "m.cross_signing.self_signing", "m.cross_signing.user_signing")

/** The key the account's secrets are sealed with: its id and its bytes. */
class StorageKey(val id: String, val bytes: ByteArray)

/** Secret storage in the account data of [user]. [call] is one authorized client-server call under /_matrix/client/v3. */
class SecretStorage(private val cipher: MatrixCipher, private val user: String, private val call: suspend (String, String, String?) -> JsonElement) {
    private fun path(type: String) = "/user/" + encode(user) + "/account_data/" + encode(type)

    private suspend fun read(type: String): JsonElement? = try {
        call("GET", path(type), null)
    } catch (e: ApiError) {
        if (e.code != 404) throw e
        null
    }

    /** The id and description of the default key; null when the account has no secret storage. */
    suspend fun default(): Pair<String, JsonElement>? {
        val id = read(DEFAULT_KEY)?.get("key").str
        if (id.isEmpty()) return null
        val description = read(KEY_PREFIX + id) ?: return null
        return id to description
    }

    /** The default key, opened with the recovery key or security phrase [text]. */
    suspend fun unlock(engine: TrustEngine, text: String): StorageKey {
        val (id, description) = default() ?: throw ApiError(404, "this account has no secret storage")
        if (description["algorithm"].str != AES_HMAC) throw ApiError(-1, "the account's secret storage uses a format this app does not know")
        val phrase = description["passphrase"]
        val candidates = listOfNotNull(
            engine.keyBytes(text.filterNot { it.isWhitespace() }),
            phrase?.let { engine.keyBytes(text, it["salt"].str, it["iterations"].long.toInt()) },
        )
        val mac = description["mac"].str.trimEnd('=')
        val bytes = candidates.firstOrNull { mac.isEmpty() || cipher.keyCheck(it, description["iv"].str).mac == mac }
            ?: throw ApiError(-1, "that key does not open this account's secret storage")
        return StorageKey(id, bytes)
    }

    /** The secret [name]; null when it is not stored under this key. */
    suspend fun secret(key: StorageKey, name: String): String? {
        val sealed = read(name)?.get("encrypted")?.get(key.id) ?: return null
        return cipher.openSecret(key.bytes, name, SealedSecret(sealed["iv"].str, sealed["ciphertext"].str, sealed["mac"].str))
            ?: throw ApiError(-1, "the stored secret $name does not open: it was altered or sealed with another key")
    }

    suspend fun store(key: StorageKey, secrets: Map<String, String>) = secrets.forEach { (name, value) ->
        val sealed = cipher.sealSecret(key.bytes, name, value)
        // The same secret under another key stays readable by whoever holds that one.
        val others = read(name)?.get("encrypted").obj
        val entry = JsonObject(mapOf("iv" to JsonPrimitive(sealed.iv), "ciphertext" to JsonPrimitive(sealed.ciphertext), "mac" to JsonPrimitive(sealed.mac)))
        call("PUT", path(name), json("encrypted" to JsonObject(others + (key.id to entry))))
    }

    /** Makes the account's secret storage, under a new key, and makes it the default. */
    suspend fun create(id: String, bytes: ByteArray): StorageKey {
        val check = cipher.keyCheck(bytes)
        call("PUT", path(KEY_PREFIX + id), json("name" to "Cloud Inbox", "algorithm" to AES_HMAC, "iv" to check.iv, "mac" to check.mac))
        call("PUT", path(DEFAULT_KEY), json("key" to id))
        return StorageKey(id, bytes)
    }
}

/** The 64 emoji of the comparison, in the order of the Matrix specification. */
val SAS_EMOJI: List<String> = (
    "🐶 Dog,🐱 Cat,🦁 Lion,🐎 Horse,🦄 Unicorn,🐷 Pig,🐘 Elephant,🐰 Rabbit,🐼 Panda,🐓 Rooster,🐧 Penguin,🐢 Turtle,🐟 Fish,🐙 Octopus," +
        "🦋 Butterfly,🌷 Flower,🌳 Tree,🌵 Cactus,🍄 Mushroom,🌏 Globe,🌙 Moon,☁️ Cloud,🔥 Fire,🍌 Banana,🍎 Apple,🍓 Strawberry,🌽 Corn," +
        "🍕 Pizza,🎂 Cake,❤️ Heart,😀 Smiley,🤖 Robot,🎩 Hat,👓 Glasses,🔧 Spanner,🎅 Santa,👍 Thumbs Up,☂️ Umbrella,⌛ Hourglass,⏰ Clock," +
        "🎁 Gift,💡 Light Bulb,📕 Book,✏️ Pencil,📎 Paperclip,✂️ Scissors,🔒 Lock,🔑 Key,🔨 Hammer,☎️ Telephone,🏁 Flag,🚂 Train,🚲 Bicycle," +
        "✈️ Aeroplane,🚀 Rocket,🏆 Trophy,⚽ Ball,🎸 Guitar,🎺 Trumpet,🔔 Bell,⚓ Anchor,🎧 Headphones,📁 Folder,📌 Pin"
    ).split(",")

/**
 * What an account does about trust: its cross-signing, the comparison with another device or person, and its secret storage.
 * [verifiers] are the users a verification may be running with.
 */
class MatrixTrust(
    private val crypto: MatrixCrypto,
    private val engine: TrustEngine,
    private val cipher: MatrixCipher?,
    private val me: String,
    private val verifiers: MutableSet<String>,
    private val restore: suspend (String) -> Long,
    private val call: suspend (String, String, String?) -> JsonElement,
    private val raw: suspend (String, String) -> Pair<Int, String>,
    private val post: suspend (String, String, String) -> String,
) {
    private var current: Verification? = null

    private fun storage() = SecretStorage(cipher ?: throw ApiError(-1, "secret storage opens in the Android app"), me, call)

    suspend fun signing(): Signing {
        val published = call("POST", "/keys/query", json("device_keys" to mapOf(me to emptyList<String>())))["master_keys"][me] != null
        if (!published) return Signing.NONE
        crypto.refresh(me)
        return if (engine.signing().complete && engine.isVerified(me)) Signing.HERE else Signing.ELSEWHERE
    }

    /**
     * Makes the account's signing keys, publishes them and keeps them in secret storage with the backup key. An account that has
     * secret storage already is opened with [recoveryKey]; otherwise one is made and its recovery key returned, to be written down.
     */
    suspend fun setUp(recoveryKey: String, password: String, saved: String?): String {
        val storage = storage()
        val held = if (storage.default() == null) {
            null
        } else {
            if (recoveryKey.isBlank()) throw ApiError(-1, "This account has secret storage already: enter its recovery key first.")
            storage.unlock(engine, recoveryKey)
        }
        val upload = engine.bootstrap()
        crypto.perform(listOfNotNull(upload.deviceKeys))
        publish(upload.signingKeys, password)
        crypto.perform(listOf(upload.signatures))
        val backup = saved?.let { engine.backupSecret(it) }
        val secrets = engine.signingSecrets() + listOfNotNull(backup?.let { BACKUP_SECRET to it })
        if (held != null) {
            storage.store(held, secrets)
            return ""
        }
        val made = newKey()
        val key = storage.create("ci" + Random.nextLong().toULong().toString(36), requireNotNull(engine.keyBytes(made)))
        storage.store(key, secrets)
        return made
    }

    private suspend fun newKey(): String = crypto.newRecoveryKey()

    /** The signing keys are published only after the server is satisfied it is the owner asking. */
    private suspend fun publish(keys: String, password: String) {
        val path = "/keys/device_signing/upload"
        var (code, body) = raw(path, keys)
        if (code == 401) {
            val asked = parseJson(body)
            val byPassword = asked["flows"].arr.any { f -> f["stages"].arr.any { it.str == "m.login.password" } }
            if (!byPassword) {
                val page = asked["params"].obj.values.firstOrNull { it["url"].str.isNotEmpty() }?.get("url").str
                throw ApiError(401, "The server asks you to approve this on its account page first. " + page)
            }
            if (password.isEmpty()) throw ApiError(401, PASSWORD_ASKED)
            val auth = mapOf(
                "type" to "m.login.password", "identifier" to mapOf("type" to "m.id.user", "user" to me),
                "password" to password, "session" to asked["session"].str,
            )
            val again = raw(path, json(*(parseJson(keys).obj.map { it.key to it.value } + ("auth" to auth)).toTypedArray()))
            code = again.first
            body = again.second
        }
        if (code !in 200..299) throw ApiError(code, "the server did not take the signing keys (HTTP $code)")
    }

    /** True when the account keeps its secrets in secret storage: its recovery key then opens them all. */
    suspend fun stored(): Boolean = storage().default() != null

    /** Takes the signing keys and the backup key out of secret storage, signs this device, and restores the room keys. */
    suspend fun unlock(text: String): String {
        val storage = storage()
        val key = storage.unlock(engine, text)
        val signing = SIGNING_SECRETS.mapNotNull { name -> storage.secret(key, name)?.let { name to it } }.toMap()
        var said = "This account's secret storage holds no signing keys."
        if (signing.size == SIGNING_SECRETS.size) {
            crypto.refresh(me)
            engine.importSigningSecrets(signing)
            crypto.perform(engine.signOwnDevice())
            said = "This device is now verified by your account."
        }
        val backup = storage.secret(key, BACKUP_SECRET)?.let { engine.backupKey(it) } ?: return said
        return said + " " + restore(backup) + " room keys restored."
    }

    suspend fun verifyOwnDevices() {
        crypto.refresh(me)
        val request = engine.requestOwn() ?: throw ApiError(-1, "No other device of this account can verify: set up cross-signing first.")
        verifiers += me
        crypto.perform(listOf(request))
    }

    /** Asks [user] to compare emoji, in the direct room [room]. */
    suspend fun verifyUser(user: String, room: String) {
        crypto.refresh(user)
        val id = post(room, "m.room.message", engine.roomRequest(user))
        engine.roomRequestSent(user, room, id)
        verifiers += user
    }

    suspend fun verified(user: String): Boolean = engine.isVerified(user)

    /** The verification going on, moved on where nothing is asked of the person; the last one until [dismiss]. */
    suspend fun verification(): Verification? {
        val found = (verifiers + me).flatMap { engine.verifications(it) }
        var now = found.firstOrNull { !it.over } ?: current?.let { c -> found.firstOrNull { it.flow == c.flow } ?: c.copy(phase = VerifyPhase.DONE) }
        if (now != null && now.phase == VerifyPhase.READY && now.weStarted) send(engine.startComparison(now))
        if (now != null && now.phase == VerifyPhase.OFFERED) send(engine.acceptComparison(now))
        current = now
        return now
    }

    suspend fun accept(v: Verification) = send(engine.accept(v))
    suspend fun confirm(v: Verification) = send(engine.confirm(v))
    suspend fun cancel(v: Verification) = send(engine.cancel(v))

    fun dismiss() {
        current?.let { verifiers -= it.user }
        current = null
    }

    /** A request for a room goes as an event of that room (sealed when it is), the others as the library made them. */
    private suspend fun send(requests: List<CryptoRequest>) = requests.forEach {
        if (it.kind == CryptoRequest.Kind.ROOM_MESSAGE) crypto.sentToRoom(it, post(it.room, it.type, it.body)) else crypto.perform(listOf(it))
    }

    companion object {
        const val PASSWORD_ASKED = "The server asks for your password to set up cross-signing."
    }
}
