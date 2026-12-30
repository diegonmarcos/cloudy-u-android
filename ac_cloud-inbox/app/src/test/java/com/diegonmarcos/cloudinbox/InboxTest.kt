package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FixtureAppPlatform
import com.diegonmarcos.fleet.platform.FleetReply
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxTest {
    private val build = parseJson(File("../build.json").readText())
    private val known = networks(build["chat"]["networks"].toString(), DEPLOYED_SERVICES)

    @Test fun `every network the ticket declares is listed`() {
        val wanted = listOf(
            "whatsapp", "instagram", "messenger", "telegram", "signal", "gmessages", "googlechat", "slack", "discord", "twitter",
            "linkedin", "googlevoice", "line", "viber", "snapchat", "wechat", "groupme", "reddit", "matrix", "mattermost",
        )
        assertEquals(wanted.toSet(), known.map { it.id }.toSet())
        assertEquals(NetworkStatus.NOT_DEPLOYED, status(known.first { it.id == "telegram" }, emptySet()))
        assertEquals(NetworkStatus.AVAILABLE, status(known.first { it.id == "matrix" }, emptySet()))
    }

    @Test fun `the declared bottom bar`() {
        // #2499 this bar keeps Home (its own #2498 spec); the Home section draws the generated grid.
        assertEquals(listOf("messages", "workspaces", "home", "accounts", "spaces"), build["ui"]["bottom_nav"].arr.map { it.str })
        assertTrue("home" in build["ui"]["sections"].arr.map { it["id"].str })
    }

    @Test fun `no account is needed`() {
        val model = Inbox(FixtureAppPlatform(), known)
        assertTrue(model.linked().isEmpty())
        assertTrue(model.all().isEmpty())
    }

    @Test fun `filters and archive`() {
        val a = Conversation("matrix", "a", "Ana", "whatsapp", unread = 2, direct = true, time = 2)
        val g = Conversation("matrix", "g", "Group", "matrix", answered = true, time = 1)
        val old = Conversation("matrix", "o", "Old", "matrix", archived = true)
        val all = listOf(g, a, old)
        assertEquals(listOf(a, g), inbox(all, false))
        assertEquals(listOf(old), inbox(all, true))
        assertEquals(listOf(a), inbox(all, false, Filter.UNREAD))
        assertEquals(listOf(g), inbox(all, false, Filter.GROUPS))
    }

    @Test fun `a bridged room shows its network, preview and reactions`() {
        val m = Matrix(FixtureAppPlatform().http, MatrixSession("https://h", "@me:h", "t"))
        m.apply(
            parseJson(
                """{"next_batch":"1","rooms":{"join":{"!r:h":{"summary":{"m.heroes":["@whatsapp_1:h"],"m.joined_member_count":2},
                "unread_notifications":{"notification_count":3},"timeline":{"events":[
                {"type":"m.room.message","event_id":"e1","sender":"@whatsapp_1:h","origin_server_ts":5,"content":{"msgtype":"m.text","body":"hi"}}]}}}}}""",
            ),
        )
        val c = m.conversations(known).single()
        assertEquals("whatsapp", c.network)
        assertEquals("hi", c.preview)
        assertEquals(3, c.unread)
        assertTrue(c.direct)
    }

    @Test fun `a Mattermost sign-in without a user takes a token`() {
        val http = FixtureAppPlatform(mapOf("https://m/api/v4/users/me" to FleetReply(200, """{"id":"u1"}"""))).http
        val s = kotlinx.coroutines.runBlocking { Mattermost.login(http, "https://m/", "", "tok") }
        assertEquals("u1", s.userId)
    }

    @Test fun `every Mattermost feature of the fork is on the parity list`() {
        listOf("teams", "channels", "threads", "direct and group messages", "upload files", "search", "push notifications").forEach {
            assertTrue(it, it in MATTERMOST_PARITY)
        }
    }

    @Test fun `the fleet servers never get a credential prompt`() {
        assertTrue(isFleetServer("https://matrix.example.org/", "https://matrix.example.org"))
        assertTrue(isFleetServer("CHAT.example.org:443", "https://matrix.example.org"))
        assertTrue(!isFleetServer("https://matrix.org", "https://matrix.example.org"))
    }
}
