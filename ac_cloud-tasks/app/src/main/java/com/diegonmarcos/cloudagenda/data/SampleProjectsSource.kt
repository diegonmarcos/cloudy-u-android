package com.diegonmarcos.cloudagenda.data

import android.content.Context

private fun SampleProjects.read(context: Context): String = context.assets.open(ASSET).bufferedReader().use { it.readText() }

fun SampleProjects.loadAsset(context: Context): List<SampleProject> = runCatching { parse(read(context)) }.getOrDefault(emptyList())

fun SampleProjects.loadConfigs(context: Context): ProjectConfigs = runCatching { parseConfigs(read(context)) }.getOrDefault(ProjectConfigs.EMPTY)
