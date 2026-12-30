package com.diegonmarcos.cloudnews

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Trends of the active source: its topics, the tone line over time and the most positive and negative headlines. */
@Composable
fun TrendsView(state: FeedState, actions: FeedActions, colors: NewsColors) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 96.dp)) {
        if (!state.has("timeline") && !state.has("tone")) {
            Column(Modifier.padding(24.dp)) {
                Text(FeedText.UNAVAILABLE, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                val name = state.source?.label ?: "the current source"
                Text(FeedText.UNAVAILABLE_LEAD + name + FeedText.UNAVAILABLE_TAIL, color = colors.textSecondary, fontSize = 13.sp)
            }
            return@Column
        }
        PillRow { state.topics.forEach { t -> FeedPill(t.label, t.topic == state.trendsTopic, true, colors) { actions.trendsTopic(t.topic) } } }
        Column(Modifier.padding(horizontal = 24.dp)) {
            Label(FeedText.TONE_OVER_TIME, colors)
            when {
                !state.has("timeline") -> Quiet(FeedText.NO_TIMELINE_CAP, colors)
                state.timeline.isEmpty() -> Quiet(FeedText.NO_TIMELINE, colors)
                else -> Sparkline(state.timeline.map { it.value }, colors)
            }
            Label(FeedText.TONE_DISTRIBUTION, colors)
            when {
                !state.has("tone") -> Quiet(FeedText.NO_TONE_CAP, colors)
                state.toneRows.isEmpty() -> Quiet(FeedText.NO_TONE, colors)
                else -> {
                    val (positive, negative) = toneExtremes(state.toneRows)
                    Extreme(FeedText.POSITIVE, positive, actions, colors)
                    Extreme(FeedText.NEGATIVE, negative, actions, colors)
                }
            }
        }
    }
}

/** (x, y) fractions of the box, y from the top; a flat line gets one unit of room either side. */
fun sparklinePoints(values: List<Double>): List<Pair<Float, Float>> {
    var min = values.minOrNull() ?: return emptyList()
    var max = values.max()
    if (min == max) { min -= 1; max += 1 }
    val step = 1f / maxOf(1, values.size - 1)
    return values.mapIndexed { i, v -> i * step to (1 - (v - min) / (max - min)).toFloat() }
}

@Composable
private fun Sparkline(values: List<Double>, colors: NewsColors) {
    val line = colors.tones[toneBucket(values.last())].second
    Canvas(Modifier.fillMaxWidth().height(150.dp)) {
        val pad = 12.dp.toPx()
        val points = sparklinePoints(values).map { (x, y) -> Offset(pad + x * (size.width - 2 * pad), pad + y * (size.height - 2 * pad)) }
        val path = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        val area = Path().apply {
            addPath(path)
            lineTo(points.last().x, size.height - pad)
            lineTo(points.first().x, size.height - pad)
            close()
        }
        drawPath(area, line, alpha = 0.10f)
        drawPath(path, line, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(line, radius = 3.5.dp.toPx(), center = points.last())
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        var min = values.min()
        var max = values.max()
        if (min == max) { min -= 1; max += 1 }
        Text("min ${signless(min)}", color = colors.textMuted, fontSize = 11.sp)
        Text("max ${signless(max)}", color = colors.textMuted, fontSize = 11.sp)
    }
}

/** One decimal, a sign only when negative. */
private fun signless(v: Double): String = toneLabel(v).removePrefix("+")

@Composable
private fun Extreme(heading: String, rows: List<ToneRow>, actions: FeedActions, colors: NewsColors) {
    Label(heading, colors)
    rows.forEach { r ->
        Row(Modifier.fillMaxWidth().clickable { actions.openArticle(r.url) }.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ToneChip(r.tone, colors)
            Text(r.title, Modifier.weight(1f), color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(r.domain, color = colors.textMuted, fontSize = 11.sp)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
    }
}
