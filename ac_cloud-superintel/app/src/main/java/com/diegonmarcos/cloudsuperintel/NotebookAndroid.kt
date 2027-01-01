package com.diegonmarcos.cloudsuperintel

import android.content.Context
import com.diegonmarcos.superapp.fleetdata.FleetData
import kotlinx.coroutines.flow.Flow
import java.io.File

/* The Android half of the notebook: the served config and the notebooks' file. */

/** The served config, now and after every update Cloud Store announces; null while nothing valid is served (the caller shows [NotebookConfig.DEFAULT]). */
fun NotebookConfig.Companion.observe(ctx: Context): Flow<NotebookConfig?> = FleetData.observe(ctx, DATASET, own = true) { runCatching { parse(it) }.getOrNull() }

/** One blocking read of the served config (a few ms), else [NotebookConfig.DEFAULT]. */
fun NotebookConfig.Companion.current(ctx: Context): NotebookConfig = FleetData.get(ctx, DATASET, own = true) { runCatching { parse(it) }.getOrNull() } ?: DEFAULT

fun NotebookStore(file: File): NotebookStore = NotebookStore({ file.readText() }, { file.parentFile?.mkdirs(); file.writeText(it) })
