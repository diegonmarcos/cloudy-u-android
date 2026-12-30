package com.diegonmarcos.cloudnav.maps

import com.diegonmarcos.cloudnav.maps.takeout.Gazetteer
import kotlinx.datetime.toKotlinTimeZone
import java.io.Reader
import java.time.ZoneId

// What the Android callers of the shared (src/commonMain) timeline code pass in java types, and the one view that reads an Android row.

fun TimelineBuilder.build(stops: List<TlStop>, fixes: List<TlFix>, steps: List<TlSteps>, nowMs: Long, zone: ZoneId): List<TlSegment> =
    build(stops, fixes, steps, nowMs, zone.toKotlinTimeZone())

fun TimelineBuilder.isSleep(a: Long, b: Long, zone: ZoneId): Boolean = isSleep(a, b, zone.toKotlinTimeZone())

/** Daily + Stops: the stays (stop and sleep), as the rows those pages already draw. Ids are the segment's start. */
fun TimelineViews.richStops(segs: List<TlSegment>): List<MapsDb.RichStop> =
    segs.filter { it.kind != TlKind.MOVE && it.lat != null && it.lon != null }.map {
        MapsDb.RichStop(it.startMs, it.startMs, it.endMs, it.lat!!, it.lon!!, it.place, it.neighborhood, it.city, it.country)
    }

fun Gazetteer.Companion.parse(reader: Reader): Gazetteer = reader.buffered().useLines { parseLines(it) }
