package com.diegonmarcos.cloudme

import org.json.JSONObject

/** The org.json caller's door to [GeoStats] (commonMain). */
fun GeoStats.compute(g: JSONObject, defs: List<LedgerDef>, d: LedgerData): GeoSummary = compute(parseJson(g.toString()) as kotlinx.serialization.json.JsonObject, defs, d)
