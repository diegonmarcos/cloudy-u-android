package com.diegonmarcos.cloudagenda.data

import android.content.Context

fun TripRoadmap.Companion.loadAsset(context: Context): TripRoadmap =
    runCatching { parse(context.assets.open(ASSET).bufferedReader().use { it.readText() }) }.getOrDefault(EMPTY)
