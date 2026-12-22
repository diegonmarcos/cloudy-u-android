package com.diegonmarcos.cloudsuperintel.specialists

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2217 A3 the tiny specialists Cloud SI runs itself, behind the binder's `route()` (plan 8.3): the SAME envelope and the
 * SAME answer as the gateway's POST /v1/route (c3-ml-core route.rs), held to one shared golden file, `route-cases.json`,
 * that both the Rust tests and SpecialistsRouteCasesTest run. The declared inputs (prompt-guard rules, the fleet secret
 * patterns, the meta-gate thresholds) come from the gateway's device bundle ([Bundle]), never re-typed here.
 */
class LocalExperts(val bundle: Bundle) {
    /** The gateway's GET /v1/experts/device answer: what the tiny specialists read. */
    data class Bundle(val version: Int, val promptGuardJson: String, val redact: JSONObject, val metaGate: JSONObject) {
        companion object {
            fun parse(s: String): Bundle {
                val o = JSONObject(s)
                return Bundle(o.getInt("version"), o.getJSONObject("prompt_guard").toString(), o.getJSONObject("redact"), o.getJSONObject("meta_gate"))
            }
        }
    }

    /** A refusal, typed as on the gateway (the route-cases `expect_error` values). */
    class RouteError(val type: String, message: String) : Exception(message)

    /** The task each built-in specialist answers, and its id (the gateway's models.json ids). */
    companion object {
        val TASKS: Map<String, String> = linkedMapOf(
            "nlp/lang-detect" to "lang-detect",
            "nlp/pii-redact" to "pii-redact",
            "nlp/prompt-guard" to "prompt-guard",
            "tabular/meta-gate" to "meta-gate",
            "tabular/linear-classify" to "linear-classify",
        )

        /** No device bundle yet: only lang-detect (which reads none) may run on it; the caller refuses the others. */
        val langOnly: LocalExperts by lazy { LocalExperts(Bundle(0, "{}", JSONObject(), JSONObject())) }
    }

    private val redactor by lazy { PiiRedactor.fromRedactJson(bundle.redact) }
    private val guard by lazy { PromptGuard.fromJson(bundle.promptGuardJson) }
    private val meta by lazy { MetaGate.Thresholds.fromJson(bundle.metaGate) }

    private fun textOf(p: JSONObject): String {
        val t = p.opt("text")
        if (t !is String) throw RouteError("bad_request", "payload.text (string) is required")
        return t
    }

    private fun strings(v: Any?): List<String> = (v as? JSONArray)?.let { a -> (0 until a.length()).mapNotNull { a.opt(it) as? String } }.orEmpty()

    /**
     * Run one specialist. [classifier] resolves an installed linear classifier by name and version (null = not on this
     * phone). Answer: the result and the specialist id; a refusal is a [RouteError].
     */
    fun run(task: String, payload: JSONObject, classifier: (String, Long?) -> LinearClassifier? = { _, _ -> null }): Pair<JSONObject, String> = when (task) {
        "nlp/lang-detect" -> {
            val d = LangDetect.detect(textOf(payload))
            (if (d == null) JSONObject().put("lang", JSONObject.NULL).put("iso639_1", JSONObject.NULL).put("script", JSONObject.NULL).put("confidence", 0.0).put("reliable", false)
            else JSONObject().put("lang", d.lang).put("iso639_1", d.iso6391 ?: JSONObject.NULL).put("script", d.script).put("confidence", d.confidence).put("reliable", d.reliable)) to "lang-detect"
        }
        "nlp/pii-redact" -> {
            val t = textOf(payload)
            val policy = when (val p = payload.opt("policy")) {
                null, JSONObject.NULL -> "mask"
                "reversible", "mask", "block" -> p as String
                else -> throw RouteError("bad_request", "policy is reversible, mask or block")
            }
            val s = PiiRedactor.Session()
            val text = s.redact(redactor, t, strings(payload.opt("known_entities")))
            if (policy == "block" && s.count > 0) throw RouteError("blocked_pii", "${s.count} personal data item(s) found")
            val out = JSONObject().put("text", text).put("count", s.count)
                .put("entities", JSONArray(s.found.map { JSONObject().put("kind", it.kind).put("start", it.start).put("end", it.end).put("placeholder", it.placeholder) }))
                .put("policy", policy)
            if (policy == "reversible") out.put("map", JSONObject(s.map()))
            out to "pii-redact"
        }
        "nlp/prompt-guard" -> {
            val v = guard.score(textOf(payload))
            JSONObject().put("score", v.score).put("verdict", v.verdict).put("flags", JSONArray(v.flags)).put("rules_version", v.rulesVersion) to "prompt-guard"
        }
        "tabular/meta-gate" -> {
            val c = payload.opt("confidence")
            if (c !is Number) throw RouteError("bad_request", "payload: confidence (number) is required")
            val conf = c.toDouble()
            fun optNum(k: String): Double? = when (val v = payload.opt(k)) { null, JSONObject.NULL -> null; is Number -> v.toDouble(); else -> throw RouteError("bad_request", "payload: $k must be a number") }
            // serde on the gateway: an absent count is 0, but null, a float or a negative number is refused.
            fun optCount(k: String): Int = when (val v = payload.opt(k)) {
                null -> 0
                is Int, is Long -> (v as Number).toLong().let { if (it < 0) throw RouteError("bad_request", "payload: $k must be a whole number") else it.toInt() }
                else -> throw RouteError("bad_request", "payload: $k must be a whole number")
            }
            val reliable = when (val v = payload.opt("lang_reliable")) { null, JSONObject.NULL -> null; is Boolean -> v; else -> throw RouteError("bad_request", "payload: lang_reliable must be a boolean") }
            val f = MetaGate.Features(conf, optNum("margin"), optCount("pii_count"), optCount("text_len"), reliable)
            if (conf.isNaN() || conf < 0.0 || conf > 1.0) throw RouteError("bad_request", "confidence must be in [0, 1]")
            val d = MetaGate.decide(meta, f)
            JSONObject().put("escalate", d.escalate).put("reasons", JSONArray(d.reasons)).put("mode", d.mode) to "meta-gate"
        }
        "tabular/linear-classify" -> {
            val name = payload.opt("model") as? String ?: throw RouteError("bad_request", "payload.model (classifier name) is required")
            val fields = payload.opt("fields") as? JSONObject ?: throw RouteError("bad_request", "payload.fields (object) is required")
            val version = (payload.opt("version") as? Number)?.toLong()
            val m = classifier(name, version) ?: throw RouteError("expert_not_installed", "linear-classify:$name")
            m.predict(fields).put("model", name).put("version", m.version) to "linear-classify"
        }
        else -> throw RouteError("unknown_task", task)
    }
}

/** An installed linear classifier (the gateway's C3LC artifact, pulled by the runtime install). */
interface LinearClassifier {
    val version: Long
    fun predict(fields: JSONObject): JSONObject
}
