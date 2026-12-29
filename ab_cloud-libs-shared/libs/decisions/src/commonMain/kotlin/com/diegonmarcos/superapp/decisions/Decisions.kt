package com.diegonmarcos.superapp.decisions

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlin.time.Clock

/**
 * THE fleet's client of OpenRouter's Decisions API (#770, shared by #772): one POST of
 * {model, state, questions}, read back as calibrated probabilities per question. Cloud Calc's
 * Jev section and the image engine (libs:ml-l-image-mlkit's OpenRouter route) both speak it
 * through this file, so the protocol, its failure reasons and its token masking exist once.
 *
 * The transport is [Http]; the JVM one is UrlHttp (src/main): HttpURLConnection over Android's own resolver, so the fleet DNS menu (#741/#758, applied at
 * the SuperApp's VPN) governs every lookup — no resolver of our own (dns-resolver-guard). No URL
 * is spelled here: every endpoint is the caller's declaration.
 */
interface Http {
    data class Response(val code: Int, val body: String)

    /** [body] null = GET. Throws on a transport failure (no route, timeout, TLS). */
    fun send(url: String, token: String?, body: String?, timeoutMs: Int): Response

    /**
     * #2217 the same call with extra request [headers] (the C3 ML Routing gateway's X-C3-Service attribution). A
     * transport that cannot carry headers keeps its [send]; [UrlHttp] sends them. [token] null = no Authorization.
     */
    fun sendWith(url: String, token: String?, body: String?, timeoutMs: Int, headers: Map<String, String>): Response =
        send(url, token, body, timeoutMs)
}

/**
 * #1801 an [Http] that does not need the token: it hands the request to the fleet's AI-key owner engine
 * (DecisionsLink.relay), which adds the key in its own process. [Decisions.post] sends through it with no token.
 */
interface EngineKeyedHttp : Http

/** One option of an answer with its probability, in the order the screen lists them. */
data class Option(val key: String, val label: String, val p: Double)

/**
 * One Decisions call, kept whole for the screens and the debug routes: what was sent (never the
 * token), what came back, and what it cost. [answers] is null on any failure, [error] says why.
 */
data class Decision(
    val model: String,
    val request: JsonObject,
    val answers: JsonObject?,
    val status: Int,
    val latencyMs: Long,
    val id: String,
    val cost: Double?,
    val inputTokens: Int?,
    val error: String,
) {
    val ok: Boolean get() = answers != null

    /** The request as sent, for display: method, URL, the header with the token masked, the body. */
    fun shownRequest(endpoint: String): String =
        "POST $endpoint\nAuthorization: Bearer $REDACTED\nContent-Type: application/json\n\n" + PRETTY.encodeToString(JsonObject.serializer(), request)

    /** Every option of answer [q] with its probability (noul: yes/no; score: its levels). */
    fun options(q: String): List<Option> = Decisions.options(answers?.get(q) as? JsonObject)

    fun toJson(): JsonObject = buildJsonObject {
        put("model", model); put("ok", ok); put("status", status); put("latency_ms", latencyMs)
        put("id", id); put("cost", cost); put("input_tokens", inputTokens)
        put("error", error); put("request", request); put("answers", answers ?: JsonNull)
    }

    companion object {
        const val REDACTED = "[REDACTED]"

        @OptIn(ExperimentalSerializationApi::class)
        private val PRETTY = Json { prettyPrint = true; prettyPrintIndent = "  " }
    }
}

object Decisions {
    /** The three question types the API takes. */
    const val NOUL = "noul"
    const val CHOICE = "choice"
    const val SCORE = "score"

    /** A probability the screens may trust: a real number in [0, 1], never a boolean or NaN. */
    fun isP(x: Any?): Boolean = number(x)?.let { it in 0.0..1.0 } == true

    /** A real number, from Kotlin or from JSON; a string or a boolean is none. */
    private fun number(x: Any?): Double? = when (x) {
        is Number -> x.toDouble()
        is JsonPrimitive -> if (x.isString) null else x.doubleOrNull
        else -> null
    }

    /** A value read as org.json's optString did: missing = "", anything else as its text. */
    private fun text(v: JsonElement?): String = when (v) {
        null -> ""
        is JsonPrimitive -> v.content
        else -> v.toString()
    }

