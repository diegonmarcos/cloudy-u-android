package app.sterna.core.jmap

import app.sterna.core.jmap.model.JmapSession
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * #2051 A session served over the mesh keeps every later call on the mesh: Stalwart advertises its public origin
 * (behind the Authelia gate a JMAP client cannot pass) even when the session came from http://stalwart.mesh...:2080.
 */
class JmapSessionMeshTest {

    private val stalwart = JmapSession(
        apiUrl = "https://jmap.diegonmarcos.com/jmap/",
        downloadUrl = "https://jmap.diegonmarcos.com/jmap/download/{accountId}/{blobId}/{name}?accept={type}",
        uploadUrl = "https://jmap.diegonmarcos.com/jmap/upload/{accountId}/",
        eventSourceUrl = "https://jmap.diegonmarcos.com/jmap/eventsource/?types={types}&closeafter={closeafter}&ping={ping}",
    )
    private val mesh = "http://stalwart.mesh.diegonmarcos.com:2080/jmap/session".toHttpUrl()

    @Test fun aMeshServedSessionMovesEveryAdvertisedUrlOntoTheMeshOrigin() {
        val r = JmapClient.rebaseSessionOntoMesh(stalwart, mesh)
        assertEquals("http://stalwart.mesh.diegonmarcos.com:2080/jmap/", r.apiUrl)
        assertEquals("http://stalwart.mesh.diegonmarcos.com:2080/jmap/download/{accountId}/{blobId}/{name}?accept={type}", r.downloadUrl)
        assertEquals("http://stalwart.mesh.diegonmarcos.com:2080/jmap/upload/{accountId}/", r.uploadUrl)
        assertEquals("http://stalwart.mesh.diegonmarcos.com:2080/jmap/eventsource/?types={types}&closeafter={closeafter}&ping={ping}", r.eventSourceUrl)
    }

    @Test fun aPubliclyServedSessionIsUntouched() {
        assertSame(stalwart, JmapClient.rebaseSessionOntoMesh(stalwart, "https://jmap.diegonmarcos.com/jmap/session".toHttpUrl()))
        assertSame(stalwart, JmapClient.rebaseSessionOntoMesh(stalwart, null))
    }

    @Test fun aLookalikeHostIsNotTheMesh() {
        for (h in listOf("https://mesh.diegonmarcos.com/jmap/session", "https://stalwart.mesh.diegonmarcos.com.evil.org/jmap/session"))
            assertSame(h, stalwart, JmapClient.rebaseSessionOntoMesh(stalwart, h.toHttpUrl()))
    }

    @Test fun urlsAlreadyOnTheMeshOriginStay() {
        val onMesh = stalwart.copy(apiUrl = "http://stalwart.mesh.diegonmarcos.com:2080/jmap/", downloadUrl = null, uploadUrl = null, eventSourceUrl = null)
        assertSame(onMesh, JmapClient.rebaseSessionOntoMesh(onMesh, mesh))
    }

    @Test fun theDefaultPortIsNotSpelled() {
        val r = JmapClient.rebaseSessionOntoMesh(stalwart, "https://stalwart.mesh.diegonmarcos.com/jmap/session".toHttpUrl())
        assertEquals("https://stalwart.mesh.diegonmarcos.com/jmap/", r.apiUrl)
    }
}
