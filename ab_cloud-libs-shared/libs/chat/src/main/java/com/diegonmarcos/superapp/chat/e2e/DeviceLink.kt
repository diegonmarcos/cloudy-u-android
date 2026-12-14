package com.diegonmarcos.superapp.chat.e2e

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2103 P9 THE DEVICE-LINK RE-SHARE (ships with the encryption, not later). Messages are readable only by devices that existed when they
 * were sent; a NEW device reads the history after an existing device of the same person re-shares the content keys of the last [days] days:
 *  1. the new device shows [offer] as a QR code (its device id and public key, with a checksum so a misread code is refused);
 *  2. an existing device scans it ([parseOffer]), the person compares the safety numbers, and [reshare] seals the archived content keys
 *     to the new device's key only; the bundle is posted to the person's own direct chat with themselves (props [PROP]);
 *  3. the new device finds the bundle addressed to its id and [accept]s it: the keys join its archive and the history opens.
 * The server sees one more encrypted post; nobody but the new device can open the bundle. Losing every device loses the history.
 */
object DeviceLink {
    const val PROP = "c3e2e_reshare"
    const val SCHEME = "c3e2e-link:1:"
    const val DEFAULT_DAYS = 30

    private fun check(id: String, pub: String) = E2eCrypto.sha256("$id|$pub".toByteArray()).copyOf(4).joinToString("") { "%02x".format(it) }

    /** The QR payload of a new device. */
    fun offer(k: DeviceKey): String = SCHEME + k.id + ":" + E2eCrypto.b64url(k.pubBytes()) + ":" + check(k.id, k.pub)

    /** The scanned device, or null for anything that is not an intact offer. */
    fun parseOffer(s: String): DeviceKey? = runCatching {
        if (!s.startsWith(SCHEME)) return null
        val parts = s.removePrefix(SCHEME).split(":")
        if (parts.size != 3 || !DeviceKey.ID.matches(parts[0])) return null
        val raw = E2eCrypto.unb64url(parts[1]); if (raw.size != 32) return null
        val pub = E2eCrypto.b64(raw)
        if (check(parts[0], pub) != parts[2]) return null
        DeviceKey(parts[0], pub, 0L)
    }.getOrNull()

    /** The bundle for [to]: the archived keys of the last [days] days (newest [max]), sealed to that device only. */
    fun reshare(archive: List<ArchivedKey>, to: DeviceKey, nowMs: Long, days: Int = DEFAULT_DAYS, max: Int = 2000): JSONObject {
        val since = nowMs - days * 86_400_000L
        val keys = archive.filter { it.atMs >= since }.sortedBy { it.atMs }.takeLast(max)
        val payload = JSONObject().put("v", 1).put("keys", JSONArray(keys.map { it.toJson() })).toString().toByteArray(Charsets.UTF_8)
        return JSONObject().put("v", 1).put("to", to.id).put("n", keys.size).put("sealed", E2eCrypto.b64(E2eCrypto.sealTo(to.pubBytes(), payload)))
    }

    /** The keys of a bundle addressed to this device; a bundle for another device, or a tampered one, is a [DecryptFailure]. */
    fun accept(bundle: JSONObject, ring: Keyring): List<ArchivedKey> {
        if (bundle.optString("to") != ring.deviceId) throw DecryptFailure("this bundle is for another device")
        val box = E2eCrypto.unb64(bundle.optString("sealed"))
        var plain: ByteArray? = null
        for (p in ring.privates) { plain = runCatching { E2eCrypto.openSealed(p, box) }.getOrNull(); if (plain != null) break }
        val o = JSONObject(String(plain ?: throw DecryptFailure("cannot open the bundle"), Charsets.UTF_8))
        val a = o.optJSONArray("keys") ?: JSONArray()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { x -> ArchivedKey.parse(x) } }
    }
}
