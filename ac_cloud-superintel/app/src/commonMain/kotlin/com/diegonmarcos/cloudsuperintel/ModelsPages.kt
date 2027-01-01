package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.ai.AiModelEntry
import com.diegonmarcos.superapp.chat.json.*
import kotlin.math.roundToLong

/* #2524 The pure side of the Models section's pages: its declaration, the LLM rows, health, scores, and the router's usage records. */

/** One Cloud Tools quick task (ac_cloud-tools-small-llms build.json tools.tasks, baked into the section's data). */
data class QuickTask(val id: String, val label: String, val blurb: String, val worker: String, val maxTokens: Long)

/**
 * One distinct task of the fleet's ML catalogue: the tiers that run it and its models.
 * Plain data, so the shared page needs no catalogue type: the platform's siMlTasks reads it.
 */
data class MlTask(val task: String, val tiers: List<String>, val models: List<String>)

/** A routing rule as build.json declares it; [badge] is the word on its card. */
data class RoutingRule(val id: String, val text: String, val state: String, val badge: String = "RULE")

data class ModelsDecl(val aliases: Map<String, String>, val views: Map<String, String>, val rules: List<RoutingRule>, val quickTasks: List<QuickTask>) {
    /** A page id of before the three rows, as the page that holds it now; any other id is itself. */
    fun resolve(page: String?): String? = page?.let { aliases[it] ?: it }

    companion object {
        fun fromSections(text: String): ModelsDecl {
            val sections = JSONArray(text)
            val s = (0 until sections.length()).map { sections.getJSONObject(it) }.firstOrNull { it.optString("id") == Decl.SECTION_MODELS }
            fun JSONArray?.objects() = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
            val aliases = s?.optJSONObject("page_aliases")?.let { o -> o.keys().asSequence().filter { !it.startsWith("_") }.associateWith { o.getString(it) } }.orEmpty()
            val views = s?.optJSONObject("page_views")?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } }.orEmpty()
            val data = s?.optJSONObject("data")
            return ModelsDecl(
                aliases, views,
                data?.optJSONObject("api_providers")?.optJSONArray("routing_rules").objects().map { RoutingRule(it.getString("id"), it.getString("text"), it.getString("state"), it.optString("badge", "RULE")) },
                data?.optJSONArray("quick_tasks").objects().map { QuickTask(it.getString("id"), it.getString("label"), it.getString("blurb"), it.getString("worker"), it.optLong("max_tokens")) },
            )
        }
    }
}

/** Best uptime over 1 day (%), best p50 latency (ms) and throughput (tok/s) over 30 min, and how many hosts serve a model. */
data class ModelHealth(val uptime: Double?, val latencyMs: Double?, val throughput: Double?, val hosts: Int) {
    companion object {
        /** GET /api/v1/models/{id}/endpoints; null when the body is not that answer. */
        fun parse(body: String): ModelHealth? {
            val e = runCatching { JSONObject(body).optJSONObject("data")?.optJSONArray("endpoints") }.getOrNull() ?: return null
            val rows = (0 until e.length()).map { e.getJSONObject(it) }
            fun nums(k: String): List<Double> = rows.mapNotNull { r -> r.optJSONObject(k)?.let { it.num("p50") } ?: r.num(k) }
            return ModelHealth(nums("uptime_last_1d").maxOrNull(), nums("latency_last_30m").minOrNull(), nums("throughput_last_30m").maxOrNull(), rows.size)
        }
    }
}

internal fun JSONObject.num(k: String): Double? = (opt(k) as? Number)?.toDouble()

/** GET /v1/scores of the router: the scores by OpenRouter id; a column no keyed source serves says so. */
data class ModelScores(val aaStatus: String, val arenaStatus: String, val models: Map<String, Map<String, Double>>) {
    /** A score cell: the router's number, else "—" where its source answered, else [NEEDS_SOURCE]. */
    fun cell(id: String, key: String): String {
        // the router keys a model by its slug, lowercase with "." as "-"
        models[slug(id)]?.get(key)?.let { return number(it) }
        val status = if (key == ARENA) arenaStatus else aaStatus
        return if (status == "ok") "—" else NEEDS_SOURCE
    }

