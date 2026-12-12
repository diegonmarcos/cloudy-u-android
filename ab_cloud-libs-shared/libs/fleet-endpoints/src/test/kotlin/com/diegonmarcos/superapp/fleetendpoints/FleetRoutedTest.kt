package com.diegonmarcos.superapp.fleetendpoints

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException

/**
 * #2103 [FleetHttp.routed]: the C3 Bot feed's exchange over the shared transport. Mesh first while the mesh answers, the caller's own
 * bearer on BOTH legs, a mesh 4xx / 3xx / 5xx falls through to the public leg, the public leg's answer is final, a redirect is never
 * followed. The public server answers on `127.0.0.1`, the mesh one on `localhost`: two hosts, as in production.
 */
class FleetRoutedTest {
    private lateinit var pub: MockWebServer
    private lateinit var mesh: MockWebServer
    private var meshReachable = true
    private val marker = "fleet-SECRET-tok" // gitleaks:allow (a made-up test marker, not a credential)
    private val router = EndpointRouter(probe = { _, _, _ -> meshReachable }, requireHttpsPublic = false, log = { })
    private val bearers = FleetBearers()
    private val client = FleetHttp.legClient(router, bearers)
    private val auth = mapOf("Authorization" to "Bearer caller-tok")

    @Before fun up() {
        pub = MockWebServer().also { it.start() }
        mesh = MockWebServer().also { it.start() }
        assertTrue(router.set("http://127.0.0.1:${pub.port}/c3-public-api", "http://localhost:${mesh.port}", EndpointPolicy.MESH_FIRST, listOf("/c3bot")))
        bearers.set("127.0.0.1", marker)
    }

    @After fun down() { runCatching { pub.shutdown() }; runCatching { mesh.shutdown() } }

    private val url get() = "http://127.0.0.1:${pub.port}/c3-public-api/c3bot/feed?after=3"
    private fun get(u: String = url) = FleetHttp.routed("GET", u, auth, null, null, 2_000, 2_000, router = router, client = client)

    @Test fun `the mesh answers - the public leg is never called and the callers bearer rides the mesh leg`() {
        mesh.enqueue(MockResponse().setBody("""{"ok":true}"""))
        val r = get()
        assertEquals(200, r.code); assertEquals(EndpointRoute.MESH, r.route); assertEquals("""{"ok":true}""", String(r.body))
        val m = mesh.takeRequest()
        assertEquals("/c3bot/feed?after=3", m.path)
        assertEquals("Bearer caller-tok", m.getHeader("Authorization"))
        assertNull("the fleet bearer header never reaches the mesh host", m.getHeader(FleetHeaders.FLEET))
        assertEquals(0, pub.requestCount)
    }

    @Test fun `a mesh 4xx falls through to the public leg, which carries the callers bearer and the fleet bearer`() {
        mesh.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))
        pub.enqueue(MockResponse().setBody("ok"))
        val r = get()
        assertEquals(200, r.code); assertEquals(EndpointRoute.PUBLIC, r.route)
        val p = pub.takeRequest()
        assertEquals("/c3-public-api/c3bot/feed?after=3", p.path)
        assertEquals("Bearer caller-tok", p.getHeader("Authorization"))
        assertEquals("Bearer $marker", p.getHeader(FleetHeaders.FLEET))
        assertEquals(1, mesh.requestCount)
    }

    @Test fun `a mesh 5xx and a mesh redirect fall through, and the redirect is never followed`() {
        mesh.enqueue(MockResponse().setResponseCode(502))
        pub.enqueue(MockResponse().setBody("a"))
        assertEquals(EndpointRoute.PUBLIC, get().route)
        router.onNetworkChanged()   // re-probe: the failed mesh verdict is cached until then
        mesh.enqueue(MockResponse().setResponseCode(308).setHeader("Location", "https://elsewhere.invalid/c3bot/feed"))
        pub.enqueue(MockResponse().setBody("b"))
        val r = get()
        assertEquals(EndpointRoute.PUBLIC, r.route); assertEquals("b", String(r.body))
        assertEquals(2, mesh.requestCount); assertEquals(2, pub.requestCount)
    }

    @Test fun `a dead mesh goes straight to public`() {
        meshReachable = false
        pub.enqueue(MockResponse().setBody("p"))
        assertEquals(EndpointRoute.PUBLIC, get().route); assertEquals(0, mesh.requestCount)
    }

    @Test fun `a mesh that refuses the connection after the probe falls through for an idempotent call`() {
        mesh.shutdown()
        pub.enqueue(MockResponse().setBody("p"))
        assertEquals(EndpointRoute.PUBLIC, get().route)
    }

    @Test fun `the public legs refusal and its sign-in redirect are the answer, never followed`() {
        meshReachable = false
        pub.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "https://auth.example.invalid/?rd=x"))
        val r = get()
        assertEquals(302, r.code); assertEquals("https://auth.example.invalid/?rd=x", r.location); assertEquals(1, pub.requestCount)
        pub.enqueue(MockResponse().setResponseCode(401).setBody("no"))
        assertEquals(401, get().code)
    }

    @Test fun `a POST body and its type reach the leg byte for byte`() {
        val bytes = byteArrayOf(0, 1, 2, -1)
        mesh.enqueue(MockResponse().setBody("""{"id":"x"}"""))
        val r = FleetHttp.routed("POST", "http://127.0.0.1:${pub.port}/c3-public-api/c3bot/feed/send/file?id=x", auth, bytes, "application/octet-stream", 2_000, 2_000, idempotent = true, router = router, client = client)
        assertEquals(200, r.code)
        val m = mesh.takeRequest()
        assertArrayEquals(bytes, m.body.readByteArray()); assertEquals("application/octet-stream", m.getHeader("Content-Type"))
    }

    @Test fun `a path outside the pairs route paths is one plain leg`() {
        pub.enqueue(MockResponse().setBody("plain"))
        val r = get("http://127.0.0.1:${pub.port}/c3-public-api/other")
        assertNull(r.route); assertEquals(0, mesh.requestCount); assertEquals("/c3-public-api/other", pub.takeRequest().path)
    }

    @Test fun `no leg answering is an IOException`() {
        meshReachable = false
        pub.shutdown()
        try { get(); fail("nothing answered") } catch (e: IOException) { }
    }
}
