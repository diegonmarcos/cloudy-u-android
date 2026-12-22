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
 * #2217 slice A2 (contract 4): a relay use names its providers in order. The C3 ML Routing gateway (keyless, on its mesh
 * name) is tried first with the use's X-C3-Service; the next provider is tried only after a transport failure or a
 * gateway error type the provider declares in fall_through; never after a refusal about the request (blocked_pii).
 */
class RelayOrderTest {

    private val app = Fixtures.APP
    private val body = """{"model":"m/x","messages":[{"role":"user","content":"hi"}]}"""
    private val answer = """{"choices":[{"message":{"content":"yo"}}],"usage":{"cost":0.003}}"""
    private val gw = "http://c3-ml-routing-api.mesh.diegonmarcos.com:4190/v1/chat/completions"
    private val or = "https://example.test/chat"

    class Call(val url: String, val token: String?, val body: String?, val headers: Map<String, String>)

    inner class OrderHttp : Http {
        val calls = ArrayList<Call>()
        /** url -> what that address does: an answer, or an exception to throw. */
        val replies = HashMap<String, () -> Http.Response>()
        override fun send(url: String, token: String?, body: String?, timeoutMs: Int): Http.Response =
            sendWith(url, token, body, timeoutMs, emptyMap())
        override fun sendWith(url: String, token: String?, body: String?, timeoutMs: Int, headers: Map<String, String>): Http.Response {
            calls.add(Call(url, token, body, headers))
            return (replies[url] ?: { Http.Response(200, answer) })()
        }
    }

    private fun gatewayError(type: String, code: Int) = Http.Response(code, """{"error":{"type":"$type","message":"m"}}""")

    private fun block(tweak: (JSONObject) -> Unit = {}): JSONObject = Fixtures.block { d ->
        d.put("relay", JSONObject("""
        {"providers":{
           "c3ml":{"label":"C3 ML Routing gateway","auth":"none","fall_through":["switched_off","over_budget","lane_busy","no_key"],
                   "endpoints":{"chat":"$gw"}},
           "openrouter":{"label":"OpenRouter","endpoints":{"chat":"$or"}}},
         "timeout_ms":90000,"max_body_bytes":2000,"max_answer_bytes":2000,
         "budget":{"daily_usd_cap":1.0,"per_app_daily_calls":50,"est_call_usd":0.01},
         "suppress":{"metered":false,"offline":true,"battery_saver":false},
         "breaker":{"failures":2,"open_s":60},
         "uses":{
          "chat":{"enabled":true,"max_calls_per_hour":20,"consent":"implicit","content":"text","providers":["c3ml","openrouter"],
                  "service":"relay-search-chat","endpoints":["chat"],"apps":["$app"]},
          "solo":{"enabled":true,"max_calls_per_hour":20,"consent":"implicit","content":"text","provider":"openrouter","endpoints":["chat"],"apps":["$app"]},
          "gwonly":{"enabled":true,"max_calls_per_hour":20,"consent":"implicit","content":"text","providers":["c3ml"],
                  "service":"relay-search-chat","endpoints":["chat"],"apps":["$app"]},
          "noservice":{"enabled":true,"max_calls_per_hour":20,"consent":"implicit","content":"text","providers":["c3ml","openrouter"],"endpoints":["chat"],"apps":["$app"]},
          "twice":{"enabled":true,"max_calls_per_hour":20,"consent":"implicit","content":"text","providers":["openrouter","openrouter"],"endpoints":["chat"],"apps":["$app"]}
         }}"""))
        tweak(d)
    }

    inner class Rig(root: JSONObject = block(), key: String? = Fixtures.TOKEN) {
        val policy = Policy.parse(root)
        val http = OrderHttp()
        val clock = Clock()
        val keys = KeyBook(MemoryStore()).also { if (key != null) it.set("openrouter", key) }
        val sink = MemorySink()
        val journal = Journal(sink, 50, clock)
        val ledger = policy.relay?.let { Ledger(MemoryStore(), it.budget, clock) }
        val breaker = policy.relay?.let { CircuitBreaker(it.breaker.failures, it.breaker.openS * 1000, clock) }
        val relay = RelayEngine(policy.relay, http, keys, FakeEnv(), ledger, breaker, ConsentBook(MemoryStore()), journal, clock)
        fun run(use: String = "chat") = relay.run(app, JSONObject().put("use", use).put("endpoint", "chat"), body.toByteArray())
    }

