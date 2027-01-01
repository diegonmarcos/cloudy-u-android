package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.ai.AiModelEntry
import com.diegonmarcos.superapp.ai.AiModelPrice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #2524 The LLM rows refresh from the live list (fixture), with health, scores and the router's usage records. */
@RunWith(RobolectricTestRunner::class)
class ModelsPagesTest {
    private val baked = AiModelEntry("maker/model-1.5", "Baked name", "Maker", listOf("text"), listOf("text"), 8000, AiModelPrice("tokens", 1.0, 2.0), "https://example.invalid", "chat")

    private val live = OpenRouterModels.parse(
        """{"data":[{"id":"maker/model-1.5","name":"Live name","canonical_slug":"maker/model-1.5-0101","is_open_weight":true,"context_length":200000,
           "architecture":{"input_modalities":["text","image"],"output_modalities":["text"]},"pricing":{"prompt":"0.000003","completion":"0.000015","input_cache_read":"0.0000003"},
           "top_provider":{"max_completion_tokens":64000}}]}""",
    ).single()

    private fun row(l: OrModel?, col: String, scores: ModelScores = ModelScores.NONE, h: ModelHealth? = null) = LlmTable.cell(baked, l, scores, h, col)

    @Test fun theLiveListReplacesTheBakedColumns() {
        assertEquals("Baked name", row(null, "name"))
        assertEquals("—", row(null, "slug"))
        assertEquals("Live name", row(live, "name"))
        assertEquals("maker/model-1.5", row(live, "api_id"))
        assertEquals("maker/model-1.5-0101", row(live, "slug"))
        assertEquals("text+image → text", row(live, "modalities"))
        assertEquals("200K", row(live, "context"))
        assertEquals("64K", row(live, "max_out"))
        assertEquals("open", row(live, "weights"))
    }

    @Test fun scoresAreTheRoutersOrSayWhyNot() {
        assertEquals("—", row(live, "intelligence"))
        assertEquals("needs source", row(live, "math"))
        assertEquals("needs source", row(live, "arena"))
        val s = ModelScores.parse("""{"aa":{"status":"ok"},"arena":{"status":"no export yet"},"models":{"model-1-5":{"intelligence":61}}}""")!!
        assertEquals("61", row(live, "intelligence", s))
        assertEquals("—", row(live, "math", s))
        assertEquals("needs source", row(live, "arena", s))
    }

    @Test fun intelligenceAndCodingComeWithTheListItself() {
        val l = OpenRouterModels.parse("""{"data":[{"id":"maker/model-1.5","benchmarks":{"artificial_analysis":{"intelligence_index":44,"coding_index":null}}}]}""").single()
        val s = ModelScores.parse("""{"aa":{"status":"ok"},"arena":{"status":"no export yet"},"models":{"model-1-5":{"intelligence":61,"coding":30.5}}}""")!!
        assertEquals("44", row(l, "intelligence", s))
        assertEquals("30.5", row(l, "coding", s))
        assertEquals("needs source", row(l, "math"))
    }

    @Test fun theRuleAndTheFallbackAreShown() {
        val a = Activity.parse("""{"data":[{"ts":1,"model":"b","status":"ok","rule":"balanced","fallback_from":"a","fallback_code":"429"}],"budget":{"monthly_usd":25},"alert":{"at_pct":80,"configured":true,"sent_at":null}}""")!!
        val c = a.calls.single()
        assertEquals(true, c.fallback)
        assertEquals("a → b", c.modelPath)
        assertEquals("fallback (429)", c.result)
        assertEquals(80.0, a.alert!!.atPct, 0.0)
        assertNull(a.alert!!.sentAt)
    }

    @Test fun healthIsTheBestOfTheHosts() {
        val h = ModelHealth.parse("""{"data":{"endpoints":[{"uptime_last_1d":99.5,"latency_last_30m":{"p50":900},"throughput_last_30m":{"p50":40}},
            {"uptime_last_1d":98.0,"latency_last_30m":{"p50":400},"throughput_last_30m":{"p50":55}}]}}""")!!
        assertEquals("99.5%", row(live, "uptime", h = h))
        assertEquals("0.4 s", row(live, "latency", h = h))
        assertEquals("55", row(live, "tps", h = h))
        assertEquals("2", row(live, "hosts", h = h))
        assertNull(ModelHealth.parse("nope"))
    }

    @Test fun theRoutersRecordsParse() {
        val a = Activity.parse("""{"data":[{"ts":100,"service":"s","purpose":"chat","route":"r","provider":"local","model":"m","latency_ms":5,"status":"ok","cost_usd":0.0}],"budget":{"monthly_usd":25}}""")!!
        assertEquals(25.0, a.monthlyCapUsd!!, 0.0)
        assertEquals(true, a.calls.single().private)
        assertEquals(95L, Activity.percentile((1L..100L).toList(), 95))
        assertEquals(3L, UsageRow.parse("""{"group":"model","rows":[{"model":"m","calls":3}]}""")!!.single().calls)
    }

    @Test fun anOldPageIdResolvesAndTheQuickTasksAreRead() {
        val d = ModelsDecl.fromSections("""[{"id":"models","page_aliases":{"tools_models":"llm_frontier"},"page_views":{},"data":{"quick_tasks":[{"id":"t","label":"T","blurb":"b","worker":"w/m","max_tokens":600}]}}]""")
        assertEquals("llm_frontier", d.resolve("tools_models"))
        assertEquals("apis", d.resolve("apis"))
        assertEquals("w/m", d.quickTasks.single().worker)
    }
}
