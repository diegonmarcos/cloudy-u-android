package com.diegonmarcos.superapp.ai

import org.json.JSONObject

/**
 * #2217 A5 the C3 ML Routing gateway as a chat backend: OpenRouter's OpenAI-compatible chat, but sent to the fleet's
 * gateway on the mesh, which holds the key, the budgets, the redaction and the ledger. NO key on this side: the request
 * names only the caller's declared service ([service], X-C3-Service). The body and every parse are [AiChatBackend]'s
 * with OpenRouter's model slugs, so a reply reads exactly like the direct one.
 *
 * [fallback] (the app's old OpenRouter road, kept until the owner's phone check, A7) answers when the gateway cannot:
 * a transport failure, or one of the gateway's [FALL_THROUGH] types (switched off, over its budget, busy, keyless,
 * cannot check a bearer). blocked_pii, blocked_media, model_not_allowed and every other refusal about the request are
 * shown as they are: the old road would only bypass the gateway's rule.
 */
class AiC3mlBackend(
    cfg: AiConfig,
    private val baseUrl: String,
    private val service: String,
    private val fallback: AiBackend? = null,
    http: AiHttp = AiUrlHttp,
) : AiChatBackend(cfg, Recording(http)) {
    override val id: String get() = ID
    override val openRouter: Boolean get() = true
    override fun url(req: AiRequest) = baseUrl.trimEnd('/') + CHAT_PATH
    override fun headers(req: AiRequest): Map<String, String> = linkedMapOf("Content-Type" to "application/json", SERVICE_HEADER to service)
    override fun model(req: AiRequest): String? = req.model

    override fun chat(req: AiRequest, onDelta: (String) -> Unit): AiReply {
        if (baseUrl.isBlank()) return fallback?.chat(req, onDelta) ?: AiReply(null, error = "the C3 ML Routing gateway address is not declared in this build")
        val rec = http as Recording
        rec.last.set(null)
        val r = super.chat(req, onDelta)
        val last = rec.last.get()
        rec.last.set(null)
        val type = last?.takeIf { it.code !in 200..299 }?.let { errorType(it.body) }
        val fall = (r.error != null && r.transport) || (type != null && type in FALL_THROUGH) || (last != null && last.code >= 500 && type == null)
        return if (fall && fallback != null) fallback.chat(req, onDelta) else r
    }

    /**
     * The gateway's catalogue (/v1/models, the cached OpenRouter list), else the fallback's. The gateway appends its own
     * self-hosted experts as `local/<id>` (embeddings and classifiers, no chat): they are not chat models, so they are
     * dropped, and a list with nothing else (the gateway's OpenRouter cache unavailable) falls back like an empty one. A
     * blank [service] (a catalogue reader with no declared gateway service) sends no X-C3-Service: the read needs none.
     */
    override fun models(): List<AiModel> = runCatching {
        if (baseUrl.isBlank()) return@runCatching null
        val r = http.get(baseUrl.trimEnd('/') + MODELS_PATH, if (service.isBlank()) emptyMap() else mapOf(SERVICE_HEADER to service), cfg.timeoutMs)
        if (r.code !in 200..299) null else AiProtocol.parseModels(r.body, cfg.nativeWebParam).filter { !it.id.startsWith(LOCAL_PREFIX) }
    }.getOrNull()?.takeIf { it.isNotEmpty() } ?: fallback?.models().orEmpty()

    /** Keeps the last response of this thread's call, so chat() can read the gateway's typed error. */
    private class Recording(private val inner: AiHttp) : AiHttp {
        val last = ThreadLocal<AiHttp.Response?>()
        override val streams: Boolean get() = inner.streams
        override fun get(url: String, headers: Map<String, String>, timeoutMs: Int): AiHttp.Response = inner.get(url, headers, timeoutMs)
        override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int, onChunk: ((String) -> Unit)?): AiHttp.Response =
            inner.post(url, headers, body, timeoutMs, onChunk).also { last.set(it) }
    }

    companion object {
        const val ID = "c3ml"
        const val CHAT_PATH = "/v1/chat/completions"
        const val MODELS_PATH = "/v1/models"
        const val SERVICE_HEADER = "X-C3-Service"
        /** The id prefix of the gateway's self-hosted experts in /v1/models (not chat models). */
        const val LOCAL_PREFIX = "local/"
        val FALL_THROUGH = setOf("switched_off", "over_budget", "lane_busy", "no_key", "auth_unavailable", "no_kek")

        /** The gateway's error type ({"error":{"type":...}}), or null. */
        fun errorType(body: String): String? = runCatching { JSONObject(body).optJSONObject("error")?.optString("type")?.ifEmpty { null } }.getOrNull()
    }
}
