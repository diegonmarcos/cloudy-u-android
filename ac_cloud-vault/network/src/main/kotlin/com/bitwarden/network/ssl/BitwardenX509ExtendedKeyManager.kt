package com.bitwarden.network.ssl

import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.X509ExtendedKeyManager

/**
 * Implementation of [X509ExtendedKeyManager] that delegates client callbacks to
 * [CertificateProvider] and provides default implementations for server callbacks.
 *
 * #2095 A client certificate whose key cannot be used (KeyChain grant lost after an update, alias
 * removed, key invalidated or expired) must never abort the TLS handshake: an exception thrown from
 * these callbacks propagates out of the JSSE handshake and the connection is closed before any
 * request. Every provider call is guarded; an unusable certificate means "no client certificate",
 * so the handshake continues without one (the mesh accepts that; the public host answers 403,
 * which the app reports as a certificate problem, not as a generic sync failure).
 */
internal class BitwardenX509ExtendedKeyManager(
    private val certificateProvider: CertificateProvider,
) : X509ExtendedKeyManager() {
    override fun chooseClientAlias(
        keyType: Array<out String>?,
        issuers: Array<out Principal>?,
        socket: Socket?,
    ): String? = guarded {
        certificateProvider
            .chooseClientAlias(keyType = keyType, issuers = issuers, socket = socket)
            .takeUnless { it.isBlank() }
            // Offer the alias only when its key AND chain are both usable right now.
            ?.takeIf {
                certificateProvider.getPrivateKey(it) != null &&
                    certificateProvider.getCertificateChain(it)?.isNotEmpty() == true
            }
    }

    override fun getCertificateChain(
        alias: String?,
    ): Array<X509Certificate>? = guarded { certificateProvider.getCertificateChain(alias) }

    override fun getPrivateKey(alias: String?): PrivateKey? =
        guarded { certificateProvider.getPrivateKey(alias) }

    @Suppress("TooGenericExceptionCaught")
    private inline fun <T> guarded(block: () -> T?): T? = try {
        block()
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        null
    } catch (e: Exception) {
        null
    }

    //region Unused server side methods
    override fun getServerAliases(
        alias: String?,
        issuers: Array<out Principal>?,
    ): Array<String> = emptyArray()

    override fun getClientAliases(
        keyType: String?,
        issuers: Array<out Principal>?,
    ): Array<String> = emptyArray()

    override fun chooseServerAlias(
        alias: String?,
        issuers: Array<out Principal>?,
        socket: Socket?,
    ): String = ""
    //endregion Unused server side methods
}