    companion object {
        fun slug(id: String): String = id.substringAfter('/').substringBefore(':').lowercase().replace('.', '-')

        const val ARENA = "arena_elo"
        const val NEEDS_SOURCE = "needs source"
        val NONE = ModelScores(NEEDS_SOURCE, NEEDS_SOURCE, emptyMap())

        fun number(v: Double): String = if (v == v.roundToLong().toDouble()) v.roundToLong().toString() else v.toString()

        fun parse(body: String): ModelScores? = runCatching {
            val o = JSONObject(body)
            val m = o.getJSONObject("models")
            ModelScores(
                o.getJSONObject("aa").getString("status"), o.getJSONObject("arena").getString("status"),
                m.keys().asSequence().associateWith { id -> m.getJSONObject(id).let { r -> r.keys().asSequence().mapNotNull { k -> r.num(k)?.let { k to it } }.toMap() } },
            )
        }.getOrNull()
    }
}

/** The LLM and Small tables: one row per baked entry of the tab, its columns from the live list where it has them. */
object LlmTable {
    val COLUMNS = listOf(
        "name", "api_id", "slug", "provider", "modalities", "context", "max_out", "price_in", "price_out", "price_cache", "weights",
        "intelligence", "coding", "math", "arena", "uptime", "latency", "tps", "hosts",
    )
    val HEADS = mapOf(
        "name" to "Name (OpenRouter)", "api_id" to "API model id · use in calls", "slug" to "Canonical slug (pinned)", "provider" to "Provider",
        "modalities" to "In → Out", "context" to "Context", "max_out" to "Max out", "price_in" to "In /1M", "price_out" to "Out /1M",
        "price_cache" to "Cache /1M", "weights" to "Weights", "intelligence" to "Intelligence · AA", "coding" to "Coding · AA", "math" to "Math",
        "arena" to "Arena Elo", "uptime" to "Uptime 1d", "latency" to "Latency", "tps" to "Tok/s", "hosts" to "Hosts",
    )

    private fun count(n: Long?): String = when {
        n == null || n <= 0 -> "—"
        n >= 1_000_000 -> ((n / 100_000.0).roundToLong() / 10.0).toString() + "M"
        else -> (n / 1000.0).roundToLong().toString() + "K"
    }

    private fun one(v: Double): String = ((v * 10).roundToLong() / 10.0).toString()

    /** [live] null = the live list does not carry the model (or none was read): the baked entry's fields only. */
    fun cell(e: AiModelEntry, live: OrModel?, scores: ModelScores, health: ModelHealth?, col: String): String = when (col) {
        "name" -> live?.name ?: e.name
        "api_id" -> e.id
        "slug" -> live?.canonicalSlug?.ifBlank { null } ?: "—"
        "provider" -> e.provider
        "modalities" -> (live?.modalitiesIn?.ifEmpty { null } ?: e.modalitiesIn).joinToString("+") + " → " + (live?.modalitiesOut?.ifEmpty { null } ?: e.modalitiesOut).joinToString("+")
        "context" -> count(live?.contextLength ?: e.context)
        "max_out" -> count(live?.maxCompletionTokens)
        "price_in" -> live?.pricePrompt?.let { OpenRouterModels.perMillion(it) } ?: e.price.input?.let { "$$it" } ?: "—"
        "price_out" -> live?.priceCompletion?.let { OpenRouterModels.perMillion(it) } ?: e.price.output?.let { "$$it" } ?: "—"
        "price_cache" -> live?.priceCacheRead?.let { OpenRouterModels.perMillion(it) } ?: "—"
        "weights" -> live?.openWeight?.let { if (it) "open" else "closed" } ?: "—"
        // Intelligence and Coding come with OpenRouter's own list; the router's keyed source only fills what it lacks.
        "intelligence", "coding" -> (if (col == "coding") live?.coding else live?.intelligence)?.let { ModelScores.number(it) }
            ?: scores.cell(e.id, col).let { if (it == ModelScores.NEEDS_SOURCE) "—" else it }
        "math" -> scores.cell(e.id, col)
        "arena" -> scores.cell(e.id, ModelScores.ARENA)
        "uptime" -> health?.uptime?.let { one(it) + "%" } ?: "—"
        "latency" -> health?.latencyMs?.let { one(it / 1000) + " s" } ?: "—"
        "tps" -> health?.throughput?.roundToLong()?.toString() ?: "—"
        "hosts" -> health?.hosts?.toString() ?: "—"
        else -> ""
    }
}

