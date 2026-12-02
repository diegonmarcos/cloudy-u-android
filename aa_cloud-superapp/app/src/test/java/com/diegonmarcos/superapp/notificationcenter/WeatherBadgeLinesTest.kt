package com.diegonmarcos.superapp.notificationcenter

import com.diegonmarcos.superapp.daytimelines.WeatherRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2033 the badge's lines moved into WeatherBadgeLines (the list the Weather board draws). The expanded text the badge posts
 * must be byte-identical to what WeatherBadgeService built before the move ([legacy] is that code, copied verbatim).
 */
class WeatherBadgeLinesTest {

    /** WeatherBadgeService.build before #2033: the expanded text, or null when it set no BigTextStyle. */
    private fun legacy(text: String, rowsText: String, hourly: String?, pos: String?): String? {
        var big: String? = null
        if (rowsText.isNotEmpty() && hourly == null) big = "$text\n\n$rowsText"
        if (hourly != null) {
            val p = pos?.let { "\n" + it }.orEmpty()
            big = if (rowsText.isEmpty()) "$text\n\n$hourly$p" else "$text\n\n$rowsText\n\n$hourly$p"
        }
        return big
    }

    private val face = WeatherFace.Face("12° · 💧40% - Oslo", "Max 14° · Min 6°", null, null)
    private val rows = WeatherRows.rows(null)
    private val rowsText = WeatherRows.notificationText(rows)

    @Test fun `the expanded text is unchanged in every case`() {
        for (r in listOf(rowsText, "")) for (h in listOf("09h 7°   12h 10°", null)) for (p in listOf("Position: network, 3 min ago", null))
            assertEquals("rows=${r.isNotEmpty()} hourly=$h pos=$p", legacy(face.text, r, h, p), WeatherBadgeLines.bigText(face.text, r, h, p))
        assertNull(WeatherBadgeLines.bigText(face.text, "", null, "x"))
    }

    @Test fun `the lines carry the title, text, every row, hourly, position, info line and tap target`() {
        val b = WeatherBadgeLines.assemble(face, rows, "09h 7°", "Position: network, now", "https://www.yr.no/en", null)
        val ids = b.lines.map { it.id }
        assertEquals(listOf("title", "text") + rows.map { "row:" + it.id } + listOf("hourly", "position", "subtext", "tap"), ids)
        assertEquals(b.bigText, WeatherBadgeLines.bigText(face.text, rowsText, "09h 7°", "Position: network, now"))
        // every line of the expanded text is one of the lines
        for (l in b.bigText!!.split("\n").filter { it.isNotBlank() }) assertTrue(l, b.lines.any { it.text == l })
    }

    @Test fun `a face with a button carries the action line, the position only rides with the hourly line`() {
        val f = WeatherFace.Face("Weather", "Location is off", WeatherFace.Action.LOCATION_SETTINGS, "Turn on location")
        val b = WeatherBadgeLines.assemble(f, null, null, "Position: x", "https://www.yr.no/en", f.action)
        assertEquals(listOf("title", "text", "action", "subtext", "tap"), b.lines.map { it.id })
        assertEquals("Turn on location", b.lines.first { it.id == "action" }.text)
        assertNull(b.bigText)
    }

    @Test fun `the hourly line is every third hour`() {
        val f = WeatherModel.Forecast(10.0, 14.0, 6.0, 40, listOf(8 to 7.0, 9 to 7.4, 10 to 8.0, 12 to 10.2))
        assertEquals("09h 7°   12h 10°", WeatherBadgeLines.hourly(f))
    }
}
