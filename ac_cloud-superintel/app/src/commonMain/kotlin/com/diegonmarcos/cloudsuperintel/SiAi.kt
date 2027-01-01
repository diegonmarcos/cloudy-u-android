package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.ai.AiMedia
import com.diegonmarcos.superapp.ai.AiAgent
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.superapp.ai.AiCtx
import com.diegonmarcos.superapp.ai.AiConfig
import com.diegonmarcos.superapp.ai.AiDesign
import com.diegonmarcos.superapp.ai.AiGatewayBackend
import com.diegonmarcos.superapp.ai.AiMemoryPrefs
import com.diegonmarcos.superapp.ai.AiRequest
import com.diegonmarcos.superapp.ai.AiSessionStore
import com.diegonmarcos.superapp.ai.AiStandardHost
import com.diegonmarcos.superapp.ai.aiOffMain
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put

/* What the chats ask of the platform: SiAiAndroid.kt on the phone, SiAiWasm.kt in the browser. */
internal expect fun siReadPersonas(ctx: AiCtx): Personas.Served?
internal expect fun siObservePersonas(ctx: AiCtx): Flow<Personas.Served?>
internal expect fun siSessions(ctx: AiCtx): AiSessionStore
internal expect fun siAgents(ctx: AiCtx): List<AiAgent>
internal expect fun siGatewayUrl(): String
internal expect fun siMedia(ctx: AiCtx, cfg: AiConfig): AiMedia?

/**
 * The chats of the process: one libs:ai chat per persona (the served personas dataset), all over the fleet agent gateway
 * (my-ai-api, mesh only; its address is [siGatewayUrl], on the phone baked from the fleet catalogue) and all in ONE
 * sessions file, `ai-sessions.json` (in the phone's filesDir). A persona's system prompt rides every request but is never stored. No
 * token is held or read here (decisions-use guard D5): the gateway holds the fleet keys, and picks Claude, Hermes,
 * Goose, OpenClaw or an OpenRouter model by the agent the page picked.
 */
object SiAi {
    private var served: Personas.Served? = null
    private val chats = HashMap<String, AiChatState>()
    private val chatSystems = HashMap<String, String>()   // the system prompt each live chat was built with
    private val tuned = HashSet<String>()

    /** The served personas (#1547, a few ms from the provider's file), else [Personas.DEFAULT] (the SI router alone) while nothing is served. */
    private fun current(ctx: AiCtx): Personas.Served = locked(this) {
        served ?: siReadPersonas(ctx)?.also { served = it } ?: Personas.Served(Personas.DEFAULT, Personas.DEFAULT_ID)
    }

    fun personas(ctx: AiCtx): List<Persona> = locked(this) { current(ctx).personas }

    fun defaultId(ctx: AiCtx): String = locked(this) { current(ctx).default }

    /**
     * Follows the served dataset: emits each time a (new) valid copy arrives. A live chat whose system prompt the new personas change is
     * dropped (its sessions are in the file; the draft is kept) and rebuilt on the next use, so the router the default built is replaced.
     */
    fun observe(ctx: AiCtx): Flow<Unit> =
        kotlinx.coroutines.flow.flow { siObservePersonas(ctx).collect { s -> if (s != null) { adopt(s); emit(Unit) } } }

    private fun adopt(s: Personas.Served) = locked(this) {
        served = s
        for (p in s.personas) {
            val old = chats[p.id] ?: continue
            if (chatSystems[p.id] != Personas.system(p, s.personas)) { drafts[p.id] = old.draft; chats.remove(p.id); chatSystems.remove(p.id); tuned.remove(p.id) }
        }
    }
    private val drafts = HashMap<String, String>()

    /** The persona's chat; the router (SI) is the default. */
    fun chat(ctx: AiCtx, persona: String? = null): AiChatState = locked(this) {
        val all = personas(ctx)
        val p = all.firstOrNull { it.id == (persona ?: defaultId(ctx)) } ?: all.first()
        chats.getOrPut(p.id) {
            chatSystems[p.id] = Personas.system(p, all)
            val cfg = AiConfig.load(ctx)
            AiChatState(AiStandardHost(
                cfg, store(ctx), AiMemoryPrefs(cfg.defaultModel, p.web, p.agent),
                gateway = AiGatewayBackend(cfg, siGatewayUrl()), agents = siAgents(ctx),
                system = Personas.system(p, all), design = AiDesign.load(ctx), media = siMedia(ctx, cfg),
            )).also { it.chooseMcps(p.mcps.toSet()); drafts.remove(p.id)?.let { d -> it.draft = d } }
        }
    }

    private var sessions: AiSessionStore? = null
    private fun store(ctx: AiCtx): AiSessionStore = locked(this) { sessions ?: siSessions(ctx).also { sessions = it } }

    /** Applies the persona's preferred model once per process, from what the gateway lists. */
    suspend fun tune(p: Persona, chat: AiChatState) {
        if (p.models.isEmpty() || locked(this) { !tuned.add(p.id) }) return
        val listed = aiOffMain { runCatching { chat.host().models().map { it.id } }.getOrDefault(emptyList()) }
        Personas.preferredModel(p, listed)?.let { chat.pick(it) }
    }

    /**
     * One non-streamed completion through the gateway with the agent and model the SI chat has picked (notebook
     * answers, studio outputs and news summaries). [Result] carries the text or the reason there is none.
     * Blocking: call it inside libs:ai's [aiOffMain], which never blocks the page in a browser.
     */
    fun complete(ctx: AiCtx, system: String, user: String): Result<String> {
        val chat = chat(ctx)
        val cfg = AiConfig.load(ctx)
        val agents = siAgents(ctx)
        val agent = agents.firstOrNull { it.id == chat.agent } ?: agents.firstOrNull()
        val wire = buildJsonArray {
            addJsonObject { put("role", "system"); put("content", system) }
            addJsonObject { put("role", "user"); put("content", user) }
        }
        val reply = AiGatewayBackend(cfg, siGatewayUrl()).chat(AiRequest(chat.model, emptyList(), agent = agent, wire = wire, stream = false)) {}
        return reply.text?.takeIf { it.isNotBlank() }?.let { Result.success(it) } ?: Result.failure(IllegalStateException(reply.error ?: "no answer"))
    }
}
