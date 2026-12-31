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

    /** True only when [iv] and [mac] are whole and are [key]'s check; compared in constant time. */
    fun opens(key: ByteArray, iv: String, mac: String): Boolean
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
enum class Signing {
    UNKNOWN, NONE,

    /** Published, and this device holds the private keys, but secret storage does not hold them: a setup to finish. */
    UNSTORED, ELSEWHERE, HERE,
}

private const val AES_HMAC = "m.secret_storage.v1.aes-hmac-sha2"
private const val DEFAULT_KEY = "m.secret_storage.default_key"
private const val KEY_PREFIX = "m.secret_storage.key."
private const val PBKDF2 = "m.pbkdf2"
private const val KEY_BITS = 256L
/** Twenty times what clients write (500 000): a description asking for more would hold the phone for minutes. */
internal const val MAX_ROUNDS = 10_000_000L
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

    /** True when the default key keeps every one of [names]. */
    suspend fun holds(names: List<String>): Boolean {
        val id = default()?.first ?: return false
        return names.all { read(it)?.get("encrypted")?.get(id) != null }
    }

    /** The default key, opened with the recovery key or security phrase [text]. */
    suspend fun unlock(engine: TrustEngine, text: String): StorageKey {
        val (id, description) = default() ?: throw ApiError(404, "this account has no secret storage")
        if (description["algorithm"].str != AES_HMAC) throw ApiError(-1, "the account's secret storage uses a format this app does not know")
        val iv = description["iv"].str
        val mac = description["mac"].str
        // The specification lets a description leave its check out; any text would then pass as the key, so it is not opened.
        if (iv.isEmpty() || mac.isEmpty()) throw ApiError(-1, "the account's secret storage has no check for its key: it is not opened")
        val bytes = engine.keyBytes(text.filterNot { it.isWhitespace() })?.takeIf { cipher.opens(it, iv, mac) }
            ?: description["passphrase"]?.let { derived(engine, text, it) }?.takeIf { cipher.opens(it, iv, mac) }
            ?: throw ApiError(-1, "that key does not open this account's secret storage")
        return StorageKey(id, bytes)
    }

    /** The key [phrase] describes for the security phrase [text], within what this app is willing to compute. */
    private suspend fun derived(engine: TrustEngine, text: String, phrase: JsonElement): ByteArray? {
        val rounds = phrase["iterations"].long
        val bits = phrase["bits"]?.long ?: KEY_BITS
        val salt = phrase["salt"].str
        if (phrase["algorithm"].str != PBKDF2 || bits != KEY_BITS || salt.isEmpty() || rounds !in 1..MAX_ROUNDS) {
            throw ApiError(-1, "the account's security phrase is described in a way this app does not accept")
        }
        return engine.keyBytes(text, salt, rounds.toInt())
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
        put(name, others + (key.id to entry))
    }

    private suspend fun put(name: String, encrypted: Map<String, JsonElement>) {
        call("PUT", path(name), json("encrypted" to JsonObject(encrypted)))
    }

    /**
     * Makes secret storage under a new key holding [secrets], and only then makes it the default: a failure on the way leaves the
     * account as it was. The key it replaces stops opening the secrets written here; any other stays as it is under the old one.
     */
    suspend fun create(id: String, bytes: ByteArray, secrets: Map<String, String>): StorageKey {
        val replaced = default()?.first
        val check = cipher.keyCheck(bytes)
        call("PUT", path(KEY_PREFIX + id), json("name" to "Cloud Inbox", "algorithm" to AES_HMAC, "iv" to check.iv, "mac" to check.mac))
        val key = StorageKey(id, bytes)
        store(key, secrets)
        call("PUT", path(DEFAULT_KEY), json("key" to id))
        if (replaced != null) {
            secrets.keys.forEach { name -> put(name, read(name)?.get("encrypted").obj - replaced) }
        }
        return key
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

    private suspend fun published(): Boolean =
        call("POST", "/keys/query", json("device_keys" to mapOf(me to emptyList<String>())))["master_keys"][me] != null

    /** True when this device holds the private half of the published signing keys. */
    private suspend fun held(): Boolean {
        crypto.refresh(me)
        return engine.signing().complete
    }

    suspend fun signing(): Signing {
        if (!published()) return Signing.NONE
        val held = held()
        if (held && cipher != null && !storage().holds(SIGNING_SECRETS)) return Signing.UNSTORED
        return if (held && engine.isVerified(me)) Signing.HERE else Signing.ELSEWHERE
    }

    /** A new recovery key, to be written down before [setUp] is given it: nothing of it is on the server yet. */
    suspend fun newKey(): String = crypto.newRecoveryKey()

    /**
     * Makes and publishes the account's signing keys, or takes the published ones this device holds, and keeps them in secret
     * storage with the backup key [saved]. An account that has secret storage already is opened with [recoveryKey]; one without,
     * or with [replace], gets a new secret storage under [recoveryKey] (a [newKey]). Run again after a failure, it finishes.
     * What it left out, else "".
     */
    suspend fun setUp(recoveryKey: String, saved: String?, replace: Boolean = false): String {
        val storage = storage()
        if (recoveryKey.isBlank()) throw ApiError(-1, "Enter the recovery key first.")
        val held = if (replace || storage.default() == null) null else storage.unlock(engine, recoveryKey)
        val bytes = held?.bytes ?: engine.keyBytes(recoveryKey.filterNot { it.isWhitespace() })
            ?: throw ApiError(-1, "That is not a recovery key.")
        if (published()) {
            if (!held()) throw ApiError(-1, "This account's signing keys are not on this device: verify with another device first.")
            crypto.perform(engine.signOwnDevice())
        } else {
            val upload = engine.bootstrap()
            crypto.perform(listOfNotNull(upload.deviceKeys))
            publish(upload.signingKeys)
            crypto.perform(listOf(upload.signatures))
        }
        val (backup, left) = backupToStore(saved)
        val secrets = engine.signingSecrets() + listOfNotNull(backup?.let { BACKUP_SECRET to it })
        if (held != null) storage.store(held, secrets) else storage.create("ci" + Random.nextLong().toULong().toString(36), bytes, secrets)
        return left
    }

    /** [saved] as secret storage keeps it, only when it is the key of the server's backup; else null and why. */
    private suspend fun backupToStore(saved: String?): Pair<String?, String> {
        val server = try {
            call("GET", "/room_keys/version", null)
        } catch (e: ApiError) {
            if (e.code != 404) throw e
            return null to ""
        }
        if (saved == null) return null to "The key backup's key is not on this device, so it was not stored."
        if (crypto.publicKey(saved) != server["auth_data"]["public_key"].str) {
            return null to "This device's backup key is not the server backup's, so it was not stored."
        }
        return engine.backupSecret(saved) to ""
    }

    /**
     * The fleet's server takes an account's first signing keys from its signed-in session. One that asks for more is refused
     * here: this app never asks for a password (#1693, a sign-in is Cloud Me's).
     */
    private suspend fun publish(keys: String) {
        val (code, body) = raw("/keys/device_signing/upload", keys)
        if (code == 401) {
            val page = parseJson(body)["params"].obj.values.firstOrNull { it["url"].str.isNotEmpty() }?.get("url").str
            throw ApiError(401, "$SIGN_IN_ASKED $page".trim())
        }
        if (code !in 200..299) throw ApiError(code, "the server did not take the signing keys (HTTP $code)")
    }

    /** True when the account keeps its secrets in secret storage: its recovery key then opens them all. */
    suspend fun stored(): Boolean = storage().default() != null

    /**
     * Takes the signing keys and the backup key out of secret storage, signs this device, and restores the room keys. A backup
     * key typed in place of the recovery key restores the room keys alone.
     */
    suspend fun unlock(text: String): String {
        val storage = storage()
        val key = try {
            storage.unlock(engine, text)
        } catch (refused: ApiError) {
            val taken = try {
                restore(text)
            } catch (_: ApiError) {
                throw refused
            }
            return "That is the key backup's key, not the account's recovery key: $taken room keys restored, this device is not verified."
        }
        val signing = SIGNING_SECRETS.mapNotNull { name -> storage.secret(key, name)?.let { name to it } }.toMap()
        var said = "This account's secret storage holds no signing keys."
        if (signing.size == SIGNING_SECRETS.size) {
            crypto.refresh(me)
            engine.importSigningSecrets(signing)
            crypto.perform(engine.signOwnDevice())
            said = "This device is now verified by your account."
        }
        return said + " " + restored(storage, key)
    }

    private suspend fun restored(storage: SecretStorage, key: StorageKey): String = try {
        val secret = storage.secret(key, BACKUP_SECRET)
        val backup = secret?.let { engine.backupKey(it) }
        when {
            secret == null -> "Room keys were not restored: secret storage holds no backup key."
            backup == null -> "Room keys were not restored: what secret storage holds is not a backup key."
            else -> restore(backup).toString() + " room keys restored."
        }
    } catch (e: ApiError) {
        "Room keys were not restored: " + e.message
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
        const val SIGN_IN_ASKED = "The server asks you to sign in again before it takes new signing keys. " +
            "Set up cross-signing in the app you signed in with, then enter its recovery key here."
    }
}
