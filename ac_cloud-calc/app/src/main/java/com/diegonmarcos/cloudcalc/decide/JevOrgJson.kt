package com.diegonmarcos.cloudcalc.decide

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.json.JSONArray
import org.json.JSONObject

// #2463 :jev and libs:decisions speak kotlinx JSON; this app still builds org.json, so the two meet here.
fun JSONObject.kx(): JsonObject = Json.parseToJsonElement(toString()).jsonObject

/** A request state as built here (a JSONObject, or a JSONArray of content parts) as kotlinx takes it. */
fun kxState(state: Any): JsonElement = Json.parseToJsonElement(state.toString())

fun JsonObject.org(): JSONObject = JSONObject(toString())

fun JsonArray.org(): JSONArray = JSONArray(toString())
