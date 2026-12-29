package com.diegonmarcos.cloudcalc.jev

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * build.json::jev — THE ONE declaration of how Cloud Calc talks to OpenRouter's Decisions API:
 * where, which model per use, the routing table offered to the model in Jev mode (tools,
 * questions, thresholds, fallback) and the preset follow-up questions per mode. The router, the
 * Configs screens and /api/jev/config all read this; the user's edit (Configs › Routing) is a
 * full replacement of the same JSON, validated by [parse] before it is stored.
 */
data class JevConfig(
    val endpoint: String,
    val modelsUrl: String,
    val keyUrl: String,
    /** The provider id whose key the AI-key owner engine spends for this app (#1801: DecisionsLink.relay; no key is read here). */
    val accountProvider: String,
    val timeoutMs: Int,
    val catalogTtlHours: Int,
    /** Use id ("route", "score") → a model slug, or [CHEAPEST]. */
    val uses: Map<String, String>,
    /** The model a use falls back to when nothing is cached and the use says [CHEAPEST]. */
    val fallbackModel: String,
    /** What Configs › Models calls a use; [useLabel] falls back to the id. */
    val useLabels: Map<String, String> = emptyMap(),
    val route: Route,
    /** Mode id → its preset follow-up questions; [ANY_MODE] is offered under every mode. */
    val ask: Map<String, List<Question>>,
    /** #772 "What is this?" per measurement kind ("sound"): one choice over [Identify.classes] plus extras. */
    val identify: Map<String, Identify> = emptyMap(),
) {
    /**
     * A Decisions question as the API takes it: noul (criteria true/false), choice (criteria
     * key → text) or score (criteria = ordered levels). [label] is what a chip shows.
     */
    data class Question(
        val id: String,
        val label: String,
        val type: String,
        val instructions: String,
        val choices: Map<String, String> = emptyMap(),
        val levels: List<String> = emptyList(),
    ) {
        fun wire(): JsonObject = buildJsonObject {
            put("type", type)
            put("instructions", instructions)
            // A noul may carry {true, false} criteria too; a choice always carries its options.
            if (type == SCORE) putJsonArray("criteria") { levels.forEach { add(it) } }
            else if (type == CHOICE || choices.isNotEmpty()) putJsonObject("criteria") { choices.forEach { (k, v) -> put(k, v) } }
        }
    }

    /** One routing option: [action] is expression | form | timer | open, run by the app. */
    data class Tool(val id: String, val criterion: String, val action: String, val mode: String, val form: String)

    data class Route(
        val instructions: String,
        val noneCriterion: String,
        val threshold: Double,
        val candidates: Int,
        val candidateMinP: Double,
        /** expression = evaluate the request text as typed in [fallbackMode]; none = say so. */
        val onError: String,
        val fallbackMode: String,
        val slotThreshold: Double,
        val slotInstructions: String,
        val strip: List<String>,
        val durationUnits: Map<String, Int>,
        val tools: List<Tool>,
        /** Extra questions asked alongside the route; shown with their probabilities. */
        val extra: List<Question>,
    )

    /**
     * #772 a decision model cannot hear or measure: it is sent what the app measured, and asked
     * which of [classes] it is (a choice), plus [extra] noul/score questions about the same thing.
     */
    data class Identify(val instructions: String, val classes: Map<String, String>, val extra: List<Question>)

    fun model(use: String): String = uses[use] ?: CHEAPEST

    fun useLabel(use: String): String = useLabels[use] ?: use

    fun questionsFor(mode: String): List<Question> = ask[mode].orEmpty() + ask[ANY_MODE].orEmpty()

    companion object {
        const val CHEAPEST = "cheapest"
        const val ANY_MODE = "*"
        const val NOUL = "noul"
        const val CHOICE = "choice"
        const val SCORE = "score"
        const val NONE = "none"
        /** The id of the identify choice question in a request and its answers. */
        const val IDENTIFY_CLASS = "class"
        val ACTIONS = setOf("expression", "form", "timer", "open")
        val ON_ERROR = setOf("expression", NONE)

        /** The declaration, or IllegalArgumentException naming what is wrong — never half a config. */
        fun parse(json: String): JevConfig = read(json).also { validate(it) }

        private fun read(json: String): JevConfig {
            val o = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrElse { throw IllegalArgumentException("not a JSON object: ${it.message}") }
            val r = o.req("route")
            val cfg = JevConfig(
                endpoint = o.reqString("endpoint"),
                modelsUrl = o.reqString("models_url"),
                keyUrl = o.reqString("key_url"),
                accountProvider = o.reqString("account_provider"),
                timeoutMs = o.int("timeout_ms", 8000),
                catalogTtlHours = o.int("catalog_ttl_hours", 24),
                uses = o.req("uses").strings(),
                fallbackModel = o.reqString("fallback_model"),
                useLabels = o.obj("use_labels")?.strings().orEmpty(),
                route = Route(
                    instructions = r.reqString("instructions"),
                    noneCriterion = r.reqString("none_criterion"),
                    threshold = requireNotNull(r.str("threshold").toDoubleOrNull()) { "threshold is missing" },
                    candidates = r.int("candidates", 3),
                    candidateMinP = r.dbl("candidate_min_p", 0.05),
                    onError = r.str("on_error", "expression"),
                    fallbackMode = r.str("fallback_mode"),
                    slotThreshold = r.dbl("slot_threshold", 0.6),
                    slotInstructions = r.reqString("slot_instructions"),
                    strip = (r["strip"] as? JsonArray)?.map { it.value() }.orEmpty(),
                    durationUnits = r.obj("duration_units")?.mapValues { (k, v) -> requireNotNull(v.text()?.toIntOrNull()) { "duration_units.$k is not a number" } }.orEmpty(),
                    tools = r.req("tools").filterKeys { !it.startsWith("_") }.map { (id, v) ->
                        val x = v.jsonObject
                        Tool(id, x.reqString("criterion"), x.reqString("action"), x.str("mode"), x.str("form"))
                    },
                    extra = questions(r.obj("questions")),
                ),
                ask = o.obj("ask")?.filterKeys { !it.startsWith("_") }?.mapValues { (_, v) ->
                    v.jsonArray.mapIndexed { i, q -> question(q.jsonObject.str("id", "q$i"), q.jsonObject) }
                }.orEmpty(),
                identify = o.obj("identify")?.filterKeys { !it.startsWith("_") }?.mapValues { (_, v) ->
                    val x = v.jsonObject
                    Identify(x.reqString("instructions"), x.req("classes").strings(), questions(x.obj("questions")))
                }.orEmpty(),
            )
            return cfg
        }

        private fun validate(c: JevConfig) {
            fun need(ok: Boolean, why: String) { if (!ok) throw IllegalArgumentException(why) }
            for (u in listOf(c.endpoint, c.modelsUrl, c.keyUrl)) need(u.startsWith("https://"), "$u is not https — the token would travel in clear")
            need(c.timeoutMs in 1000..60000, "timeout_ms must be 1000..60000")
            need(c.catalogTtlHours >= 1, "catalog_ttl_hours must be at least 1")
            need("route" in c.uses && "score" in c.uses, "uses must name a model for route and for score")
            val r = c.route
            for ((name, p) in listOf("threshold" to r.threshold, "candidate_min_p" to r.candidateMinP, "slot_threshold" to r.slotThreshold))
                need(p in 0.0..1.0, "route.$name must be within 0..1")
            need(r.candidates >= 1, "route.candidates must be at least 1")
            need(r.onError in ON_ERROR, "route.on_error must be one of $ON_ERROR")
            need(r.onError != "expression" || r.fallbackMode.isNotBlank(), "route.on_error=expression needs route.fallback_mode")
            need(r.tools.isNotEmpty(), "route.tools offers nothing to pick")
            need(r.tools.none { it.id == NONE }, "route.tools may not define \"$NONE\": it is always offered")
            for (t in r.tools) {
                need(t.action in ACTIONS, "tool ${t.id}: action must be one of $ACTIONS")
                need(t.action == "timer" || t.mode.isNotBlank(), "tool ${t.id}: action ${t.action} needs a mode")
                need(t.action != "form" || t.form.isNotBlank(), "tool ${t.id}: action form needs a form")
            }
            need(r.action("timer") == null || r.durationUnits.isNotEmpty(), "a timer tool needs route.duration_units")
            for (s in r.strip) runCatching { Regex(s) }.onFailure { throw IllegalArgumentException("route.strip: bad pattern $s") }
            for ((k, i) in c.identify) {
                need(i.classes.size >= 2, "identify.$k needs at least two classes")
                need(i.extra.none { it.id == IDENTIFY_CLASS }, "identify.$k: a question may not be named \"$IDENTIFY_CLASS\"")
            }
            for (q in r.extra + c.ask.values.flatten() + c.identify.values.flatMap { it.extra }) {
                need(q.type in setOf(NOUL, CHOICE, SCORE), "question ${q.id}: type must be noul, choice or score")
                need(q.type != CHOICE || q.choices.size >= 2, "question ${q.id}: a choice needs at least two criteria")
                need(q.type != SCORE || q.levels.size >= 2, "question ${q.id}: a score needs at least two levels")
            }
        }

        private fun Route.action(a: String) = tools.firstOrNull { it.action == a }

        private fun questions(o: JsonObject?): List<Question> =
            o?.filterKeys { !it.startsWith("_") }?.map { (id, q) -> question(id, q.jsonObject) }.orEmpty()

        fun question(id: String, q: JsonObject): Question {
            val type = q.reqString("type")
            val crit = q["criteria"]
            return Question(
                id = id,
                label = q.str("label", id),
                type = type,
                instructions = q.reqString("instructions"),
                choices = (crit as? JsonObject)?.mapValues { it.value.value() }.orEmpty(),
                levels = (crit as? JsonArray)?.map { it.value() }.orEmpty(),
            )
        }

        private fun JsonObject.req(k: String): JsonObject = obj(k) ?: throw IllegalArgumentException("$k is missing")
        private fun JsonObject.reqString(k: String): String =
            str(k).takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("$k is missing")
        /** The object's entries as text, `_doc` keys aside. */
        private fun JsonObject.strings(): Map<String, String> = filterKeys { !it.startsWith("_") }.mapValues { it.value.value() }
        private fun JsonElement.value(): String = requireNotNull(text()) { "a text was expected, got $this" }
    }
}

// #2463 the declaration's readers: a number or a boolean reads as its text, as it did under org.json.
internal fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
internal fun JsonObject.obj(k: String): JsonObject? = get(k) as? JsonObject
internal fun JsonObject.str(k: String, default: String = ""): String = get(k).text() ?: default
internal fun JsonObject.int(k: String, default: Int): Int = get(k).text()?.toDoubleOrNull()?.toInt() ?: default
internal fun JsonObject.dbl(k: String, default: Double): Double = get(k).text()?.toDoubleOrNull() ?: default
