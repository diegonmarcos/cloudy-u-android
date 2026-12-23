package com.diegonmarcos.superapp.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2217 A5 the C3 ML Routing chat backend: no key on this side, the caller's service named, OpenRouter's body; the old
 * road answers only on a fall-through (transport, switched_off, over_budget, lane_busy, no_key, auth_unavailable,
 * no_kek, an untyped 5xx), never on blocked_pii or another refusal about the request.
 */
class AiC3mlBackendTest {
    private val cfg = AiConfig.parse(File("../../../fleet-private-data/ai.json").readText())
    private val ok = """{"choices":[{"message":{"role":"assistant","content":"hi from the gateway"}}],"usage":{"prompt_tokens":3,"completion_tokens":4}}"""
    private fun err(t: String) = """{"error":{"type":"$t","message":"$t here"}}"""

    private class Http(val code: Int, val body: String, val fail: Boolean = false) : AiHttp {
        val seen = ArrayList<Pair<String, Map<String, String>>>()
        val gets = ArrayList<Pair<String, Map<String, String>>>()
        var sent = ""
        override fun get(url: String, headers: Map<String, String>, timeoutMs: Int): AiHttp.Response {
            gets += url to headers
            if (fail) throw java.net.ConnectException("refused")
            return AiHttp.Response(code, body)
        }
        override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int, onChunk: ((String) -> Unit)?): AiHttp.Response {
            seen += url to headers; sent = body
            if (fail) throw java.net.ConnectException("refused")
            return AiHttp.Response(code, this.body)
        }
    }

    private class Old(val list: List<AiModel> = emptyList()) : AiBackend {
        var calls = 0
        var listed = 0
        override val id = "openrouter"
        override fun models(): List<AiModel> { listed++; return list }
        override fun chat(req: AiRequest, onDelta: (String) -> Unit): AiReply { calls++; return AiReply("from the old road") }
    }

    private fun req() = AiRequest("openai/gpt-4o-mini", listOf(AiMsg("user", "hi")), stream = false)

    @Test fun theGatewayAnswersWithNoKeyAndTheServiceNamed() {
        val http = Http(200, ok); val old = Old()
        val r = AiC3mlBackend(cfg, "http://c3ml.test:4190/", "si-engine", old, http).chat(req()) {}
        assertEquals("hi from the gateway", r.text)
        assertEquals("http://c3ml.test:4190/v1/chat/completions", http.seen.single().first)
        assertEquals("si-engine", http.seen.single().second["X-C3-Service"])
        assertNull("no key leaves the phone for the gateway", http.seen.single().second["Authorization"])
        assertTrue(http.sent.contains("openai/gpt-4o-mini"))
        assertEquals(0, old.calls)
    }

    @Test fun aFallThroughGoesToTheOldRoad() {
        for ((code, t) in listOf(402 to "over_budget", 503 to "switched_off", 503 to "lane_busy", 424 to "no_key", 503 to "auth_unavailable", 503 to "no_kek")) {
            val old = Old()
            val r = AiC3mlBackend(cfg, "http://c3ml.test:4190", "si-engine", old, Http(code, err(t))).chat(req()) {}
            assertEquals(t, "from the old road", r.text); assertEquals(1, old.calls)
        }
        val old = Old()
        assertEquals("from the old road", AiC3mlBackend(cfg, "http://c3ml.test:4190", "si-engine", old, Http(0, "", fail = true)).chat(req()) {}.text)
        assertEquals("from the old road", AiC3mlBackend(cfg, "http://c3ml.test:4190", "si-engine", Old(), Http(502, "<html>bad gateway</html>")).chat(req()) {}.text)
        assertEquals("no address declared: the old road", "from the old road", AiC3mlBackend(cfg, "", "si-engine", Old(), Http(200, ok)).chat(req()) {}.text)
    }

    @Test fun aRefusalAboutTheRequestIsShownNotBypassed() {
        for ((code, t) in listOf(422 to "blocked_pii", 422 to "blocked_media", 403 to "model_not_allowed", 400 to "unknown_service", 502 to "upstream_error")) {
            val old = Old()
            val r = AiC3mlBackend(cfg, "http://c3ml.test:4190", "si-engine", old, Http(code, err(t))).chat(req()) {}
            assertNull(t, r.text); assertTrue(t, r.error != null); assertEquals(t, 0, old.calls)
        }
    }

    /** #2217 A5 (catalogue readers) the gateway's /v1/models first: its local/ experts are no chat models; the public list answers when it cannot. */
    @Test fun theCatalogueIsTheGatewaysWithoutItsLocalExperts() {
        val body = """{"data":[{"id":"openai/gpt-4o-mini","name":"GPT-4o mini","context_length":128000,"pricing":{"prompt":"0.00000015","completion":"0.0000006"}},""" +
            """{"id":"local/e5-small","name":"E5 small (C3 local, lite)","context_length":null,"pricing":{"prompt":"0","completion":"0","request":"0"},"c3":{"local":true}}],"c3":{"catalogue":"ok","local_experts":1}}"""
        val http = Http(200, body); val old = Old(listOf(AiModel("public/m", "Public")))
        val ids = AiC3mlBackend(cfg, "http://c3ml.test:4190/", "", old, http).models().map { it.id }
        assertEquals(listOf("openai/gpt-4o-mini"), ids)
        assertEquals("http://c3ml.test:4190/v1/models", http.gets.single().first)
        assertTrue("a reader with no declared service names none", http.gets.single().second.isEmpty())
        assertEquals(0, old.listed)
        val named = Http(200, body)
        AiC3mlBackend(cfg, "http://c3ml.test:4190", "si-engine", old, named).models()
        assertEquals("si-engine", named.gets.single().second["X-C3-Service"])
    }

    @Test fun theCatalogueFallsBackWhenTheGatewayCannotList() {
        val pub = listOf(AiModel("public/m", "Public"))
        val onlyLocal = """{"data":[{"id":"local/e5-small","name":"E5","pricing":{"prompt":"0","completion":"0"}}],"c3":{"catalogue":"unavailable","local_experts":1}}"""
        for ((why, http) in listOf("only local experts" to Http(200, onlyLocal), "an error" to Http(503, err("upstream_error")),
                "a transport failure" to Http(0, "", fail = true), "an empty list" to Http(200, """{"data":[]}"""))) {
            val old = Old(pub)
            assertEquals(why, listOf("public/m"), AiC3mlBackend(cfg, "http://c3ml.test:4190", "", old, http).models().map { it.id })
            assertEquals(why, 1, old.listed)
        }
        val none = Http(200, onlyLocal); val old = Old(pub)
        assertEquals("no address declared: the public list, nothing asked", listOf("public/m"), AiC3mlBackend(cfg, "", "", old, none).models().map { it.id })
        assertTrue(none.gets.isEmpty())
    }
}
