package com.diegonmarcos.cgomniverse

import com.diegonmarcos.cgomniverse.ui.AvatarRelayLink
import com.diegonmarcos.superapp.cgc.Relayed
import com.diegonmarcos.superapp.decisions.link.RelayReply
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2217 A5 (Omniverse) the editor's AI call goes through the Decisions Engine relay first (use omniverse_avatar): the declared use
 * is the one the engine serves this app, on the gateway first (service omniverse-avatar) and the provider second; the engine's
 * reply reaches the connector as made (the provider's code and body untouched) or not made (the engine's reason), and a refusal
 * is what sends the call to the person's own key (libs:cgc-3d AvatarRelayTest holds that rule over fakes).
 */
class AvatarRelayTest {
    private fun file(vararg c: String) = c.map { File(it) }.first { it.exists() }
    private val spec = Avatar.spec(file("../data/avatar.json", "data/avatar.json").readText())

    @Test fun theDeclaredUseIsTheOneTheEngineServesThisApp() {
        val use = spec.ai!!.relayUse
        assertEquals("omniverse_avatar", use)
        val relay = JSONObject(file("../../fleet-private-data/decisions.json", "../fleet-private-data/decisions.json").readText())
            .getJSONObject("relay")
        val u = relay.getJSONObject("uses").getJSONObject(use)
        assertTrue(u.getBoolean("enabled"))
        assertTrue(u.getJSONArray("apps").toString().contains("\"com.diegonmarcos.cgomniverse\""))
        assertTrue(u.getJSONArray("endpoints").toString().contains("\"" + AvatarRelayLink.ENDPOINT + "\""))
        assertEquals("implicit", u.getString("consent"))
        assertEquals("text", u.getString("content"))
        assertEquals("omniverse-avatar", u.getString("service"))
        assertEquals("[\"c3ml\",\"openrouter\"]", u.getJSONArray("providers").toString())
        assertEquals("openrouter", u.getString("provider"))
        assertTrue(u.getString("fallback_test").endsWith("AvatarRelayTest.kt::AvatarRelayTest"))
    }

    @Test fun aMadeCallIsTheProvidersAnswerUntouched() {
        assertEquals(Relayed(true, 200, "{\"choices\":[]}"),
            AvatarRelayLink.of(RelayReply(true, 200, "{\"choices\":[]}", "", null, "", 0.0)))
        assertEquals(Relayed(true, 422, "{\"error\":{\"type\":\"blocked_pii\"}}"),
            AvatarRelayLink.of(RelayReply(true, 422, "{\"error\":{\"type\":\"blocked_pii\"}}", "", null, "", null)))
    }

    @Test fun aRefusalIsNotMadeWithTheEnginesWords() {
        val noEngine = AvatarRelayLink.of(RelayReply.parse(JSONObject().put("ok", false).put("reason", "no_engine").put("detail", "the decisions engine is not installed"), null))
        assertFalse(noEngine.made)
        assertEquals("no_engine", noEngine.reason)
        assertEquals("the decisions engine is not installed", noEngine.why)
        val noKey = AvatarRelayLink.of(RelayReply.parse(JSONObject().put("ok", false).put("reason", "no_key").put("message", "No key in the AI keys engine"), null))
        assertEquals(Relayed(false, reason = "no_key", why = "No key in the AI keys engine"), noKey)
        assertFalse("an ok without a body is malformed, not made", AvatarRelayLink.of(RelayReply.parse(JSONObject().put("ok", true).put("code", 200), null)).made)
    }
}
