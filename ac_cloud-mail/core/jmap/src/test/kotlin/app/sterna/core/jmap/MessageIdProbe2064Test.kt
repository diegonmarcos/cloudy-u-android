package app.sterna.core.jmap

import app.sterna.core.jmap.model.JmapSession
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #2064 step 9, T26 on the wire: the probe is one Email/query on the Message-ID header; found / not found is read from
 * its ids. Planted defect that turns it red: the probe asking without the header filter.
 */
class MessageIdProbe2064Test {
    private lateinit var server: MockWebServer
    private val client = JmapClient()

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.shutdown() }

    private fun session(): JmapSession = runBlocking {
        val api = server.url("/jmap/api/").toString()
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(
            """{"capabilities":{"urn:ietf:params:jmap:core":{},"urn:ietf:params:jmap:mail":{}},""" +
                """"accounts":{"A1":{"name":"me","accountCapabilities":{"urn:ietf:params:jmap:mail":{}}}},""" +
                """"primaryAccounts":{"urn:ietf:params:jmap:mail":"A1"},"username":"me","apiUrl":"$api","state":"s1"}""",
        ))
        client.fetchSession(server.url("/.well-known/jmap").toString(), BasicAuth("me", "pw")).also { server.takeRequest() }
    }

    private fun answer(ids: String) = MockResponse().setHeader("Content-Type", "application/json")
        .setBody("""{"methodResponses":[["Email/query",{"accountId":"A1","queryState":"q","ids":[$ids],"position":0},"q0"]]}""")

    @Test fun `the probe asks by the Message-ID header and reads found or not found`() = runBlocking {
        val s = session()
        server.enqueue(answer("\"M9\""))
        assertTrue(client.emailExistsByMessageId(s, "A1", "<abc@example.org>", BasicAuth("me", "pw")))
        val call = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["methodCalls"]!!.jsonArray[0].jsonArray
        assertEquals("Email/query", call[0].jsonPrimitive.content)
        val header = call[1].jsonObject["filter"]!!.jsonObject["header"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("Message-ID", "<abc@example.org>"), header)
        server.enqueue(answer(""))
        assertFalse(client.emailExistsByMessageId(s, "A1", "abc@example.org", BasicAuth("me", "pw")))
    }
}
