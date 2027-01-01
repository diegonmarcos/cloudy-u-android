package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.ai.AiAgent
import com.diegonmarcos.superapp.ai.AiAgents
import com.diegonmarcos.superapp.ai.AiConfig
import com.diegonmarcos.superapp.ai.AiCtx
import com.diegonmarcos.superapp.ai.AiFile
import com.diegonmarcos.superapp.ai.AiFileSessions
import com.diegonmarcos.superapp.ai.AiMedia
import com.diegonmarcos.superapp.ai.AiSessionStore
import com.diegonmarcos.superapp.ai.AiWeb
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/* The browser's half of [SiAi]. */

/** The personas as this build declares them (the file Cloud Store serves the phone, packed with the page): the router and the CGC experts. */
internal actual fun siReadPersonas(ctx: AiCtx): Personas.Served? = runCatching { Personas.parseServed(WebBaked.doc("personas")) }.getOrNull()
internal actual fun siObservePersonas(ctx: AiCtx): Flow<Personas.Served?> = flowOf(siReadPersonas(ctx))
internal actual fun siSessions(ctx: AiCtx): AiSessionStore = AiFileSessions(AiFile("ai-sessions.json"))
actual fun Agents.declared(ctx: AiCtx): List<AgentDecl> = AiWeb.assets[Agents.ASSET]?.let { runCatching { Agents.parse(it.decodeToString()) }.getOrNull() }.orEmpty()

/** The same rule as the phone's over the packed declaration: a declared agent that is not a gateway mode is not offered. */
internal actual fun siAgents(ctx: AiCtx): List<AiAgent> =
    Agents.composer(AiAgents.load(ctx), Agents.declared(ctx))
internal actual fun siGatewayUrl(): String = AiWeb.gatewayUrl

/** The image flow reads its key from the phone's private store: a page holds no such key, so its chat is text on the gateway. */
internal actual fun siMedia(ctx: AiCtx, cfg: AiConfig): AiMedia? = null
