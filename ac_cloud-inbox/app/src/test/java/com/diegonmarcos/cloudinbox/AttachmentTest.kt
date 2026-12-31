package com.diegonmarcos.cloudinbox

import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2498 the attachment and secret-storage formats. The file vectors are the Matrix Android SDK's (AttachmentEncryptionTest, Apache-2.0). */
class AttachmentTest {
    private class Vector(val sealed: String, val key: String, val iv: String, val sha256: String, val plain: String, val same: Boolean)

    private val cipher = SpecCipher()

    private val vectors = listOf(
        Vector(
            "",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", "AAAAAAAAAAAAAAAAAAAAAA", "47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU",
            "", same = true,
        ),
        Vector(
            "5xJZTt5cQicm+9f4",
            "__________________________________________8", "//////////8AAAAAAAAAAA", "YzF08lARDdOCzJpzuSwsjTNlQc4pHxpdHcXiD/wpK6k",
            "SGVsbG8sIFdvcmxk", same = true,
        ),
        Vector(
            "zhtFStAeFx0s+9L/sSQO+WQMtldqYEHqTxMduJrCIpnkyer09kxJJuA4K+adQE4w+7jZe/vR9kIcqj9rOhDR8Q",
            "__________________________________________8", "//////////8AAAAAAAAAAA", "IOq7/dHHB+mfHfxlRY5XMeCWEwTPmlf4cJcgrkf6fVU",
            "YWxwaGFudW1lcmljYWxseWFscGhhbnVtZXJpY2FsbHlhbHBoYW51bWVyaWNhbGx5YWxwaGFudW1lcmljYWxseQ", same = true,
        ),
        Vector(
            "tJVNBVJ/vl36UQt4Y5e5m84bRUrQHhcdLPvS/7EkDvlkDLZXamBB6k8THbiawiKZ5Mnq9PZMSSbgOCvmnUBOMA",
            "__________________________________________8", "/////////////////////w", "LYG/orOViuFwovJpv2YMLSsmVKwLt7pY3f8SYM7KU5E",
            "YWxwaGFudW1lcmljYWxseWFscGhhbnVtZXJpY2FsbHlhbHBoYW51bWVyaWNhbGx5YWxwaGFudW1lcmljYWxseQ", same = false,
        ),
    )

    private fun plain(v: Vector) = cipher.openFile(Base64.getDecoder().decode(v.sealed), v.key, v.iv, v.sha256)
        ?.let { Base64.getEncoder().withoutPadding().encodeToString(it) }

    @Test fun `the published vectors open to their published text`() = vectors.forEach {
        if (it.same) assertEquals(it.plain, plain(it)) else assertNotEquals(it.plain, plain(it))
    }

    @Test fun `a sealed file opens again, and an altered one does not`() {
        val text = "a photo".repeat(20).encodeToByteArray()
        val file = cipher.sealFile(text)
        assertFalse(file.bytes.contentEquals(text))
        assertArrayEquals(text, cipher.openFile(file.bytes, file.key, file.iv, file.sha256))
        file.bytes[0] = (file.bytes[0] + 1).toByte()
        assertNull(cipher.openFile(file.bytes, file.key, file.iv, file.sha256))
    }

    @Test fun `a stored secret opens with its key and name only`() {
        val key = ByteArray(32) { 7 }
        val sealed = cipher.sealSecret(key, "m.cross_signing.master", "c2VjcmV0")
        assertEquals("c2VjcmV0", cipher.openSecret(key, "m.cross_signing.master", sealed))
        assertNull(cipher.openSecret(key, "m.cross_signing.self_signing", sealed))
        assertNull(cipher.openSecret(ByteArray(32) { 8 }, "m.cross_signing.master", sealed))
        assertNull(cipher.openSecret(key, "m.cross_signing.master", sealed.copy(ciphertext = "AAAA")))
        val check = cipher.keyCheck(key)
        assertTrue(cipher.opens(key, check.iv, check.mac))
        assertFalse(cipher.opens(ByteArray(32) { 8 }, check.iv, check.mac))
        assertFalse(cipher.opens(key, check.iv, ""))
        assertEquals("bit 63 of the counter block is cleared", 0, Base64.getDecoder().decode(check.iv)[8].toInt() and 0x80)
    }
}
