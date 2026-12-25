package app.sterna.ui.settings

import app.sterna.core.data.filter.FilterRule
import app.sterna.core.data.filter.RuleField
import app.sterna.core.data.filter.RuleMatch
import app.sterna.core.data.filter.blockRule
import com.diegonmarcos.superapp.fleetendpoints.EndpointPolicy
import com.diegonmarcos.superapp.fleetendpoints.EndpointRouter
import com.diegonmarcos.superapp.fleetendpoints.FleetBearers
import com.diegonmarcos.superapp.fleetendpoints.MeshProbe
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2406 what the new Configs pages read and derive: the MCP pages show what answered, nothing else, and never a token. */
class MailConfigDataTest {
    private val pub = MockWebServer().apply { start() }

    @After fun stop() = pub.shutdown()

    private fun probe(mcp: MailMcp): Map<String, String> {
        val bearers = FleetBearers().apply { set("localhost", "tok-secret") }
        val router = EndpointRouter(probe = MeshProbe { _, _, _ -> false }, requireHttpsPublic = false, log = {})
        val base = "http://localhost:${pub.port}/cloudy-apps-communication-mcp"
        router.set(base, "http://127.0.0.1:1", EndpointPolicy.MESH_FIRST)
        return probeMcp(base, mcp, router, bearers).facts.toMap()
    }

    private fun answer() {
        pub.enqueue(MockResponse().setHeader("mcp-session-id", "s1").setBody("""event: message
data: {"jsonrpc":"2.0","id":1,"result":{"serverInfo":{"name":"comms","version":"1.2.3"}}}
"""))
        pub.enqueue(MockResponse().setBody("""{"result":{"tools":[{"name":"mail_read"},{"name":"mail_semantic_search"},{"name":"mail_graph_path"},{"name":"mail_thread"}]}}"""))
    }

    @Test fun `the MCP page shows the real status, version and tools, and only the token's fingerprint`() {
        answer()
        val facts = probe(MailMcp.MAIL)
        assertTrue(facts.getValue("Status"), facts.getValue("Status").startsWith("reachable"))
        assertEquals("comms 1.2.3", facts["Version"])
        assertEquals("mail_read · mail_semantic_search · mail_graph_path · mail_thread", facts["Tools (4)"])
        assertTrue(facts.getValue("Route").endsWith("used now: public"))
        assertFalse(facts.values.any { "tok-secret" in it })
        assertEquals("Bearer tok-secret", pub.takeRequest().getHeader("Authorization"))
        assertEquals("s1", pub.takeRequest().getHeader("mcp-session-id"))
    }

    @Test fun `each MCP page lists its own tools`() {
        answer()
        assertEquals("mail_graph_path · mail_thread", probe(MailMcp.GRAPH)["Tools (2)"])
        answer()
        assertEquals("mail_semantic_search", probe(MailMcp.SEMANTIC)["Tools (1)"])
    }

    @Test fun `a server that fails is not reachable`() {
        pub.enqueue(MockResponse().setResponseCode(503))
        val facts = probe(MailMcp.MAIL)
        assertTrue(facts.getValue("Status"), facts.getValue("Status").startsWith("HTTP 503"))
        assertTrue(facts.getValue("Version").startsWith("not available"))
        assertEquals(1, pub.requestCount)
    }

    @Test fun `no bearer is said, a bearer is never printed`() {
        assertTrue(tokenFingerprint(null).startsWith("not available"))
        assertEquals("sha256 ".length + 12, tokenFingerprint("tok").length)
        assertFalse("tok-secret" in tokenFingerprint("tok-secret"))
    }

    @Test fun `TXT answers are read from a DNS packet`() {
        val name = byteArrayOf(1, 'a'.code.toByte(), 0)
        val text = "v=spf1 -all".toByteArray()
        val packet = byteArrayOf(0, 1, 0x81.toByte(), 0x80.toByte(), 0, 1, 0, 1, 0, 0, 0, 0) + name + byteArrayOf(0, 16, 0, 1) +
            byteArrayOf(0xc0.toByte(), 12, 0, 16, 0, 1, 0, 0, 0, 60, 0, (text.size + 1).toByte(), text.size.toByte()) + text
        assertEquals(listOf("v=spf1 -all"), txtAnswers(packet))
        assertEquals(emptyList<String>(), txtAnswers(byteArrayOf(1, 2, 3)))
    }

    @Test fun `the block list is the filed-away senders, and the export keeps every field of every rule`() {
        val other = FilterRule(name = "n", field = RuleField.SUBJECT, match = RuleMatch.CONTAINS, value = "x", moveTo = "F", flag = true)
        val rules = listOf(blockRule("spam@x.example", "Trash"), other)
        assertEquals(listOf("spam@x.example"), blockedSenders(rules).map { it.value })
        val out = JSONObject(filtersExport("me@x.example", rules)).getJSONArray("rules")
        assertEquals(2, out.length())
        assertEquals(
            setOf("name", "enabled", "field", "match", "value", "moveTo", "markRead", "flag"),
            out.getJSONObject(1).keys().asSequence().toSet(),
        )
        assertEquals("SUBJECT", out.getJSONObject(1).getString("field"))
    }
}
