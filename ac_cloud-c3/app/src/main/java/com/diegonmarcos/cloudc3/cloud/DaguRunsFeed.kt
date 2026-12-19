package com.diegonmarcos.cloudc3.cloud
/* #648 MOVED from aa_cloud-superapp with the c3 pages. #2207 stage B: this file is the pure half (the run type and its parser), shared with the wasm page; the network half is DaguRunsFeedLoad. */

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Instant

/**
 * Dagu run-HISTORY feed: `GET /api/v1/dag-runs?limit=N`, the cross-DAG
 * run stream — as opposed to `ab_cloud-libs-shared`'s `DaguClient.listDags()`,
 * which returns only the LATEST run per DAG (one row per registered
 * workflow, not a run history). Confirmed against the live server
 * (2026-09-06): the endpoint already answers most-recent-first and
 * honors `limit` server-side, so no client-side re-sort is needed.
 *
 * Deliberately its own tiny client rather than a method added to the
 * shared `DaguClient` — this task is scoped to edits under
 * aa_cloud-superapp/ only. It still shares the server URL and bearer
 * token via the same [com.diegonmarcos.superapp.ops.dagu.DaguPrefs] the
 * native Dagu page uses, so there remains one Dagu config on the device.
 */
object DaguRunsFeed {
    data class Run(
        val name: String,
        val status: Int,
        val startedAtMs: Long,
        val finishedAtMs: Long,
    )

    /** The `dagRuns` of the `GET /api/v1/dag-runs` answer; an answer without the array is no runs. */
    fun parseRuns(body: String): List<Run> {
        val arr = ((Json.parseToJsonElement(body) as JsonObject)["dagRuns"] as? JsonArray) ?: return emptyList()
        return arr.map { it as JsonObject }.map { o ->
            Run(
                name         = o.str("name"),
                status       = o.str("status").toIntOrNull() ?: 0,
                startedAtMs  = parseEpochMs(o.str("startedAt")),
                finishedAtMs = parseEpochMs(o.str("finishedAt")),
            )
        }
    }

    private fun JsonObject.str(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()

    private fun parseEpochMs(raw: String): Long = runCatching { Instant.parse(raw).toEpochMilliseconds() }.getOrDefault(0L)
}
