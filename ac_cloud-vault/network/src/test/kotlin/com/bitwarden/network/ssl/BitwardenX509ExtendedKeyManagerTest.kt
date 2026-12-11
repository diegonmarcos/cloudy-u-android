package com.bitwarden.network.ssl

import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.X509ExtendedKeyManager

/**
 * #2095 A selected client certificate whose key cannot be used (KeyChain grant lost after an update,
 * alias removed, key invalidated) must make the handshake continue WITHOUT a client certificate
 * (the mesh accepts that) instead of throwing out of the JSSE callbacks and closing the connection.
 */
class BitwardenX509ExtendedKeyManagerTest {
    private val key = mockk<PrivateKey>()
    private val chain = arrayOf(mockk<X509Certificate>())

    private fun provider(
        alias: () -> String = { "device" },
        chain: () -> Array<X509Certificate>? = { this.chain },
        key: () -> PrivateKey? = { this.key },
    ) = object : CertificateProvider {
        override fun chooseClientAlias(
            keyType: Array<out String>?,
            issuers: Array<out Principal>?,
            socket: Socket?,
        ): String = alias()

        override fun getCertificateChain(alias: String?) = chain()
        override fun getPrivateKey(alias: String?) = key()
    }

    private fun choose(manager: X509ExtendedKeyManager): String? =
        manager.chooseClientAlias(arrayOf("RSA"), null, null)

    @Test
    fun `a usable certificate is offered`() {
        val manager = BitwardenX509ExtendedKeyManager(provider())
        assertEquals("device", choose(manager))
        assertNotNull(manager.getPrivateKey("device"))
        assertNotNull(manager.getCertificateChain("device"))
    }

    @Test
    fun `lost grant (null key) offers no certificate and does not throw`() {
        val manager = BitwardenX509ExtendedKeyManager(provider(key = { null }))
        assertNull(choose(manager))
        assertNull(manager.getPrivateKey("device"))
    }

    @Test
    fun `lost grant (key lookup throws) offers no certificate and does not throw`() {
        val manager = BitwardenX509ExtendedKeyManager(
            provider(key = { throw SecurityException("grant lost") }),
        )
        assertNull(choose(manager))
        assertNull(manager.getPrivateKey("device"))
    }

    @Test
    fun `alias selection that throws offers no certificate`() {
        val manager = BitwardenX509ExtendedKeyManager(
            provider(alias = { throw IllegalStateException("main thread") }),
        )
        assertNull(choose(manager))
    }

    @Test
    fun `missing or empty chain offers no certificate`() {
        assertNull(choose(BitwardenX509ExtendedKeyManager(provider(chain = { null }))))
        assertNull(choose(BitwardenX509ExtendedKeyManager(provider(chain = { emptyArray() }))))
    }

    @Test
    fun `chain lookup that throws returns null`() {
        val manager = BitwardenX509ExtendedKeyManager(
            provider(chain = { throw RuntimeException("keystore") }),
        )
        assertNull(manager.getCertificateChain("device"))
        assertNull(choose(manager))
    }

    @Test
    fun `no certificate selected (blank alias) offers none`() {
        assertNull(choose(BitwardenX509ExtendedKeyManager(provider(alias = { "" }))))
    }

    @Test
    fun `an interrupted lookup keeps the interrupt flag and offers none`() {
        val manager = BitwardenX509ExtendedKeyManager(
            provider(key = { throw InterruptedException() }),
        )
        assertNull(choose(manager))
        assertEquals(true, Thread.interrupted())
    }

    /**
     * Planted defect: the pre-fix behaviour (provider callbacks passed straight through) lets the
     * same failures escape into the handshake. Proves the guarded tests above can fail.
     */
    @Test
    fun `planted defect - an unguarded key manager aborts the handshake`() {
        val failing = provider(key = { throw SecurityException("grant lost") })
        val unguarded = object : X509ExtendedKeyManager() {
            override fun chooseClientAlias(
                keyType: Array<out String>?,
                issuers: Array<out Principal>?,
                socket: Socket?,
            ) = failing.chooseClientAlias(keyType, issuers, socket)

            override fun getCertificateChain(alias: String?) = failing.getCertificateChain(alias)
            override fun getPrivateKey(alias: String?) = failing.getPrivateKey(alias)
            override fun getServerAliases(k: String?, i: Array<out Principal>?) = emptyArray<String>()
            override fun getClientAliases(k: String?, i: Array<out Principal>?) = emptyArray<String>()
            override fun chooseServerAlias(k: String?, i: Array<out Principal>?, s: Socket?) = ""
        }
        assertThrows(SecurityException::class.java) { unguarded.getPrivateKey("device") }
        // The same input through the real manager does not throw.
        assertNull(BitwardenX509ExtendedKeyManager(failing).getPrivateKey("device"))
    }

    @Test
    fun `planted defect - a non-null alias with no key would be offered by a naive alias check`() {
        val noKey = provider(key = { null })
        // naive: offers the alias as soon as the provider names one (pre-fix chooseClientAlias).
        val naive = noKey.chooseClientAlias(null, null, null).takeUnless { it.isBlank() }
        assertEquals("device", naive)
        assertNull(choose(BitwardenX509ExtendedKeyManager(noKey)))
    }
}
