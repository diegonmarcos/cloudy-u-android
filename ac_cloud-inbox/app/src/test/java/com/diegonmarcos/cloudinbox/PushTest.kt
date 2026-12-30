package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FixtureAppPlatform
import com.diegonmarcos.fleet.platform.FleetReply
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2498 push: the fleet servers are told this install's topic, other servers are not, and each payload becomes its notification. */
class PushTest {
    private class Door : PushDoor {
        override val topic = "up" + "x".repeat(40)
        override val pushKey = "https://n/$topic?up=1"
        override val gateway = "https://g/notify"
        val listened = mutableListOf<Boolean>()
        override fun listen(on: Boolean) { listened += on }
    }

    private fun model(server: String, door: Door, platform: FixtureAppPlatform): Inbox {
        val store = platform.secure("accounts")
        store.putString("mattermost.server", server)
        store.putString("mattermost.user", "u1")
        store.putString("mattermost.token", "tok")
        return Inbox(platform, emptyList(), push = door)
    }

    @Test fun `the fleet Mattermost gets the device once, and the listener runs`() = runBlocking {
        val url = "$MATTERMOST_SERVER/api/v4/users/sessions/device"
        val platform = FixtureAppPlatform(mapOf(url to FleetReply(200, "{}")))
        val door = Door()
        val model = model(MATTERMOST_SERVER, door, platform)
        model.registerPush()
        model.registerPush()
        val sent = platform.requests.single()
        assertEquals("PUT $url", "${sent.method} ${sent.url}")
        assertEquals("fleet_ntfy:${door.topic}", parseJson(sent.body.orEmpty())["device_id"].str)
        assertEquals(listOf(true, true), door.listened)
    }

    @Test fun `another server is never told the fleet topic`() = runBlocking {
        val platform = FixtureAppPlatform()
        val door = Door()
        model("https://chat.example.org", door, platform).registerPush()
        assertTrue(platform.requests.isEmpty())
        assertEquals(listOf(false), door.listened)
    }

    @Test fun `relay and gateway payloads become notifications`() {
        assertEquals(
            PushNote("c1", "town", "ana: hi"),
            pushNote("""{"type":"message","channel_id":"c1","channel_name":"town","message":"ana: hi"}"""),
        )
        assertEquals(PushNote("c1", clear = true), pushNote("""{"type":"clear","channel_id":"c1"}"""))
        assertEquals(
            PushNote("!r:s", "Matrix", "New message", roomId = "!r:s", eventId = "\$e"),
            pushNote("""{"notification":{"room_id":"!r:s","event_id":"${'$'}e"}}"""),
        )
        assertEquals(PushNote("!r:s", clear = true), pushNote("""{"notification":{"room_id":"!r:s","counts":{"unread":0}}}"""))
        assertNull(pushNote("not json"))
    }

    @Test fun `only message events of the stream carry a push`() {
        assertEquals("1" to "{}", ntfyMessage("""{"id":"1","event":"message","message":"{}"}"""))
        assertNull(ntfyMessage("""{"id":"2","event":"keepalive"}"""))
    }
}
