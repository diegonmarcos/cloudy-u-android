package app.sterna.core.jmap

import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #2064 step 7, T27 on the wire (design B.9 "Counting"): a counted run sees every byte the JMAP client moves (the core's
 * transport uses the same client), and a run past its budget sends nothing.
 *
 * Planted defects that turn it red: the interceptor not installed; the refusal ignored.
 */
class ByteCount2064Test {
    private lateinit var server: MockWebServer
    private val client = JmapClient()

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.shutdown() }

    private fun sessionBody(): String {
        val api = server.url("/jmap/api/").toString()
        return """{"capabilities":{"urn:ietf:params:jmap:core":{},"urn:ietf:params:jmap:mail":{}},""" +
            """"accounts":{"A1":{"name":"me","accountCapabilities":{"urn:ietf:params:jmap:mail":{}}}},""" +
            """"primaryAccounts":{"urn:ietf:params:jmap:mail":"A1"},"username":"me","apiUrl":"$api","state":"s1"}"""
    }

    @Test fun `a counted run sees the bytes of its requests`() = runBlocking {
        val body = sessionBody()
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body))
        var down = 0L
        val sink = object : ByteCount.Sink { override fun count(downBytes: Long, upBytes: Long) { down += downBytes } }
        withContext(ByteCount.current.asContextElement(sink)) {
            client.fetchSession(server.url("/.well-known/jmap").toString(), BasicAuth("me", "pw"))
        }
        assertEquals(body.toByteArray().size.toLong(), down)
    }

    @Test fun `a refused run sends nothing`() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(sessionBody()))
        val sink = object : ByteCount.Sink {
            override fun count(downBytes: Long, upBytes: Long) {}
            override fun admit() = false
        }
        val r = withContext(ByteCount.current.asContextElement(sink)) {
            runCatching { client.fetchSession(server.url("/.well-known/jmap").toString(), BasicAuth("me", "pw")) }
        }
        assertTrue("expected a refusal, got $r", r.isFailure)
        assertEquals("nothing left the phone", 0, server.requestCount)
    }

    @Test fun `unbound, nothing is counted and nothing refused`() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(sessionBody()))
        client.fetchSession(server.url("/.well-known/jmap").toString(), BasicAuth("me", "pw"))
        assertEquals(1, server.requestCount)
    }
}
