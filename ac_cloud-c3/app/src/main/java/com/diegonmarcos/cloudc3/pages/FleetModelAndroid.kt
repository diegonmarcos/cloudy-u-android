package com.diegonmarcos.cloudc3.pages

/** The java.time form of [FleetModel.daysUntilEpoch] (the Android callers and tests pass a LocalDate; the wasm-shared FleetModel carries no java.time). */
fun FleetModel.daysUntil(date: String, today: java.time.LocalDate): Long? = daysUntilEpoch(date, today.toEpochDay())
