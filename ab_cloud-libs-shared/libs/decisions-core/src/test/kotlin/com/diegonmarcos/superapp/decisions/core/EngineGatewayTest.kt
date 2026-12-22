package com.diegonmarcos.superapp.decisions.core

import com.diegonmarcos.superapp.decisions.Http
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * #2217 slice A2: the engine's OWN decisions (the top-level endpoint) through the C3 ML Routing gateway when
 * decisions.json declares a `gateway` block: keyless, attributed (X-C3-Service), today's keyed call after a transport
 * failure or a declared fall-through type, and exactly the old behaviour without the block.
 */
class EngineGatewayTest {

    private val gw = "http://c3-ml-routing-api.mesh.diegonmarcos.com:4190/v1/decisions"
    private val direct = "https://example.test/decisions"

    class Call(val url: String, val token: String?, val headers: Map<String, String>)

    class GwHttp : Http {
        val calls = ArrayList<Call>()
        val replies = HashMap<String, () -> Http.Response>()
        private fun ok(): Http.Response = Http.Response(200, """{"id":"d1","answers":{"ok":{"type":"noul","noul":0.95}},"usage":{"cost":0.0002}}""")
        override fun send(url: String, token: String?, body: String?, timeoutMs: Int) = sendWith(url, token, body, timeoutMs, emptyMap())
        override fun sendWith(url: String, token: String?, body: String?, timeoutMs: Int, headers: Map<String, String>): Http.Response {
            calls.add(Call(url, token, headers))
            return (replies[url] ?: { ok() })()
        }
    }

    private fun root(gateway: JSONObject? = JSONObject().put("endpoint", gw).put("service", "decisions-engine")
        .put("fall_through", org.json.JSONArray(listOf("switched_off", "over_budget", "lane_busy", "no_key")))) =
        Fixtures.block { d -> if (gateway != null) d.put("gateway", gateway) }

    inner class G(r: JSONObject = root(), token: String? = Fixtures.TOKEN) {
        val policy = Policy.parse(r)
        val http = GwHttp()
        val clock = Clock()
        val sink = MemorySink()
        val breaker = CircuitBreaker(policy.breaker.failures, policy.breaker.openS * 1000, clock)
        val engine = Engine(policy, http, { token }, FakeEnv(), Ledger(MemoryStore(), policy.budget, clock),
            AnswerCache(MemoryStore(), policy.cacheMax, clock), breaker, ConsentBook(MemoryStore()), Journal(sink, 50, clock), clock)
        fun decide() = engine.decide(Fixtures.APP, Fixtures.request("ui"))
        fun last() = JSONObject(sink.lines.last())
    }

    private fun gwError(type: String, code: Int) = Http.Response(code, """{"error":{"type":"$type","message":"m"}}""")

    @Test
    fun `the block parses, and an invalid one leaves the engine on its direct call`() {
        val p = Policy.parse(root())
        assertEquals(GatewayRules(gw, "decisions-engine", setOf("switched_off", "over_budget", "lane_busy", "no_key")), p.gateway)
        assertNull(p.gatewayProblem)
        val noService = Policy.parse(root(JSONObject().put("endpoint", gw)))
        assertNull(noService.gateway)
        assertEquals("gateway.service is empty", noService.gatewayProblem)
        val public = Policy.parse(root(JSONObject().put("endpoint", "http://example.com/v1/decisions").put("service", "x")))
        assertNull("cleartext only on a mesh name", public.gateway)
        assertNull(Policy.parse(root(null)).gateway)
    }

    @Test
    fun `the gateway answers keyless and attributed`() {
        val g = G()
        val r = g.decide()
        assertTrue(r.getBoolean("ok"))
        assertEquals(1, g.http.calls.size)
        assertEquals(gw, g.http.calls[0].url)
        assertNull("no key to the gateway", g.http.calls[0].token)
        assertEquals("decisions-engine", g.http.calls[0].headers["X-C3-Service"])
        assertEquals("ui", g.http.calls[0].headers["X-C3-Purpose"])
        assertEquals("c3ml", g.last().getString("provider"))
        assertFalse(g.last().has("tried"))
        assertFalse(g.sink.lines.joinToString().contains(Fixtures.TOKEN))
    }

    @Test
    fun `a zero cap or a switched-off gateway falls through to the keyed direct call`() {
        for (t in listOf("over_budget", "switched_off", "lane_busy", "no_key")) {
            val g = G()
            g.http.replies[gw] = { gwError(t, if (t == "over_budget") 402 else 503) }
            val r = g.decide()
            assertTrue(t, r.getBoolean("ok"))
            assertEquals(listOf(gw, direct), g.http.calls.map { it.url })
            assertEquals(Fixtures.TOKEN, g.http.calls[1].token)
            assertTrue(g.http.calls[1].headers.isEmpty())
            assertEquals("openrouter", g.last().getString("provider"))
            assertEquals("c3ml:$t", g.last().getString("tried"))
            assertFalse(g.breaker.isOpen())
        }
    }

    @Test
    fun `an unreachable gateway falls through, and without a key that is the old no_key`() {
        val g = G()
        g.http.replies[gw] = { throw IOException("no mesh") }
        assertTrue(g.decide().getBoolean("ok"))
        assertEquals("c3ml:network", g.last().getString("tried"))
        val nokey = G(token = null)
        nokey.http.replies[gw] = { gwError("over_budget", 402) }
        val r = nokey.decide()
        assertFalse(r.getBoolean("ok"))
        assertEquals("no_key", r.getString("reason"))
        assertEquals(listOf(gw), nokey.http.calls.map { it.url })
        assertTrue("without a key the gateway alone serves", G(token = null).decide().getBoolean("ok"))
    }

    @Test
    fun `a gateway verdict that is not a fall-through type is the answer and does not trip the breaker`() {
        val g = G()
        g.http.replies[gw] = { gwError("blocked_pii", 422) }
        val r = g.decide()
        assertFalse(r.getBoolean("ok"))
        assertEquals("http", r.getString("reason"))
        assertEquals(listOf(gw), g.http.calls.map { it.url })
        g.decide(); g.decide()
        assertFalse(g.breaker.isOpen())
        // An ordinary direct-call HTTP error still counts, exactly as before.
        val d = G(root(null))
        d.http.replies[direct] = { Http.Response(500, "{}") }
        d.decide(); d.decide()
        assertTrue(d.breaker.isOpen())
    }

    @Test
    fun `without the block the engine makes only today's keyed call`() {
        val g = G(root(null))
        assertTrue(g.decide().getBoolean("ok"))
        assertEquals(listOf(direct), g.http.calls.map { it.url })
        assertEquals(Fixtures.TOKEN, g.http.calls[0].token)
        assertEquals("openrouter", g.last().getString("provider"))
        assertEquals("no_key", G(root(null), token = null).decide().getString("reason"))
    }
}
