package com.x8bit.bitwarden.data.platform.manager.model

import com.x8bit.bitwarden.data.platform.datasource.disk.model.MutualTlsKeyHost

/**
 * #2095 What the app can do with the mTLS client certificate selected in the environment settings.
 */
sealed class ClientCertificateState {
    /** No client certificate is selected. */
    data object NoneSelected : ClientCertificateState()

    /** The selected certificate's key and chain can be used for a handshake. */
    data class Usable(val alias: String, val host: MutualTlsKeyHost) : ClientCertificateState()

    /**
     * A certificate is selected but its key or chain cannot be used (KeyChain grant lost, alias
     * removed, key invalidated). Handshakes continue without a client certificate.
     */
    data class NotAccessible(
        val alias: String,
        val host: MutualTlsKeyHost,
    ) : ClientCertificateState()
}
