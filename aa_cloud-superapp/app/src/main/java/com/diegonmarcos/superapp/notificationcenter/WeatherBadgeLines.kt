package com.diegonmarcos.superapp.notificationcenter

import android.content.Context
import com.diegonmarcos.superapp.daytimelines.WeatherRows
import java.util.Locale

/**
 * #2033 (point 5, amendment 2) EVERY line, value and action the persistent Weather badge shows, as one list. The badge
 * ([WeatherBadgeService.build]) posts its title, text and expanded text from this list, and Notify > Boards > Weather
 * draws the same list first, so the board is a superset of the badge by construction: a line added here shows on both.
 *
 * Line ids are stable ([TITLE], [TEXT], [ROW] + WeatherRows id, [HOURLY], [POSITION], [ACTION], [SUB_TEXT], [TAP]); the
 * board tags each drawn line with its id and the badge-to-board parity test compares them.
 */
object WeatherBadgeLines {
    const val TITLE = "title"
    const val TEXT = "text"
    const val ROW = "row:"
    const val HOURLY = "hourly"
    const val POSITION = "position"
    const val ACTION = "action"
    const val SUB_TEXT = "subtext"
    const val TAP = "tap"
    const val SUB_TEXT_VALUE = "Cloud SA - Weather"

    data class Line(val id: String, val text: String)

    /** What the badge posts: [lines] in shade order, [bigText] the expanded text (null = the badge has no expanded text). */
    data class Badge(val face: WeatherFace.Face, val lines: List<Line>, val bigText: String?, val action: WeatherFace.Action?)

    /** The hour-by-hour line: every 3rd hour, "09h 12°   12h 14°". */
    fun hourly(f: WeatherModel.Forecast): String = f.hours.filter { it.first % 3 == 0 }
        .joinToString("   ") { (h, t) -> String.format(Locale.US, "%02dh %.0f°", h, t) }

    /**
     * The expanded text exactly as the badge has always posted it: the text, the seven rows (when the day snapshot loaded),
     * then the hourly line and the position line (only with the hourly line), blank-line separated.
     */
    fun bigText(text: String, rowsText: String, hourly: String?, position: String?): String? {
        if (hourly != null) {
            val pos = position?.let { "\n" + it }.orEmpty()
            return if (rowsText.isEmpty()) "$text\n\n$hourly$pos" else "$text\n\n$rowsText\n\n$hourly$pos"
        }
        return if (rowsText.isNotEmpty()) "$text\n\n$rowsText" else null
    }

    /** Pure assembly from the parts (unit tested without a Context). */
    fun assemble(face: WeatherFace.Face, rows: List<WeatherRows.Row>?, hourly: String?, position: String?, tapUrl: String,
                 action: WeatherFace.Action?): Badge {
        val rowsText = rows?.let { WeatherRows.notificationText(it) }.orEmpty()
        val lines = ArrayList<Line>()
        lines += Line(TITLE, face.title)
        lines += Line(TEXT, face.text)
        rows?.forEach { r -> lines += Line(ROW + r.id, "${r.left.label}: ${r.left.value}  |  ${r.right.label}: ${r.right.value}") }
        if (hourly != null) {
            lines += Line(HOURLY, hourly)
            position?.let { lines += Line(POSITION, it) }
        }
        face.actionLabel?.takeIf { face.action != null }?.let { lines += Line(ACTION, it) }
        lines += Line(SUB_TEXT, SUB_TEXT_VALUE)
        lines += Line(TAP, tapUrl)
        return Badge(face, lines, bigText(face.text, rowsText, hourly, position), action)
    }

    /** The badge for [state]: [snap] is the day snapshot (null before it loads), [showHourly] the badge's own customization. */
    fun of(ctx: Context, state: WeatherFace.State, snap: com.diegonmarcos.superapp.daytimelines.DayRepo.Snapshot?,
           showHourly: Boolean, nowMs: Long): Badge {
        val face = WeatherFace.of(ctx, state)
        val today = (state as? WeatherFace.State.Forecast)?.today
        val hourly = if (today != null && showHourly && today.forecast.hours.isNotEmpty()) hourly(today.forecast) else null
        val pos = (state as? WeatherFace.State.Forecast)?.fix?.let { WeatherFace.position(ctx, it, nowMs) }
        return assemble(face, snap?.let { WeatherRows.rows(it) }, hourly, pos,
            BadgeClick.weatherUrl(today?.lat, today?.lon), face.action)
    }
}