/** One row of the router's ledger (GET /v1/activity): never a prompt or a key. */
data class Call(
    val ts: Long, val service: String, val purpose: String, val route: String, val provider: String, val model: String,
    val tokensIn: Long, val tokensOut: Long, val costUsd: Double, val latencyMs: Long, val status: String,
    /** The routing rule the router applied, and the models that failed before [model] with their codes (empty = none). */
    val rule: String = "", val fallbackFrom: String = "", val fallbackCode: String = "",
) {
    val ok: Boolean get() = status == "ok"
    val private: Boolean get() = provider == "local" || rule == "private"
    val fallback: Boolean get() = fallbackCode.isNotEmpty()
    val modelPath: String get() = if (fallback) "$fallbackFrom → $model" else model
    val result: String get() = if (!fallback) status else if (ok) "fallback ($fallbackCode)" else "$status after fallback ($fallbackCode)"
}

/** The router's monthly-cap alert as it reports it. */
data class CapAlert(val atPct: Double, val configured: Boolean, val sentAt: Long?)

data class Activity(val calls: List<Call>, val monthlyCapUsd: Double?, val alert: CapAlert? = null) {
    fun last24h(nowMs: Long): List<Call> = calls.filter { it.ts * 1000 >= nowMs - 86_400_000L }

    companion object {
        fun parse(body: String): Activity? = runCatching {
            val o = JSONObject(body)
            val d = o.getJSONArray("data")
            Activity(
                (0 until d.length()).map { d.getJSONObject(it) }.map {
                    Call(it.optLong("ts"), it.optString("service"), it.optString("purpose"), it.optString("route"), it.optString("provider"), it.optString("model"),
                        it.optLong("prompt_tokens"), it.optLong("completion_tokens"), it.num("cost_usd") ?: 0.0, it.optLong("latency_ms"), it.optString("status"),
                        it.optString("rule"), it.optString("fallback_from"), it.optString("fallback_code"))
                },
                o.optJSONObject("budget")?.num("monthly_usd"),
                o.optJSONObject("alert")?.let { CapAlert(it.num("at_pct") ?: return@let null, it.optBoolean("configured"), it.num("sent_at")?.toLong()) },
            )
        }.getOrNull()

        /** The nearest-rank percentile of [values]; null when there are none. */
        fun percentile(values: List<Long>, p: Int): Long? =
            values.sorted().let { s -> if (s.isEmpty()) null else s[((p * s.size + 99) / 100 - 1).coerceIn(0, s.size - 1)] }
    }
}

/** One row of GET /v1/usage?group=...: [key] is the model, service, route or day. */
data class UsageRow(val key: String, val calls: Long, val tokensIn: Long, val tokensOut: Long, val costUsd: Double) {
    companion object {
        fun parse(body: String): List<UsageRow>? = runCatching {
            val o = JSONObject(body)
            val group = o.getString("group")
            val rows = o.getJSONArray("rows")
            (0 until rows.length()).map { rows.getJSONObject(it) }.map { UsageRow(it.optString(group), it.optLong("calls"), it.optLong("prompt_tokens"), it.optLong("completion_tokens"), it.num("cost_usd") ?: 0.0) }
        }.getOrNull()
    }
}
