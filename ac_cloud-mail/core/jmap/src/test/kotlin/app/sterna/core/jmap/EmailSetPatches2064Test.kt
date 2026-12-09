package app.sterna.core.jmap

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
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
 * #2064 step 3, T4 on the wire: the replay of queued actions is ONE `Email/set` whose updates are patch paths
 * (`keywords/<k>`, `mailboxIds/<id>`), with no `ifInState` (a state guard would fail every replay after any unrelated
 * change on the server). Per-id refusals come back as data, a transport failure as an exception.
 *
 * Planted defects that turn it red: an `ifInState` added to the request; the whole `mailboxIds` map sent instead of
 * patch paths.
 */
class EmailSetPatches2064Test {
    private lateinit var server: MockWebServer
    private val client = JmapClient()

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.shutdown() }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    @Test fun `one Email set of patch paths, no ifInState`() = runBlocking {
        val api = server.url("/jmap/api/").toString()
        server.enqueue(json("""{"capabilities":{"urn:ietf:params:jmap:core":{},"urn:ietf:params:jmap:mail":{}},""" +
            """"accounts":{"A1":{"name":"me","accountCapabilities":{"urn:ietf:params:jmap:mail":{}}}},""" +
            """"primaryAccounts":{"urn:ietf:params:jmap:mail":"A1"},"username":"me","apiUrl":"$api","state":"s1"}"""))
        val auth = BasicAuth("me", "pw")
        val session = client.fetchSession(server.url("/.well-known/jmap").toString(), auth)
        server.takeRequest()
        server.enqueue(json("""{"sessionState":"s1","methodResponses":[["Email/set",{"accountId":"A1","oldState":"e1","newState":"e2",""" +
            """"updated":{"m1":null},"notUpdated":{"m2":{"type":"invalidProperties"}}},"s0"]]}"""))
        val result = client.emailSetPatches(
            session, "A1",
            linkedMapOf(
                "m1" to linkedMapOf("keywords/\$flagged" to true, "mailboxIds/B" to true, "mailboxIds/A" to null),
                "m2" to linkedMapOf("keywords/\$seen" to null),
            ),
            auth,
        )
        val req = server.takeRequest()
        val call = Json.parseToJsonElement(req.body.readUtf8()).jsonObject["methodCalls"]!!.jsonArray
        assertEquals("one method call, one round trip", 1, call.size)
        assertEquals("Email/set", call[0].jsonArray[0].jsonPrimitive.content)
        val args = call[0].jsonArray[1].jsonObject
        assertFalse("ifInState would fail the replay after any unrelated change", args.containsKey("ifInState"))
        val m1 = args["update"]!!.jsonObject["m1"]!!.jsonObject
        assertEquals(setOf("keywords/\$flagged", "mailboxIds/B", "mailboxIds/A"), m1.keys)
        assertEquals(true, m1["keywords/\$flagged"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(JsonNull, m1["mailboxIds/A"])
        assertFalse("the whole mailboxIds map replaces every label", m1.containsKey("mailboxIds"))
        assertEquals(JsonNull, args["update"]!!.jsonObject["m2"]!!.jsonObject["keywords/\$seen"])
        assertEquals(setOf("m1"), result.done)
        assertEquals("invalidProperties", result.failed["m2"])
        assertEquals("e2", result.newState)
    }

    @Test fun `a transport failure is thrown, so the ops stay queued`() = runBlocking {
        val api = server.url("/jmap/api/").toString()
        server.enqueue(json("""{"capabilities":{"urn:ietf:params:jmap:core":{},"urn:ietf:params:jmap:mail":{}},""" +
            """"accounts":{"A1":{"name":"me","accountCapabilities":{"urn:ietf:params:jmap:mail":{}}}},""" +
            """"primaryAccounts":{"urn:ietf:params:jmap:mail":"A1"},"username":"me","apiUrl":"$api","state":"s1"}"""))
        val auth = BasicAuth("me", "pw")
        val session = client.fetchSession(server.url("/.well-known/jmap").toString(), auth)
        server.shutdown()
        val r = runCatching { client.emailSetPatches(session, "A1", mapOf("m1" to mapOf("keywords/\$seen" to true)), auth) }
        assertTrue("expected a thrown transport failure, got $r", r.isFailure)
    }
}
