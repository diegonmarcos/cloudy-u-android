package com.diegonmarcos.cloudcalc.jev

import com.diegonmarcos.superapp.decisions.Decision
import com.diegonmarcos.superapp.decisions.Decisions
import com.diegonmarcos.superapp.decisions.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Jev section's side of the Decisions API. The protocol itself — the POST, its failure
 * reasons, the probabilities, the token mask — is libs:decisions (#772 lifted it out of this
 * module so the image engine speaks the same client); this file only binds it to
 * build.json::jev: the endpoint and timeout come from the declaration, the questions from its
 * [JevConfig.Question]s. No URL is spelled here (test/test-calc-shell.sh C6).
 *
 * #2463 libs:decisions speaks kotlinx JSON; this app still builds org.json, so the two meet here.
 */
fun Decisions.call(cfg: JevConfig, http: Http, token: String?, model: String, state: Any, questions: Map<String, JevConfig.Question>, clock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() }): Decision =
    post(cfg.endpoint, cfg.timeoutMs, http, token, model, element(state), JsonObject(questions.mapValues { it.value.wire().kx() }), clock)

private fun element(v: Any): JsonElement = when (v) {
    is String -> JsonPrimitive(v)
    else -> Json.parseToJsonElement(v.toString())
}

fun JSONObject.kx(): JsonObject = Json.parseToJsonElement(toString()).jsonObject

fun JsonObject.org(): JSONObject = JSONObject(toString())

fun JsonArray.org(): JSONArray = JSONArray(toString())
