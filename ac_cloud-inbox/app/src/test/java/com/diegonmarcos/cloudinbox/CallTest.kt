package com.diegonmarcos.cloudinbox

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ROOM = "!dm:h"

/** #2498 the call signalling: what is sent, in what order, and when a phone rings. The sound itself is WebRTC's, on a phone only. */
class CallTest {
    private class Media(val candidate: (Candidate) -> Unit, val link: (Link) -> Unit) : CallMedia {
        val log = mutableListOf<String>()
        override suspend fun offer() = "my-offer"
        override suspend fun answer(offer: String) = "my-answer".also { log += "answer $offer" }
        override suspend fun accept(answer: String) {
            log += "accept $answer"
        }

        override fun add(candidate: Candidate) {
            log += "add ${candidate.sdp}"
        }

        override fun mute(on: Boolean) {
            log += "mute $on"
        }

        override fun speaker(on: Boolean) = Unit
        override fun close() {
            log += "close"
        }
    }

    private class Door(var allowed: Boolean = true) : CallDoor {
        var media: Media? = null
        var shown: Call? = null
        override suspend fun microphone() = allowed
        override fun open(candidate: (Candidate) -> Unit, link: (Link) -> Unit) = Media(candidate, link).also { media = it }
        override fun show(call: Call?) {
            shown = call
        }
    }

    private class Line : CallLine {
        val sent = mutableListOf<Pair<String, JsonElement>>()
        val incoming = mutableListOf<CallEvent>()
        override suspend fun sync() = Unit
        override fun callEvents() = incoming.toList()
        override suspend fun sendEvent(roomId: String, type: String, content: String) {
            sent += type to parseJson(content)
        }

        override fun roomName(roomId: String) = "Bea"
        val types get() = sent.map { it.first }

        fun event(type: String, call: String, party: String = "theirs", mine: Boolean = false, age: Long = 100, vararg more: Pair<String, Any?>) {
            val content = parseJson(json("call_id" to call, "party_id" to party, "version" to "1", *more))
            incoming += CallEvent(ROOM, "e${incoming.size}", type, mine, age, content)
        }

        fun invite(call: String, age: Long = 100, mine: Boolean = false) =
            event("m.call.invite", call, age = age, mine = mine, more = arrayOf("lifetime" to 60000, "offer" to mapOf("type" to "offer", "sdp" to "their-offer")))

        fun candidates(call: String, sdp: String, party: String = "theirs") =
            event("m.call.candidates", call, party, more = arrayOf("candidates" to listOf(mapOf("candidate" to sdp, "sdpMid" to "0", "sdpMLineIndex" to 0))))
    }

    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())
    private val door = Door()
    private val line = Line()
    private var time = 1_000L
    private var ids = 0
    private val calls = Calls(door, scope, every = 3_600_000L, now = { time }, newId = { "id${++ids}" }).also { it.line = { line } }

    @After fun stop() = scope.cancel()

    @Test fun `a call is offered, its addresses sent, and the answer taken once`() = runBlocking {
        calls.start(ROOM, "Bea")
        val invite = line.sent.single().second
        assertEquals("m.call.invite", line.types.single())
        assertEquals("1" to "id1", invite["version"].str to invite["party_id"].str)
        assertEquals("my-offer", invite["offer"]["sdp"].str)
        val media = door.media!!
        media.candidate(Candidate("candidate:mesh", "0", 0))
        line.candidates("id2", "candidate:theirs")
        calls.tick()
        assertEquals("candidate:mesh", line.sent.last().second["candidates"].arr.single()["candidate"].str)
        assertTrue("an address that came before the answer waits for it", media.log.isEmpty())
        line.event("m.call.answer", "id2", more = arrayOf("answer" to mapOf("type" to "answer", "sdp" to "their-answer")))
        calls.take()
        calls.take()
        assertEquals(listOf("accept their-answer", "add candidate:theirs"), media.log)
        assertEquals("theirs", line.sent.single { it.first == "m.call.select_answer" }.second["selected_party_id"].str)
        media.link(Link.CONNECTED)
        assertEquals(CallPhase.CONNECTED, calls.call?.phase)
        line.event("m.call.hangup", "id2")
        calls.take()
        assertNull(calls.call)
        assertNull(door.shown)
        assertEquals("close", media.log.last())
    }

    @Test fun `an incoming call rings and opens nothing until it is answered`() = runBlocking {
        line.invite("c9")
        line.candidates("c9", "candidate:theirs")
        calls.take()
        assertEquals(CallPhase.RINGING, door.shown?.phase)
        assertEquals("Bea", calls.call?.name)
        assertNull(door.media)
        calls.answer()
        assertEquals(listOf("answer their-offer", "add candidate:theirs"), door.media!!.log)
        assertEquals("my-answer", line.sent.single().second["answer"]["sdp"].str)
        calls.mute()
        assertEquals("mute true", door.media!!.log.last())
        calls.hangup()
        assertEquals("m.call.hangup", line.types.last())
        assertEquals("user_hangup", line.sent.last().second["reason"].str)
    }

    @Test fun `declining says reject, and no answer is sent`() = runBlocking {
        line.invite("c9")
        calls.take()
        calls.hangup()
        assertEquals(listOf("m.call.reject"), line.types)
        assertNull(calls.call)
    }

    @Test fun `an old, ended or own invite does not ring`() = runBlocking {
        line.invite("old", age = 60_001)
        line.invite("over")
        line.event("m.call.hangup", "over")
        line.invite("mine", mine = true)
        calls.take()
        assertNull(calls.call)
        assertTrue(line.sent.isEmpty())
    }

    @Test fun `a second caller is told this phone is busy`() = runBlocking {
        line.invite("c1")
        calls.take()
        line.invite("c2")
        calls.take()
        assertEquals("c1", calls.call?.id)
        assertEquals("c2", line.sent.single { it.first == "m.call.reject" }.second["call_id"].str)
    }

    @Test fun `another device of this account answering stops the ringing`() = runBlocking {
        line.invite("c1")
        calls.take()
        line.event("m.call.answer", "c1", party = "laptop", mine = true)
        calls.take()
        assertNull(calls.call)
        assertTrue(line.sent.isEmpty())
    }

    @Test fun `an unanswered call ends after its lifetime`() = runBlocking {
        calls.start(ROOM, "Bea")
        time += 60_001
        calls.tick()
        assertNull(calls.call)
        assertEquals("invite_timeout", line.sent.last().second["reason"].str)
        assertEquals("Bea did not answer.", calls.problem)
    }

    @Test fun `a link that fails says both phones must be on the mesh`() = runBlocking {
        calls.start(ROOM, "Bea")
        door.media!!.link(Link.FAILED)
        assertNull(calls.call)
        assertEquals("ice_failed", line.sent.last().second["reason"].str)
        assertTrue("mesh" in calls.problem)
    }

    @Test fun `without the microphone nothing is sent`() = runBlocking {
        door.allowed = false
        calls.start(ROOM, "Bea")
        assertNull(calls.call)
        assertTrue(line.sent.isEmpty())
    }
}
