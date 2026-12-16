package com.diegonmarcos.superapp.notificationcenter

import com.diegonmarcos.superapp.battery.BatteryReport
import com.diegonmarcos.superapp.battery.BatteryRows
import com.diegonmarcos.superapp.battery.FullSource
import java.util.Locale

/**
 * The "Battery" badge as a pure function of the battery SoT's report:
 * [BatteryReport] in, [Card] out. It computes NOTHING — every number is the
 * report's (libs:battery BatteryTruth), and every row of the expanded body is
 * one of [BatteryRows.popup]'s, the very strings the home-screen battery popup
 * prints. The service (BatteryBadgeService.kt) only asks
 * BatteryRepository.report() and draws the Card.
 *
 * The HEADLINE is the point: while charging, the time until full; while
 * discharging, the time until empty at the average since the last charge (the
 * steadier number), else at the current rate. Estimates are h:mm, labelled "est".
 */
object BatteryBadgeModel {

    data class Card(val title: String, val text: String, val expanded: String)

    fun card(r: BatteryReport): Card = Card(title = title(r), text = collapsed(r), expanded = expanded(r))

    /**
     * #2126 / #2129 the Battery card's graphic, ALWAYS present (collapsed and expanded):
     *  - on battery: the time spent on battery since the last charge (coloured) against the estimated time left at the average
     *    power since that charge (grey), captioned "On battery 3:12" and "~5:40 left at avg 1.2 W";
     *  - on power (charging or full): the charge level (coloured) against what is left to full (grey), captioned "Charge 62%"
     *    and "38% to full · ~0:45 to full (est)" (full: "Full 100%" and "Fully charged");
     *  - no level, or nothing learned yet: the empty track with the same two captions saying so.
     */
    fun graphic(r: BatteryReport): CardGraphic.Bar {
        val x = r.reading
        if (x.levelPct !in 0..100) return CardGraphic.unknown("Level unknown", "no reading", "battery")
        if (x.onPower) {
            val left = 100 - x.levelPct
            val eta = when {
                x.full -> "Fully charged"
                x.charging && (r.toFullSource == FullSource.SYSTEM || r.toFullSource == FullSource.RATE) && r.toFullMs != null ->
                    "$left% to full · ~${BatteryRows.fmtHm(r.toFullMs!!)} (est)"
                x.charging -> "$left% to full · estimating…"
                else -> "$left% to full · plugged in, not charging"
            }
            return CardGraphic.batteryCharge(x.levelPct, x.full, (if (x.full) "Full " else "Charge ") + "${x.levelPct}%", eta)
        }
        val on = r.since?.onBatteryMs ?: 0L
        val left = r.toEmptyAtAvgMs ?: r.toEmptyMs
        val avg = r.sinceAvgW?.let { " at avg " + String.format(Locale.US, "%.1f W", Math.abs(it)) }.orEmpty()
        return CardGraphic.batteryTime(on, left, "On battery ${BatteryRows.fmtHm(on)}",
            if (left != null) "~${BatteryRows.fmtHm(left)} left$avg" else "time left: learning\u2026")
    }

    // ── the headline ─────────────────────────────────────────────────────

    fun title(r: BatteryReport): String {
        val pct = if (r.levelPct in 0..100) "${r.levelPct}%" else "--"
        return "Battery $pct · ${headline(r)}"
    }

    fun headline(r: BatteryReport): String {
        val x = r.reading
        return when {
            x.levelPct !in 0..100 -> "level unknown"
            x.full -> "Fully charged"
            x.onPower && x.charging -> when (r.toFullSource) {
                FullSource.SYSTEM, FullSource.RATE -> "~${BatteryRows.fmtHm(r.toFullMs!!)} to full (est)"
                else -> "estimating time to full…"
            }
            x.onPower -> "Plugged in, not charging"
            x.levelPct == 0 -> "Empty"
            else -> r.toEmptyAtAvgMs?.let { "~${BatteryRows.fmtHm(it)} left (est)" }
                ?: r.toEmptyMs?.let { "~${BatteryRows.fmtHm(it)} left (est, now)" }
                ?: "learning…"
        }
    }

    // ── the collapsed line ───────────────────────────────────────────────

    fun collapsed(r: BatteryReport): String {
        val x = r.reading
        return listOfNotNull(
            BatteryRows.state(x),
            BatteryRows.rate(r.ratePctH, r.rateW).takeIf { it != BatteryRows.DASH },
            x.voltageMv?.takeIf { it > 0 }?.let(BatteryRows::fmtV),
            x.tempC?.let(BatteryRows::fmtTemp),
            BatteryRows.healthText(x.health).takeIf { it != "Good" && it != "Unknown" },
        ).joinToString(" · ")
    }

    // ── the expanded body: the popup's rows, then capacity and cycles ────

    fun expanded(r: BatteryReport): String {
        val l = mutableListOf<String>()
        for (sec in BatteryRows.popup(r)) {
            l += "— ${sec.title} —"
            for (row in sec.rows) l += line(row)
        }
        l += capacityLine(r)
        l += cycleLine(r)
        l += "Estimates (est) are projections, not measurements."
        return l.joinToString("\n")
    }

    /** One row exactly as the popup prints it. */
    fun line(row: BatteryRows.Row): String = "${row.label}: ${row.value}"

    private fun capacityLine(r: BatteryReport): String {
        val counter = r.reading.counterUah?.takeIf { it > 0 }?.let { "${it / 1000} mAh" }
        val cap = r.capacityMah?.let { "$it mAh" + if (!r.capacityFromCounter) " (rated)" else "" }
        return when {
            counter != null && cap != null -> "Charge: $counter of $cap"
            counter != null -> "Charge: $counter"
            cap != null -> "Capacity: $cap"
            else -> "Charge: not available"
        }
    }

    private fun cycleLine(r: BatteryReport): String = when {
        r.systemCycles != null -> "Cycles: ${r.systemCycles}"
        r.cycleEstimate != null -> String.format(Locale.US, "Cycles: ~%.1f (est, counted since install)", r.cycleEstimate)
        else -> "Cycles: not available"
    }
}
