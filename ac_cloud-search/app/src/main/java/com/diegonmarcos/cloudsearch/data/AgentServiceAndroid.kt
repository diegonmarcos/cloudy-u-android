package com.diegonmarcos.cloudsearch.data

import android.content.Context
import com.diegonmarcos.cloudsearch.BuildConfig
import com.diegonmarcos.cloudsearch.core.Http
import com.diegonmarcos.cloudsearch.core.SearchConfig
import com.diegonmarcos.cloudsearch.core.agents.AgentsConfig
import com.diegonmarcos.cloudsearch.core.agents.BudgetLedger
import com.diegonmarcos.cloudsearch.core.agents.Llm
import com.diegonmarcos.cloudsearch.core.agents.MailSource
import com.diegonmarcos.cloudsearch.core.agents.PageSource
import com.diegonmarcos.cloudsearch.core.agents.RelayLlm
import com.diegonmarcos.cloudsearch.core.agents.dayKey
import java.io.File
import java.time.ZoneId
import java.util.UUID

/** #913 the agents on this phone: preferences and files under filesDir, Cloud Mail's and Cloud Browser's doors. */
fun AgentService(
    ctx: Context, http: Http, cfg: SearchConfig, agents: AgentsConfig, models: ModelCatalog,
    mailPackage: String, browserPackage: String,
    clock: () -> Long = System::currentTimeMillis,
    tokenOf: () -> String? = { null },
    mailOverride: MailSource? = null, pagesOverride: PageSource? = null, llmOverride: Llm? = null,
): AgentService {
    val app = ctx.applicationContext
    return AgentService(
        http, cfg, agents, models,
        AgentPrefs(SharedKv(app.getSharedPreferences(Services.PREFS, Context.MODE_PRIVATE)), agents, cfg.ai.defaultModel) {
            BudgetLedger.dayKey(it, ZoneId.systemDefault())
        },
        RunStore(JsonFile(File(app.filesDir, "agents/runs.json"))),
        ReportStore(JsonFile(File(app.filesDir, "agents/reports.json"))),
        BrowserDoor(app, agents.browser, browserPackage),
        mailOverride ?: MailDoor(app, agents.mail, mailPackage),
        clock, { UUID.randomUUID().toString() }, tokenOf, pagesOverride, llmOverride,
    )
}

/** The app's own agents, or null when build.json declares none. */
fun agentServiceFrom(s: Services): AgentService? {
    val a = s.cfg.agents ?: return null
    return AgentService(
        s.app, s.http, s.cfg, a, s.models, BuildConfig.MAIL_PACKAGE, BuildConfig.BROWSER_PACKAGE,
        // #1801 the run's completions go through the AI-key owner engine: no key is read here.
        llmOverride = RelayLlm { body ->
            Account.relay(s.app, body).let { r -> RelayLlm.Relayed(r.code, r.body, if (r.ok) null else r.why) }
        },
    )
}
