package app.sterna.intel

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2214 M9-M11 the page models against the services' own wire shapes (golden fixtures written from cloud-mail-intel-api's
 * api.rs tier1_json / graph stats, the taxonomy derive, and c3-ml-routing-api's usage and budget report). Field parity: every
 * field a page draws is read from the name the service writes.
 */
class IntelModelsTest {

    private val status get() = IntelJson.parse(STATUS)

    @Test fun `status modules parse with switch health backlog and counters`() {
        val s = IntelJson.status(status)
        assertEquals("cloud-mail-intel-api", s.service)
        assertEquals(listOf("folders_tier1", "folders_tier2", "search_graph", "search_semantic"), s.modules.map { it.id })
        val t1 = s.module("folders_tier1")!!
        assertTrue(t1.switchOn); assertEquals("ok", t1.health); assertEquals(8L, t1.backlog); assertEquals(12L, t1.counters["shadow_scored"])
        assertFalse(s.module("search_semantic")!!.switchOn)
        assertEquals(0.0, s.spendUsd, 0.0)
    }

    @Test fun `tier 1 held-out per label and agreement with tier 0 are read field by field`() {
        val t = IntelJson.status(status).tier1!!
        assertEquals("shadow", t.mode)
        assertEquals(3L, t.servedVersion)
        assertEquals(0.95, t.targetPrecision!!, 0.0)
        assertEquals(0.71, t.threshold!!, 0.0)
        val a = t.labels.first { it.label == "1a1" }
        assertEquals(0.97, a.precision!!, 0.0); assertEquals(0.9, a.recall!!, 0.0)
        // trained = export_per_class (what the apply gate counts), never the hold-out n
        assertEquals(300L, a.trained); assertEquals(30L, a.heldOutN)
        assertEquals(10L, a.decided); assertEquals(9L, a.agree); assertEquals(0.9, a.agreementRate!!, 1e-9)
        assertEquals(4L, a.written)
        // a label only in the agreement table still shows, with no metrics
        val z = t.labels.first { it.label == "1z9" }
        assertNull(z.precision); assertEquals(2L, z.decided)
    }

    @Test fun `the plan's bar is precision at least 0_95 on a label trained on at least 10 mails`() {
        val t = IntelJson.status(status).tier1!!
        assertTrue(t.labels.first { it.label == "1a1" }.meetsBar(0.95))
        assertFalse("too few training mails", t.labels.first { it.label == "1c1" }.meetsBar(0.95))
        assertFalse("precision under the target", t.labels.first { it.label == "1b4" }.meetsBar(0.95))
    }

    @Test fun `the live status nests the graph counts under stats and the backfill is a cursor`() {
        val live = IntelJson.parse("""{"service":"cloud-mail-intel-api","modules":{"search_graph":{"switch":true,"health":"ok","counters":{},
            "graph":{"backfill":"pos:12000","stats":{"edges":214036,"messages":12162,"nodes":23523,"nodes_by_kind":{"person":300},"edges_by_kind":{"introduced":28}}}}}}""")
        val g = IntelJson.status(live).graph!!
        assertEquals(23523L, g.nodes); assertEquals(214036L, g.edges); assertEquals(12162L, g.messages)
        assertEquals(300L, g.nodesByKind["person"]); assertEquals(28L, g.edgesByKind["introduced"]); assertEquals("pos:12000", g.backfill)
        // /v1/graph/stats is flat, with the same backfill string
        val flat = IntelJson.graph(IntelJson.parse("""{"backfill":"pos:12000","edges":5,"messages":2,"nodes":3,"nodes_by_kind":{},"edges_by_kind":{}}"""))
        assertEquals(3L, flat.nodes); assertEquals("pos:12000", flat.backfill)
    }

    @Test fun `graph stats parse`() {
        val g = IntelJson.status(status).graph!!
        assertEquals(120L, g.nodes); assertEquals(300L, g.edges); assertEquals(40L, g.messages)
        assertEquals(50L, g.nodesByKind["address"]); assertEquals("done", g.backfill)
    }

    @Test fun `taxonomy folders carry their tier`() {
        val f = IntelJson.taxonomy(IntelJson.parse(TAXONOMY))
        assertEquals(listOf("10", "1A1", "2B1", "A1"), f.map { it.code })
        assertEquals(listOf(0, 1, 1, 0), f.map { it.tier })
    }

