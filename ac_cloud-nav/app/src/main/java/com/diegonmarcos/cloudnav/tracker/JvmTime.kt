package com.diegonmarcos.cloudnav.tracker

import com.diegonmarcos.cloudnav.maps.TlSegment
import com.diegonmarcos.cloudnav.maps.takeout.Gazetteer
import kotlinx.datetime.toKotlinLocalDate
import kotlinx.datetime.toKotlinTimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

// The APK's pages still hold java.time days and org.json answers: the shared (src/commonMain) rules take kotlinx types, converted here.

/** A shared answer as the org.json object the provider door and the stores write, and back. */
fun kotlinx.serialization.json.JsonObject.toOrg(): JSONObject = JSONObject(toString())
fun JSONObject.kx(): kotlinx.serialization.json.JsonObject = Json.parseToJsonElement(toString()).jsonObject

fun StepsFormat.time(ms: Long, zone: ZoneId): String = time(ms, zone.toKotlinTimeZone())

fun StepsFormat.segment(s: Segment, zone: ZoneId): String = segment(s, zone.toKotlinTimeZone())

fun DayTimeline.dayStart(d: LocalDate, zone: ZoneId): Long = dayStart(d.toKotlinLocalDate(), zone.toKotlinTimeZone())

fun Aggregates.perDay(store: List<TlSegment>, days: List<LocalDate>, nowMs: Long, zone: ZoneId,
                      corrections: List<Correction> = emptyList(), memory: List<Remembered> = emptyList()): List<DayStats> =
    perDay(store, days.map { it.toKotlinLocalDate() }, nowMs, zone.toKotlinTimeZone(), corrections, memory)

fun Aggregates.dayOf(store: List<TlSegment>, d: LocalDate, nowMs: Long, zone: ZoneId,
                     corrections: List<Correction> = emptyList(), memory: List<Remembered> = emptyList()): Pair<DayStats, List<DaySeg>> =
    dayOf(store, d.toKotlinLocalDate(), nowMs, zone.toKotlinTimeZone(), corrections, memory)

fun DaySegments.daylight(date: LocalDate, lat: Double?, lon: Double?, zone: ZoneId): Daylight =
    daylight(date.toKotlinLocalDate(), lat, lon, zone.toKotlinTimeZone())

fun DaySegments.sleepOf(stats: DayStats?, day: List<DaySeg>, geo: Gazetteer?, deviceZone: ZoneId): DaySleep? =
    sleepOf(stats, day, geo, deviceZone.toKotlinTimeZone())

fun DaySegments.dayLight(date: LocalDate, sleep: DaySleep?, day: List<DaySeg>, deviceZone: ZoneId): DayLight =
    dayLight(date.toKotlinLocalDate(), sleep, day, deviceZone.toKotlinTimeZone())

fun FixSegmenter.segment(fixes: List<PlaceFix>, fromMs: Long, toMs: Long, rules: DayRules, zone: ZoneId): List<DaySeg> =
    segment(fixes, fromMs, toMs, rules, zone.toKotlinTimeZone())
