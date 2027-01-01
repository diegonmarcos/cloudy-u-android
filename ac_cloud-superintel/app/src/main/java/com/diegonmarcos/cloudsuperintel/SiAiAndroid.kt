package com.diegonmarcos.cloudsuperintel

import android.content.Context
import com.diegonmarcos.superapp.ai.AiAgent
import com.diegonmarcos.superapp.ai.AiAttachments
import com.diegonmarcos.superapp.ai.AiC3mlBackend
import com.diegonmarcos.superapp.ai.AiConfig
import com.diegonmarcos.superapp.ai.AiCtx
import com.diegonmarcos.superapp.ai.AiFileSessions
import com.diegonmarcos.superapp.ai.AiImageFlow
import com.diegonmarcos.superapp.ai.AiMedia
import com.diegonmarcos.superapp.ai.AiModelTabs
import com.diegonmarcos.superapp.ai.AiOpenRouterBackend
import com.diegonmarcos.superapp.ai.AiSessionStore
import com.diegonmarcos.superapp.ai.AiToken
import com.diegonmarcos.superapp.ai.AiTokenSource
import java.io.File
import kotlinx.coroutines.flow.Flow

/* The Android half of [SiAi]: the served personas, the sessions file, the agents, the gateway's address, the image flow and its key ([OpenRouterKey]). */

internal actual fun siReadPersonas(ctx: AiCtx): Personas.Served? = Personas.read(ctx.applicationContext)
internal actual fun siObservePersonas(ctx: AiCtx): Flow<Personas.Served?> = Personas.observe(ctx.applicationContext)
internal actual fun siSessions(ctx: AiCtx): AiSessionStore = AiFileSessions(File(ctx.applicationContext.filesDir, "ai-sessions.json"))
internal actual fun siAgents(ctx: AiCtx): List<AiAgent> = Agents.composer(ctx.applicationContext)
internal actual fun siGatewayUrl(): String = BuildConfig.AI_GATEWAY_URL

/**
 * Image in / image out and vision (assets/ai/model-tabs.json::image_flow): a message with an image, or an ask for one, goes to OpenRouter's chat
 * completions with the key read per send from the private store (the SuperApp's accountdata secret door, [OpenRouterKey]); the model is the picked one
 * when it draws, else the Image tab's. Everything else stays on the gateway.
 * #2217 A5 it goes through the C3 ML Routing gateway first (service si-engine, no key here, media allowed and logged
 * there); the direct OpenRouter road answers only when the gateway falls through (off, over budget, keyless), until A7.
 */
internal actual fun siMedia(ctx: AiCtx, cfg: AiConfig): AiMedia? {
    val app = ctx.applicationContext
    val tabs = AiModelTabs.load(app)
    val key = OpenRouterKey.source(app)
    return AiMedia(
        AiC3mlBackend(cfg, BuildConfig.ML_ROUTING_URL, com.diegonmarcos.cloudsuperintel.engine.EngineProviders.C3ML_SERVICE, AiOpenRouterBackend(cfg, app.getString(R.string.app_name), AiTokenSource { key() })),
        AiImageFlow(tabs), AiAttachments.imageStore(app), tabs.imageFlow.modalities,
    )
}

/** The token source of one app: asset read once, the private store asked on every call. */
fun OpenRouterKey.source(ctx: Context): () -> AiToken {
    // #1566 the declaration is a served private dataset, read per call (the last-known-good copy answers offline); not served yet = no key, never a crash.
    return {
        val text = AiData.asset(ctx, "ai/apis.json")
        if (text.isBlank()) AiToken(null, "the APIs declaration is not served yet")
        else {
            val cfg = Apis.parse(text)
            token(cfg, provider(text), PrivateSource.account(ctx, cfg.authority, cfg.method))
        }
    }
}
