package com.diegonmarcos.superapp.notificationcenter

import com.diegonmarcos.superapp.notificationcenter.AiUsageModel.Card
import com.diegonmarcos.superapp.notificationcenter.AiUsageModel.Snapshot
import com.diegonmarcos.superapp.notificationcenter.AiUsageModel.Win
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/* The Android half of [AiUsageModel]: the notification card's words (its reset times read the phone's time zone) and the number format. */

internal actual fun usageFixed(v: Double, n: Int): String = String.format(Locale.US, "%.${n}f", v)

private fun AiUsageModel.resets(w: Win, nowMs: Long, zone: TimeZone): String {
    val fmt = SimpleDateFormat(if (w.resetsAtSec * 1000 - nowMs > 20 * 3_600_000L) "EEE HH:mm" else "HH:mm", Locale.US).apply { timeZone = zone }
    return "resets ${fmt.format(java.util.Date(w.resetsAtSec * 1000))} (${until(w.resetsAtSec * 1000 - nowMs)})"
}

/**
 * The card. [snap] is the last good read (null = none yet), [fetchedAtMs] when the app got it, [note] why the latest
 * attempt failed (blank = fine). Stale = Claude's push older than [AiUsageModel.STALE_MS], or the app's own read older than it.
 */
fun AiUsageModel.card(snap: Snapshot?, fetchedAtMs: Long, nowMs: Long, note: String = "", zone: TimeZone = TimeZone.getDefault()): Card {
    if (snap == null) return Card("AI usage", if (note.isBlank()) "reading..." else note, emptyList(), null, false)
    val c = snap.claude
    val claudeAgeMs = if (c == null || c.updatedAtSec <= 0) Long.MAX_VALUE else (nowMs - c.updatedAtSec * 1000).coerceAtLeast(0)
    val readAgeMs = (nowMs - fetchedAtMs).coerceAtLeast(0)
    val claudeStale = c != null && claudeAgeMs > AiUsageModel.STALE_MS
    val readStale = readAgeMs > AiUsageModel.STALE_MS
    val stale = claudeStale || readStale

    val five = c?.fiveHour; val seven = c?.sevenDay
    // #1543 The badge is the WEEKLY (seven_day, all models) figure: the title, the progress bar and the first four lines.
    val title = if (c == null) "Claude: no data yet"
        else "Claude week ${seven?.let { pct(it.usedPct) } ?: "-"}" + (seven?.let { " · resets " + until(it.resetsAtSec * 1000 - nowMs) } ?: "") +
            if (claudeStale || readStale) " · stale" else ""
    val or = snap.openrouter
    val text = when {
        or == null -> "OpenRouter: no data"
        !or.configured -> "OpenRouter: key not set"
        or.balanceUsd == null -> "OpenRouter: unavailable" + (or.error?.let { " ($it)" } ?: "")
        else -> "OpenRouter ${usd(or.balanceUsd)} · 24h ${or.day?.let { usd(it.usd) } ?: "-"}"
    }

    val lines = mutableListOf<String>()
    val wk = seven?.let { week(it, nowMs) }
    if (wk != null) lines += wk.lines() else lines += "Week (all models): no window"
    lines += "Week resets: " + (seven?.let { resets(it, nowMs, zone).removePrefix("resets ") } ?: "-")
    lines += "5h session: " + (five?.let { "${pct(it.usedPct)} · ${resets(it, nowMs, zone)}" } ?: "no window")
    if (c != null) {
        val rl = c.rateLimitedAtSec?.takeIf { nowMs - it * 1000 < 3_600_000L }
        lines += "Claude data: " + (if (claudeStale) "STALE, " else "") + "pushed " + ago(claudeAgeMs) + (if (rl != null) " · rate limited " + ago(nowMs - rl * 1000) else "")
    }
    if (or != null && or.configured) {
        lines += "OR balance: " + (or.balanceUsd?.let { usd(it) } ?: "-")
        lines += "OR 24h: " + spend(or.day)
        lines += "OR 7 days: " + spend(or.week)
        lines += "OR month: " + spend(or.month)
    }
    if (readStale || note.isNotBlank()) lines += "App read: " + (if (note.isNotBlank()) "$note, " else "") + "last good " + ago(readAgeMs)
    return Card(title, text, lines, seven?.usedPct?.let { it.roundToInt().coerceIn(0, 100) }, stale,
        if (wk != null) 4 else 0, wk?.alert.orEmpty())
}
