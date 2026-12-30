package com.diegonmarcos.cloudsearch.data

import com.diegonmarcos.cloudsearch.core.Http
import com.diegonmarcos.cloudsearch.core.SearchConfig
import com.diegonmarcos.cloudsearch.core.agents.AgentsConfig
import com.diegonmarcos.cloudsearch.core.agents.BudgetLedger
import com.diegonmarcos.cloudsearch.core.agents.Caps
import com.diegonmarcos.cloudsearch.core.agents.DraftRunner
import com.diegonmarcos.cloudsearch.core.agents.Llm
import com.diegonmarcos.cloudsearch.core.agents.MailSource
import com.diegonmarcos.cloudsearch.core.agents.OpenRouterLlm
import com.diegonmarcos.cloudsearch.core.agents.PageSource
import com.diegonmarcos.cloudsearch.core.agents.Pricing
import com.diegonmarcos.cloudsearch.core.agents.Reports

/** The agents' view of the browser: a page read, and a page shown to the person. Neither fills, clicks or submits. */
interface PageDoor : PageSource {
    fun open(url: String, group: String)
}

/**
 * #913 the Agents tab's one set of collaborators, shared by the screens and the debug API. [run] is the only
 * thing that makes an agent do work, and all the work is reading: the owner's mail and the listing pages through
 * the two read-only doors, one model call per listing inside the budget, and a report written to the local store.
 * Nothing is sent, posted or submitted anywhere; the drafts wait for the person.
 */
class AgentService(
    private val http: Http, private val cfg: SearchConfig, val agents: AgentsConfig, val models: ModelCatalog,
    val prefs: AgentPrefs, val runs: RunStore, val reports: ReportStore,
    val browser: PageDoor, val mail: MailSource,
    private val clock: () -> Long,
    private val newId: () -> String,
    tokenOf: () -> String? = { null },
    pagesOverride: PageSource? = null, llmOverride: Llm? = null,
) {
    private val pages: PageSource = pagesOverride ?: browser
    private val llm: Llm = llmOverride ?: OpenRouterLlm(cfg.ai, http) { tokenOf() }

    /** What the next call to [model] would be priced at: the catalogue's price, else the declared deliberately high one. */
    fun pricing(model: String): Pricing =
        models.raw()?.let { Pricing.fromCatalog(it, model) } ?: agents.defaults.unknownPricePerToken.let { Pricing(it, it) }

    fun run(agentId: String): DraftRunner.Outcome {
        val agent = agents.agent(agentId) ?: error("no agent $agentId")
        val now = clock()
        val model = prefs.model
        val ledger = BudgetLedger(Caps(prefs.budgetRunUsd, prefs.budgetDayUsd), prefs.spentToday(now)) { prefs.addSpend(now, it) }
        val d = agents.defaults
        val settings = DraftRunner.Settings(d.maxMails, prefs.maxListings, prefs.lookbackDays, d.pageChars, d.personalMaxWords, d.maxTokens)
        val runner = DraftRunner(mail, pages, llm, ledger, clock) { newId() }
        val out = runner.run(
            DraftRunner.Input(
                agent, prefs.templateBody(agent.template), prefs.profile(), settings, prefs.seen(agent.id), model, pricing(model),
                filters = prefs.filters(agent), sources = prefs.sources(agent),
            ),
        )
        prefs.addSeen(agent.id, out.handled)
        runs.add(out.record)
        reports.publish(Reports.digest(agent, out))
        return out
    }
}
