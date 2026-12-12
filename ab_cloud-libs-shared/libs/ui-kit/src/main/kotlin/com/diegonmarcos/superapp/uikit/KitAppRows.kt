package com.diegonmarcos.superapp.uikit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * #2093 The metrics of the four communication apps' OWN list rows, one object per app, each value copied from the app's source and pinned to it by a
 * parity test (SuperApp `InboxesAppRows2093Test` reads these files and compares). Cloud Mail, Cloud Dialer, Messenger (Element X) and Cloud Chat
 * (Mattermost React Native) cannot link their row into another APK (Views, React Native, an Element X module graph), so the row is drawn here from the
 * same numbers; Cloud SuperIntel's own row is [KitChatRow] itself (moved, not copied).
 */
object KitAppRowSpec {
    /** Cloud Mail's folder drawer row: ac_cloud-mail `ui/PaneLayout.kt` (DRAWER_ROW_HEIGHT_DP, FOLDER_LABEL_TEXT_SIZE_SP, FOLDER_LABEL_LINE_HEIGHT_SP) + `InboxScreen.kt` drawer (indent 16 per depth, 24 icon slot, label `%1$s  (%2$d)`). */
    object Mail { const val ROW_DP = 32; const val LABEL_SP = 12; const val LINE_SP = 16; const val INDENT_DP = 16; const val ICON_DP = 24; const val SIDE_DP = 12 }
    /** Cloud Dialer's Recents row: ac_cloud-dialer `res/layout/item_recent_call.xml` (card margins 12 / 4, avatar 40, min height 64, bold name, missed-call type icon, red missed colour). */
    object Dialer { const val AVATAR_DP = 40; const val MARGIN_H_DP = 12; const val MARGIN_V_DP = 4; const val MIN_DP = 64; const val PAD_V_DP = 16; const val GAP_DP = 8 }
    /** Messenger's room list row: Element X `RoomSummaryRow.kt` (minHeight 84, padding 16 / 11, avatar 52, gap 16, unread atom 12). */
    object Messenger { const val MIN_DP = 84; const val PAD_H_DP = 16; const val PAD_V_DP = 11; const val AVATAR_DP = 52; const val GAP_DP = 16; const val INDICATOR_DP = 12 }
    /** Cloud Chat's channel row: Mattermost `components/channel_item/channel_item.tsx` (ROW_HEIGHT 40, icon 24 + 12) and `components/badge/index.tsx` (22 high, min 26, 12sp). */
    object Chat { const val ROW_DP = 40; const val ICON_DP = 24; const val ICON_GAP_DP = 12; const val BADGE_DP = 22; const val BADGE_MIN_DP = 26; const val BADGE_SP = 12; const val LABEL_SP = 16 }
}

/** The colours a host gives an app row (the board passes its own palette; each app's row keeps its own shape). */
data class KitAppRowColors(val title: Color, val meta: Color, val badge: Color, val onBadge: Color, val accent: Color)

