package com.diegonmarcos.cloudc3.pages

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/* #2207 stage B: the MCP transport, moved unchanged out of Analytics.kt (the model, shared with the wasm page); this half is Android (HttpURLConnection). */
/**
 * The MCP transport (streamable HTTP, JSON-RPC 2.0): initialize, then tools/call, over the first [Analytics.Endpoint] that answers.
 * A JSON or an SSE (`data:` lines) reply are both read. BLOCKS: call on IO. The bearer is sent only to the public route and never logged.
 */
class AnalyticsMcp(private val endpoints: List<Analytics.Endpoint>, private val bearer: String) {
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

    private class Reply(val code: Int, val body: String, val session: String?)

    private fun post(ep: Analytics.Endpoint, payload: String): Reply {
        val c = (URL(ep.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 6_000; readTimeout = 30_000; instanceFollowRedirects = false
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json, text/event-stream")
            setRequestProperty("User-Agent", "Cloud-C3-Analytics/1")
            session?.let { setRequestProperty("Mcp-Session-Id", it) }
            if (ep.bearer && bearer.isNotBlank()) setRequestProperty("Authorization", "Bearer $bearer")
        }
        try {
            c.outputStream.use { it.write(payload.toByteArray()) }
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            return Reply(code, body, c.getHeaderField("Mcp-Session-Id") ?: c.getHeaderField("mcp-session-id"))
        } finally { c.disconnect() }
    }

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

    private fun open(): Analytics.Endpoint? {
        live?.let { return it }
        if (endpoints.isEmpty()) { tried += "no route: data/routes.json declares no such container"; return null }
        for (ep in endpoints) {
            if (ep.bearer && bearer.isBlank()) { tried += "${ep.via} ${ep.url}: no Authelia bearer on this device (Configs > Profile > Config import, or the Dagu login)"; continue }
            val init = buildJsonObject {
                put("protocolVersion", "2025-03-26")
                put("capabilities", JsonObject(emptyMap()))
                put("clientInfo", buildJsonObject { put("name", "cloud-c3"); put("version", "1") })
            }
            val r = runCatching { session = null; post(ep, rpc("initialize", init)) }
            val reply = r.getOrNull()
            when {
                reply == null -> tried += "${ep.via} ${ep.url}: ${r.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty().take(140)}" }}"
                reply.code !in 200..299 -> tried += "${ep.via} ${ep.url}: HTTP ${reply.code} ${reply.body.take(120)}"
                message(reply.body)?.containsKey("result") != true -> tried += "${ep.via} ${ep.url}: initialize answered no result (${reply.body.take(120)})"
                else -> {
                    session = reply.session
                    runCatching { post(ep, rpc("notifications/initialized", null, notify = true)) }
                    live = ep
                    return ep
                }
            }
        }
        return null
    }

    /** One tools/call; its text answer parsed by [Analytics.toolText]. */
    fun call(tool: String, args: JsonObject): Analytics.Answer {
        val ep = open() ?: return Analytics.Answer.Fail("no route answered: " + tried.joinToString("; "))
        val params = buildJsonObject { put("name", tool); put("arguments", args) }
        val r = runCatching { post(ep, rpc("tools/call", params)) }
        val reply = r.getOrNull() ?: return Analytics.Answer.Fail("${ep.url} $tool: ${r.exceptionOrNull()?.javaClass?.simpleName}: ${r.exceptionOrNull()?.message.orEmpty().take(140)}")
        if (reply.code !in 200..299) return Analytics.Answer.Fail("${ep.url} $tool: HTTP ${reply.code} ${reply.body.take(160)}")
        val m = message(reply.body) ?: return Analytics.Answer.Fail("${ep.url} $tool: no JSON-RPC message in the reply (${reply.body.take(120)})")
        (m["error"] as? JsonObject)?.let { return Analytics.Answer.Fail("$tool: MCP error ${(it["code"] as? JsonPrimitive)?.contentOrNull}: ${(it["message"] as? JsonPrimitive)?.contentOrNull}") }
        val res = m["result"] as? JsonObject ?: return Analytics.Answer.Fail("$tool: the reply carries no result")
        val text = (res["content"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("text") as? JsonPrimitive }.joinToString("") { it.contentOrNull.orEmpty() }
        if ((res["isError"] as? JsonPrimitive)?.contentOrNull == "true") return Analytics.Answer.Fail("$tool: ${text.take(200)}")
        return Analytics.toolText(text, ep.via)
    }
}
