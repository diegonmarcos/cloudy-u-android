package app.sterna.core.jmap

import app.sterna.core.jmap.model.JmapSession
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * #2064 step 7, T15 (design B.5.6): a blob download that a weak link drops resumes where it stopped. The next attempt
 * sends `Range: bytes=<have>-`, a 206 is appended and the final bytes equal the blob; a server that ignores the range
 * (200) restarts the file cleanly, never appends; a 404 is permanent.
 *
 * Planted defects that turn it red: no Range on resume (restart from 0); appending after a 200.
 */
class ResumableBlob2064Test {
    private lateinit var server: MockWebServer
    private val client = JmapClient()
    private val blob = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private lateinit var dir: File

    @Before fun setUp() {
        server = MockWebServer(); server.start()
        dir = java.nio.file.Files.createTempDirectory("blob2064").toFile()
    }

    @After fun tearDown() { server.shutdown(); dir.deleteRecursively() }

    private fun session(): JmapSession = runBlocking {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(
            """{"capabilities":{"urn:ietf:params:jmap:core":{},"urn:ietf:params:jmap:mail":{}},""" +
                """"accounts":{"A1":{"name":"me","accountCapabilities":{"urn:ietf:params:jmap:mail":{}}}},""" +
                """"primaryAccounts":{"urn:ietf:params:jmap:mail":"A1"},"username":"me","apiUrl":"$base/api/",""" +
                """"downloadUrl":"$base/download/{accountId}/{blobId}/{name}?accept={type}","state":"s1"}""",
        ))
        client.fetchSession(server.url("/.well-known/jmap").toString(), BasicAuth("me", "pw")).also { server.takeRequest() }
    }

    /** Answers a Range request with 206 from the asked offset (or 200 when [honourRange] is false); the first plain
     *  request is cut halfway through. */
    private fun dispatch(honourRange: Boolean, cutFirst: Boolean) {
        var first = cutFirst
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val range = request.getHeader("Range")
                if (range != null && honourRange) {
                    val from = range.removePrefix("bytes=").removeSuffix("-").toInt()
                    return MockResponse().setResponseCode(206)
                        .setHeader("Content-Range", "bytes $from-${blob.size - 1}/${blob.size}")
                        .setBody(Buffer().write(blob, from, blob.size - from))
                }
                val r = MockResponse().setBody(Buffer().write(blob))
                if (first) { first = false; r.socketPolicy = SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY }
                return r
            }
        }
    }

    @Test fun `a cut download resumes with Range and ends byte-exact`() {
        val s = session()
        dispatch(honourRange = true, cutFirst = true)
        val dest = File(dir, "a.bin")
        val first = runCatching { client.downloadBlobToFile(s, "A1", "B1", "application/pdf", "a.pdf", BasicAuth("me", "pw"), dest, blob.size.toLong()) }
        assertTrue("the first attempt was cut", first.isFailure)
        val part = File(dest.path + ".part")
        val held = part.length()
        assertTrue("what arrived is kept: $held", held in 1 until blob.size)
        assertFalse(dest.exists())
        val r = client.downloadBlobToFile(s, "A1", "B1", "application/pdf", "a.pdf", BasicAuth("me", "pw"), dest, blob.size.toLong())
        server.takeRequest()
        assertEquals("bytes=$held-", server.takeRequest().getHeader("Range"))
        assertTrue(r.resumed)
        assertArrayEquals(blob, dest.readBytes())
        assertFalse(part.exists())
    }

    @Test fun `a server that ignores the range restarts the file, never appends`() {
        val s = session()
        dispatch(honourRange = false, cutFirst = false)
        val dest = File(dir, "b.bin")
        File(dest.path + ".part").writeBytes(ByteArray(1000) { 9 })
        val r = client.downloadBlobToFile(s, "A1", "B2", null, null, BasicAuth("me", "pw"), dest, blob.size.toLong())
        assertTrue(r.restarted)
        assertFalse(r.resumed)
        assertArrayEquals(blob, dest.readBytes())
    }

    @Test fun `a 404 is permanent`() {
        val s = session()
        server.enqueue(MockResponse().setResponseCode(404))
        val dest = File(dir, "c.bin")
        File(dest.path + ".part").writeBytes(ByteArray(10))
        val r = runCatching { client.downloadBlobToFile(s, "A1", "B3", null, null, BasicAuth("me", "pw"), dest) }
        assertTrue(r.exceptionOrNull() is JmapClient.BlobGoneException)
        assertFalse(File(dest.path + ".part").exists())
    }
}
