package com.diegonmarcos.superapp.chat.e2e

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * #2103 P9 a file encrypted ON THE DEVICE before upload (the server stores ciphertext, uploaded as application/octet-stream): its own random
 * key (it travels inside the encrypted message body, [SealedFile]), AES-256-GCM in 64 KiB chunks. Layout: "C3EF" | version (1) | chunk size
 * (4, big endian) | nonce prefix (8) | chunk 0 ct+tag | chunk 1 ct+tag | ... Chunk i's nonce is prefix || i, and its AAD names i and
 * whether it is the last chunk, so a reordered, dropped, appended or truncated chunk fails closed. Thumbnails are made on the device only.
 */
object FileCrypt {
    const val CHUNK = 64 * 1024
    private val MAGIC = "C3EF".toByteArray()
    private const val HEADER = 4 + 1 + 4 + 8

    private fun aad(i: Int, last: Boolean) = "c3e2e/v1/file|$i|${if (last) 1 else 0}".toByteArray()
    private fun nonce(prefix: ByteArray, i: Int) = prefix + ByteBuffer.allocate(4).putInt(i).array()

    fun encrypt(plain: ByteArray, key: ByteArray, chunk: Int = CHUNK): ByteArray {
        require(key.size == 32 && chunk in 16..(1 shl 24))
        val prefix = E2eCrypto.random(8)
        val out = ByteArrayOutputStream()
        out.write(MAGIC); out.write(1); out.write(ByteBuffer.allocate(4).putInt(chunk).array()); out.write(prefix)
        val n = maxOf(1, (plain.size + chunk - 1) / chunk)
        for (i in 0 until n) {
            val part = plain.copyOfRange(i * chunk, minOf(plain.size, (i + 1) * chunk))
            out.write(E2eCrypto.seal(key, nonce(prefix, i), part, aad(i, i == n - 1)))
        }
        return out.toByteArray()
    }

    fun decrypt(sealed: ByteArray, key: ByteArray): ByteArray {
        if (sealed.size < HEADER + 16 || !sealed.copyOfRange(0, 4).contentEquals(MAGIC) || sealed[4].toInt() != 1) throw DecryptFailure("not an encrypted file")
        val chunk = ByteBuffer.wrap(sealed, 5, 4).int
        if (chunk !in 16..(1 shl 24)) throw DecryptFailure("bad chunk size")
        val prefix = sealed.copyOfRange(9, 17)
        val body = sealed.copyOfRange(HEADER, sealed.size)
        val step = chunk + 16
        val n = (body.size + step - 1) / step
        if (n == 0) throw DecryptFailure("truncated")
        val out = ByteArrayOutputStream()
        for (i in 0 until n) {
            val part = body.copyOfRange(i * step, minOf(body.size, (i + 1) * step))
            // the last chunk must say it is the last: a file cut at a chunk border fails here
            out.write(E2eCrypto.open(key, nonce(prefix, i), part, aad(i, i == n - 1)))
        }
        return out.toByteArray()
    }

    fun newKey(): ByteArray = E2eCrypto.random(32)
}
