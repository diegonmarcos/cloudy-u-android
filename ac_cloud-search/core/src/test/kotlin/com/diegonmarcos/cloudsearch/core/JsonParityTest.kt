package com.diegonmarcos.cloudsearch.core

import com.diegonmarcos.cloudsearch.core.agents.AuditEvent
import com.diegonmarcos.cloudsearch.core.agents.AuditLog
import com.diegonmarcos.cloudsearch.core.agents.LlmRequest
import com.diegonmarcos.cloudsearch.core.agents.OpenRouterLlm
import com.diegonmarcos.cloudsearch.core.agents.Report
import com.diegonmarcos.cloudsearch.core.agents.ReportBook
import com.diegonmarcos.cloudsearch.core.agents.ReportItem
import com.diegonmarcos.cloudsearch.core.agents.RunRecord
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #2463 field parity of the move from org.json to kotlinx.serialization: every document the core writes, held to the
 * literal the org.json code wrote (6ee6eb8127~1), key for key, value for value, nulls included.
 */
class JsonParityTest {
    private fun canon(v: Any?): String = when (v) {
        is JSONObject -> v.keys().asSequence().sorted().joinToString(",", "{", "}") { "\"$it\":" + canon(v.get(it)) }
        is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canon(v.get(it)) }
        is Number -> v.toDouble().toString()
        is String -> JSONObject.quote(v)
        else -> v.toString()
    }

    private fun same(expected: String, actual: Any) {
        val text = actual.toString()
        val read: (String) -> Any = { if (it.trimStart().startsWith("[")) JSONArray(it) else JSONObject(it) }
        assertEquals(canon(read(expected)), canon(read(text)))
    }

    private val full = Listing("1", "s", "t", "u", 12.5, "EUR", "h", "https://x/1", "https://x/i", 7L, true, "Bonn", false, listOf("a", "b"))
    private val bare = Listing("2", "s", "t", "", null, null, null, null, null, null, false, null, null, emptyList())
    private val status = SearchEngine.SourceStatus("a", "A", SearchEngine.State.OK, 3, "d", 9L, null)

    @Test fun listingsAndStatuses() {
        same("""{"id":"1","source":"s","title":"t","subtitle":"u","price":12.5,"currency":"EUR","unit":"h","url":"https://x/1","image":"https://x/i","date":7,"verified":true,"location":"Bonn","remote":false,"tags":["a","b"]}""", full.toJson())
        same("""{"id":"2","source":"s","title":"t","subtitle":"","price":null,"currency":null,"unit":null,"url":null,"image":null,"date":null,"verified":false,"location":null,"remote":null,"tags":[]}""", bare.toJson())
        for (l in listOf(full, bare)) assertEquals(l, Listing.fromJson(l.toJson().toString()))
        same("""[{"id":"a","label":"A","state":"ok","count":3,"detail":"d","at":9,"link":null}]""", SearchEngine(Fixtures.cfg, NoHttp, Cache(java.io.File("unused")), { 0L }).statusJson(listOf(status)))
    }

    @Test fun analysisMarketAndThings() {
        same(
            """{"city":"c","total":null,"sample":2,"remote_share":0.5,"remote_sample":2,"median_hourly":null,"hourly_sample":0,"median_yearly":5.0,"yearly_sample":1,"fields":[{"label":"f","value":4}]}""",
            Analysis.Result("c", null, 2, 0.5, 2, null, 0, 5.0, 1, listOf(Analysis.Bar("f", 4))).toJson(),
        )
        val stat = Market.Stat("i", "L", "S", "D", "%", "pp", Series.Point("2026", 3.0), Series.Point("2025", 1.0))
        same(
            """{"stats":[{"id":"i","label":"L","source":"S","unit":"%","change":"pp","period":"2026","value":3.0,"year_ago_period":"2025","delta":2.0}],"chart":"i","chart_points":[{"period":"2026","value":3.0}]}""",
            Market.Result(listOf(stat), stat, listOf(Series.Point("2026", 3.0)), emptyList()).toJson(),
        )
        same(
            """{"stats":[{"id":"i","label":"L","source":"S","unit":"%","change":"pp","period":null,"value":null,"year_ago_period":null,"delta":null}],"chart":null,"chart_points":[]}""",
            Market.Result(listOf(stat.copy(latest = null, yearAgo = null)), null, emptyList(), emptyList()).toJson(),
        )
        val store = Things.Store("node/1", "N", null, "shop", 1.0, 2.0, null, null, 1.25)
        val result = ThingsEngine.Result(
            "q", Things.Area(1.0, 2.0, 5, "here"), Things.Category("c", "C", emptyList(), emptyList()), true, 1,
            listOf(Things.Row(store, null, null, null, Things.Source.NONE, null, null, "why")), emptyList(),
        )
        same(
            """{"q":"q","area":{"lat":1.0,"lon":2.0,"radius_km":5,"label":"here"},"category":"c","category_matched":true,"stores_found":1,"rows":[{"store":"N","osm":"node/1","km":1.3,"price":null,"currency":null,"title":null,"source":"none","url":null,"at":null,"note":"why"}]}""",
            ThingsEngine(Fixtures.cfg, NoHttp, Cache(java.io.File("unused")), { 0L }, { null }).json(result),
        )
    }

    @Test fun chatDocuments() {
        val ai = Fixtures.cfg.ai.copy(historyTurns = 2, webPlugin = "web", nativeWebParam = "native")
        val msgs = listOf(Chat.Msg("user", "old"), Chat.Msg("user", "a"), Chat.Msg("assistant", "b"))
        val kept = """"model":"m","messages":[{"role":"user","content":"a"},{"role":"assistant","content":"b"}]"""
        same("{$kept}", Chat.body(ai, "m", msgs, web = false, nativeWeb = true))
        same("""{$kept,"native":{}}""", Chat.body(ai, "m", msgs, web = true, nativeWeb = true))
        same("""{$kept,"plugins":[{"id":"web"}]}""", Chat.body(ai, "m", msgs, web = true, nativeWeb = false))
        val tool = Chat.ToolSpec("n", "d", parseObject("""{"type":"object"}"""))
        same("""{"model":"m","messages":[],"tools":[{"type":"function","function":{"name":"n","description":"d","parameters":{"type":"object"}}}],"tool_choice":"auto"}""", Chat.toolsBody("m", JSONArray(), listOf(tool)))
        same("""{"model":"m","messages":[]}""", Chat.toolsBody("m", JSONArray(), emptyList()))
        val session = Chat.Session("i", "T", "m", 5L, listOf(Chat.Msg("user", "a")))
        same("""{"id":"i","title":"T","model":"m","updated":5,"messages":[{"role":"user","content":"a"}]}""", session.toJson())
        same("""{"model":"m","messages":[{"role":"system","content":"s"},{"role":"user","content":"u"}],"max_tokens":3,"usage":{"include":true}}""", OpenRouterLlm.body(LlmRequest("m", "s", "u", 3)))
    }

    @Test fun modelAnswersReadAsBefore() {
        val answer = """{"choices":[{"message":{"content":"hi"}}],"usage":{"prompt_tokens":3,"completion_tokens":"4","cost":null}}"""
        val r = OpenRouterLlm.parse(200, answer)
        assertEquals(listOf("hi", 3, 4, null), listOf(r.text, r.promptTokens, r.completionTokens, r.costUsd))
    }

    @Test fun mcpAndCodeGraphRequests() {
        val sent = mutableListOf<String>()
        val http = object : Http {
            override fun get(url: String, headers: Map<String, String>, timeoutMs: Int) = Http.Response(200, "")
            override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int): Http.Response {
                sent += body
                return Http.Response(200, """{"jsonrpc":"2.0","id":${sent.size.let { if (it == 1) 1 else 2 }},"result":{"content":[{"type":"text","text":"x"}]}}""")
            }
        }
        assertEquals("x", McpClient(http, "u", emptyMap(), 1).call("tool", Cgc.semanticArgs("r", "q", 0.3)).text)
        same("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"cloud-search","version":"1"}}}""", sent[0])
        same("""{"jsonrpc":"2.0","method":"notifications/initialized"}""", sent[1])
        same("""{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"tool","arguments":{"query":"q","repo":"r","mode":"all","format":"json","threshold":0.3}}}""", sent[2])
        same("""{"operation":"search","repo":"r","query":"q","format":"json"}""", Cgc.graphSearchArgs("r", "q"))
        same("""{"operation":"get-relationships","repo":"r","node_id":"n","format":"json"}""", Cgc.relationshipsArgs("r", "n"))
    }

    @Test fun agentDocuments() {
        val event = AuditEvent(1L, "draft", "s", "d")
        val eventJson = """{"at":1,"kind":"draft","subject":"s","detail":"d"}"""
        same(eventJson, event.toJson())
        same("[$eventJson]", AuditLog().apply { add(1L, "draft", "s", "d") }.toJson())
        val item = ReportItem("i", "t", "u", "b", "draft", "n")
        val itemJson = """{"id":"i","title":"t","url":"u","body":"b","status":"draft","note":"n"}"""
        same(itemJson, item.toJson())
        val report = Report("r", "a", "run", "k", "T", 2L, "sum", listOf(item))
        val reportJson = """{"id":"r","agent":"a","run":"run","kind":"k","title":"T","created_at":2,"summary":"sum","items":[$itemJson]}"""
        same(reportJson, report.toJson())
        same("[$reportJson]", ReportBook(listOf(report)).toJson())
        assertEquals(report, ReportBook.fromJson("[$reportJson]").get("r"))
        val run = RunRecord("r", "a", 1L, 2L, "ok", "s", 3, 4, 5, 6, 7, 0.5, listOf(event))
        val runJson = """{"id":"r","agent":"a","started_at":1,"ended_at":2,"status":"ok","summary":"s","mails":3,"links":4,"pages":5,"drafts":6,"llm_calls":7,"cost_usd":0.5,"audit":[$eventJson]}"""
        same(runJson, run.toJson())
        assertEquals(listOf(run), RunRecord.listFromJson("[$runJson]"))
    }

    /** A stored document with only its required keys reads with the defaults the org.json readers gave. */
    @Test fun missingOptionalKeysReadAsBefore() {
        assertEquals(Listing("3", "s", "t", "", null, null, null, null, null, null, false, null, null, emptyList()), Listing.fromJson("""{"id":"3","source":"s","title":"t"}"""))
        assertEquals(listOf(RunRecord("r", "", 1L, 2L, "", "", 0, 0, 0, 0, 0, Double.NaN, emptyList())), RunRecord.listFromJson("""[{"id":"r","started_at":1,"ended_at":2}]"""))
        assertEquals(Report("r", "", "", "", "", 2L, "", emptyList()), ReportBook.fromJson("""[{"id":"r","created_at":2}]""").get("r"))
    }

    @Test fun agentsCatalogueJoinsTheSearchBlock() {
        same("""{"k":1,"agents":{"x":2,"agents":[{"id":"a"}],"templates":[]}}""", SearchConfig.withAgents("""{"k":1,"agents":{"x":2}}""", """{"agents":[{"id":"a"}],"templates":[],"other":3}"""))
        same("""{"k":1}""", SearchConfig.withAgents("""{"k":1}""", """{"agents":[]}"""))
    }

    private object NoHttp : Http {
        override fun get(url: String, headers: Map<String, String>, timeoutMs: Int) = Http.Response(500, "")
        override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int) = Http.Response(500, "")
    }
}
