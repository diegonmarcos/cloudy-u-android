package com.diegonmarcos.superapp.chat.e2e

import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * #2103 P9 END-TO-END ENCRYPTION of person-to-person Cloud Chat (Mattermost direct and group messages), OFF by default and switched on per
 * chat. C3 Bot chats and every channel with a bot member stay readable (ChannelPolicy). The design is the ticket's (parts[P9].design):
 * one X25519 key pair per device, a random 256-bit content key per message (AES-256-GCM), the content key sealed to every device of every
 * member (X25519 ECDH with an ephemeral key, HKDF-SHA256, AES-GCM key wrap), files encrypted on the device in 64 KiB chunks.
 *
 * This file holds the primitives, pure JVM (javax.crypto + this X25519), so the JVM tests prove them against the RFC vectors.
 */
class DecryptFailure(message: String) : GeneralSecurityException(message)

/**
 * X25519 (RFC 7748 section 5) over the field 2^255 - 19 with the Montgomery ladder. The platform's XDH is not on every supported Android
 * version (minSdk 26), so the curve is computed here; the private scalar never leaves the device (DeviceKeyStore).
 */
object X25519 {
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24: BigInteger = BigInteger.valueOf(121665)
    private val PM2: BigInteger = P.subtract(BigInteger.valueOf(2))
    val BASE: ByteArray = ByteArray(32).also { it[0] = 9 }

    private fun le(b: ByteArray): BigInteger = BigInteger(1, b.reversedArray())

    private fun clamp(k: ByteArray): ByteArray = k.copyOf().also {
        it[0] = (it[0].toInt() and 248).toByte(); it[31] = ((it[31].toInt() and 127) or 64).toByte()
    }

    private fun encode(x: BigInteger): ByteArray {
        val be = x.mod(P).toByteArray()
        val out = ByteArray(32)
        for (i in be.indices) { val j = be.size - 1 - i; if (i < 32) out[i] = be[j] }
        return out
    }

    /** X25519(k, u): both 32 bytes, little endian; the top bit of u is masked as the RFC says. */
    fun scalarMult(k: ByteArray, u: ByteArray): ByteArray {
        require(k.size == 32 && u.size == 32) { "X25519 takes 32-byte inputs" }
        val kk = le(clamp(k))
        val x1 = le(u.copyOf().also { it[31] = (it[31].toInt() and 127).toByte() }).mod(P)
        var x2 = BigInteger.ONE; var z2 = BigInteger.ZERO; var x3 = x1; var z3 = BigInteger.ONE
        var swap = false
        for (t in 254 downTo 0) {
            val kt = kk.testBit(t)
            if (swap != kt) { val a = x2; x2 = x3; x3 = a; val b = z2; z2 = z3; z3 = b }
            swap = kt
            val a = x2.add(z2).mod(P); val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P); val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P); val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P); val cb = c.multiply(b).mod(P)
            x3 = da.add(cb).mod(P).pow(2).mod(P)
            z3 = x1.multiply(da.subtract(cb).mod(P).pow(2)).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e))).mod(P)
        }
        if (swap) { x2 = x3; z2 = z3 }
        return encode(x2.multiply(z2.modPow(PM2, P)))
    }

    fun publicOf(priv: ByteArray): ByteArray = scalarMult(priv, BASE)

    /** A new private scalar (32 random bytes; clamping happens in [scalarMult]). */
    fun newPrivate(rng: SecureRandom = E2eCrypto.rng): ByteArray = ByteArray(32).also { rng.nextBytes(it) }

    /** ECDH; an all-zero result (a small-order peer key) is refused. */
    fun agree(priv: ByteArray, peerPub: ByteArray): ByteArray {
        val s = scalarMult(priv, peerPub)
        if (s.all { it == 0.toByte() }) throw DecryptFailure("bad peer key")
        return s
    }
}

object E2eCrypto {
    val rng = SecureRandom()
    const val V = 1
    const val ALG = "x25519-hkdf-aesgcm"
    private val b64 = Base64.getEncoder(); private val ub64 = Base64.getDecoder()
    private val b64u = Base64.getUrlEncoder().withoutPadding(); private val ub64u = Base64.getUrlDecoder()

    fun b64(b: ByteArray): String = b64.encodeToString(b)
    fun unb64(s: String): ByteArray = try { ub64.decode(s) } catch (e: IllegalArgumentException) { throw DecryptFailure("bad base64") }
    fun b64url(b: ByteArray): String = b64u.encodeToString(b)
    fun unb64url(s: String): ByteArray = try { ub64u.decode(s) } catch (e: IllegalArgumentException) { throw DecryptFailure("bad base64") }

    fun random(n: Int): ByteArray = ByteArray(n).also { rng.nextBytes(it) }
    fun sha256(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run { parts.forEach { update(it) }; digest() }

    /** HKDF-SHA256 (RFC 5869) extract + expand to [len] bytes. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, len: Int = 32): ByteArray {
        fun hmac(key: ByteArray, data: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(if (key.isEmpty()) ByteArray(32) else key, "HmacSHA256")); doFinal(data) }
        val prk = hmac(salt, ikm)
        val out = java.io.ByteArrayOutputStream()
        var t = ByteArray(0); var i = 1
        while (out.size() < len) { t = hmac(prk, t + info + byteArrayOf(i.toByte())); out.write(t); i++ }
        return out.toByteArray().copyOf(len)
    }

    fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)); updateAAD(aad); doFinal(plain) }

    /** AES-256-GCM open; any tamper (ciphertext, nonce, tag, AAD, key) is a [DecryptFailure], never garbage. */
    fun open(key: ByteArray, nonce: ByteArray, ct: ByteArray, aad: ByteArray): ByteArray = try {
        Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)); updateAAD(aad); doFinal(ct) }
    } catch (e: GeneralSecurityException) { throw DecryptFailure("cannot decrypt") } catch (e: IllegalArgumentException) { throw DecryptFailure("cannot decrypt") }

    private val WRAP_INFO = "c3e2e/v1/wrap".toByteArray()

    /**
     * A sealed box to one device: an ephemeral X25519 key, ECDH with [recipientPub], HKDF-SHA256 (salt = ephemeral public || recipient
     * public), AES-256-GCM. Output: ephemeral public (32) || nonce (12) || ciphertext+tag.
     */
    fun sealTo(recipientPub: ByteArray, payload: ByteArray): ByteArray {
        val eph = X25519.newPrivate(); val ephPub = X25519.publicOf(eph)
        val kek = hkdf(X25519.agree(eph, recipientPub), ephPub + recipientPub, WRAP_INFO)
        val n = random(12)
        return ephPub + n + seal(kek, n, payload, WRAP_INFO)
    }

    /** Opens a [sealTo] box with this device's private key; a box for another key, or a tampered one, is a [DecryptFailure]. */
    fun openSealed(priv: ByteArray, box: ByteArray): ByteArray {
        if (box.size < 32 + 12 + 16) throw DecryptFailure("short box")
        val ephPub = box.copyOfRange(0, 32); val n = box.copyOfRange(32, 44)
        val kek = hkdf(X25519.agree(priv, ephPub), ephPub + X25519.publicOf(priv), WRAP_INFO)
        return open(kek, n, box.copyOfRange(44, box.size), WRAP_INFO)
    }
}
