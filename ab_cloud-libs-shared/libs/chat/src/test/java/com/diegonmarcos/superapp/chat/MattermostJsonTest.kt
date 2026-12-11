package com.diegonmarcos.superapp.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2083 the REST and websocket shapes Cloud SI reads, parsed purely. */
class MattermostJsonTest {
    @Test fun `a channel keeps its purpose and counts`() {
        val c = MattermostJson.channels("""[{"id":"c1","team_id":"t","type":"O","display_name":"C3 Bot Running","name":"c3-bot--running","total_msg_count":7,"last_post_at":1700,"purpose":"x\ncloud-chat-group:{\"v\":1}"}]""").single()
        assertEquals("c3-bot--running", c.name); assertEquals(7L, c.totalMsgCount); assertEquals(1700L, c.lastPostAt)
        assertTrue(c.purpose.lines()[1].startsWith("cloud-chat-group:"))
    }

    @Test fun `a channel without a purpose is empty not an error`() {
        assertEquals("", MattermostJson.channels("""[{"id":"c1","name":"n"}]""").single().purpose)
    }

    @Test fun `posts come oldest first whatever order the server sends`() {
        val p = MattermostJson.posts("""{"order":["b","a"],"posts":{"a":{"id":"a","channel_id":"c","user_id":"u","message":"first","create_at":1},"b":{"id":"b","channel_id":"c","user_id":"u","message":"second","create_at":2}}}""")
        assertEquals(listOf("a", "b"), p.map { it.id }); assertEquals("second", p.last().message)
        assertEquals(emptyList<MattermostPost>(), MattermostJson.posts("""{"order":[],"posts":{}}"""))
    }

    @Test fun `a posted frame carries its post as a json string`() {
        val e = MattermostJson.event("""{"event":"posted","data":{"channel_id":"c","post":"{\"id\":\"p1\",\"channel_id\":\"c\",\"user_id\":\"u\",\"message\":\"hi\",\"create_at\":5}"},"seq":3}""")
        assertEquals(MattermostEvent.Posted(MattermostPost("p1", "c", "u", "hi", 5, "")), e)
    }

    @Test fun `channel changes are one event and noise is null`() {
        for (ev in listOf("channel_created", "channel_updated", "user_added")) assertEquals(MattermostEvent.ChannelsChanged, MattermostJson.event("""{"event":"$ev","data":{}}"""))
        for (junk in listOf("""{"event":"typing","data":{}}""", """{"status":"OK","seq_reply":1}""", "not json", "", """{"event":"posted","data":{}}""", """{"event":"posted","data":{"post":"oops"}}""")) assertNull(junk, MattermostJson.event(junk))
    }

    @Test fun `usernames map ids`() {
        assertEquals(mapOf("u1" to "c3-bot", "u2" to "me"), MattermostJson.usernames("""[{"id":"u1","username":"c3-bot"},{"id":"u2","username":"me"}]"""))
    }

    @Test fun `the websocket address follows the scheme`() {
        assertEquals("wss://chat.example.org/api/v4/websocket", MattermostJson.websocketUrl("https://chat.example.org/"))
        assertEquals("ws://10.0.0.1:8065/api/v4/websocket", MattermostJson.websocketUrl("http://10.0.0.1:8065"))
    }

    @Test fun `reconnect pauses grow and cap`() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 16000L, 30000L, 30000L), (0..6).map { MattermostLive.backoffMs(it) })
    }
}
