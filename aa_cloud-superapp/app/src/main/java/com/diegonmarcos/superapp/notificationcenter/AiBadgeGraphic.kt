package com.diegonmarcos.superapp.notificationcenter

/**
 * #2129 the AI card's graphic ([CardGraphic]): ALWAYS present, a pure function of the figures the card already shows.
 *  1. Claude's weekly quota (seven_day, the card's headline): used % coloured against what is left, "Week 58% used" and
 *     "42% left · resets in 4d 3h".
 *  2. No weekly window but an OpenRouter month spend: the month's USD against the budget (the badge's `budget_usd` option,
 *     default [CardGraphic.DEFAULT_BUDGET_USD]), "$4.20 used" and "$15.80 left of $20".
 *  3. Nothing read yet or the read failed: the empty track naming the real reason ([note], the client's own error text).
 */
object AiBadgeGraphic {
    fun graphic(snap: AiUsageModel.Snapshot?, nowMs: Long, note: String, budgetUsd: Double): CardGraphic.Bar {
        val seven = snap?.claude?.sevenDay
        if (seven != null) {
            val used = seven.usedPct.coerceIn(0.0, 100.0)
            return CardGraphic.aiQuota(used / 100.0, "Week ${AiUsageModel.pct(used)} used",
                "${AiUsageModel.pct(100.0 - used)} left · resets " + AiUsageModel.until(seven.resetsAtSec * 1000 - nowMs))
        }
        val month = snap?.openrouter?.takeIf { it.configured }?.month
        if (month != null) {
            val left = (budgetUsd - month.usd).coerceAtLeast(0.0)
            return CardGraphic.aiQuota(month.usd / budgetUsd, "${AiUsageModel.usd(month.usd)} used this month",
                "${AiUsageModel.usd(left)} left of ${AiUsageModel.usd(budgetUsd).removeSuffix(".00")}")
        }
        return CardGraphic.unknown(if (snap == null) "No usage data yet" else "No weekly window", note.ifBlank { "reading…" }, "ai")
    }
}
