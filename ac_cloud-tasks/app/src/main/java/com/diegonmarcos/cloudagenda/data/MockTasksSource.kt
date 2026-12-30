package com.diegonmarcos.cloudagenda.data

import android.content.Context

/** The APK's half of [MockTasks]: the fixture read from its assets. */
fun MockTasks.loadAsset(context: Context): List<MockTask> =
    runCatching { parse(context.assets.open(ASSET).bufferedReader().use { it.readText() }) }.getOrDefault(emptyList())
