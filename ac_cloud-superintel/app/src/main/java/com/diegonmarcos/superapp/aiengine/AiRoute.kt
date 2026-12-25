package com.diegonmarcos.superapp.aiengine

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * #2217 A4 (plan 8.4) THE fallback contract every app uses for a typed ML task: one call, [route], tried in order
 *   1. the C3 ML Routing gateway on the mesh;
 *   2. the gateway on its public address with the fleet bearer (only when the app has one);
 *   3. Cloud SI's `route()` over the binder, only if the task's specialist is ready on this phone;
 *   4. a typed refusal the app words itself: [NO_ROUTE], or [NOT_INSTALLED] with the specialist id so the app can
 *      offer "Install in Cloud SI".
 * Steps 1 and 2 fall through on a transport failure and on the gateway's [FALL_THROUGH] types (it is off, over its
 * budget, busy, keyless, or cannot check a bearer, or the gateway itself lacks the model); they do NOT fall through on
 * blocked_pii or on any other 4xx about the request, which every road would refuse the same way. Every answer names
 * [Answer.routeTaken] (gateway:local, gateway:openrouter, device:si), shown wherever the app shows its engine.
 * Chat has no step 3 (no local chat model): this is for the /v1/route tasks only.
 *
 * #2367 lives in Cloud SI, the on-device router (#2336) and its only caller: every other app reaches it through IAiEngine.route().
 */
