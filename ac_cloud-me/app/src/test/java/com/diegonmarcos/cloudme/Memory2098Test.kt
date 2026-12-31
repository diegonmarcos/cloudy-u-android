package com.diegonmarcos.cloudme

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2098 Configs > Memory: am-api's JSON (the shapes test-am-api.mjs asserts on the server) parsed with every field kept,
 * the page's filters and sorts, the declaration (page id, fragment, route), and the phone's read-only rule: the client
 * only knows GET, always sends X-AM-Client android, and refuses a path that is not a read endpoint.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Memory2098Test {
    private val entriesJson = """{"count":3,"entries":[
      {"id":"cloud-x/_repo/reference_svc-port","pointer":"../memory-entries/cloud-x/_repo/reference_svc-port.md","scope":"S1","repo":"cloud-x","child":"_repo","role":null,
       "type":"reference","slug":"svc-port","name":"svc port","description":"the svc container listens on port 3000","status":"active","sensitivity":"normal",
       "owner_confirmed":false,"tags":["svc","port"],"key":"svc-port","claim":"3000","created":"2026-12-01T00:00:00Z","updated":"2026-12-10T00:00:00Z",
       "review_after":"2027-03-10T00:00:00Z","expires":null,"author":"hermes/agent","session":"abcdef","source":"logs","ticket":"#2098","supersedes":["cloud-x/_repo/reference_old"],
       "superseded_by":null,"tokens":42,"body_sha256":"0123456789abcdef"},
      {"id":"_owner/_repo/user_sealed-fact","pointer":"../memory-entries/_owner/_repo/user_sealed-fact.md","scope":"S0","repo":"_owner","child":"_repo","role":null,
       "type":"user","slug":"sealed-fact","name":"sealed fact","description":"a sealed profile fact","status":"active","sensitivity":"sealed","owner_confirmed":true,
       "tags":[],"key":null,"claim":null,"created":null,"updated":"2026-12-12T00:00:00Z","review_after":null,"expires":null,"author":"owner","session":null,
       "source":null,"ticket":null,"supersedes":[],"superseded_by":null,"tokens":30,"body_sha256":"ff"},
      {"id":"cloud-x/_repo/project_agent-found","pointer":"../memory-entries/cloud-x/_repo/project_agent-found.md","scope":"S1","repo":"cloud-x","child":"_repo","role":null,
       "type":"project","slug":"agent-found","name":"agent-found","description":"an agent found that the svc restarts nightly","status":"proposed","sensitivity":"normal",
       "owner_confirmed":false,"tags":[],"key":null,"claim":null,"created":"2026-12-13T00:00:00Z","updated":"2026-12-13T00:00:00Z","review_after":"2027-03-13T00:00:00Z",
       "expires":null,"author":"goose/agent","session":"zz","source":null,"ticket":null,"supersedes":[],"superseded_by":null,"tokens":20,"body_sha256":"aa"}]}"""

    @Test fun `entries keep every field am-api serves`() {
        val e = MemoryModel.entries(entriesJson)
        assertEquals(3, e.size)
        val a = e[0]
        assertEquals("cloud-x/_repo/reference_svc-port", a.id); assertEquals("S1", a.scope); assertEquals("reference", a.type); assertEquals("svc-port", a.slug)
        assertEquals("../memory-entries/cloud-x/_repo/reference_svc-port.md", a.pointer); assertEquals(listOf("svc", "port"), a.tags)
        assertEquals("svc-port", a.key); assertEquals("3000", a.claim); assertEquals("2027-03-10T00:00:00Z", a.reviewAfter); assertNull(a.expires)
        assertEquals("hermes/agent", a.author); assertEquals("abcdef", a.session); assertEquals("#2098", a.ticket)
        assertEquals(listOf("cloud-x/_repo/reference_old"), a.supersedes); assertNull(a.supersededBy); assertEquals(42, a.tokens)
        assertTrue(e[1].ownerConfirmed); assertEquals("sealed", e[1].sensitivity); assertNull(e[1].role)
    }

    @Test fun `filters, search and sorts`() {
        val e = MemoryModel.entries(entriesJson)
        assertEquals(listOf("cloud-x/_repo/project_agent-found"), MemoryModel.filter(e, "", null, "proposed", null).map { it.id })
        assertEquals(1, MemoryModel.filter(e, "PORT 3000", null, null, null).size)
        assertEquals(1, MemoryModel.filter(e, "goose", null, null, null).size)
        assertEquals(listOf("_owner/_repo/user_sealed-fact"), MemoryModel.filter(e, "", "S0", null, null).map { it.id })
        assertEquals(0, MemoryModel.filter(e, "port", "S0", null, null).size)
        assertEquals("cloud-x/_repo/project_agent-found", MemoryModel.sort(e, "updated", true).first().id)
        assertEquals("_owner/_repo/user_sealed-fact", MemoryModel.sort(e, "scope", false).first().id)
        assertEquals(listOf("updated", "scope", "type", "repo", "status", "author", "name"), MemoryModel.SORTS)
        val g = MemoryModel.reviewGroups(e)
        assertEquals(listOf("proposed", "disputed", "stale"), g.keys.toList())
        assertEquals(1, g.getValue("proposed").size); assertTrue(g.getValue("disputed").isEmpty())
        assertEquals(3L, MemoryModel.ageDays("2026-12-10T00:00:00Z", java.time.Instant.parse("2026-12-13T12:00:00Z").toEpochMilli()))
        assertNull(MemoryModel.ageDays(null, 0))
    }

    @Test fun `ledger, health and a sealed detail`() {
        val l = MemoryModel.ledger("""{"count":2,"lines":[{"ts":"2026-12-13T00:00:00Z","op":"reject","id":"cloud-x/_repo/project_second","status":"rejected","from":"proposed","author":"cloud-session","reason":"not true","hash_before":"a","hash_after":"b"},
            {"ts":"2026-12-12T00:00:00Z","op":"add","id":"x","author":"hermes/agent","session":"abcdef","ticket":"#1","scope":"S1","type":"project","status":"proposed","flags":["possible verbatim owner quote"]}]}""")
        assertEquals(2, l.size); assertEquals("not true", l[0].reason); assertEquals("proposed", l[0].from); assertEquals("b", l[0].hashAfter)
        assertEquals(listOf("possible verbatim owner quote"), l[1].flags); assertEquals("#1", l[1].ticket)
        val h = MemoryModel.health("""{"entries":186,"counts":{"active":185,"proposed":1},"sizes":{"home-diego":{"tokens":4239,"cap":6000},"lean":{"tokens":1600,"cap":1500}},
            "orphans":["home-diego: ../memory-entries/x.md"],"missing_from_lookup":[],"empty_descriptions":[],"duplicates":[["a","b"]],
            "lint":[{"id":"e1","errors":["secret pattern"],"flags":["quote"]}],"last_commit":"abc 2026-12-14","service":{"writes":4,"refused":9}}""")
        assertEquals(186, h.entries); assertEquals(1, h.counts["proposed"]); assertEquals(2, h.sizes.size)
        assertTrue(h.sizes.first { it.view == "lean" }.over); assertFalse(h.sizes.first { it.view == "home-diego" }.over)
        assertEquals(listOf("a" to "b"), h.duplicates); assertEquals(listOf("e1" to "ERROR secret pattern", "e1" to "FLAG quote"), h.lintFindings)
        assertEquals("9", h.service["refused"]); assertEquals(listOf("home-diego: ../memory-entries/x.md"), h.orphans)
        val d = MemoryModel.detail(JSONObject(entriesJson).getJSONArray("entries").getJSONObject(1).put("sealed", true).put("body", JSONObject.NULL).put("frontmatter", JSONObject("""{"sensitivity":"sealed"}""")).toString())
        assertTrue(d.sealed); assertNull(d.body); assertEquals("sealed", d.frontmatter["sensitivity"])
    }

    @Test fun `memory reads the mesh first without a credential, then the public route with the fleet bearer`() {
        val seen = mutableListOf<Pair<String, String?>>()
        val keep = MemoryClient.http
        try {
            MemoryClient.http = { url, h -> seen += url to h["Authorization"]; if (url.startsWith("http://m")) null else 200 to "{}" }
            val ok = MemoryClient.read("http://m", "https://p/am-api", "t", "/entries")
            assertEquals(listOf("http://m/entries" to null, "https://p/am-api/entries" to "Bearer t"), seen)
            assertEquals("{}", ok.body)
            seen.clear()
            val none = MemoryClient.read("http://m", "https://p/am-api", "", "/entries")
            assertEquals(listOf("http://m/entries" to null), seen)
            assertNull(none.body)
            assertEquals("am-api mesh: unreachable; public: no fleet bearer", none.note)
        } finally { MemoryClient.http = keep }
    }

    @Test fun `the mesh host of am-api is allowed plain http`() {
        val nsc = BuroLlcTestData.text("ac_cloud-me/app/src/main/res/xml/network_security_config.xml")
        val fleet = JSONObject(BuroLlcTestData.text("aa_cloud-superapp/data/fleet-endpoints.json")).getJSONObject("fleet_endpoints").getJSONArray("services")
        val api = (0 until fleet.length()).map { fleet.getJSONObject(it) }.single { it.getString("id") == MemoryModel.SERVICE }
        assertTrue(">${api.getString("mesh_dns")}<" in nsc)
    }

    @Test fun `the phone only GETs, says it is the read-only client, and refuses write paths`() {
        val seen = mutableListOf<Pair<String, Map<String, String>>>()
        val keep = MemoryClient.http
        try {
            MemoryClient.http = { url, h -> seen += url to h; 200 to "{}" }
            assertEquals(200 to "{}", MemoryClient.get("https://c3-pvt.diegonmarcos.com/am-api/", "/entries"))
            assertEquals("https://c3-pvt.diegonmarcos.com/am-api/entries", seen.single().first)
            assertEquals("android", seen.single().second["X-AM-Client"])
            for (w in listOf("/promote", "/reject", "/supersede", "/rollback", "/sweep", "/entryx")) {
                try { MemoryClient.get("http://x", w); fail("$w must be refused") } catch (e: IllegalArgumentException) { assertTrue(e.message.orEmpty().contains("not a read path")) }
            }
            MemoryClient.get("http://x", "/entry?id=a%2Fb")
            assertEquals("http://x/entry?id=a%2Fb", seen.last().first)
        } finally { MemoryClient.http = keep }
        assertEquals("GET", MemoryModel.METHOD)
        val sources = listOf("commonMain/kotlin/com/diegonmarcos/cloudme/MemoryModel.kt", "commonMain/kotlin/com/diegonmarcos/cloudme/MemoryView.kt",
            "main/java/com/diegonmarcos/cloudme/MemoryClient.kt", "main/java/com/diegonmarcos/cloudme/MemoryScreen.kt")
        for (f in sources.map { "ac_cloud-me/app/src/$it" }) {
            val src = BuroLlcTestData.text(f)
            for (m in listOf("\"POST\"", "\"PUT\"", "\"PATCH\"", "\"DELETE\"", "setRequestMethod")) assertFalse("$f must not write ($m)", src.contains(m))
        }
    }

    @Test fun `the page is declared under Configs and routed to MemoryScreen`() {
        val ui = JSONObject(BuroLlcTestData.text("ac_cloud-me/build.json")).getJSONObject("ui").getJSONArray("sections")
        val decl = (0 until ui.length()).map { ui.getJSONObject(it) }.first { it.getString("id") == "declarative" }
        val page = decl.getJSONArray("pages").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.last()
        assertEquals("memory", page.getString("id")); assertEquals("Memory", page.getString("label"))
        val stack = org.json.JSONArray(BuroLlcTestData.text("ac_cloud-me/data/ui/declarative/memory.json"))
        assertEquals("memory", (0 until stack.length()).map { stack.getJSONObject(it) }.first { it.optString("kind") == "fragment" }.getString("id"))
        assertTrue(BuroLlcTestData.text("ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/SectionScreen.kt").contains("\"memory\" -> MemoryScreen(modifier)"))
        assertEquals(listOf("Entries", "Ledger", "Review", "Health", "Declarations"), MemoryModel.TABS)
    }
}
