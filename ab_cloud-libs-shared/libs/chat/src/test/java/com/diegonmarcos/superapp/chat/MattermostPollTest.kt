package com.diegonmarcos.superapp.chat

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2087 the c3-bot poll contract v1: the props parse, the tallies, the percentages, my vote, and how a post and a post_edited frame carry it. */
class MattermostPollTest {
    private fun props(extra: String = "", v: String = "1", votes: String = """{"0":["ann","bob"],"1":["cy"]}""") = JSONObject(
        """{"c3_poll":{"v":$v,"poll_id":"p1","telegram_poll_id":null,"question":"Lunch?","options":["Pizza","Sushi","Soup"],"multiple":false,"closed":false,"votes":$votes$extra},
            "attachments":[{"actions":[{"id":"a0"},{"id":"a1"},{"id":"a2"}]}]}""",
    )
    private val poll get() = MattermostPolls.parse(props())!!

    @Test fun `a v1 poll parses with its action ids in option order`() {
        val p = poll
        assertEquals("Lunch?", p.question); assertEquals(listOf("Pizza", "Sushi", "Soup"), p.options); assertEquals("p1", p.pollId)
        assertNull(p.telegramPollId); assertFalse(p.multiple); assertFalse(p.closed)
        assertEquals(mapOf(0 to listOf("ann", "bob"), 1 to listOf("cy")), p.votes)
        assertEquals(listOf("a0", "a1", "a2"), p.actionIds)
    }

    @Test fun `the telegram id and the flags are kept`() {
        val p = MattermostPolls.parse(JSONObject("""{"c3_poll":{"v":1,"telegram_poll_id":"t9","question":"q","options":["a","b"],"multiple":true,"closed":true,"votes":{}}}"""))!!
        assertEquals("t9", p.telegramPollId); assertTrue(p.multiple); assertTrue(p.closed); assertEquals(emptyList<String>(), p.actionIds)
    }

    @Test fun `an unknown version or a malformed poll is null so the post reads as plain text`() {
        assertNull(MattermostPolls.parse(props(v = "2")))
        assertNull(MattermostPolls.parse(props(v = "\"x\"")))
        assertNull(MattermostPolls.parse(JSONObject("""{"c3_poll":{"v":1,"question":"q","options":[]}}""")))
        assertNull(MattermostPolls.parse(JSONObject("""{"c3_poll":{"v":1,"question":"q","options":[1,2]}}""")))
        assertNull(MattermostPolls.parse(JSONObject("""{"c3_poll":{"v":1,"options":["a"]}}""")))
        assertNull(MattermostPolls.parse(JSONObject("""{"c3_poll":"x"}""")))
        assertNull(MattermostPolls.parse(JSONObject("{}")))
        assertNull(MattermostPolls.parse(null))
    }

    @Test fun `votes for options that do not exist are dropped and a missing map is empty`() {
        assertEquals(emptyMap<Int, List<String>>(), MattermostPolls.parse(props(votes = """{"9":["x"],"-1":["y"],"a":["z"]}"""))!!.votes)
        assertEquals(emptyMap<Int, List<String>>(), MattermostPolls.parse(JSONObject("""{"c3_poll":{"v":1,"question":"q","options":["a"]}}"""))!!.votes)
    }

    @Test fun `tallies count votes per option and distinct voters`() {
        assertEquals(listOf(2, 1, 0), MattermostPolls.tally(poll)); assertEquals(3, MattermostPolls.totalVoters(poll))
        val multi = MattermostPolls.parse(props(votes = """{"0":["ann"],"1":["ann","bob"]}"""))!!
        assertEquals(2, MattermostPolls.totalVoters(multi))
        assertEquals(0, MattermostPolls.totalVoters(MattermostPolls.parse(props(votes = "{}"))!!))
    }

    @Test fun `percent rounds and is zero with no votes`() {
        assertEquals(67, MattermostPolls.percent(2, 3)); assertEquals(33, MattermostPolls.percent(1, 3))
        assertEquals(0, MattermostPolls.percent(0, 3)); assertEquals(0, MattermostPolls.percent(0, 0))
    }

    @Test fun `the bar is scaled against the leading option`() {
        assertEquals(1f, MattermostPolls.barFraction(2, listOf(2, 1, 0)), 0f)
        assertEquals(0.5f, MattermostPolls.barFraction(1, listOf(2, 1, 0)), 0f)
        assertEquals(0f, MattermostPolls.barFraction(0, listOf(0, 0)), 0f)
    }

