package com.x8bit.bitwarden.fleet

import com.x8bit.bitwarden.data.platform.manager.model.ClientCertificateState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface

/** The route the vault server is reached on from this device right now. */
enum class NetworkPath(val label: String) {
    /** The device holds a fleet mesh address: the server accepts it without a client certificate. */
    MESH("mesh"),

    /** No mesh address: the public host, which requires the per-device client certificate. */
    PUBLIC("public"),
}

/** #2095 Decides mesh versus public from the device's own addresses (10.0.0.0/24, fd0c:1d00::/32). */
object NetworkPathProbe {
    fun classify(addresses: List<InetAddress>): NetworkPath =
        if (addresses.any(::isMeshAddress)) NetworkPath.MESH else NetworkPath.PUBLIC

    fun isMeshAddress(address: InetAddress): Boolean {
        val b = address.address.map { it.toInt() and 0xFF }
        return when (address) {
            is Inet4Address -> b[0] == 10 && b[1] == 0 && b[2] == 0
            is Inet6Address -> b[0] == 0xFD && b[1] == 0x0C && b[2] == 0x1D && b[3] == 0x00
            else -> false
        }
    }

    /** Reads this device's interface addresses; an unreadable interface list counts as public. */
    @Suppress("TooGenericExceptionCaught")
    fun current(): NetworkPath = try {
        classify(
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .flatMap { it.inetAddresses.toList() },
        )
    } catch (e: Exception) {
        NetworkPath.PUBLIC
    }
}

/** What the sync error and Settings say about how this device reaches the vault server. */
object ConnectionDiagnosis {
    /** The always-present line: server URL, path and client-certificate state. */
    fun line(serverUrl: String, path: NetworkPath, certificate: ClientCertificateState): String =
        "Server $serverUrl · path: ${path.label} · client certificate: ${certificateLabel(certificate)}"

    /**
     * The precise cause when the client certificate explains a failed sync, else null (the generic
     * sync text stays). A selected key that cannot be used is reported on either path; the public
     * path additionally cannot work without any usable certificate.
     */
    fun certificateCause(path: NetworkPath, certificate: ClientCertificateState): String? =
        when (certificate) {
            is ClientCertificateState.NotAccessible -> when (path) {
                NetworkPath.MESH ->
                    "Client certificate not accessible: re-select it. Sync over the mesh continues " +
                        "without it; the public path will be refused until you do."
                NetworkPath.PUBLIC ->
                    "Client certificate not accessible: re-select it. You are on the public path, " +
                        "where the server refuses requests without a client certificate, so sync " +
                        "fails until you do."
            }
            ClientCertificateState.NoneSelected ->
                if (path == NetworkPath.PUBLIC) {
                    "No client certificate selected. You are on the public path, where the " +
                        "server refuses requests without one: select a certificate or join the mesh."
                } else {
                    null
                }
            is ClientCertificateState.Usable -> null
        }

    fun certificateLabel(certificate: ClientCertificateState): String = when (certificate) {
        ClientCertificateState.NoneSelected -> "none selected"
        is ClientCertificateState.Usable -> "usable (${certificate.alias})"
        is ClientCertificateState.NotAccessible -> "not accessible (${certificate.alias}), re-select it"
    }
}

/** The latest diagnosis, kept fresh by the sync status view model; read by the vault sync error dialog. */
object SyncDiagnosis {
    data class Snapshot(val line: String, val certificateCause: String?)

    private val mutable = MutableStateFlow<Snapshot?>(null)
    val current: StateFlow<Snapshot?> = mutable
    fun set(value: Snapshot?) {
        mutable.value = value
    }

    fun snapshot(
        serverUrl: String,
        path: NetworkPath,
        certificate: ClientCertificateState,
    ) = Snapshot(
        line = ConnectionDiagnosis.line(serverUrl, path, certificate),
        certificateCause = ConnectionDiagnosis.certificateCause(path, certificate),
    )
}
