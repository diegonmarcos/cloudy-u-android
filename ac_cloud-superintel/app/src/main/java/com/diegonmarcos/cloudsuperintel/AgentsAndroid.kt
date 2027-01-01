package com.diegonmarcos.cloudsuperintel

import android.content.Context
import com.diegonmarcos.superapp.ai.AiAgent
import com.diegonmarcos.superapp.ai.AiAgents
import com.diegonmarcos.superapp.ai.AiConfig
import com.diegonmarcos.superapp.ai.AiUrlHttp

/* The Android half of [Agents] and [ApiAccounts]: where the declared lists are read from, the gateway's live answer, and the merge with libs:ai's agents. */

/** Every declared agent, then every agent the composer offers that the declaration does not name (the design's extra gateway modes), so none is dropped. */
fun Agents.rows(declared: List<AgentDecl>, offered: List<AiAgent>): List<AgentDecl> =
    declared + offered.filter { o -> declared.none { it.id == o.id } }.map { AgentDecl(it.id, it.label, it.label.take(1), it.sub, "Fleet gateway my-ai-api (mesh only)", "", it.id, true) }

/** The agents the composer's picker offers: the shared list without the declared agents that are not a gateway mode. */
fun Agents.composer(all: List<AiAgent>, declared: List<AgentDecl>): List<AiAgent> =
    all.filter { a -> declared.firstOrNull { it.id == a.id }?.gateway != false }

fun Agents.declared(ctx: Context): List<AgentDecl> = runCatching { parse(AiData.asset(ctx, ASSET)) }.getOrDefault(emptyList())   // served, else the seed

fun Agents.composer(ctx: Context): List<AiAgent> = composer(AiAgents.load(ctx), declared(ctx))

/** The gateway's /health body, blocking; null when it does not answer (mesh down, edge down). */
fun Agents.fetchHealth(ctx: Context): String? = runCatching {
    val cfg = AiConfig.load(ctx)
    val r = AiUrlHttp.get(BuildConfig.AI_GATEWAY_URL.trimEnd('/') + cfg.gatewayHealthPath, emptyMap(), HEALTH_TIMEOUT_MS)
    if (r.code in 200..299) r.body else null
}.getOrNull()

private const val HEALTH_TIMEOUT_MS = 5000

fun ApiAccounts.declared(ctx: Context): List<ApiAccount> = runCatching { parse(AiData.asset(ctx, ASSET)) }.getOrDefault(emptyList())   // served, else the seed
