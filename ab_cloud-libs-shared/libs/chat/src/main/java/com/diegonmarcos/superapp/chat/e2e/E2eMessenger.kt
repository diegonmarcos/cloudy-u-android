package com.diegonmarcos.superapp.chat.e2e

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** #2103 P9 what the messenger needs to know about a chat: its Mattermost type and its members with their published device keys. */
interface E2eDirectory {
    fun channelType(channelId: String): String
    fun members(channelId: String): List<Member>
}

/** #2103 P9 the per-chat switch (OFF by default). Local to this device: each device of the person sets it for its own sends. */
interface E2eOptIn {
    fun isOn(channelId: String): Boolean
    fun set(channelId: String, on: Boolean)

    class Memory : E2eOptIn {
        private val on = HashSet<String>()
        override fun isOn(channelId: String) = synchronized(on) { channelId in on }
        override fun set(channelId: String, on: Boolean) { synchronized(this.on) { if (on) this.on += channelId else this.on -= channelId } }
    }

    /** The switch in the app's private storage (no secret in it). */
    class Prefs(ctx: Context) : E2eOptIn {
        private val p = ctx.applicationContext.getSharedPreferences("c3e2e_optin", Context.MODE_PRIVATE)
        override fun isOn(channelId: String) = p.getBoolean(channelId, false)
        override fun set(channelId: String, on: Boolean) { p.edit().putBoolean(channelId, on).apply() }
    }
}

/**
 * #2103 P9 THE ENCRYPTION AS THE CHAT USES IT, pure over [DeviceKeys], [E2eDirectory] and [E2eOptIn] (the JVM tests drive it with fakes):
 * a send in an encrypted chat becomes [Envelope.PLACEHOLDER] plus the envelope; a received envelope is opened with this device's key (or a
 * content key a device link re-shared); one that cannot be opened is shown as [CANNOT], NEVER as its ciphertext and never as plaintext.
 * The C3 Bot feed never comes here ([isFeed] keeps a feed chat readable even if asked).
 */
