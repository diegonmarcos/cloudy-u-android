package com.diegonmarcos.superapp.boards.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.ops.charts.OpsAxisSide
import com.diegonmarcos.superapp.ops.charts.OpsDayGroup
import com.diegonmarcos.superapp.ops.charts.OpsTimeArrow
import com.diegonmarcos.superapp.ops.charts.OpsTimeAxisGlyph
import com.diegonmarcos.superapp.ops.charts.OpsTimeBars
import com.diegonmarcos.superapp.ops.charts.OpsTimeChart
import com.diegonmarcos.superapp.ops.charts.OpsTimeGlyph
import com.diegonmarcos.superapp.ops.charts.OpsTimeLegend
import com.diegonmarcos.superapp.ops.charts.OpsTimeLine
import com.diegonmarcos.superapp.ops.charts.OpsTimeMarker
import com.diegonmarcos.superapp.ops.charts.OpsTimePanel
import com.diegonmarcos.superapp.ops.charts.OpsTimeSpan
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * #2106 Notify > Boards > Weather > Charts: three meteogram charts in the look of yr.no's, drawn natively by the shared
 * [OpsTimeChart] (libs:ops) from [WeatherCharts.shape]. Theme tokens only ([LocalKitPalette]; WeatherChartsStyleGuardTest holds it):
 *  1. Temperature (°C, left) as a curve with the forecast icons along it, precipitation amount (mm, right) as bars;
 *  2. Wind (the board's km/h) as a curve, the gust as a dashed curve where MET sends it, the direction arrows under the axis;
 *  3. Sea level (tides, with high / low markers), swell height and wave height (m), swell arrows with their period and wave arrows,
 *     sunrise / sunset on the axis and daylight shading; "no sea data here" inland (the sun part is still drawn).
 * Each chart has the day-grouped hour axis, horizontal scroll and a legend; the sources are named under the charts.
 */
object WeatherChartsView {
    private val HM = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    private fun hm(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).format(HM)

    @Composable
    fun Charts(m: WeatherBoard.Model, seaFetch: WeatherSea.SeaFetch = WeatherSea.SeaFetch.IDLE, onRetrySea: () -> Unit = {}) {
        val p = LocalKitPalette.current
        // one plate in the palette's own surface: the tokens read on it in a light and in a dark theme alike
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).padding(8.dp).testTag(WeatherBoardTags.CHARTS),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val f = m.full
            if (f == null) {
                Text(stringResource(R.string.wxboard_ch_none), color = p.textSecondary, fontSize = KitDensity.body,
                    modifier = Modifier.testTag(WeatherBoardTags.CHARTS_NONE))
                return@Column
            }
            val d = remember(f, m.extras, m.zone) { WeatherCharts.shape(f, m.extras, m.zone) }
            val days = d.axis.days.map { OpsDayGroup(it.label, it.from, it.to) }
            val labels = d.axis.hourLabels

            // 1. temperature + precipitation + forecast icons
            Title(stringResource(R.string.wxboard_ch_meteo))
            OpsTimeChart(labels, days, listOf(
                OpsTimePanel("meteo", height = 190.dp, leftUnit = "°C", rightUnit = "mm",
                    lines = listOf(OpsTimeLine(stringResource(R.string.wxboard_lg_temp), d.tempC, p.bad, width = 2.5.dp)),
                    bars = listOf(OpsTimeBars(stringResource(R.string.wxboard_lg_precip), d.precipMm, p.accent, OpsAxisSide.RIGHT)),
                    glyphs = d.icons.map { OpsTimeGlyph(it.index.toFloat(), it.glyph, it.tempC) },
                    leftMinSpan = 6.0, rightMinSpan = 2.0),
            ), listOf(
                OpsTimeLegend(stringResource(R.string.wxboard_lg_temp), p.bad),
                OpsTimeLegend(stringResource(R.string.wxboard_lg_precip), p.accent, OpsTimeLegend.Kind.BAR),
            ), tag = WeatherBoardTags.chart("meteo"))

            // 2. wind strength (+ gust) with direction arrows
            Title(stringResource(R.string.wxboard_ch_wind))
            val wind = stringResource(R.string.wxboard_lg_wind)
            val gust = stringResource(R.string.wxboard_lg_gust)
            OpsTimeChart(labels, days, listOf(
                OpsTimePanel("wind", height = 130.dp, leftUnit = "km/h",
                    lines = listOfNotNull(OpsTimeLine(wind, d.windKmh, p.warn, width = 2.5.dp),
                        if (d.hasGust) OpsTimeLine(gust, d.gustKmh, p.warn, dashed = true) else null),
                    arrows = d.windToDeg.mapIndexedNotNull { i, deg -> if (i % WeatherCharts.ICON_STEP != 0) null else deg?.let { OpsTimeArrow(i.toFloat(), it, p.textPrimary) } },
                    leftZeroBased = true, leftMinSpan = 10.0),
            ), listOfNotNull(OpsTimeLegend(wind, p.warn), if (d.hasGust) OpsTimeLegend(gust, p.warn, OpsTimeLegend.Kind.DASHED) else null),
                tag = WeatherBoardTags.chart("wind"))

            // 3. tides, swell, waves, sun
            Title(stringResource(R.string.wxboard_ch_sea))
            val sea = d.sea
            val seaNote = WeatherSea.note(m.extras, sea != null, seaFetch)
            val noSea = seaText(seaNote, m.extras)
            val tide = stringResource(R.string.wxboard_lg_tide); val swell = stringResource(R.string.wxboard_lg_swell)
            val waves = stringResource(R.string.wxboard_lg_wave); val day = stringResource(R.string.wxboard_lg_daylight)
            val rise = stringResource(R.string.wxboard_lg_sunrise); val set = stringResource(R.string.wxboard_lg_sunset)
            val shade = p.warn.copy(alpha = 0.14f)
            OpsTimeChart(labels, days, listOf(
                OpsTimePanel("sea", height = 170.dp, leftUnit = "m",
                    lines = if (sea == null) emptyList() else listOf(
                        OpsTimeLine(tide, sea.level, p.accent, width = 2.5.dp, fill = true),
                        OpsTimeLine(swell, sea.swellH, p.ok),
                        OpsTimeLine(waves, sea.waveH, p.textPrimary, dashed = true)),
                    markers = d.tides.map { OpsTimeMarker(it.index, it.heightM,
                        (if (it.high) "▲ " else "▼ ") + hm(it.epochMs, m.zone) + String.format(Locale.US, " %.2f", it.heightM), p.accent, above = it.high) },
                    spans = d.daylight.map { OpsTimeSpan(it.from, it.to, shade) },
                    axisGlyphs = d.sun.map { OpsTimeAxisGlyph(it.index, if (it.rise) "🌅" else "🌇", hm(it.epochMs, m.zone)) },
                    arrows = if (sea == null) emptyList() else
                        sea.swellToDeg.mapIndexedNotNull { i, deg -> if (i % 3 != 0) null else deg?.let {
                            OpsTimeArrow(i.toFloat(), it, p.ok, row = 0, label = sea.swellPeriod[i]?.let { s -> String.format(Locale.US, "%.0fs", s) } ?: "") } } +
                        sea.waveToDeg.mapIndexedNotNull { i, deg -> if (i % 3 != 0) null else deg?.let {
                            OpsTimeArrow(i.toFloat(), it, p.textPrimary, row = 1, label = sea.wavePeriod[i]?.let { s -> String.format(Locale.US, "%.0fs", s) } ?: "") } },
                    leftMinSpan = 1.0, note = noSea),
            ), listOfNotNull(
                if (sea != null) OpsTimeLegend(tide, p.accent) else null,
                if (sea != null) OpsTimeLegend(swell, p.ok) else null,
                if (sea != null) OpsTimeLegend(waves, p.textPrimary, OpsTimeLegend.Kind.DASHED) else null,
                OpsTimeLegend(day, shade, OpsTimeLegend.Kind.SPAN),
                OpsTimeLegend(rise, p.textPrimary, OpsTimeLegend.Kind.GLYPH, "🌅"),
                OpsTimeLegend(set, p.textPrimary, OpsTimeLegend.Kind.GLYPH, "🌇"),
            ), tag = WeatherBoardTags.chart("sea"))
            if (noSea != null) Text(noSea, color = p.textSecondary, fontSize = KitDensity.caption,
                modifier = Modifier.padding(start = 4.dp).testTag(WeatherBoardTags.SEA_NONE))
            if (seaNote == WeatherSea.SeaNote.NOT_FETCHED_RETRY || seaNote == WeatherSea.SeaNote.ERROR_RETRY)
                Text(stringResource(R.string.wxboard_sea_retry), color = p.accent, fontSize = KitDensity.body, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp).clickable { onRetrySea() }.testTag(WeatherBoardTags.SEA_RETRY))

            Text(stringResource(R.string.wxboard_ch_note, WeatherFull.SOURCE, WeatherSea.SUN_SOURCE, WeatherSea.SEA_SOURCE),
                color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 4.dp, top = 2.dp))
        }
    }

    /** #2106 the line the sea parts show for [note] (null = sea values are drawn). */
    @Composable
    fun seaText(note: WeatherSea.SeaNote, extras: WeatherSea.Extras?): String? = when (note) {
        WeatherSea.SeaNote.OK -> null
        WeatherSea.SeaNote.FETCHING, WeatherSea.SeaNote.NOT_FETCHED_RETRY -> stringResource(R.string.wxboard_sea_pending)
        WeatherSea.SeaNote.NO_SEA -> stringResource(R.string.wxboard_sea_none)
        WeatherSea.SeaNote.ERROR_RETRY -> stringResource(R.string.wxboard_sea_error, extras?.error ?: WeatherSea.SEA_SOURCE)
    }

    @Composable
    private fun Title(text: String) {
        val p = LocalKitPalette.current
        Text(text, color = p.textPrimary, fontSize = KitDensity.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
    }
}
