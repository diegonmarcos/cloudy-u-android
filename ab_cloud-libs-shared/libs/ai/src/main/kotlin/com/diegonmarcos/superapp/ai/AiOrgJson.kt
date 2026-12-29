package com.diegonmarcos.superapp.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.json.JSONArray
import org.json.JSONObject

/* #2463 the Android apps' org.json at the edge of the chat's kotlinx types (AiTool's arguments, AiRequest.wire): they convert here. */

fun JSONObject.toAiJson(): JsonObject = Json.parseToJsonElement(toString()).jsonObject

fun JSONArray.toAiJson(): JsonArray = Json.parseToJsonElement(toString()).jsonArray

fun JsonObject.toOrgJson(): JSONObject = JSONObject(toString())

fun JsonArray.toOrgJson(): JSONArray = JSONArray(toString())
