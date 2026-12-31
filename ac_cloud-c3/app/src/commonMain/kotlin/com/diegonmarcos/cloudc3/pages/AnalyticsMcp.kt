package com.diegonmarcos.cloudc3.pages

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** One HTTP answer of the MCP server: the code, the whole body and the session id it set. */
class McpReply(val code: Int, val body: String, val session: String?)

/** One POST, redirects not followed by the phone (Android: HttpURLConnection; the browser: fetch with the page's session cookie). Throws when unreachable. */
internal expect suspend fun analyticsPost(url: String, headers: Map<String, String>, body: String): McpReply

/**
 * The MCP transport (streamable HTTP, JSON-RPC 2.0): initialize, then tools/call, over the first [Analytics.Endpoint] that answers.
 * A JSON or an SSE (`data:` lines) reply are both read. The bearer is sent only to the public route and never logged; [sessionAuth] = the
 * caller is already signed in (a browser's session cookie), so the public route is tried without a bearer.
 */
class AnalyticsMcp(private val endpoints: List<Analytics.Endpoint>, private val bearer: String, private val sessionAuth: Boolean = false) {
    private var live: Analytics.Endpoint? = null
    private var session: String? = null
    private var seq = 1
    /** Why each endpoint was not used, in order (shown when no endpoint answers). */
    val tried = mutableListOf<String>()
    /**
     * #2105 the route that ANSWERED (mesh | public), whatever the tool's upstream said: the phone showed "answered: -" while the public
     * route was answering every call, because the page only noted a route on a tool success and every tool reported the upstream 401.
     */
    val answered: String get() = live?.via.orEmpty()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private suspend fun post(ep: Analytics.Endpoint, payload: String): McpReply {
        val headers = buildMap {
            put("Content-Type", "application/json")
            put("Accept", "application/json, text/event-stream")
            put("User-Agent", "Cloud-C3-Analytics/1")
            session?.let { put("Mcp-Session-Id", it) }
            if (ep.bearer && bearer.isNotBlank()) put("Authorization", "Bearer $bearer")
        }
        return analyticsPost(ep.url, headers, payload)
    }

    /** [block]'s result or its failure; a cancelled load stays cancelled. */
    private suspend fun attempt(block: suspend () -> McpReply): Result<McpReply> = runCatching { block() }.onFailure { if (it is CancellationException) throw it }

    /** The JSON-RPC message of a reply body: plain JSON, or the last `data:` line of an SSE stream that carries one. */
    internal fun message(body: String): JsonObject? {
        val t = body.trim()
        if (t.startsWith("{")) return runCatching { json.parseToJsonElement(t) as? JsonObject }.getOrNull()
        return t.lineSequence().filter { it.startsWith("data:") }.map { it.removePrefix("data:").trim() }
            .mapNotNull { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }.lastOrNull { it.containsKey("result") || it.containsKey("error") }
    }

    private fun rpc(method: String, params: JsonObject?, notify: Boolean = false): String = buildJsonObject {
        put("jsonrpc", "2.0"); if (!notify) put("id", seq++); put("method", method); params?.let { put("params", it) }
    }.toString()

    private suspend fun open(): Analytics.Endpoint? {
        live?.let { return it }
        if (endpoints.isEmpty()) { tried += "no route: data/routes.json declares no such container"; return null }
        for (ep in endpoints) {
            if (ep.bearer && bearer.isBlank() && !sessionAuth) { tried += "${ep.via} ${ep.url}: no Authelia bearer on this device (Configs > Profile > Config import, or the Dagu login)"; continue }
            val init = buildJsonObject {
                put("protocolVersion", "2025-03-26")
                put("capabilities", JsonObject(emptyMap()))
                put("clientInfo", buildJsonObject { put("name", "cloud-c3"); put("version", "1") })
            }
            val r = attempt { session = null; post(ep, rpc("initialize", init)) }
            val reply = r.getOrNull()
            when {
                reply == null -> tried += "${ep.via} ${ep.url}: ${r.exceptionOrNull()?.let { "${it::class.simpleName}: ${it.message.orEmpty().take(140)}" }}"
                reply.code !in 200..299 -> tried += "${ep.via} ${ep.url}: HTTP ${reply.code} ${reply.body.take(120)}"
                message(reply.body)?.containsKey("result") != true -> tried += "${ep.via} ${ep.url}: initialize answered no result (${reply.body.take(120)})"
                else -> {
                    session = reply.session
                    attempt { post(ep, rpc("notifications/initialized", null, notify = true)) }
                    live = ep
                    return ep
                }
            }
        }
        return null
    }

    /** One tools/call; its text answer parsed by [Analytics.toolText]. */
    suspend fun call(tool: String, args: JsonObject): Analytics.Answer {
        val ep = open() ?: return Analytics.Answer.Fail("no route answered: " + tried.joinToString("; "))
        val params = buildJsonObject { put("name", tool); put("arguments", args) }
        val r = attempt { post(ep, rpc("tools/call", params)) }
        val reply = r.getOrNull() ?: return Analytics.Answer.Fail("${ep.url} $tool: ${r.exceptionOrNull()?.let { it::class.simpleName }}: ${r.exceptionOrNull()?.message.orEmpty().take(140)}")
        if (reply.code !in 200..299) return Analytics.Answer.Fail("${ep.url} $tool: HTTP ${reply.code} ${reply.body.take(160)}")
        val m = message(reply.body) ?: return Analytics.Answer.Fail("${ep.url} $tool: no JSON-RPC message in the reply (${reply.body.take(120)})")
        (m["error"] as? JsonObject)?.let { return Analytics.Answer.Fail("$tool: MCP error ${(it["code"] as? JsonPrimitive)?.contentOrNull}: ${(it["message"] as? JsonPrimitive)?.contentOrNull}") }
        val res = m["result"] as? JsonObject ?: return Analytics.Answer.Fail("$tool: the reply carries no result")
        val text = (res["content"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("text") as? JsonPrimitive }.joinToString("") { it.contentOrNull.orEmpty() }
        if ((res["isError"] as? JsonPrimitive)?.contentOrNull == "true") return Analytics.Answer.Fail("$tool: ${text.take(200)}")
        return Analytics.toolText(text, ep.via)
    }
}
