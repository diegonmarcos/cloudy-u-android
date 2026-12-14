package com.diegonmarcos.superapp.chat.e2e

import com.diegonmarcos.superapp.chat.MattermostJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2103 P9 the Mattermost shapes the encryption reads: a post's envelope and device-link bundle (props), a user's bot flag and the device
 * keys published in its props. A plain post stays plain; the C3 Bot is recognised as a bot, so its chats stay readable.
 */
class MattermostE2eJsonTest {
    @Test fun anEncryptedPostCarriesItsEnvelopeAndAPlainPostNone() {
        val env = JSONObject().put("v", 1).put("alg", E2eCrypto.ALG).put("n", "bm9uY2U=").put("ct", "Y3Q=").put("keys", JSONObject().put("dev-aaaaaaaa", "d3JhcA=="))
        val p = MattermostJson.post(JSONObject().put("id", "p1").put("channel_id", "c").put("user_id", "u").put("message", Envelope.PLACEHOLDER).put("create_at", 5)
            .put("props", JSONObject().put(Envelope.PROP, env)))
        assertEquals(Envelope.PLACEHOLDER, p.message)
        assertEquals(env.toString(), JSONObject(p.e2e).toString())
        assertTrue(Envelope.parse(JSONObject(p.e2e)) != null)
        val plain = MattermostJson.post(JSONObject().put("id", "p2").put("message", "hi").put("props", JSONObject().put("from_bot", "true")))
        assertEquals("", plain.e2e); assertEquals("", plain.reshare)
        val link = MattermostJson.post(JSONObject().put("id", "p3").put("props", JSONObject().put(DeviceLink.PROP, JSONObject().put("to", "dev-x"))))
        assertEquals("dev-x", JSONObject(link.reshare).getString("to"))
    }

    @Test fun usersCarryTheBotFlagAndTheirPublishedDeviceKeys() {
        val me = DeviceKeys(DeviceKeyStore.Memory(), { "dev-abcdefgh" }).ring().publicKey
        val json = """[{"id":"u1","username":"ann","email":"","is_bot":false,"props":{"c3e2e_devices":${JSONObject.quote(DeviceKey.listJson(listOf(me)))}}},
                       {"id":"b1","username":"c3-bot","is_bot":true}]"""
        val us = MattermostJson.users(json)
        assertEquals(listOf(me), DeviceKey.parseList(us[0].props[DeviceKey.PROP]))
        assertFalse(us[0].isBot); assertTrue(us[1].isBot)
        assertTrue(DeviceKey.parseList(us[1].props[DeviceKey.PROP]).isEmpty())
        val d = ChannelPolicy.decide("G", us.map { Member(it.id, it.username, it.isBot, DeviceKey.parseList(it.props[DeviceKey.PROP])) }, optedIn = true)
        assertFalse("a chat with the C3 Bot stays readable", d.available)
    }
}
