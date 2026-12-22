package com.diegonmarcos.superapp.cgc

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2217 A5 (Omniverse) "Describe your avatar" through the Decisions Engine relay first (use declared in the spec, the engine holds
 * the key and tries the C3 ML Routing gateway before OpenRouter), the person's own key only when the engine did not make the
 * call. Fakes on both roads: no network, no key leaves the test.
 */
class AvatarRelayTest {
    private val key = "sk-or-test-SECRET"
    private val spec = CgcSpec.parse(Fixture.JSON.replace("\"key_slot\": \"openrouter\",", "\"key_slot\": \"openrouter\", \"relay_use\": \"test_relay\","))

    private class FakeHttp(val code: Int = 200, val body: String = "") : HttpPort {
        var calls = 0; var headers = emptyMap<String, String>()
        override fun post(url: String, headers: Map<String, String>, body: String): HttpReply {
            calls++; this.headers = headers
            return HttpReply(code, this.body)
        }
    }

    private class FakeRelay(val answer: () -> Relayed) : RelayPort {
        val uses = ArrayList<String>(); val bodies = ArrayList<String>()
        override fun relay(use: String, body: String): Relayed {
            uses += use; bodies += body
            return answer()
        }
    }

    private fun reply(content: String) = JSONObject().put("choices", JSONArray().put(JSONObject().put("message",
        JSONObject().put("role", "assistant").put("content", content)))).toString()

    @Test fun theDeclarationNamesTheRelayUse() {
        assertEquals("test_relay", spec.ai!!.relayUse)
        assertEquals("", Fixture.spec.ai!!.relayUse)
    }

    @Test fun theEngineAnswersFirstWithTheDirectCallsBodyAndNoKey() {
        val http = FakeHttp(body = reply("{\"top\": \"navy\"}"))
        val relay = FakeRelay { Relayed(true, 200, reply("{\"top\": \"forest\"}")) }
        val a = OpenRouterAvatar({ key }, http).ask(spec, spec.defaults, "green hoodie", relay = relay)
        assertEquals(AiAnswer.ROAD_ENGINE, a.road)
        assertNull(a.engineWhy)
        assertEquals("forest", (a.result as AiResult.Applied).config["top"])
        assertEquals("the own key is never used when the engine made the call", 0, http.calls)
        assertEquals(listOf("test_relay"), relay.uses)
        assertEquals(OpenRouterAvatar.request(spec, "green hoodie").toString(), relay.bodies.single())
        assertFalse("the relayed body carries no key", relay.bodies.single().contains(key))
    }

    @Test fun aProviderErrorThroughTheEngineIsTheAnswer() {
        val http = FakeHttp(body = reply("{\"top\": \"navy\"}"))
        val a = OpenRouterAvatar({ key }, http).ask(spec, spec.defaults, "x",
            relay = FakeRelay { Relayed(true, 422, "{\"error\":{\"type\":\"blocked_pii\",\"message\":\"personal data in the prompt\"}}") })
        assertEquals(AiResult.Http(422, "personal data in the prompt"), a.result)
        assertEquals(AiAnswer.ROAD_ENGINE, a.road)
        assertEquals("a gateway refusal is never retried with the own key", 0, http.calls)
        assertEquals(AiResult.BadReply("no message content"),
            OpenRouterAvatar({ key }, http).ask(spec, spec.defaults, "x", relay = FakeRelay { Relayed(true, 200, "{}") }).result)
        assertEquals(0, http.calls)
    }

    @Test fun whenTheEngineDidNotMakeTheCallTheOwnKeyDoesDirectly() {
        for ((reason, why) in listOf("no_engine" to "the decisions engine is not installed", "no_key" to "No OpenRouter key in the AI keys engine",
                "over_budget" to "", "no_consent" to "")) {
            val http = FakeHttp(body = reply("{\"top\": \"navy\"}"))
            val a = OpenRouterAvatar({ key }, http).ask(spec, spec.defaults, "x", relay = FakeRelay { Relayed(false, reason = reason, why = why) })
            assertEquals(reason, AiAnswer.ROAD_OWN_KEY, a.road)
            assertEquals(reason, why.ifEmpty { reason }, a.engineWhy)
            assertEquals(reason, "navy", (a.result as AiResult.Applied).config["top"])
            assertEquals(reason, 1, http.calls)
            assertEquals("Bearer $key", http.headers["Authorization"])
        }
    }

    @Test fun aThrowingRelayFallsBackAndNamesOnlyTheExceptionClass() {
        val http = FakeHttp(body = reply("{\"top\": \"navy\"}"))
        val a = OpenRouterAvatar({ key }, http).ask(spec, spec.defaults, "x", relay = { _, _ -> throw IllegalStateException("binder died holding $key") })
        assertEquals(AiAnswer.ROAD_OWN_KEY, a.road)
        assertEquals("IllegalStateException", a.engineWhy)
        assertEquals(1, http.calls)
    }

    @Test fun noOwnKeyAfterTheEngineSaysWhyAndCallsNothing() {
        val http = FakeHttp(body = reply("{}"))
        val a = OpenRouterAvatar({ null }, http).ask(spec, spec.defaults, "x", relay = FakeRelay { Relayed(false, reason = "no_engine", why = "not installed") })
        assertEquals(AiResult.NoKey, a.result)
        assertEquals(AiAnswer.ROAD_NONE, a.road)
        assertEquals("not installed", a.engineWhy)
        assertEquals(0, http.calls)
        assertEquals("no_engine", OpenRouterAvatar({ null }, http).ask(spec, spec.defaults, "x", relay = FakeRelay { Relayed(false) }).engineWhy)
    }

    @Test fun noRelayOrNoDeclaredUseKeepsTheOwnKeyAsTheOnlyRoad() {
        val http = FakeHttp(body = reply("{\"top\": \"navy\"}"))
        val relay = FakeRelay { Relayed(true, 200, reply("{\"top\": \"forest\"}")) }
        val a = OpenRouterAvatar({ key }, http).ask(Fixture.spec, Fixture.spec.defaults, "x", relay = relay)
        assertEquals(AiAnswer.ROAD_OWN_KEY, a.road)
        assertNull(a.engineWhy)
        assertTrue(relay.uses.isEmpty())
        assertEquals(AiAnswer.ROAD_OWN_KEY, OpenRouterAvatar({ key }, http).ask(spec, spec.defaults, "x").road)
        assertEquals(2, http.calls)
        val none = OpenRouterAvatar({ key }, http).ask(CgcSpec.parse("{}"), emptyMap(), "x", relay = relay)
        assertEquals(AiResult.NoEndpoint, none.result)
        assertEquals(AiAnswer.ROAD_NONE, none.road)
        assertTrue(relay.uses.isEmpty())
    }
}