class E2eMessenger(
    val keys: DeviceKeys, private val dir: E2eDirectory, private val optIn: E2eOptIn,
    private val isFeed: (String) -> Boolean = { false }, private val now: () -> Long = { System.currentTimeMillis() },
) {
    data class Outgoing(val message: String, val envelope: JSONObject?, val contentKey: ByteArray?)
    data class Incoming(val text: String, val files: List<SealedFile>, val encrypted: Boolean, val failed: Boolean)

    fun decision(channelId: String): Decision = runCatching {
        ChannelPolicy.decide(dir.channelType(channelId), dir.members(channelId), optIn.isOn(channelId), isFeed(channelId))
    }.getOrElse { Decision(false, false, "The members of this chat could not be read: it stays as it is") }

    /** Switches the chat on (only where the policy allows it) or off; returns the decision now in force. */
    fun set(channelId: String, on: Boolean): Decision {
        if (on && !ChannelPolicy.decide(dir.channelType(channelId), dir.members(channelId), true, isFeed(channelId)).available) return decision(channelId)
        optIn.set(channelId, on)
        return decision(channelId)
    }

    fun safetyNumber(channelId: String): String = SafetyNumber.of(dir.members(channelId))

    /**
     * A message to send: sealed to every device of every member when the chat is encrypted, else the plain text. FAILS CLOSED: a chat
     * switched on is never sent in plain text, not when its members cannot be read and not when the policy no longer allows it (a bot
     * joined, a person has no key): the send is refused with the reason ([Refused]).
     */
    fun outgoing(channelId: String, text: String, files: List<SealedFile> = emptyList()): Outgoing {
        val on = optIn.isOn(channelId) && !isFeed(channelId)
        val d = runCatching { ChannelPolicy.decide(dir.channelType(channelId), dir.members(channelId), on, isFeed(channelId)) }
            .getOrElse { if (on) throw Refused("The members of this encrypted chat could not be read, so the message was not sent (never in plain text)") else return Outgoing(text, null, null) }
        if (on && !d.encrypted) throw Refused("This chat is set to end-to-end encryption but cannot be encrypted now: ${d.reason}. The message was not sent in plain text")
        if (!d.encrypted) return Outgoing(text, null, null)
        val recipients = LinkedHashMap<String, ByteArray>()
        for (m in dir.members(channelId)) for (k in m.devices) recipients[k.id] = k.pubBytes()
        val me = keys.ring().publicKey; recipients[me.id] = me.pubBytes()   // this device reads its own message back
        val (env, key) = Envelope.seal(channelId, Body(text, files), recipients)
        return Outgoing(Envelope.PLACEHOLDER, JSONObject().put(Envelope.PROP, env.toJson()), key)
    }

    /** After the server took the post: its content key joins the archive (a later device link can re-share it). */
    fun sent(postId: String, channelId: String, atMs: Long, key: ByteArray?) {
        if (key != null && postId.isNotEmpty()) keys.remember(listOf(ArchivedKey(postId, channelId, atMs, E2eCrypto.b64(key))))
    }

    /** A received post: [props] are its Mattermost props (null = none). */
    fun incoming(channelId: String, postId: String, atMs: Long, message: String, props: JSONObject?): Incoming {
        val raw = props?.optJSONObject(Envelope.PROP) ?: return Incoming(message, emptyList(), false, false)
        if (isFeed(channelId)) return Incoming(message, emptyList(), false, false)
        val env = Envelope.parse(raw) ?: return Incoming(CANNOT, emptyList(), true, true)
        val ring = keys.ring()
        val body = runCatching { Envelope.open(env, channelId, ring.deviceId, ring.privates) }.getOrNull()?.let { (b, k) -> sent(postId, channelId, atMs, k); b }
            ?: keys.archived(postId)?.let { k -> runCatching { Envelope.openWith(env, channelId, k) }.getOrNull() }
            ?: return Incoming(CANNOT, emptyList(), true, true)
        return Incoming(body.text, body.files, true, false)
    }

    /** A file for an encrypted chat: the ciphertext to upload and the [SealedFile] (its key) that rides inside the message body. */
    fun sealFile(bytes: ByteArray, name: String, mime: String): Pair<ByteArray, (String) -> SealedFile> {
        val k = FileCrypt.newKey()
        return FileCrypt.encrypt(bytes, k) to { id: String -> SealedFile(id, E2eCrypto.b64(k), name, mime, bytes.size.toLong()) }
    }

    fun openFile(sealed: ByteArray, f: SealedFile): ByteArray = FileCrypt.decrypt(sealed, E2eCrypto.unb64(f.key))

    /** The device list to publish in my user props (this device's current key merged into what is already there). */
    fun publishable(existing: String?): String = DeviceKey.listJson(keys.publishable(DeviceKey.parseList(existing)))

    fun linkOffer(): String = DeviceLink.offer(keys.ring().publicKey)

    /** The re-share bundle for a scanned offer (null for a bad code); the person compares safety numbers before sending it. */
    fun reshare(offer: String, days: Int = DeviceLink.DEFAULT_DAYS): JSONObject? =
        DeviceLink.parseOffer(offer)?.let { DeviceLink.reshare(keys.ring().archive, it, now(), days) }

    /** A bundle found in my own direct chat: its keys join the archive when it is for this device; returns how many. */
    fun acceptReshare(bundle: JSONObject): Int = runCatching { DeviceLink.accept(bundle, keys.ring()).also { keys.remember(it) }.size }.getOrDefault(0)

    /** A send refused so an encrypted chat never leaks plain text; the message says why. */
    class Refused(message: String) : IllegalStateException(message)

    companion object {
        const val CANNOT = "Cannot decrypt this message on this device"
        const val NO_HISTORY = "Messages sent before this device existed open only after a device link re-shares them"
    }
}

/**
 * #2103 P9 this device's keyring on Android: one file in the no-backup storage, AES-GCM under a non-exportable Android Keystore key, so the
 * private keys never leave the device (not in the vault, not in a backup, not readable off the phone).
 */
class KeystoreDeviceKeyStore(ctx: Context) : DeviceKeyStore {
    private val file = File(ctx.applicationContext.noBackupFilesDir, "c3e2e-keyring.bin")

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = android.security.keystore.KeyGenParameterSpec.Builder(ALIAS, android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build()
        return KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run { init(spec); generateKey() }
    }

    override fun load(): Keyring? = runCatching {
        if (!file.exists()) return null
        val b = file.readBytes()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b.copyOfRange(0, 12))) }
        Keyring.parse(String(c.doFinal(b.copyOfRange(12, b.size)), Charsets.UTF_8))
    }.getOrNull()

    override fun save(k: Keyring) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val ct = c.doFinal(k.toJson().toString().toByteArray(Charsets.UTF_8))
        val tmp = File(file.path + ".tmp"); tmp.writeBytes(c.iv + ct)
        if (!tmp.renameTo(file)) { file.writeBytes(tmp.readBytes()); tmp.delete() }
    }

    companion object {
        const val ALIAS = "c3e2e_keyring_v1"
        /** A new device id: 16 random bytes, URL-safe. */
        fun newDeviceId(): String = E2eCrypto.b64url(E2eCrypto.random(16))
    }
}
