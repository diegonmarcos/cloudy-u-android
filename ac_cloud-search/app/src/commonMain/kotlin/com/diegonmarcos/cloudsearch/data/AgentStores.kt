package com.diegonmarcos.cloudsearch.data

import com.diegonmarcos.cloudsearch.core.agents.AgentsConfig
import com.diegonmarcos.cloudsearch.core.agents.Report
import com.diegonmarcos.cloudsearch.core.agents.ReportBook
import com.diegonmarcos.cloudsearch.core.agents.ReportSink
import com.diegonmarcos.cloudsearch.core.agents.RunRecord
import kotlin.jvm.Synchronized
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * #913 the Agents tab's durable state. Everything the owner types or an agent produces stays on this phone:
 * the profile and templates in preferences, runs and reports in files under filesDir. The OpenRouter token is
 * not here and never is: it is read from the fleet Account for each model call.
 */
class AgentPrefs(private val p: Kv, private val cfg: AgentsConfig, private val defaultModelFallback: String, private val dayKey: (Long) -> String) {
    init { migrate() }

    /**
     * #913b an agent that was renamed (house_search is RS_House-Rental now) keeps what the owner saved under its
     * earlier id: AgentsConfig.migratePrefs says what moves; the edit writes exactly that and nothing else.
     */
    private fun migrate() {
        val before = p.all
        val after = cfg.migratePrefs(before)
        if (after == before) return
        val set = HashMap<String, Any>()
        for ((k, v) in after) if (before[k] != v && (v is String || v is Boolean || v is Int || v is Long || v is Float)) set[k] = v
        p.edit(set, before.keys.filter { it !in after })
    }

    var model: String
        get() = p.getString("agents_model", cfg.defaults.model) ?: defaultModelFallback
        set(v) = p.put("agents_model", v)
    var budgetRunUsd: Double
        get() = p.getFloat("agents_budget_run", cfg.defaults.budgetRunUsd.toFloat()).toDouble()
        set(v) = p.put("agents_budget_run", v.toFloat())
    var budgetDayUsd: Double
        get() = p.getFloat("agents_budget_day", cfg.defaults.budgetDayUsd.toFloat()).toDouble()
        set(v) = p.put("agents_budget_day", v.toFloat())
    var maxListings: Int
        get() = p.getInt("agents_max_listings", cfg.defaults.maxListings)
        set(v) = p.put("agents_max_listings", v)
    var lookbackDays: Int
        get() = p.getInt("agents_lookback_days", cfg.defaults.lookbackDays)
        set(v) = p.put("agents_lookback_days", v)

    fun profile(): Map<String, String> = cfg.profileFields.associate { it.id to (p.getString("agents_profile_${it.id}", "") ?: "") }
    fun setProfile(id: String, value: String) = p.put("agents_profile_$id", value)

    /** The owner's version of a template, else the one the app ships. */
    fun templateBody(id: String): String = p.getString("agents_template_$id", null) ?: cfg.template(id)?.body.orEmpty()
    fun setTemplate(id: String, body: String) = p.put("agents_template_$id", body)
    fun resetTemplate(id: String) = p.edit(remove = listOf("agents_template_$id"))
    fun isCustomised(id: String): Boolean = p.contains("agents_template_$id")

    fun seen(agent: String): Set<String> = runCatching {
        (Json.parseToJsonElement(p.getString("agents_seen_$agent", "[]")!!) as JsonArray).map { (it as JsonPrimitive).content }.toSet()
    }.getOrDefault(emptySet())

    fun addSeen(agent: String, ids: Set<String>) {
        if (ids.isEmpty()) return
        val all = (seen(agent) + ids).toList().takeLast(MAX_SEEN)
        p.put("agents_seen_$agent", JsonArray(all.map(::JsonPrimitive)).toString())
    }

    /** #913b what the owner asked an agent for (its declared filters); a filter never set is blank. */
    fun filters(agent: AgentsConfig.Agent): Map<String, String> = agent.filters.associateWith { p.getString("agents_filter_${agent.id}_$it", "") ?: "" }
    fun setFilter(agent: String, id: String, value: String) = p.put("agents_filter_${agent}_$id", value)

    /** A source the owner switched off is not read; every source is on until then. */
    fun sourceOn(agent: String, source: String): Boolean = p.getBoolean("agents_source_${agent}_$source", true)
    fun setSourceOn(agent: String, source: String, on: Boolean) = p.put("agents_source_${agent}_$source", on)

    /** The word an alert's subject must carry for this source, the owner's when set, else the declared one. */
    fun sourceSubject(agent: String, s: AgentsConfig.Source): String = p.getString("agents_source_${agent}_${s.id}_subject", null) ?: s.mailSubject
    fun setSourceSubject(agent: String, source: String, subject: String) = p.put("agents_source_${agent}_${source}_subject", subject)

    /** The sources a run reads: the ones switched on, each with the owner's subject word. */
    fun sources(agent: AgentsConfig.Agent): List<AgentsConfig.Source> =
        agent.sources.filter { sourceOn(agent.id, it.id) }.map { it.copy(mailSubject = sourceSubject(agent.id, it)) }

    /** US dollars spent today by every agent run, from the model calls' recorded costs. */
    fun spentToday(now: Long): Double = p.getFloat("agents_spent_" + dayKey(now), 0f).toDouble()

    @Synchronized fun addSpend(now: Long, usd: Double) {
        val key = "agents_spent_" + dayKey(now)
        // Yesterday's figures are not kept.
        p.edit(mapOf(key to (p.getFloat(key, 0f) + usd).toFloat()), p.all.keys.filter { it.startsWith("agents_spent_") && it != key })
    }

    private companion object { const val MAX_SEEN = 2000 }
}

class RunStore(private val f: TextFile) {
    @Synchronized fun all(): List<RunRecord> = RunRecord.listFromJson(f.read())
    @Synchronized fun add(r: RunRecord) {
        val next = (listOf(r) + all().filterNot { it.id == r.id }).sortedByDescending { it.startedAt }.take(RunRecord.MAX_RUNS)
        f.write(kotlinx.serialization.json.JsonArray(next.map { it.toJson() }).toString())
    }
}

/** The reports agents publish: the local store and the [ReportSink] an agent writes through. */
class ReportStore(private val f: TextFile) : ReportSink {
    @Synchronized private fun book() = ReportBook.fromJson(f.read())
    @Synchronized private fun save(b: ReportBook) = f.write(b.toJson().toString())

    @Synchronized override fun publish(report: Report) { val b = book(); b.publish(report); save(b) }
    @Synchronized fun newestFirst(): List<Report> = book().newestFirst()
    @Synchronized fun get(id: String): Report? = book().get(id)
    @Synchronized fun setItemStatus(reportId: String, itemId: String, status: String) { val b = book(); b.setItemStatus(reportId, itemId, status); save(b) }
    @Synchronized fun delete(id: String) { val b = book(); b.delete(id); save(b) }
}
