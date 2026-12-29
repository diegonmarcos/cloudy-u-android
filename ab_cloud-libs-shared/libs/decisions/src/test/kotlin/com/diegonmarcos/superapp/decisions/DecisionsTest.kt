package com.diegonmarcos.superapp.decisions

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

private fun element(v: Any): JsonElement = when (v) {
    is JsonElement -> v
    is String -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    else -> error("not JSON: $v")
}

private fun obj(vararg pairs: Pair<String, Any>) = JsonObject(pairs.associate { it.first to element(it.second) })
private fun parsed(text: String) = Json.parseToJsonElement(text).jsonObject
private fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content
private fun JsonObject.sub(k: String) = getValue(k).jsonObject

/**
 * The shared Decisions client against a MOCK DECISIONS SERVER on loopback, over the same UrlHttp
 * the phone uses: the request shape and bearer header, and every way a call fails soft.
 */
class DecisionsTest {
    private lateinit var server: HttpServer
    private val bodies = mutableListOf<String>()
    private val auth = mutableListOf<String?>()
    private val methods = mutableListOf<String>()
    @Volatile private var reply = 200 to "{}"

    @Before fun up() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            synchronized(bodies) {
                bodies += ex.requestBody.readBytes().toString(Charsets.UTF_8)
                auth += ex.requestHeaders.getFirst("Authorization")
                methods += ex.requestMethod
            }
            val (code, body) = reply
            val b = body.toByteArray()
            ex.sendResponseHeaders(code, b.size.toLong())
            ex.responseBody.use { it.write(b) }
        }
        server.start()
    }

    @After fun down() = server.stop(0)

    private val url get() = "http://127.0.0.1:${server.address.port}/api/alpha/decisions"
    private fun key(tail: String) = listOf("sk", "or", tail).joinToString("-")
    private val qs = obj("kind" to obj("type" to "choice", "instructions" to "Which?", "criteria" to obj("a" to "A", "b" to "B")))
    private val none = buildJsonObject { }

    @Test fun `a call posts model, state and questions with the token as bearer, and reads usage`() {
        reply = 200 to obj("id" to "gen-9", "answers" to obj("kind" to obj("type" to "choice", "choice" to "b",
            "probabilities" to obj("a" to 0.3, "b" to 0.7))), "usage" to obj("cost" to 0.00002, "input_tokens" to 120)).toString()
        var t = 1000L
        val d = Decisions.post(url, 2000, UrlHttp, key("abc-123456789"), "m/x", obj("request" to "hi"), qs) { t.also { t += 40 } }
        assertTrue(d.error, d.ok)
        val sent = parsed(bodies.single())
        assertEquals("m/x", sent.str("model"))
        assertEquals("hi", sent.sub("state").str("request"))
        assertEquals("choice", sent.sub("questions").sub("kind").str("type"))
        assertEquals("Bearer ${key("abc-123456789")}", auth.single())
        assertEquals("POST", methods.single())
        assertEquals(200, d.status)
        assertEquals("gen-9", d.id)
        assertEquals(0.00002, d.cost!!, 0.0)
        assertEquals(120, d.inputTokens)
        assertEquals(40L, d.latencyMs)
        assertEquals(listOf("b" to 0.7, "a" to 0.3), d.options("kind").map { it.key to it.p })
        assertEquals("b", Decisions.pick(d.answers!!.sub("kind"), setOf("a", "b"))!!.key)
        val j = d.toJson()
        assertTrue(j.getValue("ok").jsonPrimitive.boolean)
        // #2463 field parity with the org.json record: every key, in the same order, and the request is what was sent
        assertEquals(listOf("model", "ok", "status", "latency_ms", "id", "cost", "input_tokens", "error", "request", "answers"), j.keys.toList())
        assertEquals(sent, j.sub("request"))
        assertEquals(sent, parsed(d.shownRequest(url).substringAfter("\n\n")))
        assertFalse(j.toString().contains("abc-123456789"))
        assertTrue(d.shownRequest(url).contains("Bearer ${Decision.REDACTED}"))
        assertFalse(d.shownRequest(url).contains("abc-123456789"))
    }

    @Test fun `no usage means no cost, and a non-number cost is ignored`() {
        reply = 200 to obj("answers" to none, "usage" to obj("cost" to "free")).toString()
        val d = Decisions.post(url, 2000, UrlHttp, "k", "m", none, qs)
        assertTrue(d.ok)
        assertNull(d.cost)
        assertNull(d.inputTokens)
        assertEquals("", d.id)
        assertEquals(JsonNull, d.toJson()["cost"])
    }

    @Test fun `every failure is a reason, never an exception`() {
        val noToken = Decisions.post(url, 2000, UrlHttp, " ", "m", none, qs)
        assertFalse(noToken.ok); assertTrue(noToken.error.startsWith("no OpenRouter token")); assertTrue(bodies.isEmpty())
        assertEquals(0, noToken.status)
        reply = 401 to """{"error":{"message":"No auth credentials found"}}"""
        assertEquals("HTTP 401: No auth credentials found", Decisions.post(url, 2000, UrlHttp, "k", "m", none, qs).error)
        reply = 502 to "<html>bad gateway</html>"
        assertEquals("HTTP 502: <html>bad gateway</html>", Decisions.post(url, 2000, UrlHttp, "k", "m", none, qs).error)
        reply = 299 to "not json"
        assertEquals("the answer is not JSON", Decisions.post(url, 2000, UrlHttp, "k", "m", none, qs).error)
        reply = 200 to """{"id":"x"}"""
        val noAnswers = Decisions.post(url, 2000, UrlHttp, "k", "m", none, qs)
        assertEquals("the answer carries no answers object", noAnswers.error)
        assertEquals(200, noAnswers.status)
        assertTrue(noAnswers.options("kind").isEmpty())
        reply = 300 to "{}"
        assertFalse(Decisions.post(url, 2000, UrlHttp, "k", "m", none, qs).ok)
        val dead = Decisions.post("http://127.0.0.1:1/x", 500, UrlHttp, "k", "m", none, qs)
        assertTrue(dead.error, dead.error.startsWith("network: "))
        val boom = Decisions.post(url, 2000, object : Http {
            override fun send(url: String, token: String?, body: String?, timeoutMs: Int): Http.Response = throw IllegalStateException("tls")
        }, "k", "m", none, qs)
        assertEquals("network: IllegalStateException: tls", boom.error)
    }

    @Test fun `a GET carries the token and no body`() {
        reply = 200 to """{"data":{}}"""
        val r = UrlHttp.send(url, "k", null, 2000)
        assertEquals(200, r.code)
        assertEquals("GET", methods.single())
        assertEquals("", bodies.single())
        UrlHttp.send(url, null, null, 2000)
        assertNull(auth.last())
    }

    @Test fun `options read noul, choice and score, most probable first, and refuse bad probabilities`() {
        assertEquals(listOf("no" to 0.75, "yes" to 0.25), Decisions.options(obj("type" to "noul", "noul" to 0.25)).map { it.label to it.p })
        assertTrue(Decisions.options(obj("type" to "noul", "noul" to 1.5)).isEmpty())
        assertTrue(Decisions.options(obj("type" to "noul", "noul" to true)).isEmpty())
        assertTrue(Decisions.options(obj("type" to "noul", "noul" to "0.5")).isEmpty())
        assertTrue(Decisions.options(obj("type" to "noul")).isEmpty())
        val score = obj("type" to "score", "probabilities" to obj("0" to 0.1, "1" to 0.9), "legend" to obj("1" to "high"))
        assertEquals(listOf("high" to 0.9, "0" to 0.1), Decisions.options(score).map { it.label to it.p })
        assertTrue(Decisions.options(obj("type" to "choice", "probabilities" to obj("a" to -0.1))).isEmpty())
        assertTrue(Decisions.options(obj("type" to "choice", "probabilities" to none)).isEmpty())
        assertTrue(Decisions.options(obj("type" to "choice")).isEmpty())
        assertTrue(Decisions.options(null).isEmpty())
        assertTrue(Decisions.isP(0) && Decisions.isP(1.0) && !Decisions.isP(1.0001) && !Decisions.isP(Double.NaN) && !Decisions.isP("0.5") && !Decisions.isP(null))
        assertTrue(Decisions.isP(JsonPrimitive(0.5)) && !Decisions.isP(JsonPrimitive("0.5")) && !Decisions.isP(JsonPrimitive(true)) && !Decisions.isP(JsonNull))
    }

    @Test fun `pick trusts only a choice inside the allowed set with a usable probability`() {
        val a = obj("type" to "choice", "choice" to "x", "probabilities" to obj("x" to 0.6, "y" to 0.4))
        assertEquals(0.6, Decisions.pick(a, setOf("x", "y"))!!.p, 0.0)
        assertNull(Decisions.pick(a, setOf("y")))
        assertNull(Decisions.pick(obj("choice" to 3), setOf("3")))
        assertNull(Decisions.pick(null, setOf("x")))
        assertNull(Decisions.pick(JsonObject(a + ("probabilities" to obj("y" to 1.0))), setOf("x", "y")))
    }

    @Test fun `mask, cost estimate, api error and the options record`() {
        assertEquals("—", Decisions.mask(null))
        assertEquals("—", Decisions.mask(" "))
        assertEquals("…••••", Decisions.mask("12345678"))
        assertEquals("sk-or-…6789", Decisions.mask(key("v1-0123456789")))
        assertNull(Decisions.estimateCost(none, null))
        assertEquals(1.0, Decisions.estimateCost(none, 1.0)!!, 0.0) // "{}" = 2 chars = 1 token
        assertEquals(3.0, Decisions.estimateCost(obj("ab" to "c"), 1.0)!!, 0.0) // {"ab":"c"} = 10 chars = 3 tokens
        assertEquals("nope", Decisions.apiError("""{"error":{"message":"nope"}}"""))
        assertEquals("x".repeat(200), Decisions.apiError("x".repeat(500)))
        val rec: JsonArray = Decisions.optionsJson(listOf(Option("a", "A", 0.5)))
        assertEquals(1, rec.size)
        assertEquals("A", rec[0].jsonObject.str("label"))
        assertEquals(0.5, rec[0].jsonObject.getValue("p").jsonPrimitive.double, 0.0)
        assertEquals("[]", Decisions.optionsJson(emptyList()).toString())
    }
}
