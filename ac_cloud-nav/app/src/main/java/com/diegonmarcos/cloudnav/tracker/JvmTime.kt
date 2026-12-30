package com.diegonmarcos.cloudnav.tracker

import java.time.format.TextStyle
import java.util.Locale
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toJavaLocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.json.JSONObject

// The APK's pages hold org.json answers and ask the phone for the day and its names: the shared (src/commonMain) rules are converted to here.

/** A shared answer as the org.json object the provider door and the stores write, and back. */
fun kotlinx.serialization.json.JsonObject.toOrg(): JSONObject = JSONObject(toString())
fun JSONObject.kx(): kotlinx.serialization.json.JsonObject = Json.parseToJsonElement(toString()).jsonObject

/** The device's day. */
fun today(zone: TimeZone = TimeZone.currentSystemDefault()): LocalDate = dateOf(System.currentTimeMillis(), zone)

// Day and month names follow the phone's language, which common code cannot ask for.
fun LocalDate.weekdayShort(): String = toJavaLocalDate().dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
fun LocalDate.monthShort(): String = toJavaLocalDate().month.getDisplayName(TextStyle.SHORT, Locale.getDefault())
fun LocalDate.monthFull(): String = toJavaLocalDate().month.getDisplayName(TextStyle.FULL, Locale.getDefault())