    private fun reason(a: RelayAnswer) = a.answer.optString("reason")

    @Test
    fun `the declaration reads auth, fall_through, the provider order and the service`() {
        val r = Policy.parse(block()).relay!!
        val c = r.providers.getValue("c3ml")
        assertEquals(RelayProvider.AUTH_NONE, c.auth)
        assertEquals(setOf("switched_off", "over_budget", "lane_busy", "no_key"), c.fallThrough)
        assertEquals(RelayProvider.AUTH_KEY, r.providers.getValue("openrouter").auth)
        assertTrue(r.providers.getValue("openrouter").fallThrough.isEmpty())
        val u = r.uses.getValue("chat")
        assertEquals(listOf("c3ml", "openrouter"), u.providers)
        assertEquals("c3ml", u.provider)
        assertEquals("relay-search-chat", u.service)
        assertEquals(listOf("openrouter"), r.uses.getValue("solo").providers)
        assertEquals("", r.uses.getValue("solo").service)
        assertEquals("provider c3ml is the gateway: the use needs its service id", r.rejected["noservice"])
        assertEquals("providers names a provider twice", r.rejected["twice"])
    }

    @Test
    fun `http is allowed only for a keyless provider on a mesh name`() {
        assertTrue(RelayProvider.addressOk(gw, RelayProvider.AUTH_NONE))
        assertTrue(RelayProvider.addressOk("https://c3-pvt.example/ai/ml/v1/chat/completions", RelayProvider.AUTH_FLEET_BEARER))
        assertFalse("a key never travels over http", RelayProvider.addressOk(gw, RelayProvider.AUTH_KEY))
        assertFalse(RelayProvider.addressOk(gw, RelayProvider.AUTH_FLEET_BEARER))
        assertFalse("a public name is never cleartext", RelayProvider.addressOk("http://example.com/v1", RelayProvider.AUTH_NONE))
        assertFalse(RelayProvider.addressOk("http://.mesh.diegonmarcos.com/v1", RelayProvider.AUTH_NONE))
        assertFalse(RelayProvider.addressOk("http://x.mesh.diegonmarcos.com.evil.test/v1", RelayProvider.AUTH_NONE))
        assertFalse(RelayProvider.addressOk("ftp://x.mesh.diegonmarcos.com/v1", RelayProvider.AUTH_NONE))
        // The whole block is refused when a keyed provider names http, or an auth is unknown.
        assertNull(Policy.parse(block { it.getJSONObject("relay").getJSONObject("providers").getJSONObject("openrouter")
            .getJSONObject("endpoints").put("chat", "http://x.mesh.diegonmarcos.com/chat") }).relay)
        assertNull(Policy.parse(block { it.getJSONObject("relay").getJSONObject("providers").getJSONObject("c3ml").put("auth", "magic") }).relay)
    }

