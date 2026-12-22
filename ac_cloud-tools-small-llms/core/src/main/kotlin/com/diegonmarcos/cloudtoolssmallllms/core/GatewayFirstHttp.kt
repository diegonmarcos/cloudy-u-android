package com.diegonmarcos.cloudtoolssmallllms.core

import com.diegonmarcos.superapp.decisions.EngineKeyedHttp
import com.diegonmarcos.superapp.decisions.Http
import org.json.JSONObject

/**
 * #2217 A5 (Tools) the C3 ML Routing gateway in front of this app's OpenRouter doors (build.json::tools.c3ml). A call
 * to a door the gateway serves (chat, decisions, key) goes first to the gateway on the mesh, keyless, attributed to
 * the declared service (X-C3-Service); the gateway holds the key, the budgets, the redaction and the ledger.
 *
 * The old road, OpenRouter with the token pasted in Settings, answers only when the gateway falls through: a transport
 * failure, one of the declared [ToolsConfig.Gateway.fallThrough] types (switched off, over its budget, busy, keyless,
 * cannot check a bearer), or an untyped 5xx; and only while a token is saved (kept until the owner's phone check, A7).
 * Every other gateway refusal (blocked_pii, blocked_media, model_not_allowed, a 4xx about the request) is the answer:
 * the old road would only bypass the gateway's rule. A door the gateway does not serve, or a build with no gateway
 * address, goes the old road unchanged.
 *
 * It is an [EngineKeyedHttp] ("needs no token") only in the sense the Decisions client checks: [usable] says whether
 * a keyless call can be answered at all; [OpenRouterChat.needsToken] reads it.
 */
class GatewayFirstHttp(
    private val inner: Http,
    private val base: String,
    private val gateway: ToolsConfig.Gateway,
    open: ToolsConfig.OpenRouter,
) : EngineKeyedHttp {
    /** OpenRouter URL -> the gateway path that serves it. */
    private val doors: Map<String, String> = mapOf(
        open.chatUrl to gateway.chatPath,
        open.decisionsUrl to gateway.decisionsPath,
        open.keyUrl to gateway.keyPath,
    )

    /** True when a gateway address is declared in this build. */
    val usable: Boolean get() = base.isNotBlank()

    /** Where the last call on this thread was answered ([GATEWAY] or [OPENROUTER]); null before any call. */
    private val last = ThreadLocal<String?>()
    val lastRoute: String? get() = last.get()

    /** The gateway URL for [url], or null when the gateway does not serve that door (or no address is declared). */
    fun gatewayUrl(url: String): String? = doors[url]?.takeIf { usable }?.let { base.trimEnd('/') + it }

    override fun send(url: String, token: String?, body: String?, timeoutMs: Int): Http.Response =
        sendWith(url, token, body, timeoutMs, emptyMap())

    override fun sendWith(url: String, token: String?, body: String?, timeoutMs: Int, headers: Map<String, String>): Http.Response {
        val gw = gatewayUrl(url) ?: return old(url, token, body, timeoutMs, headers)
        val res = try {
            inner.sendWith(gw, null, body, timeoutMs, headers + (SERVICE_HEADER to gateway.service))
        } catch (e: Exception) {
            if (token.isNullOrBlank()) throw e
            return old(url, token, body, timeoutMs, headers)
        }
        if (res.code !in 200..299 && fallsThrough(res) && !token.isNullOrBlank()) return old(url, token, body, timeoutMs, headers)
        last.set(GATEWAY)
        return res
    }

    /** Whether the gateway's non-2xx [res] lets the old road answer: a declared type, or a 5xx with no type. */
    fun fallsThrough(res: Http.Response): Boolean {
        val type = errorType(res.body)
        return if (type != null) type in gateway.fallThrough else res.code >= 500
    }

    private fun old(url: String, token: String?, body: String?, timeoutMs: Int, headers: Map<String, String>): Http.Response {
        last.set(OPENROUTER)
        return inner.sendWith(url, token, body, timeoutMs, headers)
    }

    companion object {
        const val SERVICE_HEADER = "X-C3-Service"
        const val GATEWAY = "gateway"
        const val OPENROUTER = "openrouter"

        /** The gateway's error type ({"error":{"type":...}}), or null. */
        fun errorType(body: String): String? =
            runCatching { JSONObject(body).optJSONObject("error")?.optString("type")?.ifEmpty { null } }.getOrNull()
    }
}
