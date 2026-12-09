package app.sterna.core.jmap

import app.sterna.core.jmap.model.JmapSession
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #2064 step 4, T14 (design B.5.5): a response cut mid-stream still stores the objects that arrived whole, and the body
 * chunk is ONE Email/get carrying the headers (no second request whose failure would void the first).
 *
 * Planted defects that turn it red: the whole response parsed before anything is kept (a cut keeps nothing); the
 * headers asked in a separate request.
 */
class BodyChunkCut2064Test {
    private lateinit var server: MockWebServer
    private val client = JmapClient()

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.shutdown() }

    private fun obj(i: Int) = """{"id":"m$i","subject":"brace { and \"quote\" } $i","headers":[{"name":"X-Original-From","value":"o$i@example.org"}]}"""

    @Test fun `a cut after three whole objects keeps exactly three`() {
        val whole = """{"methodResponses":[["Email/get",{"accountId":"A1","state":"s","list":[""" + (1..10).joinToString(",") { obj(it) } + "]},\"g0\"]]}"
        val cutAt = whole.indexOf(obj(4)) + obj(4).length / 2
        val got = PartialJmapList.completeObjects(whole.substring(0, cutAt))
        assertEquals(3, got.size)
        assertEquals(obj(3), got[2])
        assertEquals(10, PartialJmapList.completeObjects(whole).size)
        assertEquals("before the list began nothing is whole", 0, PartialJmapList.completeObjects(whole.substring(0, 40)).size)
    }

    private fun session(): JmapSession = runBlocking {
        val api = server.url("/jmap/api/").toString()
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(
            """{"capabilities":{"urn:ietf:params:jmap:core":{},"urn:ietf:params:jmap:mail":{}},""" +
                """"accounts":{"A1":{"name":"me","accountCapabilities":{"urn:ietf:params:jmap:mail":{}}}},""" +
                """"primaryAccounts":{"urn:ietf:params:jmap:mail":"A1"},"username":"me","apiUrl":"$api","state":"s1"}""",
        ))
        client.fetchSession(server.url("/.well-known/jmap").toString(), BasicAuth("me", "pw")).also { server.takeRequest() }
    }

    @Test fun `the client returns the whole objects of a cut response with the cut`() = runBlocking {
        val s = session()
        val big = (1..40).joinToString(",") { obj(it).replace("brace", "x".repeat(2000)) }
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
            .setBody("""{"methodResponses":[["Email/get",{"accountId":"A1","state":"s","list":[$big],"notFound":[]},"g0"]]}""")
            .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        val chunk = client.getEmailsWithBodyChunk(s, "A1", (1..40).map { "m$it" }, BasicAuth("me", "pw"))
        assertNotNull("the cut is reported", chunk.cut)
        assertTrue("the objects that arrived whole are kept: ${chunk.emails.size}", chunk.emails.size in 1..39)
        assertEquals((1..chunk.emails.size).map { "m$it" }, chunk.emails.map { it.id })
        assertEquals("o1@example.org", chunk.emails.first().headers.first().value)
    }

    @Test fun `one request carries bodies and headers`() = runBlocking {
        val s = session()
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
            .setBody("""{"methodResponses":[["Email/get",{"accountId":"A1","state":"s","list":[${obj(1)}],"notFound":[]},"g0"]]}"""))
        val chunk = client.getEmailsWithBodyChunk(s, "A1", listOf("m1"), BasicAuth("me", "pw"))
        assertNull(chunk.cut)
        assertEquals(1, chunk.emails.size)
        val req = server.takeRequest().body.readUtf8()
        assertTrue("the headers ride in the body request: $req", req.contains("\"headers\""))
        assertTrue(req.contains("\"bodyValues\""))
        assertEquals("one round trip", 2, server.requestCount)
    }
}
