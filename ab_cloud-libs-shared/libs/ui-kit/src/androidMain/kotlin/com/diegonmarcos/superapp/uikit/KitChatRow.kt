package com.diegonmarcos.superapp.uikit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The colours of a [KitChatRow]; the default is the theme's (Cloud SuperIntel's Topics list), a host that has its own palette passes it. */
data class KitChatRowColors(val title: Color, val meta: Color, val badge: Color, val onBadge: Color, val avatarText: Color = Color.White)

@Composable
fun kitChatRowColors(): KitChatRowColors = MaterialTheme.colorScheme.let { KitChatRowColors(it.onSurface, it.onSurfaceVariant, it.primary, it.onPrimary) }

/**
 * #2093 THE chat list row, drawn once for every list that shows a conversation: Cloud SuperIntel's Topics chat list (where it was written, moved here
 * unchanged) and the SuperApp's Notify > Boards > Inboxes rows, so the board shows the app's own row, not a lookalike. A round avatar (a letter / emoji on
 * [avatarColor]), the name and the [time] on one line, the optional [topicLine], then the [line] (sender: last message, or what the host knows) and the
 * unread badge. [modifier] is applied to the row itself (test tags, semantics); [badgeModifier] to the badge box.
 */
@Composable
fun KitChatRow(
    name: String, avatar: String, avatarColor: Color, time: String, line: String, unread: Int, onClick: () -> Unit,
    modifier: Modifier = Modifier, topicLine: String = "", badgeModifier: Modifier = Modifier, colors: KitChatRowColors = kitChatRowColors(),
) {
    Row(modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(54.dp).clip(CircleShape).background(avatarColor), contentAlignment = Alignment.Center) {
            Text(avatar, color = colors.avatarText, fontWeight = FontWeight.Bold, fontSize = (54 * 0.42f).sp)
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), color = colors.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(time, color = colors.meta, fontSize = 13.sp)
            }
            if (topicLine.isNotEmpty()) Text(topicLine, color = colors.meta, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(line, Modifier.weight(1f), color = colors.meta, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (unread > 0) Box(badgeModifier.padding(start = 8.dp).clip(CircleShape).background(colors.badge).padding(horizontal = 7.dp, vertical = 1.dp), contentAlignment = Alignment.Center) {
                    Text(unread.toString(), color = colors.onBadge, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