/** Cloud Mail folder row: indent by depth, folder glyph, `Name  (n)` at 12 / 16 sp, 32 dp high (the drawer's own row, DRAWER_ROW_HEIGHT_DP). */
@Composable
fun KitMailFolderRow(name: String, unread: Int, depth: Int, onClick: () -> Unit, colors: KitAppRowColors, modifier: Modifier = Modifier, time: String = "") {
    val label = if (unread > 0) "$name  ($unread)" else name
    Row(modifier.fillMaxWidth().height(KitAppRowSpec.Mail.ROW_DP.dp).clickable(onClick = onClick)
        .padding(horizontal = KitAppRowSpec.Mail.SIDE_DP.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width((depth * KitAppRowSpec.Mail.INDENT_DP).dp))
        Canvas(Modifier.size(KitAppRowSpec.Mail.ICON_DP.dp)) {
            val w = size.width; val h = size.height
            drawRect(colors.meta, Offset(w * 0.12f, h * 0.30f), Size(w * 0.76f, h * 0.48f))
            drawRect(colors.meta, Offset(w * 0.12f, h * 0.22f), Size(w * 0.30f, h * 0.10f))
        }
        Text(label, Modifier.padding(start = 12.dp).weight(1f), color = if (unread > 0) colors.title else colors.meta,
            fontSize = KitAppRowSpec.Mail.LABEL_SP.sp, lineHeight = KitAppRowSpec.Mail.LINE_SP.sp,
            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (time.isNotEmpty()) Text(time, color = colors.meta, fontSize = KitAppRowSpec.Mail.LABEL_SP.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Cloud Dialer Recents row: 40 dp avatar, bold name, then a type glyph (missed = red) and the time line, in a 64 dp card row with 12 / 4 margins. */
@Composable
fun KitDialerRecentRow(name: String, detail: String, time: String, missed: Int, onClick: () -> Unit, colors: KitAppRowColors, modifier: Modifier = Modifier,
    missedColor: Color = Color(0xFFEF5350)) {
    val d = KitAppRowSpec.Dialer
    Row(modifier.fillMaxWidth().padding(horizontal = d.MARGIN_H_DP.dp, vertical = d.MARGIN_V_DP.dp).heightIn(min = d.MIN_DP.dp)
        .clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = (d.PAD_V_DP - d.MARGIN_V_DP).dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(start = d.PAD_V_DP.dp, end = d.GAP_DP.dp).size(d.AVATAR_DP.dp).clip(CircleShape).background(colors.accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Text(name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        Column(Modifier.weight(1f).padding(horizontal = d.GAP_DP.dp)) {
            Text(name, color = colors.title, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (missed > 0) Text("↙", color = missedColor, fontSize = 14.sp, modifier = Modifier.padding(end = 4.dp))
                Text(listOf(detail, time).filter { it.isNotBlank() }.joinToString(" · "), color = if (missed > 0) missedColor else colors.meta, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (missed > 0) Text(missed.toString(), color = missedColor, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(end = d.PAD_V_DP.dp))
    }
}

/** Messenger (Element X) room row: 84 dp min height, 16 / 11 padding, 52 dp avatar, name + time on one line, the 12 dp unread atom (a count badge when there are several). */
@Composable
fun KitMessengerRoomRow(name: String, time: String, line: String, unread: Int, onClick: () -> Unit, colors: KitAppRowColors, modifier: Modifier = Modifier) {
    val m = KitAppRowSpec.Messenger
    Row(modifier.fillMaxWidth().heightIn(min = m.MIN_DP.dp).clickable(onClick = onClick).padding(horizontal = m.PAD_H_DP.dp, vertical = m.PAD_V_DP.dp)) {
        Box(Modifier.size(m.AVATAR_DP.dp).clip(CircleShape).background(colors.accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Text(name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#", color = colors.accent, fontWeight = FontWeight.Medium, fontSize = 22.sp)
        }
        Spacer(Modifier.width(m.GAP_DP.dp))
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(m.GAP_DP.dp)) {
                Text(name, Modifier.weight(1f), color = colors.title, fontWeight = FontWeight.Medium, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(time, color = if (unread > 0) colors.badge else colors.meta, fontWeight = FontWeight.Medium, fontSize = 12.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(line, Modifier.weight(1f), color = colors.meta, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(m.GAP_DP.dp))
                if (unread > 0) Box(Modifier.defaultMinSize(minWidth = m.INDICATOR_DP.dp, minHeight = m.INDICATOR_DP.dp).clip(CircleShape).background(colors.badge).padding(horizontal = if (unread > 1) 4.dp else 0.dp), contentAlignment = Alignment.Center) {
                    if (unread > 1) Text(unread.toString(), color = colors.onBadge, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/** Cloud Chat (Mattermost) channel row: 40 dp high, a 24 dp channel glyph + 12 gap, the name at 16 sp (semi-bold when unread), and the 22 dp mention badge (min 26 wide, 12 sp bold). */
@Composable
fun KitChatChannelRow(name: String, glyph: String, unread: Int, onClick: () -> Unit, colors: KitAppRowColors, modifier: Modifier = Modifier, muted: Boolean = false, time: String = "") {
    val c = KitAppRowSpec.Chat
    Row(modifier.fillMaxWidth().heightIn(min = c.ROW_DP.dp).clickable(onClick = onClick).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(c.ICON_DP.dp), contentAlignment = Alignment.Center) { Text(glyph, color = colors.meta, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        Spacer(Modifier.width(c.ICON_GAP_DP.dp))
        Text(name, Modifier.weight(1f), color = if (muted) colors.meta.copy(alpha = 0.5f) else if (unread > 0) colors.title else colors.meta,
            fontSize = c.LABEL_SP.sp, fontWeight = if (unread > 0 && !muted) FontWeight.SemiBold else FontWeight.Normal, fontStyle = FontStyle.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (time.isNotEmpty()) Text(time, color = colors.meta, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
        if (unread > 0) Box(Modifier.padding(start = 4.dp).heightIn(min = c.BADGE_DP.dp).widthIn(min = c.BADGE_MIN_DP.dp).clip(CircleShape).background(colors.badge).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
            Text(unread.toString(), color = colors.onBadge, fontSize = c.BADGE_SP.sp, fontWeight = FontWeight.Bold)
        }
    }
}