    @Test fun `the live taxonomy file parses and every keyword folder has an axis`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.firstOrNull { File(it, "ac_cloud-mail").isDirectory }
        val live = root?.let { File(it.parentFile, "cloudy-u-containers/user-comm_cloud-mail-intel-api/src/taxonomy.json") }
        if (live == null || !live.isFile) return // the containers repo is not checked out beside this one in CI
        val f = IntelJson.taxonomy(IntelJson.parse(live.readText()))
        assertTrue(f.size > 100)
        assertTrue(f.filter { it.keyword != null }.all { it.axis != null })
    }

    // -- Refile: one keyword per axis ----------------------------------------------------------------------------

    @Test fun `refile sets one keyword on one axis and never a manual marker or a mailbox`() {
        val f = IntelJson.taxonomy(IntelJson.parse(TAXONOMY))
        assertEquals(listOf("sender", "content"), Refile.axes(f))
        for (axis in Refile.axes(f)) for (folder in Refile.choices(f, axis)) {
            val body = JSONObject(Refile.body("e1", folder))
            assertEquals(setOf("email_id", "keyword"), body.keys().asSequence().toSet())
            val kw = body.getString("keyword")
            assertEquals(folder.keyword, kw)
            assertTrue(kw.startsWith("\$c3${kw[3]}_"))
            assertFalse(kw.endsWith("_m"))
            assertFalse(body.toString().contains("mailboxIds"))
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a tier 0 folder cannot be a refile target`() {
        Refile.body("e1", IntelJson.taxonomy(IntelJson.parse(TAXONOMY)).first { it.code == "A1" })
    }

    @Test fun `the manual marker is never offered`() {
        val f = listOf(IntelFolder("M", "manual", "sender", "\$c3s_m", "view", null))
        assertTrue(Refile.choices(f, "sender").isEmpty())
    }

    // -- M10 search modes ---------------------------------------------------------------------------------------

    @Test fun `semantic off greys it out with its reason and a search falls back to keyword`() {
        val a = SearchModes.availability(IntelJson.status(status))
        assertTrue(a.first { it.mode == SearchMode.KEYWORD }.available)
        val sem = a.first { it.mode == SearchMode.SEMANTIC }
        assertFalse(sem.available); assertEquals("search_semantic is switched off", sem.reason)
        assertTrue(a.first { it.mode == SearchMode.GRAPH }.available)
        val hyb = a.first { it.mode == SearchMode.HYBRID }
        assertFalse(hyb.available); assertEquals("search_semantic is switched off", hyb.reason)
        assertEquals(SearchMode.KEYWORD to "Keyword search: search_semantic is switched off", SearchModes.effective(SearchMode.SEMANTIC, a))
        assertEquals(SearchMode.GRAPH to null, SearchModes.effective(SearchMode.GRAPH, a))
    }

    @Test fun `an unreachable service greys out both and keyword stays`() {
        val a = SearchModes.availability(null)
        assertEquals(listOf(true, false, false, false), a.map { it.available })
        assertEquals(SearchModes.UNREACHABLE, a[1].reason)
        assertEquals(SearchMode.KEYWORD, SearchModes.effective(SearchMode.GRAPH, a).first)
    }

    // -- M11 gateway ----------------------------------------------------------------------------------------------

    @Test fun `usage rows parse and the mail rows are filtered by service`() {
        val u = IntelJson.usage(IntelJson.parse(USAGE))
        assertEquals("service_model", u.group)
        assertEquals(3, u.rows.size)
        assertEquals(listOf("mail-smart-folders local/linear"), IntelJson.mailRows(u, setOf("mail-smart-folders")).map { it.key })
        assertEquals(2, IntelJson.mailRows(u).size)
        assertEquals(0.0012, u.totalUsd, 1e-9)
    }

    @Test fun `budgets parse with caps of 0 shown as off`() {
        val b = IntelJson.budgets(IntelJson.parse(BUDGETS))
        assertTrue(b.global!!.cap.off)
        val s = b.services.first { it.scope == "mail-smart-folders" }
        assertTrue(s.cap.off)
        assertEquals(Cap(null, null), b.services.first { it.scope == "notes" }.cap)
    }

    @Test fun `a budget update is the gateway's Overrides shape`() {
        val svc = JSONObject(IntelJson.budgetUpdate("services", "mail-smart-folders", Cap(0.0, 1.0)))
        assertEquals(setOf("services"), svc.keys().asSequence().toSet())
        val cap = svc.getJSONObject("services").getJSONObject("mail-smart-folders")
        assertEquals(0.0, cap.getDouble("daily_usd"), 0.0); assertEquals(1.0, cap.getDouble("monthly_usd"), 0.0)
        val g = JSONObject(IntelJson.budgetUpdate("global", "global", Cap(null, 30.0)))
        assertEquals(setOf("global"), g.keys().asSequence().toSet())
        assertEquals(setOf("monthly_usd"), g.getJSONObject("global").keys().asSequence().toSet())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a negative cap is refused`() { IntelJson.budgetUpdate("services", "x", Cap(-0.5, null)) }

    @Test(expected = IllegalArgumentException::class)
    fun `an infinite cap is refused`() { IntelJson.budgetUpdate("models", "x", Cap(null, Double.POSITIVE_INFINITY)) }

    @Test fun `key status is held and last four only`() {
        val engine = IntelJson.parse("""{"ok":true,"providers":[{"id":"openrouter","key_present":true,"key_hint":"…a1b2"}]}""")
        assertEquals(KeyHeld(true, "a1b2"), IntelJson.engineKey(engine))
        assertNull(IntelJson.engineKey(IntelJson.parse("""{"ok":false,"reason":"no_engine"}""")))
        val gw = IntelJson.parse("""{"c3":{"key_status":{"providers":[{"provider":"openrouter","held":false,"last4":null}]}}}""")
        assertEquals(KeyHeld(false, null), IntelJson.gatewayKey(gw))
    }

    @Test fun `the error type of a service answer is read`() {
        assertEquals("switched_off", IntelJson.errorType("""{"error":{"type":"switched_off","message":"x"}}"""))
        assertNull(IntelJson.errorType("not json"))
    }

    private companion object {
        val STATUS = """{"jmap":{"credential":true},"service":"cloud-mail-intel-api","spend_usd":0,"version":"0.1.0","modules":{
          "folders_tier1":{"backlog":8,"counters":{"changes":20,"shadow_scored":12},"health":"ok","last_error":null,"last_outcome":"caught_up","last_run":1797992268,"switch":true,
            "tier1":{"mode":"shadow","apply":{"target_precision":"0.95","halted":null,"outcomes":{"shadow":12},"keywords_written":{"${'$'}c3s_1a1":{"total":4,"last_7_days":4}},"manual_labels":{}},
              "model":"mail-sender","gateway_service":"mail-smart-folders","served_version":3,
              "held_out":{"per_label":{"1a1":{"precision":0.97,"recall":0.9,"n":30},"1c1":{"precision":1.0,"recall":1.0,"n":2},"1b4":{"precision":0.8,"recall":0.7,"n":40}}},
              "held_out_precision":0.93,"thresholds":{"0.95":0.71},"export_per_class":{"1a1":300,"1c1":6,"1b4":400},
              "agreement_with_tier0":{"1a1":{"decided":10,"agree":9,"rate":0.9},"1z9":{"decided":2,"agree":0,"rate":0.0}}}},
          "folders_tier2":{"backlog":0,"counters":{},"health":"off","switch":false},
          "search_graph":{"backlog":0,"counters":{"changes":237},"health":"ok","switch":true,
            "graph":{"nodes":120,"edges":300,"messages":40,"nodes_by_kind":{"address":50,"thread":20},"edges_by_kind":{"sent":40},"backfill":{"state":"done"}}},
          "search_semantic":{"backlog":0,"counters":{},"health":"off","switch":false}}}"""

        val TAXONOMY = """{"folders":[
          {"axis":null,"code":"10","keyword":null,"kind":"root","name":"10___ SENDER","parent":null},
          {"axis":"sender","code":"1A1","keyword":"${'$'}c3s_1a1","kind":"sender-group","name":"1A1 Finance & Banking","parent":"1A___ Institutions"},
          {"axis":"content","code":"2B1","keyword":"${'$'}c3p_2b1","kind":"view","name":"2B1 Newsletters","parent":"2B___ Info"},
          {"axis":"size","code":"A1","keyword":null,"kind":"view","name":"A1 small","parent":"4A SIZE"}]}"""

        val USAGE = """{"group":"service_model","from":"2026-12-01","to":"2026-12-23","rows":[
          {"service_model":"mail-smart-folders local/linear","calls":40,"cost_usd":0,"prompt_tokens":0,"completion_tokens":0,"local_calls":40},
          {"service_model":"mail-search-graph openai/gpt-oss-20b","calls":1,"cost_usd":0.0012,"prompt_tokens":900,"completion_tokens":80,"local_calls":0},
          {"service_model":"notes local/e5-small","calls":3,"cost_usd":0,"prompt_tokens":0,"completion_tokens":0,"local_calls":3}],
          "total":{"cost_usd":0.0012,"calls":44,"local_calls":43}}"""

        val BUDGETS = """{"global":{"cap":{"daily_usd":0,"monthly_usd":0},"spent_today_usd":0,"spent_month_usd":0},
          "services":{"mail-smart-folders":{"cap":{"daily_usd":0,"monthly_usd":0},"spent_today_usd":0,"spent_month_usd":0},
                      "notes":{"cap":{},"spent_today_usd":0,"spent_month_usd":0}},"models":{}}"""
    }
}
