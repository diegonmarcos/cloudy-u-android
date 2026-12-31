package com.diegonmarcos.cloudinbox

import java.math.BigInteger
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/*
 * #2498 the test vectors of the maintained implementation, matrix-rust-sdk's matrix-sdk-crypto (Apache-2.0):
 * secret_storage.rs (from_account_data_and_base58, from_account_data_and_passphrase, base58_parsing) and attachments.rs
 * (real_decrypt, decrypt_invalid_hash). The key is derived here with the platform; the app's code opens the account data and the file.
 */
class UpstreamVectorsTest {
    private val cipher = SpecCipher()

    private fun base58(text: String): ByteArray {
        val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        var n = BigInteger.ZERO
        for (c in text.filterNot { it.isWhitespace() }) n = n * BigInteger.valueOf(58) + BigInteger.valueOf(alphabet.indexOf(c).toLong())
        val all = n.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
        return all.copyOfRange(2, 34)
    }

    private fun pbkdf2(passphrase: String, salt: String, rounds: Int): ByteArray = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512")
        .generateSecret(PBEKeySpec(passphrase.toCharArray(), salt.encodeToByteArray(), rounds, 256)).encoded

    /** [description] read and checked as the app does it, for the key [bytes]. */
    private fun opens(description: String, bytes: ByteArray): Boolean = parseJson(description).let { cipher.opens(bytes, it["iv"].str, it["mac"].str) }

    @Test fun `from account data and base58`() {
        val description = """{"algorithm":"m.secret_storage.v1.aes-hmac-sha2",
            "iv":"xv5b6/p3ExEw++wTyfSHEg==","mac":"ujBBbXahnTAMkmPUX2/0+VTfUh63pGyVRuBcDMgmJC8="}"""
        val key = base58("EsTj 3yST y93F SLpB jJsz eAXc 2XzA ygD3 w69H fGaN TKBj jXEd")
        assertEquals(true, opens(description, key))
        key[0] = (key[0] + 1).toByte()
        assertEquals(false, opens(description, key))
    }

    @Test fun `from account data and passphrase`() {
        val description = """{"algorithm":"m.secret_storage.v1.aes-hmac-sha2","iv":"gH2iNpiETFhApvW6/FFEJQ",
            "mac":"9Lw12m5SKDipNghdQXKjgpfdj1/K7HFI2brO+UWAGoM",
            "passphrase":{"algorithm":"m.pbkdf2","salt":"IuLnH7S85YtZmkkBJKwNUKxWF42g9O1H","iterations":10}}"""
        val salt = "IuLnH7S85YtZmkkBJKwNUKxWF42g9O1H"
        assertEquals(true, opens(description, pbkdf2("It's a secret to everybody", salt, 10)))
        assertEquals(false, opens(description, pbkdf2("It's a secret to nobody", salt, 10)))
    }

    @Test fun `base58 parsing`() {
        val decoded = intArrayOf(
            159, 189, 70, 187, 52, 81, 113, 198, 246, 2, 44, 154, 37, 213, 104, 27, 165, 78, 236,
            106, 108, 73, 83, 243, 173, 192, 185, 110, 157, 145, 173, 163,
        ).map { it.toByte() }.toByteArray()
        assertArrayEquals(decoded, cipher.recoveryKey("EsT           pRvZTnjck8    YrhRAtw XLS84Nr2r9S9LGAWDaExVAPBvLRK   "))
        listOf(
            "EsTpRvZTnjck8YrhRAtwXLS84Nr2r9S9LGAWDaExVAPBvLRk", // parity
            "AATpRvZTnjck8YrhRAtwXLS84Nr2r9S9LGAWDaExVAPBvLRk", // prefix
            "AATpRvZTnjck8YrhRAtwXLS84Nr2r9S9", // length
            "AATpRvZTnjck8YrhRAtwXLS84Nr0OIl", // not base58
        ).forEach { assertNull(it, cipher.recoveryKey(it)) }
    }

    private val data = intArrayOf(
        179, 154, 118, 127, 186, 127, 110, 33, 203, 33, 33, 134, 67, 100, 173, 46, 235, 27, 215, 172, 36, 26, 75, 47, 33, 160,
    ).map { it.toByte() }.toByteArray()

    private fun open(bytes: ByteArray) = cipher.openFile(
        bytes, "Voq2nkPme_x8no5-Tjq_laDAdxE6iDbxnlQXxwFPgE4", "i0DovxYdJEcAAAAAAAAAAA", "ANdt819a8bZl4jKy3Z+jcqtiNICa2y0AW4BBJ/iQRAU",
    )

    @Test fun `real decrypt`() {
        val clear = open(data)
        assertNotNull(clear)
        assertEquals("It's a secret to everybody", clear!!.decodeToString())
    }

    @Test fun `decrypt invalid hash`() = runBlocking { assertNull(open("fake message".encodeToByteArray())) }
}
