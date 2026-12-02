package com.diegonmarcos.superapp.notificationcenter

/**
 * #2033 (point 6) EVERY line, value and action the persistent Markets badge shows, as one list. The badge
 * ([MarketsBadgeService]) posts its title, text, expanded text, info line, buttons and tap target from this, and
 * Notify > Boards > Markets draws the same list first, so the board is the badge's superset by construction.
 *
 * Line ids: [TITLE], [TEXT], [ROW] + symbol (one per declared instrument), [POWER_SAVING], [REASON] + index, [SUB_TEXT],
 * [ACTION] + button id, [TAP].
 */
object MarketsBadgeLines {
    const val TITLE = "title"
    const val TEXT = "text"
    const val ROW = "row:"
    const val POWER_SAVING = "power_saving"
    const val REASON = "reason:"
    const val SUB_TEXT = "subtext"
    const val ACTION = "action:"
    const val TAP = "tap"

    data class Line(val id: String, val text: String, val url: String? = null)
    data class Action(val id: String, val label: String, val url: String)

    data class Badge(
        val title: String, val text: String, val bigText: String, val subText: String,
        val actions: List<Action>, val tapUrl: String?, val lines: List<Line>,
    )

    fun assemble(
        title: String, noInstruments: String, subText: String, powerSaving: String?,
        instruments: List<BadgeDeclaration.Instrument>, quotes: Map<String, MarketsQuotes.Quote>,
        nowMs: Long, staleAfterMs: Long, showActions: Boolean,
        zone: java.util.TimeZone = java.util.TimeZone.getDefault(),
    ): Badge {
        val text = if (instruments.isEmpty()) noInstruments else MarketsQuotes.summary(instruments, quotes, nowMs, staleAfterMs, zone)
        // The WHY, where the owner can read it. Reasons are only present for rows that failed, so a healthy badge expands
        // to just its rows.
        val reasons = instruments.mapNotNull { quotes[it.symbol]?.reason?.takeIf(String::isNotBlank) }.distinct()
        val rows = instruments.map { it.symbol to MarketsQuotes.row(it, quotes[it.symbol], nowMs, staleAfterMs, zone) }
        val big = (rows.map { it.second } + listOfNotNull(powerSaving) + reasons).joinToString("\n")
        // Notification actions cap at five and the compact view shows three; take(4) keeps every declared instrument
        // reachable while leaving the cap alone.
        val actions = if (showActions) instruments.take(4).map { Action(BadgeModel.idOf(it.label), it.label, it.url) } else emptyList()
        val tap = instruments.firstOrNull()?.url
        val lines = ArrayList<Line>()
        lines += Line(TITLE, title)
        lines += Line(TEXT, text)
        for ((sym, r) in rows) lines += Line(ROW + sym, r)
        powerSaving?.let { lines += Line(POWER_SAVING, it) }
        reasons.forEachIndexed { i, r -> lines += Line(REASON + i, r) }
        lines += Line(SUB_TEXT, subText)
        for (a in actions) lines += Line(ACTION + a.id, a.label, a.url)
        tap?.let { lines += Line(TAP, it, it) }
        return Badge(title, text, big.ifBlank { text }, subText, actions, tap, lines)
    }
}
