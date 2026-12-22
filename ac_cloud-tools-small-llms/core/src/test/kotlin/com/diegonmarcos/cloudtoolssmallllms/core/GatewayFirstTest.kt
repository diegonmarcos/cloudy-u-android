package com.diegonmarcos.cloudtoolssmallllms.core

import com.diegonmarcos.superapp.decisions.Http
import com.diegonmarcos.superapp.modelcatalogue.ModelCatalogue
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException

/**
 * #2217 A5 (Tools) the C3 ML Routing gateway in front of the chat, decisions and key doors, against THIS build.json and
 * recorded answers: [Wire] plays both the gateway (on [BASE]) and OpenRouter, and records every call with its headers.
 * Each fall-through rule of the plan (8.4) is pinned, including the refusals that must NOT reach the old road.
 */
class GatewayFirstTest {
    private val cfg = ToolsConfig.parse(JSONObject(File("../build.json").readText()).getJSONObject("tools").toString())
    private fun fixture(name: String) = javaClass.getResource("/fixtures/$name")!!.readText()
    private val catalogue = ModelCatalogue.parse(javaClass.getResource("/" + ModelCatalogue.ASSET)!!.readText())
    private val book = PriceBook { id ->
        catalogue.sections.filter { it.chat }.flatMap { it.rows }.firstOrNull { it.id == id }?.snapshot
            ?.takeIf { it.input != null && it.output != null }?.let { Price(it.input!!, it.output!!) }
    }
    private val registry = TaskRegistry(cfg, book)

    /** Fake keys are assembled at run time, so no key-shaped literal trips the leak scan. */
    private val key = listOf("sk", "or", "v1", "test0123456789abcdef").joinToString("-")

    data class Call(val url: String, val token: String?, val body: String?, val headers: Map<String, String>)

    /** [gateway] answers every call to [BASE] (null = transport failure); [openRouter] every other one (null = transport failure). */
    private class Wire(val gateway: ((String) -> Pair<Int, String>)?, val openRouter: ((String) -> Pair<Int, String>)?) : Http {
        val calls = mutableListOf<Call>()
        override fun send(url: String, token: String?, body: String?, timeoutMs: Int): Http.Response = sendWith(url, token, body, timeoutMs, emptyMap())
        override fun sendWith(url: String, token: String?, body: String?, timeoutMs: Int, headers: Map<String, String>): Http.Response {
            calls += Call(url, token, body, headers)
            val side = if (url.startsWith(BASE)) gateway else openRouter
            val r = side?.invoke(url) ?: throw IOException("no route to $url")
            return Http.Response(r.first, r.second)
        }
    }

    private fun never(why: String): (String) -> Pair<Int, String> = { throw AssertionError(why) }
    private fun err(type: String, msg: String = type) = JSONObject().put("error", JSONObject().put("type", type).put("message", msg)).toString()
    private fun doors(w: Wire, base: String = BASE) = GatewayFirstHttp(w, base, cfg.gateway, cfg.openRouter)
    private fun flow(http: Http, token: String?) = ToolsFlow(cfg, http, { token }, book, { registry }, { ToolsConfig.AUTO }, { true })
    private val worker = { OpenRouterChat.workerBody(cfg, cfg.task("translate")!!, cfg.task("translate")!!.worker, emptyMap(), "see you") }

    // ── the declaration ──────────────────────────────────────────────────────────────────────

    @Test fun `build json declares the gateway block, the service the gateway declares, and only safe fall-throughs`() {
        assertEquals("small-llms", cfg.gateway.service)
        assertEquals("/v1/chat/completions", cfg.gateway.chatPath)
        assertEquals("/v1/decisions", cfg.gateway.decisionsPath)
        assertEquals("/v1/key", cfg.gateway.keyPath)
        assertEquals(setOf("switched_off", "over_budget", "lane_busy", "no_key", "auth_unavailable", "no_kek"), cfg.gateway.fallThrough)
    }

    @Test fun `a fall-through that would let the old road bypass a refusal, a bad path or an empty list is refused at parse`() {
        val base = JSONObject(File("../build.json").readText()).getJSONObject("tools")
        fun bad(edit: (JSONObject) -> Unit, why: String) {
            val o = JSONObject(base.toString()); edit(o.getJSONObject("c3ml"))
            try { ToolsConfig.parse(o.toString()); fail(why) } catch (e: IllegalArgumentException) { assertTrue(e.message, e.message!!.contains("c3ml")) }
        }
        ToolsConfig.NEVER_FALL_THROUGH.forEach { t -> bad({ it.getJSONArray("fall_through").put(t) }, "fall_through $t accepted") }
        bad({ it.put("fall_through", org.json.JSONArray()) }, "empty fall_through accepted")
        bad({ it.put("chat_path", cfg.openRouter.chatUrl) }, "a URL as a gateway path accepted")
        bad({ it.put("service", "Small LLMs") }, "a non-id service accepted")
    }

    // ── the gateway answers ──────────────────────────────────────────────────────────────────

    @Test fun `chat goes to the gateway first, keyless and attributed, and the reply reads as the direct one`() {
        val w = Wire({ 200 to fixture("chat-worker-translate.json") }, never("the old road was used"))
        val d = doors(w)
        val r = OpenRouterChat.post(d, cfg.openRouter.chatUrl, key, worker(), 1000)
        assertTrue(r.ok); assertEquals("Bis morgen um 9 Uhr.", r.text)
        assertEquals(1, w.calls.size)
        val c = w.calls.single()
        assertEquals(BASE + "/v1/chat/completions", c.url)
        assertNull("no token to the gateway", c.token)
        assertEquals("small-llms", c.headers[GatewayFirstHttp.SERVICE_HEADER])
        assertFalse("the token is in no header", c.headers.values.any { it.contains(key) })
        assertEquals(GatewayFirstHttp.GATEWAY, d.lastRoute)
    }

