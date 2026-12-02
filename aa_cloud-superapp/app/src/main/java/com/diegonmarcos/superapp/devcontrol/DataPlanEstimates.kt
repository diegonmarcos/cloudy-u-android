package com.diegonmarcos.superapp.devcontrol

import com.diegonmarcos.superapp.network.DataBadgeModel
import org.json.JSONObject

/**
 * #2032 the Data Usage page's Estimations table, PURE: per source (each SIM / eSIM, then the total) the plan size, the data
 * used this cycle, the estimated total at the cycle's end (the existing month-estimate model, DataBadgeModel.forecastBytes,
 * over the plan cycle), what is still available (plan - used) and what will be left at the end (plan - estimate), with the
 * share used and a warning when the estimate passes the plan. A plan that is unlimited reads "unlimited"; a SIM with no plan
 * reads "no plan set"; neither is ever drawn as 0.
 *
 * The plan comes from Cloud Dialer (its sim/allowances op, the store Configs > SIM edits): [parseDialer] reads that answer.
 */
object DataPlanEstimates {

    /** One SIM's plan as Cloud Dialer answers it. [bytes] null with [unlimited] false = no plan set. */
    data class Plan(
        val key: String, val slot: Int, val subscriptionId: Int?, val carrier: String, val embedded: Boolean,
        val text: String, val bytes: Long?, val unlimited: Boolean, val cycleStartMs: Long, val cycleEndMs: Long,
    )

    fun parseDialer(body: String?): List<Plan>? = runCatching {
        val a = JSONObject(body ?: return null).getJSONArray("sims")
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Plan(
                key = o.getString("key"), slot = o.optInt("slot"),
                subscriptionId = if (o.isNull("subscriptionId")) null else o.getInt("subscriptionId"),
                carrier = o.optString("carrier"), embedded = o.optBoolean("embedded"),
                text = o.optString("allowance"),
                bytes = if (o.isNull("allowanceBytes")) null else o.getLong("allowanceBytes"),
                unlimited = o.optBoolean("unlimited"),
                cycleStartMs = o.optLong("cycleStartMs"), cycleEndMs = o.optLong("cycleEndMs"),
            )
        }
    }.getOrNull()

    enum class PlanKind { SIZED, UNLIMITED, NONE }

    data class Row(
        val source: String,
        val kind: PlanKind,
        val plan: Long?,
        val used: Long,
        val estimate: Long?,
        /** plan - used; null without a sized plan. */
        val available: Long?,
        /** plan - estimate; negative = the estimate passes the plan. */
        val leftAtEnd: Long?,
        /** used / plan in %, null without a sized plan. */
        val usedPct: Int?,
        val estimatePct: Int?,
        /** The estimate passes the plan: drawn in the warning colour. */
        val over: Boolean,
        /** False when [used] is the combined mobile figure (Android cannot split it per SIM here). */
        val exact: Boolean,
    )

    /** The estimate at the end of the cycle [startMs, endMs) from [used] so far at [nowMs] (null on the first day: learning). */
    fun estimate(used: Long, startMs: Long, endMs: Long, nowMs: Long): Long? =
        DataBadgeModel.forecastBytes(used, nowMs - startMs, endMs - startMs)

    fun row(source: String, kind: PlanKind, plan: Long?, used: Long, estimate: Long?, exact: Boolean = true): Row {
        val sized = kind == PlanKind.SIZED && plan != null && plan > 0
        val pct = { v: Long -> if (sized) (v * 100 / plan!!).toInt() else null }
        return Row(
            source, if (kind == PlanKind.SIZED && !sized) PlanKind.NONE else kind, if (sized) plan else null, used, estimate,
            available = if (sized) plan!! - used else null,
            leftAtEnd = if (sized && estimate != null) plan!! - estimate else null,
            usedPct = pct(used), estimatePct = estimate?.let { pct(it) },
            over = sized && estimate != null && estimate > plan!!,
            exact = exact,
        )
    }

    fun kindOf(p: Plan?): PlanKind = when {
        p == null -> PlanKind.NONE
        p.unlimited -> PlanKind.UNLIMITED
        p.bytes != null && p.bytes > 0 -> PlanKind.SIZED
        else -> PlanKind.NONE
    }

    /**
     * The total row over every SIM row: used and estimate summed; the plan is the sum of the sized plans, unlimited when any
     * SIM is unlimited, none when no SIM has a plan. Used is not double-counted when the per-SIM figures are the combined one.
     */
    fun total(rows: List<Row>, combinedUsed: Long, combinedEstimate: Long?): Row {
        val anyUnlimited = rows.any { it.kind == PlanKind.UNLIMITED }
        val sized = rows.filter { it.kind == PlanKind.SIZED }
        val exact = rows.all { it.exact }
        val used = if (exact) rows.sumOf { it.used } else combinedUsed
        val est = if (exact) rows.mapNotNull { it.estimate }.takeIf { it.size == rows.size }?.sum() else combinedEstimate
        val kind = when { anyUnlimited -> PlanKind.UNLIMITED; sized.isNotEmpty() -> PlanKind.SIZED; else -> PlanKind.NONE }
        return row("Total", kind, sized.sumOf { it.plan ?: 0L }.takeIf { it > 0 }, used, est, exact)
    }

    /** What a size field accepts (the Dialer's own rule): "20 GB", "500 MB", a bare 20 (GB), "unlimited", or empty to clear. */
    fun validPlanText(t: String): Boolean {
        val v = t.trim()
        if (v.isEmpty() || v.equals("unlimited", true)) return true
        return Regex("""^\s*([\d.,]+)\s*([KMGT]?B)?\s*$""", RegexOption.IGNORE_CASE).matches(v) &&
            v.replace(Regex("[^\\d.,]"), "").replace(',', '.').toDoubleOrNull() != null
    }
}
