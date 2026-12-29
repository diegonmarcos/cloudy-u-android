package com.diegonmarcos.superapp.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** What a backend is asked: the conversation, the model pick, the agent, the web switch, the tools. */
class AiRequest(
    /** The user's pick; null = send none (a fixed-model agent). */
    val model: String?,
    val messages: List<AiMsg>,
    val web: Boolean = false,
    val nativeWeb: Boolean = false,
    /** The gateway agent this goes to; null = no agent. */
    val agent: AiAgent? = null,
    val tools: List<AiTool> = emptyList(),
    /** Messages already in wire shape (a tool round-trips); replaces [messages] when set. */
    val wire: JsonArray? = null,
    val stream: Boolean = true,
    /** The composer's Effort: sent as `reasoning.effort`; "" sends nothing. */
    val effort: String = "",
    /** Extra request headers (the optimisation plugins' toggles); only the gateway takes them. */
    val headers: Map<String, String> = emptyMap(),
    /** Output modalities asked of the model (`modalities`: image and text for an image answer); empty sends none. */
    val modalities: List<String> = emptyList(),
)

/** Tokens (and the cost, when the backend reports one) of one answer, as the backend REPORTED them. */
data class AiUsage(val prompt: Long, val completion: Long, val cost: Double? = null)

/** One call the model asked for: [arguments] is its JSON text, unparsed. */
data class AiToolCall(val id: String, val name: String, val arguments: String)

/** A model's answer. [transport] = the request itself failed (no answer reached us), as opposed to the model refusing. */
class AiReply(
    val text: String?,
    val citations: List<String> = emptyList(),
    val error: String? = null,
    val toolCalls: List<AiToolCall> = emptyList(),
    val transport: Boolean = false,
    val usage: AiUsage? = null,
    /** The images the answer carries (data URLs or https URLs), in order; empty = none. */
    val images: List<String> = emptyList(),
)

/** The OpenAI-style wire the gateway and OpenRouter share, as pure functions (shared cases: assets/ai/protocol-cases.json). */
object AiProtocol {
    /** A session's title: the first message, one line, cut to [chars]. */
    fun title(first: String, chars: Int): String {
        val t = first.trim().replace(Regex("\\s+"), " ")
        return if (t.length <= chars) t else t.take(chars).trimEnd() + "…"
    }

    /** The last [turns] messages as the wire's `messages`. */
    fun messages(history: List<AiMsg>, turns: Int, read: ((AiAttachment) -> ByteArray?)? = null): JsonArray {
        val h = history.takeLast(turns)
        // Only the last user message carries its files' bytes (an image is re-attached by the user for the next turn).
        val last = h.indexOfLast { it.role == "user" }
        return JsonArray(h.mapIndexed { i, m ->
            val content = if (read != null && i == last && m.attachments.isNotEmpty()) AiAttachWire.content(m.content, m.attachments, read) else m.content
            buildJsonObject { put("role", m.role); put("content", content as? JsonElement ?: JsonPrimitive(content as String)) }
        })
    }

    /**
     * The request body. [openRouter] adds OpenRouter's own web fields (the gateway takes none); a null
     * [AiRequest.model] sends no `model`. Tools, when there are any, go as OpenAI `tools`.
     */
    fun body(cfg: AiConfig, req: AiRequest, model: String?, stream: Boolean, openRouter: Boolean): String = buildJsonObject {
        if (model != null) put("model", model)
        put("messages", req.wire ?: messages(req.messages, cfg.historyTurns))
        if (stream) put("stream", true)
        if (req.effort.isNotBlank()) putJsonObject("reasoning") { put("effort", req.effort) }
        if (req.modalities.isNotEmpty()) put("modalities", JsonArray(req.modalities.map(::JsonPrimitive)))
        if (openRouter && req.web) {
            if (req.nativeWeb) put(cfg.nativeWebParam, JsonObject(emptyMap()))
            else putJsonArray("plugins") { addJsonObject { put("id", cfg.webPlugin) } }
        }
        if (req.tools.isNotEmpty()) {
            putJsonArray("tools") {
                req.tools.forEach { t ->
                    addJsonObject {
                        put("type", "function")
                        putJsonObject("function") { put("name", t.name); put("description", t.description); put("parameters", aiObject(t.schema)) }
                    }
                }
            }
            put("tool_choice", "auto")
        }
    }.toString()

    private fun JsonObject.str(k: String): String? = if (isNull(k)) null else optString(k)

    private fun urlCitations(notes: JsonArray?): List<String> =
        notes?.mapNotNull { (it as? JsonObject)?.optObject("url_citation")?.str("url") }?.distinct().orEmpty()

    /** The `usage` object of an answer or of a stream's last chunk; null when absent or empty. */
    fun usage(j: JsonObject?): AiUsage? {
        val u = j?.optObject("usage") ?: return null
        val p = u.optLong("prompt_tokens"); val c = u.optLong("completion_tokens")
        if (p == 0L && c == 0L) return null
        return AiUsage(p, c, if (u.isNull("cost")) null else u.optString("cost").toDoubleOrNull() ?: Double.NaN)
    }

