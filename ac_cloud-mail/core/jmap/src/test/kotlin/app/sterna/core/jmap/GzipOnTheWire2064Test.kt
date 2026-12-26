package app.sterna.core.jmap

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.GzipSink
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * #2064 (design B.5.5, an item marked "to verify, not assumed"): the JMAP client compresses on a weak link.
 *
 * OkHttp asks for gzip and inflates the answer itself ONLY when no one sets `Accept-Encoding` by hand; an interceptor
 * that does turns the transparent decompression off. This test reads the request the REAL client (every interceptor of
 * `defaultHttpClient`) sends, answers it gzip-compressed, and checks the session parses.
 *
 * Planted defects that turn it red: an interceptor or a request builder that sets `Accept-Encoding` (identity or
 * gzip) by hand.
 */
class GzipOnTheWire2064Test {
    private lateinit var server: MockWebServer
    private val client = JmapClient()

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.shutdown() }

    private fun gzip(s: String): Buffer {
        val out = Buffer()
        GzipSink(out).buffer().use { it.writeUtf8(s) }
        return out
    }

    @Test fun `the session request asks for gzip and a gzip answer is inflated`() = runBlocking {
        val api = server.url("/jmap/api/").toString()
        val body = """{"capabilities":{"urn:ietf:params:jmap:core":{},"urn:ietf:params:jmap:mail":{}},""" +
            """"accounts":{"A1":{"name":"me","accountCapabilities":{"urn:ietf:params:jmap:mail":{}}}},""" +
            """"primaryAccounts":{"urn:ietf:params:jmap:mail":"A1"},"username":"me","apiUrl":"$api","state":"s1"}"""
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setHeader("Content-Encoding", "gzip").setBody(gzip(body)))
        val session = client.fetchSession(server.url("/.well-known/jmap").toString(), BasicAuth("me", "pw"))
        val req = server.takeRequest()
        assertEquals("OkHttp's transparent gzip is on", "gzip", req.getHeader("Accept-Encoding"))
        assertEquals("A1", session.mailAccountId())
        assertEquals("s1", session.state)
    }

    @Test fun `no source sets Accept-Encoding by hand`() {
        val roots = listOf(File("src/main"), File("src/commonMain"), File("../data/src/main"), File("../data/src/commonMain"))
        val hits = roots.flatMap { r -> r.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }
            .filter { f -> f.readLines().any { l -> !l.trimStart().startsWith("//") && !l.trimStart().startsWith("*") && l.contains("Accept-Encoding", ignoreCase = true) } }
        assertTrue("these switch OkHttp's gzip off: $hits", hits.isEmpty())
    }
}