    @Test fun `with no token saved a whole turn still answers through the gateway (Jev on its decisions door, then the worker)`() {
        val w = Wire({ u -> if (u.endsWith("/v1/decisions")) 200 to fixture("jev-route.json") else 200 to fixture("chat-worker-translate.json") }, null)
        val t = flow(doors(w), token = null).send("Translate to German: see you tomorrow at 9") as ToolsFlow.Turn.Answered
        assertEquals("translate", t.answer.task)
        assertEquals(listOf(BASE + "/v1/decisions", BASE + "/v1/chat/completions"), w.calls.map { it.url })
        w.calls.forEach { assertNull(it.token); assertEquals("small-llms", it.headers[GatewayFirstHttp.SERVICE_HEADER]) }
    }

    @Test fun `the key test reads the gateway's key with no token`() {
        val w = Wire({ 200 to fixture("key.json") }, null)
        val k = OpenRouterChat.keyInfo(doors(w), cfg.openRouter.keyUrl, null, 1000)
        assertTrue(k.error, k.ok); assertEquals("phone", k.label)
        assertEquals(BASE + "/v1/key", w.calls.single().url)
    }

    // ── fall through to the old road ─────────────────────────────────────────────────────────

    @Test fun `every declared fall-through type, a transport failure and an untyped 5xx reach the old road with the token`() {
        val cases: List<Pair<String, ((String) -> Pair<Int, String>)?>> =
            cfg.gateway.fallThrough.map { t -> t to { _: String -> 402 to err(t) } } +
                listOf("transport" to null, "untyped 503" to { _: String -> 503 to "<html>bad gateway</html>" })
        for ((why, gw) in cases) {
            val w = Wire(gw, { 200 to fixture("chat-worker-translate.json") })
            val d = doors(w)
            val r = OpenRouterChat.post(d, cfg.openRouter.chatUrl, key, worker(), 1000)
            assertTrue(why, r.ok)
            assertEquals(why, listOf(BASE + "/v1/chat/completions", cfg.openRouter.chatUrl), w.calls.map { it.url })
            assertEquals(why, key, w.calls[1].token)
            assertEquals(why, GatewayFirstHttp.OPENROUTER, d.lastRoute)
        }
    }

    @Test fun `a refusal about the request is the answer and never reaches the old road, even with a token`() {
        for (t in ToolsConfig.NEVER_FALL_THROUGH + "upstream_error") {
            val w = Wire({ 422 to err(t, "refused: $t") }, never("old road used after $t"))
            val r = OpenRouterChat.post(doors(w), cfg.openRouter.chatUrl, key, worker(), 1000)
            assertFalse(t, r.ok)
            assertTrue(r.error, r.error!!.contains("refused: $t"))
            assertEquals(t, 1, w.calls.size)
        }
    }

    @Test fun `with no token a fall-through shows the gateway's own reason, and a transport failure says network`() {
        val over = Wire({ 402 to err("over_budget", "over the daily budget of small-llms (0 USD)") }, never("no token, no old road"))
        val r = OpenRouterChat.post(doors(over), cfg.openRouter.chatUrl, null, worker(), 1000)
        assertTrue(r.error, r.error!!.contains("HTTP 402") && r.error!!.contains("budget"))
        val down = Wire(null, never("no token, no old road"))
        val n = OpenRouterChat.post(doors(down), cfg.openRouter.chatUrl, null, worker(), 1000)
        assertTrue(n.error, n.error!!.startsWith("network:"))
    }

    @Test fun `a build with no gateway address goes the old road and still needs the token`() {
        val w = Wire(never("no gateway declared"), { 200 to fixture("chat-worker-translate.json") })
        val d = doors(w, base = "")
        assertFalse(d.usable); assertTrue(OpenRouterChat.needsToken(d))
        assertEquals(OpenRouterChat.NO_TOKEN, OpenRouterChat.post(d, cfg.openRouter.chatUrl, null, worker(), 1000).error)
        assertEquals(OpenRouterChat.NO_TOKEN, (flow(d, null).send("hello") as ToolsFlow.Turn.Failed).reason)
        assertTrue(OpenRouterChat.post(d, cfg.openRouter.chatUrl, key, worker(), 1000).ok)
        assertEquals(cfg.openRouter.chatUrl, w.calls.single().url)
        assertEquals(GatewayFirstHttp.OPENROUTER, d.lastRoute)
    }

    @Test fun `the public decision catalogue is not a gateway door`() {
        val w = Wire(never("not a gateway door"), { 200 to fixture("decision-models.json") })
        val d = doors(w)
        assertNull(d.gatewayUrl(cfg.openRouter.decisionModelsUrl))
        assertEquals(200, d.send(cfg.openRouter.decisionModelsUrl, null, null, 1000).code)
        assertEquals(cfg.openRouter.decisionModelsUrl, w.calls.single().url)
    }

    @Test fun `the gateway error type is read from its body, and anything else is no type`() {
        assertEquals("over_budget", GatewayFirstHttp.errorType(err("over_budget")))
        assertNull(GatewayFirstHttp.errorType("<html>"))
        assertNull(GatewayFirstHttp.errorType("""{"error":{"message":"x"}}"""))
        val d = doors(Wire(null, null))
        assertTrue(d.fallsThrough(Http.Response(500, "")))
        assertFalse(d.fallsThrough(Http.Response(499, "")))
        assertFalse(d.fallsThrough(Http.Response(502, err("upstream_error"))))
    }

    companion object {
        const val BASE = "http://c3-ml-routing-api.mesh.example:4190"
    }
}
