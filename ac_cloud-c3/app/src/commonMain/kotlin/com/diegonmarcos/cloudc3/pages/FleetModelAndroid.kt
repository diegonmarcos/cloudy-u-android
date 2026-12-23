package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.C3Date

/** The C3Date form of [FleetModel.daysUntilEpoch] (the callers and tests pass a date; the shared FleetModel carries no date type). */
fun FleetModel.daysUntil(date: String, today: C3Date): Long? = daysUntilEpoch(date, today.toEpochDay)
