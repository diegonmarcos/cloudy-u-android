package com.diegonmarcos.superapp.news

import com.diegonmarcos.superapp.news.core.CalEvent
import com.diegonmarcos.superapp.news.core.GdeltArticle
import com.diegonmarcos.superapp.news.core.SavedEvent
import com.diegonmarcos.superapp.news.core.TimelinePoint
import com.diegonmarcos.superapp.news.core.ToneEntry
import com.diegonmarcos.superapp.news.core.TopicSummary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.json.JSONObject

// The engine's stores and wire still speak org.json: the shared models are converted here, at the boundary.

private fun JsonObject.toOrg(): JSONObject = JSONObject(toString())
private fun JSONObject.toShared(): JsonObject = Json.parseToJsonElement(toString()) as JsonObject

fun GdeltArticle.toJson(): JSONObject = toJsonElement().toOrg()
fun TimelinePoint.toJson(): JSONObject = toJsonElement().toOrg()
fun ToneEntry.toJson(): JSONObject = toJsonElement().toOrg()
fun TopicSummary.toJson(): JSONObject = toJsonElement().toOrg()
fun CalEvent.toJson(): JSONObject = toJsonElement().toOrg()
fun SavedEvent.toJson(): JSONObject = toJsonElement().toOrg()

fun GdeltArticle.Companion.fromJson(o: JSONObject): GdeltArticle = fromJson(o.toShared())
fun TimelinePoint.Companion.fromJson(o: JSONObject): TimelinePoint = fromJson(o.toShared())
fun ToneEntry.Companion.fromJson(o: JSONObject): ToneEntry = fromJson(o.toShared())
fun TopicSummary.Companion.fromJson(o: JSONObject): TopicSummary = fromJson(o.toShared())
fun CalEvent.Companion.fromJson(o: JSONObject): CalEvent = fromJson(o.toShared())
fun SavedEvent.Companion.fromJson(o: JSONObject): SavedEvent = fromJson(o.toShared())
