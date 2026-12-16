package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.notificationcenter.CardGraphic

/** The bar's height and the columns' chart height, dp: the notification draws the same proportions (CardGraphicNotif). */
internal const val GRAPHIC_BAR_DP = 12
internal const val GRAPHIC_COLUMNS_DP = 64

/**
 * #2126 the card's rendering of [CardGraphic]: the coloured used part, the grey remaining part and the two captions under
 * the ends (a bar, Saily's "1 GB left out of 5 GB"), or one vertical column per forecast day. The graphic is read back from
 * the badge's own notification ([CardGraphic.EXTRA]), so the card draws exactly what the notification centre carries.
 */
internal fun graphicRow(g: CardGraphic.G, tag: String?): CardRow = {
    val t = if (tag != null) Modifier.testTag(tag) else Modifier
    when (g) {
        // #2142 / #2143 a card with two graphics: each drawn by its own row, in order (the first is the card's original graphic)
        is CardGraphic.Stack -> Column(Modifier.fillMaxWidth().then(t)) { for (item in g.items) graphicRow(item, null)() }
        // #2143 an hourly chart: the notification's own drawing (CardGraphicNotif.render), so the card shows what the notification carries
        is CardGraphic.Series -> {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val bmp = androidx.compose.runtime.remember(g) { com.diegonmarcos.superapp.notificationcenter.CardGraphicNotif.render(ctx, g, night = true) }
            androidx.compose.foundation.Image(bmp.asImageBitmap(), contentDescription = g.left + " " + g.right, contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth().padding(start = NotifCard.pad, end = NotifCard.pad, top = 10.dp).then(t))
        }
        // #2136 one row per peer: status dot, fleet name (+ grey "(retired)"), handshake age, traffic sparkline
        is CardGraphic.PeerRows -> Column(Modifier.fillMaxWidth().padding(start = NotifCard.pad, end = NotifCard.pad, top = 10.dp).then(t)) {
            for (p in g.peers) Row(Modifier.fillMaxWidth().height(22.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(p.color)))
                Text(p.name, color = NotifCard.body, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).weight(1f, fill = false))
                if (p.note.isNotEmpty()) Text(p.note, color = Color(CardGraphic.GREY), fontSize = NotifCard.metaSp, fontFamily = NotifCard.font,
                    maxLines = 1, modifier = Modifier.padding(start = 4.dp))
                // where the status was read: direct, via hub, hub unread
                if (p.path.isNotEmpty()) Text(p.path, color = Color(CardGraphic.GREY), fontSize = NotifCard.metaSp,
                    fontFamily = NotifCard.font, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                Box(Modifier.weight(1f))
                Text(p.age, color = NotifCard.meta, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font, maxLines = 1,
                    modifier = Modifier.padding(end = 8.dp))
                sparkline(p.spark, Color(p.color))
            }
        }
        is CardGraphic.Bar -> Column(Modifier.fillMaxWidth().padding(start = NotifCard.pad, end = NotifCard.pad, top = 10.dp).then(t)) {
            Row(Modifier.fillMaxWidth().height(GRAPHIC_BAR_DP.dp).clip(CircleShape).background(Color(CardGraphic.TRACK))) {
                var used = 0f
                for (s in g.segments) {
                    val f = s.frac.coerceIn(0f, 1f).coerceAtMost((1f - used).coerceAtLeast(0f))
                    if (f > 0.0001f) { Box(Modifier.weight(f).fillMaxHeight().background(Color(s.color))); used += f }
                }
                if (1f - used > 0.0001f) Box(Modifier.weight(1f - used).fillMaxHeight())
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(g.left, color = NotifCard.body, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(g.right, color = NotifCard.meta, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).padding(start = 8.dp))
            }
        }
        is CardGraphic.Columns -> Row(Modifier.fillMaxWidth().height((GRAPHIC_COLUMNS_DP + 56).dp)
            .padding(start = NotifCard.pad, end = NotifCard.pad, top = 10.dp).then(t), horizontalArrangement = Arrangement.SpaceEvenly) {
            for (c in g.cols) Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(c.top, color = NotifCard.body, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font, maxLines = 1)
                Box(Modifier.padding(vertical = 3.dp).width(18.dp).height((GRAPHIC_COLUMNS_DP * c.frac.coerceIn(0.05f, 1f)).dp)
                    .clip(RoundedCornerShape(9.dp)).background(Color(c.color)))
                Text(c.label, color = NotifCard.meta, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font, maxLines = 1)
            }
        }
    }
}

/** #2136 the traffic sparkline of a peer row: a baseline and one thin bar per sample (fixed width and pitch, newest at the right), as tall as its share of the peer's own peak. */
@androidx.compose.runtime.Composable
internal fun sparkline(spark: List<Float>, color: Color) {
    Canvas(Modifier.width(72.dp).height(16.dp)) {
        val pitch = CardGraphic.SPARK_PITCH_DP.dp.toPx(); val bar = CardGraphic.SPARK_BAR_DP.dp.toPx()
        drawRect(color.copy(alpha = 0.3f), Offset(0f, size.height - 1f), Size(size.width, 1f))
        val bars = CardGraphic.sparkTail(spark, (size.width / pitch).toInt())
        bars.forEachIndexed { i, v ->
            val right = size.width - pitch * (bars.size - 1 - i)
            val bh = (size.height * v.coerceIn(0f, 1f)).coerceAtLeast(1f)
            drawRect(color, Offset(right - bar, size.height - bh), Size(bar, bh))
        }
    }
}
