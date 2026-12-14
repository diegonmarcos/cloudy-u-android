package com.diegonmarcos.superapp.chat.e2e

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2103 P9 one encrypted message as it rides a Mattermost post: `message` is [PLACEHOLDER] (what the server, search, push and every plain
 * client see) and `props.c3e2e` = {v, alg, n, ct, keys:{device_id: wrapped}}. [ct] is AES-256-GCM of the body JSON under a random per
 * message content key, bound (AAD) to the channel id so a ciphertext cannot be replayed into another chat; [keys] seals that content key
 * to every device of every member, the sender's own devices included. An edit is a NEW envelope (a new content key).
 */
data class Envelope(val v: Int, val alg: String, val nonce: String, val ct: String, val keys: Map<String, String>) {
    fun toJson(): JSONObject = JSONObject().put("v", v).put("alg", alg).put("n", nonce).put("ct", ct)
        .put("keys", JSONObject().also { o -> keys.forEach { (d, w) -> o.put(d, w) } })

    companion object {
        const val PROP = "c3e2e"
        const val PLACEHOLDER = "[encrypted]"

        fun parse(o: JSONObject?): Envelope? = runCatching {
            if (o == null) return null
            val k = o.optJSONObject("keys") ?: return null
            Envelope(o.optInt("v"), o.optString("alg"), o.optString("n"), o.optString("ct"), k.keys().asSequence().associateWith { k.optString(it) })
                .takeIf { it.v == E2eCrypto.V && it.alg == E2eCrypto.ALG && it.nonce.isNotEmpty() && it.ct.isNotEmpty() }
        }.getOrNull()

        private fun aad(channelId: String) = "c3e2e/v1|$channelId".toByteArray()

        /** Encrypts [body] for [recipients] (device id to public key); returns the envelope and the content key (kept for a device-link re-share). */
        fun seal(channelId: String, body: Body, recipients: Map<String, ByteArray>): Pair<Envelope, ByteArray> {
            require(recipients.isNotEmpty()) { "no recipient device" }
            val key = E2eCrypto.random(32); val n = E2eCrypto.random(12)
            val ct = E2eCrypto.seal(key, n, body.toJson().toString().toByteArray(Charsets.UTF_8), aad(channelId))
            val keys = recipients.mapValues { (_, pub) -> E2eCrypto.b64(E2eCrypto.sealTo(pub, key)) }
            return Envelope(E2eCrypto.V, E2eCrypto.ALG, E2eCrypto.b64(n), E2eCrypto.b64(ct), keys) to key
        }

        /** The content key for this device: its own wrapped entry, opened with any of its private keys (current or retired). */
        fun contentKey(env: Envelope, deviceId: String, privs: List<ByteArray>): ByteArray {
            val w = env.keys[deviceId] ?: throw DecryptFailure("not sealed to this device")
            val box = E2eCrypto.unb64(w)
            for (p in privs) runCatching { return E2eCrypto.openSealed(p, box) }
            throw DecryptFailure("cannot open the content key")
        }

        /** Decrypts with a known content key (this device's own, or one re-shared by a device link). */
        fun openWith(env: Envelope, channelId: String, key: ByteArray): Body =
            Body.parse(String(E2eCrypto.open(key, E2eCrypto.unb64(env.nonce), E2eCrypto.unb64(env.ct), aad(channelId)), Charsets.UTF_8))

        fun open(env: Envelope, channelId: String, deviceId: String, privs: List<ByteArray>): Pair<Body, ByteArray> {
            val key = contentKey(env, deviceId, privs)
            return openWith(env, channelId, key) to key
        }
    }
}

/** An encrypted file of a message: the uploaded (ciphertext) file id, its own key, and the real name, type and size, all inside the body. */
data class SealedFile(val id: String, val key: String, val name: String, val mime: String, val size: Long)

/** The plaintext inside an envelope: the text and the files (their keys travel here, never next to the upload). */
data class Body(val text: String, val files: List<SealedFile> = emptyList()) {
    fun toJson(): JSONObject = JSONObject().put("text", text).put("files", JSONArray(files.map {
        JSONObject().put("id", it.id).put("key", it.key).put("name", it.name).put("mime", it.mime).put("size", it.size)
    }))

    companion object {
        fun parse(s: String): Body = try {
            val o = JSONObject(s)
            val f = o.optJSONArray("files")
            Body(o.optString("text"), if (f == null) emptyList() else (0 until f.length()).mapNotNull { f.optJSONObject(it) }.map {
                SealedFile(it.optString("id"), it.optString("key"), it.optString("name"), it.optString("mime"), it.optLong("size"))
            })
        } catch (e: org.json.JSONException) { throw DecryptFailure("bad body") }
    }
}