    @Test
    fun `the gateway answers first, keyless, attributed to the use's service`() {
        val r = Rig()
        val a = r.run()
        assertTrue(a.answer.getBoolean("ok"))
        assertEquals("c3ml", a.answer.getString("provider"))
        assertEquals(200, a.answer.getInt("code"))
        assertEquals(1, r.http.calls.size)
        val c = r.http.calls[0]
        assertEquals(gw, c.url)
        assertNull("no key goes to the gateway", c.token)
        assertEquals("relay-search-chat", c.headers["X-C3-Service"])
        assertEquals("chat", c.headers["X-C3-Purpose"])
        assertEquals(body, c.body)
        assertEquals("yo", JSONObject(String(a.body!!)).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content"))
        assertTrue(r.sink.lines.last().contains("\"provider\":\"c3ml\""))
        assertFalse(r.sink.lines.last().contains("tried"))
    }

    @Test
    fun `a zero cap at the gateway falls through to today's direct call with the key`() {
        val r = Rig()
        r.http.replies[gw] = { gatewayError("over_budget", 402) }
        val a = r.run()
        assertTrue(a.answer.getBoolean("ok"))
        assertEquals("openrouter", a.answer.getString("provider"))
        assertEquals(200, a.answer.getInt("code"))
        assertEquals(listOf(gw, or), r.http.calls.map { it.url })
        assertEquals(Fixtures.TOKEN, r.http.calls[1].token)
        assertTrue("the direct call carries no gateway header", r.http.calls[1].headers.isEmpty())
        val line = r.sink.lines.last()
        assertTrue(line, line.contains("\"tried\":[\"c3ml:over_budget\"]"))
        assertTrue(line.contains("\"provider\":\"openrouter\""))
        assertFalse("the journal carries no key", line.contains(Fixtures.TOKEN))
    }

    @Test
    fun `every declared fall-through type moves on, a switched-off gateway included`() {
        for (t in listOf("switched_off", "lane_busy", "no_key")) {
            val r = Rig()
            r.http.replies[gw] = { gatewayError(t, 503) }
            assertEquals(t, "openrouter", r.run().answer.getString("provider"))
            assertFalse("$t is not a breaker failure", r.breaker!!.isOpen())
        }
    }

    @Test
    fun `blocked_pii and request errors are answers, never retried elsewhere`() {
        for ((t, code) in listOf("blocked_pii" to 422, "bad_request" to 400, "upstream_error" to 502)) {
            val r = Rig()
            r.http.replies[gw] = { gatewayError(t, code) }
            val a = r.run()
            assertTrue(a.answer.getBoolean("ok"))
            assertEquals("c3ml", a.answer.getString("provider"))
            assertEquals(code, a.answer.getInt("code"))
            assertEquals("$t stays at the gateway", 1, r.http.calls.size)
        }
        // A gateway 5xx with its typed body is the gateway's own verdict, not a transport failure of the relay.
        val r = Rig()
        r.http.replies[gw] = { gatewayError("upstream_error", 502) }
        r.run(); r.run()
        assertFalse(r.breaker!!.isOpen())
    }

    @Test
    fun `a gateway that cannot be reached falls through, and both down is the network refusal`() {
        val r = Rig()
        r.http.replies[gw] = { throw IOException("no route to the mesh") }
        val a = r.run()
        assertEquals("openrouter", a.answer.getString("provider"))
        assertTrue(r.sink.lines.last().contains("\"tried\":[\"c3ml:network\"]"))
        assertFalse(r.breaker!!.isOpen())

        val d = Rig()
        d.http.replies[gw] = { throw IOException("down") }
        d.http.replies[or] = { throw IOException("down") }
        val b = d.run()
        assertFalse(b.answer.getBoolean("ok"))
        assertEquals("network", reason(b))
        assertTrue(d.sink.lines.last().contains("\"tried\":[\"c3ml:network\",\"openrouter:network\"]"))
        d.run()
        assertTrue("one breaker failure per call, not per provider", d.breaker!!.isOpen())
    }

    @Test
    fun `no key on the phone keeps today's wording when the gateway passes the call on`() {
        val r = Rig(key = null)
        r.http.replies[gw] = { gatewayError("over_budget", 402) }
        val a = r.run()
        assertFalse(a.answer.getBoolean("ok"))
        assertEquals("no_key", reason(a))
        assertEquals(RelayEngine.noKey("OpenRouter"), a.answer.getString("message"))
        assertEquals("the keyless gateway was still tried", listOf(gw), r.http.calls.map { it.url })
        // Without a key the gateway alone still serves a call it accepts.
        val ok = Rig(key = null)
        assertEquals("c3ml", ok.run().answer.getString("provider"))
    }

    @Test
    fun `a gateway-only use returns the gateway's verdict as the answer`() {
        val r = Rig(key = null)
        r.http.replies[gw] = { gatewayError("over_budget", 402) }
        val a = r.run("gwonly")
        assertTrue(a.answer.getBoolean("ok"))
        assertEquals(402, a.answer.getInt("code"))
        assertEquals("c3ml", a.answer.getString("provider"))
    }

    @Test
    fun `a single-provider use behaves exactly as contract 3`() {
        val r = Rig()
        val a = r.run("solo")
        assertEquals("openrouter", a.answer.getString("provider"))
        assertEquals(listOf(or), r.http.calls.map { it.url })
        assertEquals(Fixtures.TOKEN, r.http.calls[0].token)
        val none = Rig(key = null)
        assertEquals("no_key", reason(none.run("solo")))
        assertTrue(none.http.calls.isEmpty())
    }

    @Test
    fun `status lists the order and a keyless gateway counts as a usable key`() {
        val r = Rig(key = null)
        val s = r.relay.status(app).getJSONObject("uses")
        assertEquals("[\"c3ml\",\"openrouter\"]", s.getJSONObject("chat").getJSONArray("providers").toString())
        assertTrue(s.getJSONObject("chat").getBoolean("key_present"))
        assertFalse(s.getJSONObject("solo").getBoolean("key_present"))
    }

    @Test
    fun `the AI keys screen lists only providers that hold a key`() {
        assertEquals(mapOf("openrouter" to "OpenRouter"), Policy.parse(block()).relay!!.labels())
        val bearer = Policy.parse(block { it.getJSONObject("relay").getJSONObject("providers").getJSONObject("c3ml")
            .put("auth", "fleet-bearer").getJSONObject("endpoints").put("chat", "https://c3-pvt.example/ai/ml/v1/chat/completions") }).relay!!
        assertEquals(setOf("c3ml", "openrouter"), bearer.labels().keys)
    }

    @Test
    fun `a fleet-bearer gateway sends its bearer and needs one`() {
        val root = block { it.getJSONObject("relay").getJSONObject("providers").getJSONObject("c3ml")
            .put("auth", "fleet-bearer").getJSONObject("endpoints").put("chat", "https://c3-pvt.example/ai/ml/v1/chat/completions") }
        val r = Rig(root)
        r.keys.set("c3ml", "ft_bearer_value")
        val a = r.run()
        assertEquals("c3ml", a.answer.getString("provider"))
        assertEquals("ft_bearer_value", r.http.calls[0].token)
        assertEquals("relay-search-chat", r.http.calls[0].headers["X-C3-Service"])
        val nobearer = Rig(root)
        assertEquals("openrouter", nobearer.run().answer.getString("provider"))
        assertEquals(listOf(or), nobearer.http.calls.map { it.url })
    }

    @Test
    fun `the gateway may be declared in gateway_providers, where contract-3 engines never look`() {
        val moved = block { d ->
            val relay = d.getJSONObject("relay")
            val c = relay.getJSONObject("providers").remove("c3ml")
            relay.put("gateway_providers", JSONObject().put("c3ml", c))
        }
        val r = Policy.parse(moved).relay!!
        assertEquals(setOf("openrouter", "c3ml"), r.providers.keys)
        assertEquals(RelayProvider.AUTH_NONE, r.providers.getValue("c3ml").auth)
        assertTrue(r.rejected["chat"] == null)
        assertEquals("c3ml", Rig(moved).run().answer.getString("provider"))
        // The same id in both blocks is refused (the whole relay block, as any other malformed declaration).
        val twice = block { d -> d.getJSONObject("relay").put("gateway_providers",
            JSONObject().put("openrouter", JSONObject().put("label", "x").put("endpoints", JSONObject().put("chat", "https://e.test/x")))) }
        val p = Policy.parse(twice)
        assertNull(p.relay)
        assertEquals("relay.gateway_providers.openrouter is declared twice", p.relayProblem)
    }

    @Test
    fun `errorType reads only the gateway's typed error`() {
        assertEquals("over_budget", RelayEngine.errorType("""{"error":{"type":"over_budget"}}"""))
        assertNull(RelayEngine.errorType("""{"error":{"message":"provider said no"}}"""))
        assertNull(RelayEngine.errorType("""{"choices":[]}"""))
        assertNull(RelayEngine.errorType("not json"))
        assertNull(RelayEngine.errorType("""{"error":{"type":""}}"""))
    }
}