class AiRoute(
    /** The gateway's mesh base URL from the app's fleet declaration ("" = none). */
    private val meshBase: String,
    /** The gateway's public base URL ("" = none; step 2 is skipped). */
    private val publicBase: String,
    /** The fleet bearer for the public address, read per call (null = none; step 2 is skipped). Never logged. */
    private val bearer: () -> String?,
    /** The caller's declared X-C3-Service id (the gateway refuses an undeclared one). */
    private val service: String,
    private val http: Http = UrlHttp(),
    /** Cloud SI's binder ([AiEngineClient] adapts to it); null = no step 3. */
    private val local: Local? = null,
) {
    /** One HTTP POST: the status and body, or an exception on a transport failure. */
    fun interface Http {
        fun post(url: String, headers: Map<String, String>, body: String): Pair<Int, String>
    }

    /** What step 3 needs of Cloud SI. */
    interface Local {
        fun specialists(): List<AiEngine.SpecialistInfo>
        fun route(requestJson: String): String
    }

    sealed class Answer {
        abstract val routeTaken: String
        /** [body] is the full answer ({task, result, route_taken, ...}); [result] its `result` object as JSON text. */
        data class Ok(val body: String, val result: String, override val routeTaken: String) : Answer()
        /** [type] is the gateway's error type, or [NO_ROUTE] / [NOT_INSTALLED]; [expert] names a specialist to install. */
        data class Refused(val type: String, val message: String, val expert: String? = null, override val routeTaken: String = "") : Answer()
    }

    companion object {
        /**
         * #2217 A3 the headers of the gateway's PUBLIC address: the fleet bearer the edge checks. The one place an app's
         * gateway call builds that header (Cloud SI's Specialists downloads use it too), so no app spells it. Never logged.
         */
        fun publicHeaders(bearer: String): Map<String, String> = mapOf("Authorization" to "Bearer " + bearer.trim())

        const val NO_ROUTE = "no_route"
        const val NOT_INSTALLED = "not_installed"
        const val ROUTE_PATH = "/v1/route"
        val FALL_THROUGH = setOf("switched_off", "over_budget", "lane_busy", "no_key", "auth_unavailable", "expert_not_installed", "upstream_error")

        /** The local adapter over [AiEngineClient] (blocking, off the main thread). */
        fun local(c: AiEngineClient): Local = object : Local {
            override fun specialists() = c.specialists()
            override fun route(requestJson: String) = c.route(requestJson)
        }
    }

    /** One step's outcome: an answer to return, or a reason to try the next road. */
    private sealed class Step {
        data class Done(val a: Answer) : Step()
        data class Next(val why: String) : Step()
    }

    private fun envelope(task: String, payload: JSONObject, options: JSONObject) =
        JSONObject().put("task", task).put("payload", payload).put("options", options).toString()

    /** Read a gateway (or Cloud SI) answer. [road] is the route_taken when the body names none. */
    private fun read(code: Int, body: String, road: String, fallThroughAllowed: Boolean): Step {
        val o = runCatching { JSONObject(body) }.getOrNull()
        if (code in 200..299 && o != null && o.has("result")) {
            val taken = o.optString("route_taken").ifEmpty { road }
            return Step.Done(Answer.Ok(body, o.get("result").toString(), taken))
        }
        val e = o?.optJSONObject("error")
        val type = e?.optString("type").orEmpty()
        val msg = e?.optString("message").orEmpty().ifEmpty { "HTTP $code" }
        return when {
            type.isEmpty() && (code >= 500 || code == 0) -> Step.Next("$road: HTTP $code")
            type.isEmpty() -> Step.Done(Answer.Refused("http_$code", msg, routeTaken = road))
            fallThroughAllowed && type in FALL_THROUGH -> Step.Next("$road: $type")
            else -> Step.Done(Answer.Refused(type, msg, e?.optString("expert")?.ifEmpty { null }, road))
        }
    }

    private fun gateway(base: String, extra: Map<String, String>, req: String, road: String): Step {
        val r = runCatching { http.post(base.trimEnd('/') + ROUTE_PATH, mapOf("Content-Type" to "application/json", "X-C3-Service" to service) + extra, req) }
            .getOrElse { return Step.Next("$road: ${it.javaClass.simpleName}") }
        return read(r.first, r.second, road, true)
    }

    /** Route one task. Blocking: call off the main thread. */
    fun route(task: String, payload: JSONObject, options: JSONObject = JSONObject()): Answer {
        val req = envelope(task, payload, options)
        val tried = ArrayList<String>()
        if (meshBase.isNotBlank()) when (val s = gateway(meshBase, emptyMap(), req, "gateway:mesh")) { is Step.Done -> return s.a; is Step.Next -> tried += s.why }
        val token = if (publicBase.isNotBlank()) runCatching { bearer() }.getOrNull() else null
        if (!token.isNullOrBlank()) when (val s = gateway(publicBase, publicHeaders(token), req, "gateway:public")) { is Step.Done -> return s.a; is Step.Next -> tried += s.why }
        val sp = local?.let { l -> runCatching { l.specialists() }.getOrDefault(emptyList()).firstOrNull { it.task == task } }
        val si = local
        if (si != null && sp != null && sp.usable) {
            // #2336 Cloud SI's route() is gateway first too: the roads above were just tried, so this step stays on the phone.
            val onPhone = envelope(task, payload, JSONObject(options.toString()).put("policy", "local"))
            val body = runCatching { si.route(onPhone) }.getOrElse { return Answer.Refused(NO_ROUTE, "Cloud SI did not answer: ${it.javaClass.simpleName}") }
            val code = if (runCatching { JSONObject(body).has("result") }.getOrDefault(false)) 200 else 400
            return when (val s = read(code, body, "device:si", false)) {
                is Step.Done -> s.a
                is Step.Next -> Answer.Refused(NO_ROUTE, (tried + s.why).joinToString("; "))
            }
        }
        if (sp != null) return Answer.Refused(NOT_INSTALLED, "${sp.label} is not installed on this phone: install it in Cloud SI > Models", sp.id)
        return Answer.Refused(NO_ROUTE, if (tried.isEmpty()) "no road to the C3 ML Routing gateway is declared" else tried.joinToString("; "))
    }

    /** The default HTTP: java.net, short connect timeout (a down mesh must fall through fast). */
    class UrlHttp(private val connectMs: Int = 3000, private val readMs: Int = 30_000) : Http {
        override fun post(url: String, headers: Map<String, String>, body: String): Pair<Int, String> {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = connectMs; c.readTimeout = readMs
                c.requestMethod = "POST"; c.doOutput = true
                headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = c.responseCode
                val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                return code to text
            } finally { c.disconnect() }
        }
    }
}
