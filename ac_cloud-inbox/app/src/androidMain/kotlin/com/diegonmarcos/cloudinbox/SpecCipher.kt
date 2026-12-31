package com.diegonmarcos.cloudinbox

import com.google.crypto.tink.subtle.Hkdf
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val BLOCK = 16
private const val KEY = 32

private fun encode(bytes: ByteArray) = Base64.getEncoder().withoutPadding().encodeToString(bytes)
private fun decode(text: String): ByteArray? = try {
    Base64.getDecoder().decode(text.trimEnd('='))
} catch (_: IllegalArgumentException) {
    null
}

private fun ctr(mode: Int, key: ByteArray, iv: ByteArray, bytes: ByteArray): ByteArray =
    Cipher.getInstance("AES/CTR/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(iv)) }.doFinal(bytes)

private fun hmac(key: ByteArray, bytes: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(bytes)

private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

/** #2498 [MatrixCipher] with the platform's AES-CTR, HMAC and SHA-256 and Tink's HKDF, as the Matrix specification lays them out. */
internal class SpecCipher(private val random: SecureRandom = SecureRandom()) : MatrixCipher {
    private fun bytes(n: Int) = ByteArray(n).also { random.nextBytes(it) }

    /** The AES and MAC keys of the secret [name]: HKDF-SHA-256 over the storage key, a zero salt, the name as info. */
    private fun keys(key: ByteArray, name: String): Pair<ByteArray, ByteArray> {
        val out = Hkdf.computeHkdf("HMACSHA256", key, ByteArray(KEY), name.encodeToByteArray(), 2 * KEY)
        return out.copyOfRange(0, KEY) to out.copyOfRange(KEY, 2 * KEY)
    }

    private fun seal(key: ByteArray, name: String, plain: ByteArray, iv: String): SealedSecret {
        val (aes, mac) = keys(key, name)
        // Bit 63 cleared: implementations disagree about how the counter carries past it.
        val block = decode(iv)?.takeIf { it.size == BLOCK } ?: bytes(BLOCK).also { it[8] = (it[8].toInt() and 0x7F).toByte() }
        val sealed = ctr(Cipher.ENCRYPT_MODE, aes, block, plain)
        return SealedSecret(encode(block), encode(sealed), encode(hmac(mac, sealed)))
    }

    override fun sealSecret(key: ByteArray, name: String, secret: String, iv: String) = seal(key, name, secret.encodeToByteArray(), iv)

    override fun openSecret(key: ByteArray, name: String, secret: SealedSecret): String? {
        val (aes, mac) = keys(key, name)
        val sealed = decode(secret.ciphertext) ?: return null
        val block = decode(secret.iv)?.takeIf { it.size == BLOCK } ?: return null
        if (!MessageDigest.isEqual(hmac(mac, sealed), decode(secret.mac) ?: return null)) return null
        return ctr(Cipher.DECRYPT_MODE, aes, block, sealed).decodeToString()
    }

    override fun keyCheck(key: ByteArray, iv: String) = seal(key, "", ByteArray(KEY), iv)

    override fun opens(key: ByteArray, iv: String, mac: String): Boolean {
        if (decode(iv)?.size != BLOCK) return false
        val expected = decode(mac)?.takeIf { it.size == KEY } ?: return false
        return MessageDigest.isEqual(decode(keyCheck(key, iv).mac), expected)
    }

    override fun sealFile(bytes: ByteArray): SealedFile {
        val key = bytes(KEY)
        // Eight random bytes, then the counter from zero.
        val iv = bytes(BLOCK).also { it.fill(0, 8, BLOCK) }
        val sealed = ctr(Cipher.ENCRYPT_MODE, key, iv, bytes)
        return SealedFile(sealed, Base64.getUrlEncoder().withoutPadding().encodeToString(key), encode(iv), encode(sha256(sealed)))
    }

    override fun openFile(bytes: ByteArray, key: String, iv: String, sha256: String): ByteArray? {
        val raw = decode(key.replace('-', '+').replace('_', '/'))?.takeIf { it.size == KEY } ?: return null
        val block = decode(iv)?.takeIf { it.size == BLOCK } ?: return null
        if (!MessageDigest.isEqual(sha256(bytes), decode(sha256) ?: return null)) return null
        return ctr(Cipher.DECRYPT_MODE, raw, block, bytes)
    }
}
