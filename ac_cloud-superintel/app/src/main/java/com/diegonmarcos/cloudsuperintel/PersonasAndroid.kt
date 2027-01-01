package com.diegonmarcos.cloudsuperintel

import android.content.Context
import com.diegonmarcos.superapp.fleetdata.FleetData
import kotlinx.coroutines.flow.Flow

/* The Android half of [Personas]: the served dataset. */

fun Personas.observe(ctx: Context): Flow<Personas.Served?> = FleetData.observe(ctx, DATASET, own = true) { runCatching { parseServed(it) }.getOrNull() }
fun Personas.read(ctx: Context): Personas.Served? = FleetData.get(ctx, DATASET, own = true) { runCatching { parseServed(it) }.getOrNull() }
