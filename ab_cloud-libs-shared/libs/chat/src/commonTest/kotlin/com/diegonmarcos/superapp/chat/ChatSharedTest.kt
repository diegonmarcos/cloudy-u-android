package com.diegonmarcos.superapp.chat

import com.diegonmarcos.superapp.chat.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The shared code over this platform's JSON: the same answers on Android (org.json) and in the browser. */
class ChatSharedTest {
    @Test fun aPostWithAPollReadsTheSame() {
        val p = MattermostJson.post(JSONObject("""{"id":"p","channel_id":"c","create_at":1700000000000,"props":{"c3_poll":{"v":1,"question":"q","options":["a","b"],"votes":{"1":["ann"]}}},"metadata":{"files":[{"id":"f","name":"n","size":7,"mime_type":"m"}]}}"""))
        assertEquals(1700000000000, p.createAt)
        assertEquals(listOf(0, 1), MattermostPolls.tally(p.poll!!))
        assertNull(p.poll!!.telegramPollId)
        assertEquals(7L, p.files.single().size)
    }

    @Test fun aFeedItemSurvivesItsOwnJson() {
        val item = FeedItem(3, "i", 9, 2, "poll", "group", "g", null, "t", "T", "me", "hi é", poll = FeedPoll("p", null, "q", listOf("a"), false, listOf(0)),
            reactions = listOf("eyes"), reactors = listOf(FeedReactor("eyes", listOf("me"))), versions = listOf(FeedVersion(1, 8, "h")))
        assertEquals(item, C3BotFeedJson.item(JSONObject(C3BotFeedJson.toJson(item).toString())))
    }

    @Test fun queriesAreFormEncoded() {
        assertEquals("a+b%26c%C3%A9.-*_", formEncode("a b&cé.-*_"))
    }
}