    /** A server-sent-event stream fed chunk by chunk (a chunk may end mid-line). [push] returns the text deltas it completed. */
    class Sse {
        var done = false
            private set
        var error: String? = null
            private set
        val citations = LinkedHashSet<String>()
        var usage: AiUsage? = null
            private set
        private val buf = StringBuilder()

        fun push(chunk: String): List<String> {
            buf.append(chunk)
            val out = ArrayList<String>()
            while (true) {
                val nl = buf.indexOf("\n")
                if (nl < 0) break
                val line = buf.substring(0, nl).trimEnd('\r')
                buf.deleteRange(0, nl + 1)
                if (!line.startsWith("data:")) continue
                val data = line.substring(5).trim()
                if (data == "[DONE]") { done = true; continue }
                val j = runCatching { aiObject(data) }.getOrNull() ?: continue
                usage(j)?.let { usage = it }
                if (!j.isNull("error")) error = j.optObject("error")?.str("message") ?: j.optString("error")
                val choice = j.arrayOrNull("choices")?.firstOrNull() as? JsonObject
                val delta = choice?.optObject("delta")
                val piece = delta?.str("content") ?: choice?.optObject("message")?.str("content")
                if (!piece.isNullOrEmpty()) out.add(piece)
                citations.addAll(urlCitations(delta?.arrayOrNull("annotations")))
            }
            return out
        }
    }

    /** A whole (non-streamed) answer: choices[0].message.content (or the gateway's message.content), its citations, its tool calls, or the error. */
    fun parseWhole(status: Int, body: String): AiReply {
        val j = runCatching { aiObject(body) }.getOrNull()
            ?: return if (status >= 400) AiReply(null, error = "HTTP $status: ${body.take(300)}") else AiReply(body)
        if (status >= 400 || !j.isNull("error")) {
            val msg = j.optObject("error")?.str("message")?.takeIf { it.isNotBlank() }
            return AiReply(null, error = msg ?: "HTTP $status")
        }
        val msg = (j.arrayOrNull("choices")?.firstOrNull() as? JsonObject)?.optObject("message") ?: j.optObject("message")
        val calls = msg?.arrayOrNull("tool_calls")?.let { a ->
            a.mapNotNull { it as? JsonObject }.mapNotNull { c ->
                val f = c.optObject("function") ?: return@mapNotNull null
                val name = f.str("name") ?: return@mapNotNull null
                AiToolCall(c.optString("id"), name, f.optString("arguments", "{}").ifBlank { "{}" })
            }
        }.orEmpty()
        val content = msg?.get("content")
        val text = if (content is JsonArray) content.mapNotNull { it as? JsonObject }.filter { it.optString("type") == "text" }.joinToString("") { it.optString("text") } else msg?.str("content") ?: ""
        return AiReply(text, urlCitations(msg?.arrayOrNull("annotations")), null, calls, usage = usage(j), images = AiImages.urls(msg))
    }

    /** The gateway's /health `plugins` object: name to enabled; anything else is none. */
    fun parsePlugins(json: String): Map<String, Boolean> {
        val o = runCatching { aiObject(json) }.getOrNull()?.optObject("plugins") ?: return emptyMap()
        return o.keys.associateWith { o.optBoolean(it) }
    }

    /** The gateway's MCP servers (GET mcp_path): `[{server, count}]`, or `{servers: [...]}`; anything else is none. */
    fun parseMcp(json: String): List<AiMcpServer> {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull()
        val a = when (root) { is JsonArray -> root; is JsonObject -> root.arrayOrNull("servers"); else -> null } ?: return emptyList()
        return a.mapNotNull { it as? JsonObject }.mapNotNull { s ->
            val name = s.str("server") ?: s.str("name") ?: return@mapNotNull null
            AiMcpServer(name, if (s.isNull("count")) null else s.optInt("count"))
        }.distinctBy { it.name }
    }

    /** The live model list (`data`): text-output models, the natively web-searching ones and the free ones flagged, by name. */
    fun parseModels(json: String, nativeWebParam: String): List<AiModel> {
        val a = aiObject(json).arrayOrNull("data") ?: return emptyList()
        return a.mapNotNull { it as? JsonObject }.filter { m ->
            val out = m.optObject("architecture")?.arrayOrNull("output_modalities")
            out == null || "text" in out.strings()
        }.mapNotNull { m ->
            val id = m.str("id") ?: return@mapNotNull null
            val params = m.arrayOrNull("supported_parameters")
            val pricing = m.optObject("pricing")
            AiModel(
                id = id, name = m.str("name") ?: id,
                nativeWeb = params != null && nativeWebParam in params.strings(),
                context = m.optLong("context_length"),
                free = pricing != null && pricing.optString("prompt") == "0" && pricing.optString("completion") == "0",
            )
        }.sortedBy { it.name.lowercase() }
    }
}
