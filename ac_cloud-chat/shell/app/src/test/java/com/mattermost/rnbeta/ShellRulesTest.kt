package com.mattermost.rnbeta

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2339 the shell's decisions. */
class ShellRulesTest {
    private val server = "https://chat.example.com"
    private val domain = "example.com"

    @Test
    fun serverAddresses() {
        assertEquals(server, ShellRules.serverUrl(" Chat.Example.com/login "))
        assertEquals("http://10.0.0.1:8065", ShellRules.serverUrl("http://10.0.0.1:8065/"))
        assertNull(ShellRules.serverUrl("file:///etc/hosts"))
        assertNull(ShellRules.serverUrl(""))
    }

    @Test
    fun onlyTheServerAndTheFleetDomainStayInTheApp() {
        assertTrue(ShellRules.staysInApp("$server/main/channels/a", server, domain))
        assertTrue(ShellRules.staysInApp("https://auth.example.com/?rd=x", server, domain))
        assertFalse(ShellRules.staysInApp("http://auth.example.com/", server, domain))
        assertFalse(ShellRules.staysInApp("https://evilexample.com/", server, domain))
        assertFalse(ShellRules.staysInApp("https://example.com.evil.net/", server, domain))
    }

    @Test
    fun deepLinksOpenOnTheRouteInUseOfTheCurrentServer() {
        val urls = listOf("https://mesh.example.com", server)
        assertEquals("$server/main/channels/a", ShellRules.deepLink("mattermost://mesh.example.com/main/channels/a", urls, server))
        assertNull(ShellRules.deepLink("mattermost://other.net/main/channels/a", urls, server))
        assertNull(ShellRules.deepLink("https://chat.example.com/x", urls, server))
    }

    @Test
    fun lockAfterAColdStartOrFiveMinutes() {
        assertTrue(ShellRules.mustLock(true, 0L, 10L, 300))
        assertFalse(ShellRules.mustLock(true, 1_000L, 200_000L, 300))
        assertTrue(ShellRules.mustLock(true, 1_000L, 301_000L, 300))
        assertFalse(ShellRules.mustLock(false, 0L, 10L, 300))
    }

    @Test
    fun selfHealingSignInOnlyOnTheServersLoginPage() {
        assertTrue(ShellRules.isLoginPage("$server/login?redirect_to=%2F", server))
        assertFalse(ShellRules.isLoginPage("https://auth.example.com/login", server))
        assertFalse(ShellRules.isLoginPage("$server/main/channels/login", server))
        val script = ShellRules.loginScript("me", "a'\"\n</script>")
        assertTrue(script.startsWith("fetch('/api/v4/users/login'"))
        assertFalse(script.contains("a'\"\n"))
    }

    @Test
    fun pushes() {
        assertEquals(ShellRules.Push.SHOW, ShellRules.pushAction(mapOf("type" to "message")))
        assertEquals(ShellRules.Push.CLEAR, ShellRules.pushAction(mapOf("type" to "clear")))
        assertEquals(ShellRules.Push.IGNORE, ShellRules.pushAction(emptyMap()))
        assertEquals("android_rn-v2:abc", ShellRules.deviceId("abc"))
        val thread = mapOf("channel_id" to "c", "root_id" to "r")
        assertEquals("c", ShellRules.notificationKey(thread))
        assertEquals("r", ShellRules.notificationKey(thread + ("is_crt_enabled" to "true")))
        assertEquals("$server/_redirect/pl/p1", ShellRules.pushLink(server, mapOf("post_id" to "p1")))
    }

    @Test
    fun unreadRowsFromTheServersAnswers() {
        fun arr(vararg o: String) = JSONArray(o.map { JSONObject(it) })
        val rows = ShellRules.unreadServer(
            server, "me",
            arr("""{"id":"t","name":"main","display_name":"Main"}"""),
            arr(
                """{"id":"a","team_id":"t","type":"O","name":"ops","display_name":"Ops","total_msg_count":5}""",
                """{"id":"d","team_id":"","type":"D","name":"me__bob","display_name":"","total_msg_count":1}""",
                """{"id":"m","team_id":"t","type":"O","name":"muted","display_name":"Muted","total_msg_count":9}""",
                """{"id":"gone","team_id":"t","type":"O","name":"gone","total_msg_count":9,"delete_at":1}""",
            ),
            arr(
                """{"channel_id":"a","msg_count":2}""", """{"channel_id":"d","msg_count":0}""",
                """{"channel_id":"m","msg_count":0,"notify_props":{"mark_unread":"mention"}}""", """{"channel_id":"gone","msg_count":0}""",
            ),
            arr("""{"id":"bob","username":"bob"}"""),
        )
        val report = ChatUnreadReport.build(listOf(rows), 1L)
        assertEquals(listOf("Ops" to 3, "@bob" to 1), report.groups.flatMap { g -> g.rows.map { it.name to it.unread } })
        assertEquals("channel/chat.example.com/main/ops", report.groups[0].rows[0].target)
    }
}
