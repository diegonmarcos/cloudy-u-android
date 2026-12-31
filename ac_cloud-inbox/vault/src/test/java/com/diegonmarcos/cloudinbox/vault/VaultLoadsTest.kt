package com.diegonmarcos.cloudinbox.vault

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.inbox_vault.keyCheck
import uniffi.inbox_vault.keyOpens
import uniffi.inbox_vault.openFile
import uniffi.inbox_vault.openSecret
import uniffi.inbox_vault.sealFile
import uniffi.inbox_vault.sealSecret

/** #2498 the library loads in a JVM test through its generated bindings, and what it seals it opens. */
class VaultLoadsTest {
    @Test fun `a secret and a file come back`() {
        val key = ByteArray(32) { 7 }
        val check = keyCheck(key)!!
        assertEquals(true, keyOpens(key, check.iv, check.mac))
        assertEquals(false, keyOpens(ByteArray(32) { 8 }, check.iv, check.mac))
        val sealed = sealSecret(key, "name", "secret")!!
        assertEquals("secret", openSecret(key, "name", sealed.iv, sealed.ciphertext, sealed.mac))
        assertNull(openSecret(key, "other", sealed.iv, sealed.ciphertext, sealed.mac))
        val file = sealFile("a photo".encodeToByteArray())!!
        assertArrayEquals("a photo".encodeToByteArray(), openFile(file.bytes, file.key, file.iv, file.sha256))
    }
}
