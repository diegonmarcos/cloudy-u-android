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
        var sent = ""
        override fun get(url: String, headers: Map<String, String>, timeoutMs: Int) = AiHttp.Response(code, body)
        override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int, onChunk: ((String) -> Unit)?): AiHttp.Response {
            seen += url to headers; sent = body
            if (fail) throw java.net.ConnectException("refused")
            return AiHttp.Response(code, this.body)
        }
    }

    private class Old : AiBackend {
        var calls = 0
        override val id = "openrouter"
        override fun models() = emptyList<AiModel>()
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
}
