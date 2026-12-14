package com.diegonmarcos.superapp.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * #2092 / #2103 the push wake over the fleet's own ntfy (no Firebase): the legs (mesh first, no credential there; the public route with the
 * fleet bearer), ntfy's JSON stream, and the subscription loop. PLANTED DEFECTS: the bearer sent to the mesh vhost (ntfy would 401 it), a
 * malformed topic subscribed to, a wake that is not run, a reconnect that forgets the missed wakes (since), a dead mesh that never falls
 * back, a message body taken as content.
 */
class NtfyWakeTest {
    private val topic = "ab".repeat(32)
    private val mesh = "https://ntfy.mesh.example"
    private val pub = "https://c3-pvt.example/ntfy"

    @Test fun theLegsAreMeshFirstWithoutACredentialThenThePublicRouteWithTheBearer() {
        val l = NtfyWake.legs(mesh, "$pub/", topic)
        assertEquals(listOf(NtfyWake.Leg("$mesh/$topic/json", false), NtfyWake.Leg("$pub/$topic/json", true)), l)
        assertEquals("$mesh/$topic/json?since=abc123", NtfyWake.legs(mesh, pub, topic, "abc123")[0].url)
        assertTrue("a malformed or short topic is never subscribed to", NtfyWake.legs(mesh, pub, "short").isEmpty())
        assertTrue(NtfyWake.legs(mesh, pub, "../etc/passwd/" + "a".repeat(40)).isEmpty())
        assertEquals(1, NtfyWake.legs("", pub, topic).size)
    }

    @Test fun ntfyLinesParseAndOnlyAMessageWakes() {
        assertEquals(NtfyWake.Event.Wake("m1", 42L), NtfyWake.parse("""{"id":"m1","time":1,"event":"message","topic":"t","message":"42"}"""))
        assertEquals(NtfyWake.Event.Open, NtfyWake.parse("""{"id":"o","event":"open","topic":"t"}"""))
        assertEquals(NtfyWake.Event.Keepalive, NtfyWake.parse("""{"id":"k","event":"keepalive","topic":"t"}"""))
        assertEquals("a body that is not a head is no content, the wake still counts", NtfyWake.Event.Wake("m2", 0L), NtfyWake.parse("""{"id":"m2","event":"message","message":"SECRET TEXT"}"""))
        assertNull(NtfyWake.parse("not json")); assertNull(NtfyWake.parse("")); assertNull(NtfyWake.parse("""{"event":"poll_request"}"""))
    }

    private class Fake(val script: Map<String, List<String>>, val fail: Set<String> = emptySet()) : NtfyWake.Stream {
        val calls = mutableListOf<Pair<String, Map<String, String>>>()
        override fun open(url: String, headers: Map<String, String>, onLine: (String) -> Unit) {
            calls += url to headers
            if (fail.any { url.startsWith(it) }) throw IOException("down")
            script.entries.firstOrNull { url.startsWith(it.key) }?.value?.forEach(onLine) ?: throw IOException("no leg")
        }
    }

    private fun client(f: Fake, since: StringBuilder, wakes: MutableList<Long>, bearer: String = "FLEET", topicV: String = topic) =
        NtfyWake.Client(mesh, pub, { topicV }, { bearer }, { since.toString() }, { since.setLength(0); since.append(it) }, { wakes += it }, stream = f, sleep = {})

    @Test fun aWakeOnTheMeshRunsTheFetchAndTheMeshNeverSeesTheBearer() {
        val f = Fake(mapOf(mesh to listOf("""{"event":"open"}""", """{"id":"w1","event":"message","message":"7"}""", """{"event":"keepalive"}""")))
        val since = StringBuilder(); val wakes = mutableListOf<Long>()
        assertTrue(client(f, since, wakes).round())
        assertEquals(listOf(7L), wakes); assertEquals("w1", since.toString())
        assertEquals(1, f.calls.size)
        assertFalse("the mesh vhost never gets the fleet bearer", f.calls[0].second.containsKey("Authorization"))
        // the next round asks for what it missed since the last wake
        client(f, since, wakes).round()
        assertTrue(f.calls[1].first.endsWith("?since=w1"))
    }

    @Test fun aDeadMeshFallsBackToThePublicRouteWithTheBearerAndNoBearerMeansNoPublicCall() {
        val f = Fake(mapOf(pub to listOf("""{"id":"w2","event":"message","message":"9"}""")), fail = setOf(mesh))
        val wakes = mutableListOf<Long>()
        assertTrue(client(f, StringBuilder(), wakes).round())
        assertEquals(listOf(9L), wakes)
        assertEquals("Bearer FLEET", f.calls.last().second["Authorization"]); assertTrue(f.calls.last().first.startsWith(pub))
        val g = Fake(mapOf(pub to listOf("""{"id":"w3","event":"message","message":"1"}""")), fail = setOf(mesh))
        assertFalse(client(g, StringBuilder(), mutableListOf(), bearer = "").round())
        assertTrue("no bearer: the public leg is never called", g.calls.none { it.first.startsWith(pub) })
    }

    @Test fun withoutADeliveredTopicTheLoopHoldsNothing() {
        val f = Fake(mapOf(mesh to listOf("""{"id":"w","event":"message","message":"1"}""")))
        client(f, StringBuilder(), mutableListOf(), topicV = "").run()
        assertTrue(f.calls.isEmpty())
    }

    @Test fun nothingAnsweringBacksOffAndStopsWhenAsked() {
        val f = Fake(emptyMap(), fail = setOf(mesh, pub))
        val sleeps = mutableListOf<Long>(); val states = mutableListOf<Boolean>()
        lateinit var c: NtfyWake.Client
        c = NtfyWake.Client(mesh, pub, { topic }, { "FLEET" }, { "" }, {}, {}, { states += it }, f, { sleeps += it; if (sleeps.size == 4) c.stop.set(true) })
        c.run()
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L), sleeps)
        assertTrue(states.all { !it })
    }
}
