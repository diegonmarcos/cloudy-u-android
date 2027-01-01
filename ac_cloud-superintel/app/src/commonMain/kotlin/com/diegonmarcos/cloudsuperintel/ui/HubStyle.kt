package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.ai.AiTheme

/* #2524 The pieces of the approved mock (4___ASSETS___/mocks/2524-mock.html): its colours, dots, badges, cards, tiles and bar. */

internal object HubColors {
    val listed = Color(0xFF22C55E)
    val absent = Color(0xFFEF4444)
    val unknown = Color(0xFF64748B)
    val warn = Color(0xFFF59E0B)
    val apiId = Color(0xFFFCD34D) to Color(0xFF2A2410)
    val score = Color(0xFFC4B5FD) to Color(0x551E1B4B)
    val health = Color(0xFF86EFAC) to Color(0x5505291A)
    val badgeOk = Color(0xFF86EFAC) to Color(0xFF14532D)
    val badgeInfo = Color(0xFF93C5FD) to Color(0xFF1E3A8A)
    val badgeOff = Color(0xFFFBBF24) to Color(0xFF3B2A12)
    val barFrom = Color(0xFF34D399)
}

internal object HubStyleTags {
    const val KPI = "hub_kpi"
    const val CAP_BAR = "hub_cap_bar"
    const val BADGE = "hub_badge_"
    const val CARD = "hub_card_"
}

@Composable
internal fun HubDot(color: Color) = Box(Modifier.size(7.dp).clip(CircleShape).background(color))

@Composable
internal fun HubBadge(text: String, colors: Pair<Color, Color>, theme: AiTheme) =
    Text(
        text, Modifier.clip(RoundedCornerShape(6.dp)).background(colors.second).padding(horizontal = 6.dp, vertical = 2.dp).testTag(HubStyleTags.BADGE + text),
        color = colors.first, style = theme.type.style(theme.type.small, FontWeight.ExtraBold), maxLines = 1,
    )

/** One "Routes to" or rule card: icon, title, line, badge. */
@Composable
internal fun HubCard(icon: String, title: String, sub: String, badge: String, colors: Pair<Color, Color>, theme: AiTheme, tag: String, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(theme.metrics.cardRadius)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(theme.colors.tile).border(theme.metrics.hairline, theme.colors.tileBorder, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 12.dp, vertical = 8.dp).testTag(HubStyleTags.CARD + tag),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(theme.colors.field), contentAlignment = Alignment.Center) { Text(icon) }
        Column(Modifier.weight(1f)) {
            Text(title, color = theme.colors.text, style = theme.type.style(theme.type.small, FontWeight.Bold))
            HubLine(sub, theme)
        }
        HubBadge(badge, colors, theme)
    }
}

/** The KPI tiles: a value over what it counts. */
@Composable
internal fun HubKpis(tiles: List<Pair<String, String>>, theme: AiTheme) {
    Row(Modifier.fillMaxWidth().testTag(HubStyleTags.KPI), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        tiles.forEach { (value, what) ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(theme.colors.tile).padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value, color = theme.colors.text, style = theme.type.style(theme.type.chatInput, FontWeight.Bold), maxLines = 1)
                Text(what, color = theme.colors.text2, style = theme.type.style(theme.type.small), textAlign = TextAlign.Center)
            }
        }
    }
}

/** The month's spend against the cap, green into amber. */
@Composable
internal fun HubCapBar(share: Float, theme: AiTheme) {
    val shape = RoundedCornerShape(4.dp)
    Box(Modifier.fillMaxWidth().height(6.dp).clip(shape).background(theme.colors.field).testTag(HubStyleTags.CAP_BAR)) {
        Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).fillMaxHeight().background(Brush.horizontalGradient(listOf(HubColors.barFrom, HubColors.warn))))
    }
}