    @Test fun `my choices and when results show`() {
        val p = poll
        assertEquals(listOf(0), MattermostPolls.myChoices(p, "ann")); assertEquals(listOf(1), MattermostPolls.myChoices(p, "cy"))
        assertEquals(emptyList<Int>(), MattermostPolls.myChoices(p, "zed")); assertEquals(emptyList<Int>(), MattermostPolls.myChoices(p, ""))
        assertFalse(MattermostPolls.showResults(p, "zed")); assertTrue(MattermostPolls.showResults(p, "ann")); assertTrue(MattermostPolls.showResults(p.copy(closed = true), "zed"))
    }

    @Test fun `my vote replaces my earlier choices and leaves the others alone`() {
        val p = poll
        val next = MattermostPolls.withMyVote(p, "ann", listOf(2))
        assertEquals(listOf(2), MattermostPolls.myChoices(next, "ann")); assertEquals(listOf(1), MattermostPolls.myChoices(next, "cy"))
        assertEquals(listOf(1, 1, 1), MattermostPolls.tally(next)); assertEquals(listOf(2, 1, 0), MattermostPolls.tally(p))
        assertEquals(listOf(1), MattermostPolls.myChoices(MattermostPolls.withMyVote(p, "zed", listOf(0, 1)), "zed"))   // single choice keeps the last
        assertEquals(listOf(0, 1), MattermostPolls.myChoices(MattermostPolls.withMyVote(p.copy(multiple = true), "zed", listOf(0, 1)), "zed"))
    }

    @Test fun `a post carries its poll and a post_edited frame is an Edited event with the new votes`() {
        val post = MattermostJson.post(JSONObject("""{"id":"p1","channel_id":"c","user_id":"u","message":"Lunch?","create_at":5,"props":${props()}}"""))
        assertNotNull(post.poll); assertEquals(listOf(2, 1, 0), MattermostPolls.tally(post.poll!!))
        assertNull(MattermostJson.post(JSONObject("""{"id":"p2","channel_id":"c","user_id":"u","message":"hi","create_at":6}""")).poll)
        val inner = """{"id":"p1","channel_id":"c","user_id":"u","message":"Lunch?","create_at":5,"props":{"c3_poll":{"v":1,"question":"Lunch?","options":["Pizza","Sushi"],"votes":{"1":["ann"]}}}}"""
        val e = MattermostJson.event(JSONObject().put("event", "post_edited").put("data", JSONObject().put("post", inner)).toString()) as MattermostEvent.Edited
        assertEquals("p1", e.post.id); assertEquals(listOf(0, 1), MattermostPolls.tally(e.post.poll!!))
        assertNull(MattermostJson.event("""{"event":"post_edited","data":{}}"""))
    }

    @Test fun `the presses that turn my votes into the wanted ones, the bridge toggling each`() {
        val p = poll   // ann holds option 0
        assertEquals(listOf(2), MattermostPolls.votePresses(p, "zed", listOf(2)))      // new vote
        assertEquals(listOf(1), MattermostPolls.votePresses(p, "ann", listOf(1)))      // single: pressing another option moves it
        assertEquals(listOf(0), MattermostPolls.votePresses(p, "ann", emptyList()))    // single: retract = press my own
        assertEquals(emptyList<Int>(), MattermostPolls.votePresses(p, "ann", listOf(0)))
        val m = p.copy(multiple = true)
        assertEquals(listOf(0, 2), MattermostPolls.votePresses(m, "ann", listOf(2)))   // drop 0, add 2
        assertEquals(listOf(1, 2), MattermostPolls.votePresses(m, "ann", listOf(0, 1, 2)))
        assertEquals(emptyList<Int>(), MattermostPolls.votePresses(m, "ann", listOf(0)))
    }

    @Test fun `a closed poll has no attachment actions and a missing votes key is zero`() {
        val c = MattermostPolls.parse(JSONObject("""{"c3_poll":{"v":1,"question":"q","options":["a","b"],"closed":true,"votes":{"1":["x"],"chat_id":"9"}},"attachments":[]}"""))!!
        assertEquals(emptyList<String>(), c.actionIds); assertEquals(listOf(0, 1), MattermostPolls.tally(c)); assertTrue(c.closed)
    }
}
