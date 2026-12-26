package com.diegonmarcos.cloudsearch.core.agents

import java.time.Instant
import java.time.ZoneId

/** The calendar day [nowMs] falls on in [zone], as `2026-10-08` (what the day's spend is filed under). */
fun BudgetLedger.Companion.dayKey(nowMs: Long, zone: ZoneId): String = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().toString()