    private fun parse(body: String): JsonObject? = runCatching { Json.parseToJsonElement(body) as JsonObject }.getOrNull()

    /**
     * POST one request to [endpoint]. Never throws: no token, a transport failure, a non-2xx, a
     * body that is not JSON or carries no `answers` object all come back as a failed [Decision]
     * with the reason. [questions] is the wire map, question id → {type, instructions, criteria?}.
     */
    fun post(endpoint: String, timeoutMs: Int, http: Http, token: String?, model: String, state: JsonElement, questions: JsonObject, clock: () -> Long = { Clock.System.now().toEpochMilliseconds() }): Decision {
        val req = buildJsonObject { put("model", model); put("state", state); put("questions", questions) }
        fun failed(status: Int, ms: Long, why: String) = Decision(model, req, null, status, ms, "", null, null, why)
        if (token.isNullOrBlank() && http !is EngineKeyedHttp) return failed(0, 0, "no OpenRouter token — set one in Configs › Token")
        val t0 = clock()
        val res = runCatching { http.send(endpoint, token, req.toString(), timeoutMs) }
            .getOrElse { return failed(0, clock() - t0, "network: ${it::class.simpleName}${it.message?.let { m -> ": $m" }.orEmpty()}") }
        val ms = clock() - t0
        if (res.code !in 200..299) return failed(res.code, ms, "HTTP ${res.code}: ${apiError(res.body)}")
        val o = parse(res.body) ?: return failed(res.code, ms, "the answer is not JSON")
        val answers = o["answers"] as? JsonObject ?: return failed(res.code, ms, "the answer carries no answers object")
        val usage = o["usage"] as? JsonObject
        return Decision(
            model, req, answers, res.code, ms, text(o["id"]),
            number(usage?.get("cost")),
            number(usage?.get("input_tokens"))?.toInt(),
            "",
        )
    }

    /** OpenRouter's {"error":{"message"}} shape, else the body's head. */
    fun apiError(body: String): String =
        (parse(body)?.get("error") as? JsonObject)?.get("message")?.let(::text) ?: body.take(200)

    /** The answer's options most probable first; an answer with a bad probability yields none. */
    fun options(a: JsonObject?): List<Option> {
        if (a == null) return emptyList()
        return when (text(a["type"])) {
            NOUL -> number(a["noul"])?.takeIf { isP(it) }
                ?.let { listOf(Option("true", "yes", it), Option("false", "no", 1 - it)) } ?: emptyList()
            SCORE -> probabilities(a) { k -> text((a["legend"] as? JsonObject)?.get(k)).ifBlank { k } }
            else -> probabilities(a) { it }
        }.sortedByDescending { it.p }
    }

    private fun probabilities(a: JsonObject, label: (String) -> String): List<Option> {
        val p = a["probabilities"] as? JsonObject ?: return emptyList()
        if (p.isEmpty() || !p.values.all { isP(it) }) return emptyList()
        return p.map { (k, v) -> Option(k, label(k), number(v)!!) }
    }

    /** The picked option of a choice answer and its probability, or null when the answer is unusable. */
    fun pick(a: JsonObject?, allowed: Set<String>): Option? {
        val choice = (a?.get("choice") as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        if (choice !in allowed) return null
        val opts = options(a)
        return opts.firstOrNull { it.key == choice }
    }

    /** USD per token × an estimate of the prompt's tokens (4 characters each, the usual rule of thumb). */
    fun estimateCost(request: JsonObject, pricePerToken: Double?): Double? =
        pricePerToken?.let { ((request.toString().length + 3) / 4) * it }

    /** `sk-or-…abcd`: enough to tell two keys apart, never enough to use one. */
    fun mask(token: String?): String = when {
        token.isNullOrBlank() -> "—"
        token.length <= 8 -> "…" + "•".repeat(4)
        else -> token.take(6) + "…" + token.takeLast(4)
    }

    /** A Decisions request's `questions` map serialised for history, from its options. */
    fun optionsJson(opts: List<Option>): JsonArray =
        buildJsonArray { opts.forEach { o -> add(buildJsonObject { put("key", o.key); put("label", o.label); put("p", o.p) }) } }
}
