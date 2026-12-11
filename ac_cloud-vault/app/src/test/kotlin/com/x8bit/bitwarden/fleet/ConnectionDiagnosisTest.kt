package com.x8bit.bitwarden.fleet

import com.x8bit.bitwarden.data.platform.datasource.disk.model.MutualTlsKeyHost
import com.x8bit.bitwarden.data.platform.manager.model.ClientCertificateState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetAddress

/** #2095 The sync error and Settings name the server, the path and the client-certificate state. */
class ConnectionDiagnosisTest {
    private val url = "https://vault.diegonmarcos.com"
    private val lost = ClientCertificateState.NotAccessible("device", MutualTlsKeyHost.KEY_CHAIN)
    private val ok = ClientCertificateState.Usable("device", MutualTlsKeyHost.KEY_CHAIN)
    private val none = ClientCertificateState.NoneSelected

    @Test
    fun `mesh addresses select the mesh path`() {
        assertEquals(NetworkPath.MESH, NetworkPathProbe.classify(listOf(ip("10.0.0.10"))))
        assertEquals(NetworkPath.MESH, NetworkPathProbe.classify(listOf(ip("fd0c:1d00::10"))))
        assertEquals(
            NetworkPath.MESH,
            NetworkPathProbe.classify(listOf(ip("192.168.1.5"), ip("10.0.0.10"))),
        )
    }

    @Test
    fun `other addresses select the public path`() {
        assertEquals(NetworkPath.PUBLIC, NetworkPathProbe.classify(emptyList()))
        assertEquals(
            NetworkPath.PUBLIC,
            NetworkPathProbe.classify(listOf(ip("192.168.1.5"), ip("10.0.1.10"), ip("fd00::10"))),
        )
    }

    @Test
    fun `lost grant on the mesh names the certificate and says sync continues`() {
        val cause = ConnectionDiagnosis.certificateCause(NetworkPath.MESH, lost)!!
        assertTrue(cause.startsWith("Client certificate not accessible: re-select it"))
        assertTrue(cause.contains("mesh continues without it"))
        assertTrue(cause.contains("public path will be refused"))
    }

    @Test
    fun `lost grant on the public path says sync fails and is not a generic message`() {
        val cause = ConnectionDiagnosis.certificateCause(NetworkPath.PUBLIC, lost)!!
        assertTrue(cause.startsWith("Client certificate not accessible: re-select it"))
        assertTrue(cause.contains("public path"))
        assertTrue(cause.contains("sync fails"))
    }

    @Test
    fun `public path without any certificate reports the certificate`() {
        val cause = ConnectionDiagnosis.certificateCause(NetworkPath.PUBLIC, none)
        assertNotNull(cause)
        assertTrue(cause!!.contains("No client certificate selected"))
    }

    @Test
    fun `no certificate cause where the certificate is not the problem`() {
        assertNull(ConnectionDiagnosis.certificateCause(NetworkPath.MESH, none))
        assertNull(ConnectionDiagnosis.certificateCause(NetworkPath.MESH, ok))
        assertNull(ConnectionDiagnosis.certificateCause(NetworkPath.PUBLIC, ok))
    }

    @Test
    fun `the line carries server, path and certificate state`() {
        assertEquals(
            "Server $url · path: mesh · client certificate: not accessible (device), re-select it",
            ConnectionDiagnosis.line(url, NetworkPath.MESH, lost),
        )
        assertEquals(
            "Server $url · path: public · client certificate: usable (device)",
            ConnectionDiagnosis.line(url, NetworkPath.PUBLIC, ok),
        )
        assertEquals(
            "Server $url · path: public · client certificate: none selected",
            ConnectionDiagnosis.line(url, NetworkPath.PUBLIC, none),
        )
    }

    @Test
    fun `snapshot combines line and cause`() {
        val s = SyncDiagnosis.snapshot(url, NetworkPath.PUBLIC, lost)
        assertTrue(s.line.contains(url))
        assertNotNull(s.certificateCause)
    }

    /** Planted defect: a generic message with no server/path/certificate would fail every check above. */
    @Test
    fun `planted defect - the generic text is not an acceptable diagnosis`() {
        val generic = "Sync unsuccessful"
        val line = ConnectionDiagnosis.line(url, NetworkPath.PUBLIC, lost)
        assertTrue(!generic.contains(url) && line.contains(url))
        assertTrue(!generic.contains("client certificate") && line.contains("client certificate"))
        assertTrue(!generic.contains("path") && line.contains("path"))
    }

    private fun ip(s: String) = InetAddress.getByName(s)
}
