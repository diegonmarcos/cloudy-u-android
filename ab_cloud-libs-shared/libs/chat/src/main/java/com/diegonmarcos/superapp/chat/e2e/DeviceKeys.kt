package com.diegonmarcos.superapp.chat.e2e

import org.json.JSONArray
import org.json.JSONObject

/** #2103 P9 one device's PUBLIC key as members publish it: in their Mattermost user props under [PROP] (no new server). */
data class DeviceKey(val id: String, val pub: String, val createdAt: Long) {
    fun pubBytes(): ByteArray = E2eCrypto.unb64(pub)

    companion object {
        const val PROP = "c3e2e_devices"
        val ID = Regex("^[A-Za-z0-9_-]{8,64}$")

        /** The user props value: a JSON array string `[{id, pub, at}]`; anything malformed is dropped, never an exception. */
        fun parseList(s: String?): List<DeviceKey> = runCatching {
            val a = JSONArray(s ?: return emptyList())
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { DeviceKey(it.optString("id"), it.optString("pub"), it.optLong("at")) }
                .filter { ID.matches(it.id) && runCatching { E2eCrypto.unb64(it.pub).size == 32 }.getOrDefault(false) }
        }.getOrDefault(emptyList())

        fun listJson(keys: List<DeviceKey>): String = JSONArray(keys.map { JSONObject().put("id", it.id).put("pub", it.pub).put("at", it.createdAt) }).toString()
    }
}

/**
 * This device's key material. [current] is the key published now; [retired] are the earlier private keys of this device, kept so history
 * sealed to them still opens after a rotation (they are never published again). [archive] holds content keys this device can use without
 * its wrapped entry: its own sent messages and those a device link re-shared ([ArchivedKey]).
 */
data class Keyring(val deviceId: String, val current: Pair<ByteArray, Long>, val retired: List<ByteArray> = emptyList(), val archive: List<ArchivedKey> = emptyList()) {
    val publicKey: DeviceKey get() = DeviceKey(deviceId, E2eCrypto.b64(X25519.publicOf(current.first)), current.second)
    val privates: List<ByteArray> get() = listOf(current.first) + retired

    fun toJson(): JSONObject = JSONObject().put("v", 1).put("device", deviceId).put("priv", E2eCrypto.b64(current.first)).put("at", current.second)
        .put("retired", JSONArray(retired.map { E2eCrypto.b64(it) }))
        .put("archive", JSONArray(archive.map { it.toJson() }))

    override fun equals(other: Any?): Boolean = other is Keyring && toJson().toString() == other.toJson().toString()
    override fun hashCode(): Int = toJson().toString().hashCode()

    companion object {
        fun parse(s: String): Keyring? = runCatching {
            val o = JSONObject(s)
            val r = o.optJSONArray("retired") ?: JSONArray(); val a = o.optJSONArray("archive") ?: JSONArray()
            Keyring(o.getString("device"), E2eCrypto.unb64(o.getString("priv")) to o.optLong("at"),
                (0 until r.length()).map { E2eCrypto.unb64(r.getString(it)) },
                (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { x -> ArchivedKey.parse(x) } })
        }.getOrNull()

        fun fresh(deviceId: String, now: Long): Keyring = Keyring(deviceId, X25519.newPrivate() to now)
    }
}

/** A content key this device holds directly: the post, its chat, when it was written, the key. */
data class ArchivedKey(val postId: String, val channelId: String, val atMs: Long, val key: String) {
    fun toJson(): JSONObject = JSONObject().put("post", postId).put("channel", channelId).put("at", atMs).put("key", key)
    companion object {
        fun parse(o: JSONObject): ArchivedKey? = ArchivedKey(o.optString("post"), o.optString("channel"), o.optLong("at"), o.optString("key")).takeIf { it.postId.isNotEmpty() && it.key.isNotEmpty() }
    }
}

/**
 * Where this device's [Keyring] lives. The Android store keeps it in the app's no-backup storage, encrypted under an Android Keystore key
 * (it never leaves the device, never reaches the vault or a backup); the JVM tests use [Memory].
 */
interface DeviceKeyStore {
    fun load(): Keyring?
    fun save(k: Keyring)

    class Memory(var value: Keyring? = null) : DeviceKeyStore {
        override fun load(): Keyring? = value
        override fun save(k: Keyring) { value = k }
    }
}

/** Key lifecycle over a [DeviceKeyStore]: created once, rotated on demand, content keys archived (bounded). */
class DeviceKeys(private val store: DeviceKeyStore, private val newDeviceId: () -> String, private val now: () -> Long = { System.currentTimeMillis() }) {
    private val lock = Any()
    /** The keyring in memory after the first read (the store decrypts a file); every change goes through [put]. */
    private var cached: Keyring? = null
    private fun put(k: Keyring): Keyring { store.save(k); cached = k; return k }

    fun ring(): Keyring = synchronized(lock) { cached ?: (store.load() ?: put(Keyring.fresh(newDeviceId(), now()))).also { cached = it } }

    /**
     * A new key pair for this device: the old private key moves to [Keyring.retired] (history sealed to it still opens), only the new public
     * key is published from now on. Members re-read the props, so new messages are sealed to the new key only.
     */
    fun rotate(): Keyring = synchronized(lock) {
        val r = ring()
        put(r.copy(current = X25519.newPrivate() to now(), retired = (listOf(r.current.first) + r.retired).take(MAX_RETIRED)))
    }

    fun remember(keys: List<ArchivedKey>) {
        synchronized(lock) {
            val r = ring()
            val fresh = keys.filter { k -> r.archive.none { it.postId == k.postId && it.key == k.key } }
            if (fresh.isEmpty()) return
            val merged = (r.archive.filter { a -> fresh.none { it.postId == a.postId } } + fresh).sortedBy { it.atMs }.takeLast(MAX_ARCHIVE)
            put(r.copy(archive = merged))
        }
    }

    fun archived(postId: String): ByteArray? = ring().archive.lastOrNull { it.postId == postId }?.let { E2eCrypto.unb64(it.key) }

    /** My published device list after merging [mine] (what my user props hold, other devices of mine included) with this device's current key. */
    fun publishable(mine: List<DeviceKey>): List<DeviceKey> {
        val me = ring().publicKey
        return (mine.filter { it.id != me.id } + me).sortedBy { it.id }
    }

    companion object {
        const val MAX_RETIRED = 8
        const val MAX_ARCHIVE = 5000
    }
}
